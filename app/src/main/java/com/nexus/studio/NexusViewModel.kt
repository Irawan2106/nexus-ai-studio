package com.nexus.studio

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.google.gson.JsonObject
import com.nexus.studio.data.AgentMessage
import com.nexus.studio.data.AgentProfile
import com.nexus.studio.data.AgentTask
import com.nexus.studio.data.BuildRecord
import com.nexus.studio.data.NexusDatabase
import com.nexus.studio.data.NexusProject
import com.nexus.studio.data.Settings
import com.nexus.studio.factory.ProjectTemplate
import com.nexus.studio.network.AgentClient
import com.nexus.studio.network.GitHubClient
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.zip.ZipInputStream

class NexusViewModel(app: Application) : AndroidViewModel(app) {

    val db = NexusDatabaseHolder.get(app)
    val settings = Settings(app)
    private val gh = GitHubClient { settings.githubToken.value }
    private val agentClient = AgentClient()

    // ---- transient UI state ----
    private val _busy = MutableStateFlow("")
    val busy: StateFlow<String> = _busy
    private val _notice = MutableStateFlow("")
    val notice: StateFlow<String> = _notice
    private fun say(msg: String) { _notice.value = msg }

    // In-flight agent HTTP jobs so cancel actually aborts the request.
    private val agentJobs = mutableMapOf<Long, Job>()

    init {
        // If the process died mid-task, don't leave agents stuck on "working".
        viewModelScope.launch {
            db.agents().agents().first().filter { it.status == "working" }.forEach {
                db.agents().setStatus(it.id, "failed")
            }
        }
        viewModelScope.launch { importSeedFile() }
    }

    /**
     * One-shot provisioning: if files/nexus-seed.json exists (pushed via adb),
     * import githubToken + agent profiles, then delete the file. Agent API keys
     * go through saveAgent so they land in EncryptedSharedPreferences.
     */
    private suspend fun importSeedFile() {
        try {
            val f = java.io.File(getApplication<Application>().filesDir, "nexus-seed.json")
            if (!f.exists()) return
            val root = com.google.gson.JsonParser.parseString(f.readText()).asJsonObject
            root.get("githubToken")?.takeIf { it.isJsonPrimitive }?.asString
                ?.takeIf { it.isNotBlank() }?.let { settings.setGithubToken(it) }
            val arr = root.getAsJsonArray("agents") ?: return
            val existing = db.agents().agents().first()
            for (i in 0 until arr.size()) {
                val o = arr.get(i).asJsonObject
                val name = o.s("name") ?: continue
                val baseUrl = o.s("baseUrl") ?: continue
                // idempotent: skip if same name+baseUrl already exists
                if (existing.any { it.name == name && it.baseUrl == baseUrl }) continue
                saveAgent(AgentProfile(
                    name = name, baseUrl = baseUrl,
                    apiKey = o.s("apiKey") ?: "",
                    model = o.s("model") ?: "",
                    systemPrompt = o.s("systemPrompt") ?: "",
                    role = o.s("role") ?: "",
                    enabled = o.get("enabled")?.takeIf { it.isJsonPrimitive }?.asBoolean ?: true,
                ))
            }
            f.delete()
        } catch (_: Exception) { }
    }

    // ================= AGENTS =================

    fun saveAgent(a: AgentProfile) = viewModelScope.launch {
        if (a.apiKey.isNotBlank()) {
            // Store the real key encrypted; the Room row keeps an empty field.
            if (a.id == 0L) {
                val id = db.agents().insertAgent(a.copy(apiKey = ""))
                settings.setAgentKey(id, a.apiKey)
            } else {
                db.agents().updateAgent(a.id, a.name, a.baseUrl, "", a.model, a.systemPrompt, a.role, a.enabled)
                settings.setAgentKey(a.id, a.apiKey)
            }
        } else if (a.id == 0L) {
            db.agents().insertAgent(a.copy(apiKey = ""))
        } else {
            db.agents().updateAgent(a.id, a.name, a.baseUrl, "", a.model, a.systemPrompt, a.role, a.enabled)
        }
    }

    fun setAgentEnabled(id: Long, enabled: Boolean) = viewModelScope.launch {
        db.agents().setEnabled(id, enabled)
    }

    fun deleteAgent(id: Long) = viewModelScope.launch {
        agentJobs.remove(id)?.cancel()
        db.agents().deleteAgent(id); db.agents().clearMessages(id)
        settings.clearAgentKey(id)
    }

    fun sendTask(agentId: Long, text: String) {
        agentJobs.remove(agentId)?.cancel() // one active task per agent
        val job = viewModelScope.launch {
            val agent = db.agents().agents().first().firstOrNull { it.id == agentId }
                ?: return@launch
            db.agents().setStatus(agentId, "working")
            db.agents().insertMessage(AgentMessage(agentId = agentId, role = "user", content = text))
            try {
                val history = db.agents().messages(agentId).first()
                    .takeLast(30)
                    .map { m ->
                        val role = when (m.role) {
                            "assistant" -> "assistant"
                            "system" -> "system"
                            else -> "user"
                        }
                        role to m.content
                    }.toMutableList()
                if (agent.systemPrompt.isNotBlank()) {
                    history.add(0, "system" to agent.systemPrompt)
                }
                val apiKey = settings.agentKey(agentId).ifBlank { agent.apiKey }
                val reply = agentClient.sendChat(agent.baseUrl, apiKey, agent.model, history)
                db.agents().insertMessage(AgentMessage(agentId = agentId, role = "assistant", content = reply))
                db.agents().setStatus(agentId, "done")
            } catch (e: CancellationException) {
                db.agents().setStatus(agentId, "cancelled")
                throw e
            } catch (e: Exception) {
                db.agents().setStatus(agentId, "failed")
                db.agents().insertMessage(
                    AgentMessage(agentId = agentId, role = "assistant",
                        content = "Error: ${e.message ?: e.javaClass.simpleName}")
                )
            } finally {
                agentJobs.remove(agentId)
            }
        }
        agentJobs[agentId] = job
    }

    fun cancelTask(agentId: Long) {
        agentJobs.remove(agentId)?.cancel()
        viewModelScope.launch { db.agents().setStatus(agentId, "cancelled") }
    }

    // ================= GITHUB =================

    suspend fun githubLogin(): String? = try {
        gh.api.me().get("login")?.asString
    } catch (e: Exception) { null }

    fun testGithub() = viewModelScope.launch {
        _busy.value = "github"
        val login = githubLogin()
        say(if (login != null) "GitHub OK: @$login" else "GitHub gagal — cek token di Settings")
        _busy.value = ""
    }

    suspend fun listGithubRepos(): List<JsonObject> = try {
        gh.api.repos(100).map { it.asJsonObject }
    } catch (e: Exception) { emptyList() }

    // ================= PROJECTS + BUILDS =================

    fun createProject(
        name: String, packageName: String, language: String, ui: String, minSdk: Int,
        onDone: (NexusProject?) -> Unit = {},
    ) = viewModelScope.launch {
        _busy.value = "create-project"
        try {
            if (!settings.hasGithubToken) { say("Set GitHub token dulu di Settings"); onDone(null); return@launch }
            if (!Regex("^[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+$").matches(packageName)) {
                say("Package ID tidak valid (format: com.example.app)"); onDone(null); return@launch
            }
            val repoName = name.lowercase().replace(Regex("[^a-z0-9]+"), "-")
                .trim('-').ifBlank { "app-${System.currentTimeMillis() % 100000}" }
            val repo = gh.api.createRepo(JsonObject().apply {
                addProperty("name", repoName); addProperty("private", true); addProperty("auto_init", false)
            })
            val owner = repo.getAsJsonObject("owner").get("login").asString
            val files = ProjectTemplate.files(name, packageName, language, ui, minSdk)
            for (f in files) {
                gh.api.putFile(owner, repoName, f.path, "chore: scaffold ${f.path}", JsonObject().apply {
                    addProperty("message", "chore: scaffold ${f.path}")
                    addProperty("content", ProjectTemplate.encode(f.content))
                })
            }
            val proj = NexusProject(
                name = name, packageName = packageName, language = language, ui = ui,
                minSdk = minSdk, repoOwner = owner, repoName = repoName,
                repoUrl = repo.get("html_url")?.asString ?: "",
            )
            val id = db.projects().insertProject(proj)
            say("Project '$name' dibuat: github.com/$owner/$repoName")
            onDone(proj.copy(id = id))
        } catch (e: Exception) {
            say("Gagal buat project: ${e.message}")
            onDone(null)
        } finally { _busy.value = "" }
    }

    fun triggerBuild(project: NexusProject, onResult: (BuildRecord?) -> Unit = {}) =
        viewModelScope.launch {
            _busy.value = "trigger-build"
            try {
                val parts = project.repoFullName.split("/")
                if (parts.size != 2 || parts[0].isBlank()) {
                    say("Project belum punya repo GitHub"); onResult(null); return@launch
                }
                val since = System.currentTimeMillis() - 15_000
                gh.dispatch(parts[0], parts[1])
                // find the run that just started — match by creation time to avoid
                // grabbing an older run while the new one is still registering
                var run: com.google.gson.JsonObject? = null
                val iso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
                    timeZone = TimeZone.getTimeZone("UTC")
                }
                repeat(6) {
                    if (run == null) {
                        delay(5000)
                        val runsJson = gh.api.runs(parts[0], parts[1], 5)
                        val arr = runsJson.get("workflow_runs")
                            ?.takeIf { it.isJsonArray }?.asJsonArray ?: return@repeat
                        for (i in 0 until arr.size()) {
                            val r = arr.get(i).asJsonObject
                            val created = r.get("created_at")?.asString ?: continue
                            val t = try { iso.parse(created)?.time ?: 0L } catch (_: Exception) { 0L }
                            if (t >= since && r.s("event") == "workflow_dispatch") { run = r; break }
                        }
                    }
                }
                val r = run ?: throw Exception("Build run tidak muncul di GitHub setelah dispatch")
                val build = BuildRecord(
                    projectId = project.id,
                    runId = r.get("id").asLong,
                    runNumber = r.get("run_number").asInt,
                    status = r.s("status") ?: "queued",
                    conclusion = r.s("conclusion") ?: "",
                    htmlUrl = r.get("html_url")?.asString ?: "",
                )
                db.builds().insertBuild(build)
                say("Build #${build.runNumber} ter-trigger")
                onResult(build)
            } catch (e: Exception) {
                say("Gagal trigger build: ${e.message}")
                onResult(null)
            } finally { _busy.value = "" }
        }

    /** Poll GitHub for the state of every non-finished build of a project. Capped at ~40 min. */
    fun pollBuilds(project: NexusProject) = viewModelScope.launch {
        if (project.repoFullName.isBlank()) return@launch
        val parts = project.repoFullName.split("/")
        repeat(240) {
            var active = false
            db.builds().builds(project.id).first().forEach { b ->
                if (b.status != "completed") {
                    active = true
                    try {
                        val run = gh.api.run(parts[0], parts[1], b.runId)
                        val status = run.s("status") ?: "queued"
                        val conclusion = run.s("conclusion") ?: ""
                        if (status == "completed" || b.status != status || b.conclusion != conclusion) {
                            db.builds().updateBuild(b.id, b.runId, b.runNumber, status, conclusion, b.htmlUrl,
                                System.currentTimeMillis())
                        }
                    } catch (_: Exception) { }
                }
            }
            if (!active) return@launch
            delay(10000)
        }
    }

    fun fetchLogs(build: BuildRecord, project: NexusProject, onLogs: (String) -> Unit) =
        viewModelScope.launch {
            try {
                val parts = project.repoFullName.split("/")
                val jobs = gh.api.jobs(parts[0], parts[1], build.runId)
                    .getAsJsonArray("jobs")
                if (jobs.size() == 0) { onLogs("(no jobs)"); return@launch }
                val jobId = jobs.get(0).asJsonObject.get("id").asLong
                val body = gh.api.jobLogs(parts[0], parts[1], jobId)
                val text = body.string()
                // keep it bounded for display; full text available via GitHub link
                onLogs(if (text.length > 200_000) text.takeLast(200_000) else text)
            } catch (e: Exception) {
                onLogs("Error fetching logs: ${e.message}")
            }
        }

    /**
     * Download the app-apk artifact for a specific run.
     * The artifacts/{id}/zip endpoint 302-redirects to Azure blob storage — needs
     * generous timeouts, retries with backoff, and partial-file cleanup.
     */
    fun downloadApk(build: BuildRecord, project: NexusProject, onDone: (File?) -> Unit) =
        viewModelScope.launch {
            _busy.value = "download-apk"
            val dir = File(getApplication<Application>().getExternalFilesDir(null), "apks").apply { mkdirs() }
            val out = File(dir, "${project.name}-${build.runNumber}.apk")
            try {
                val parts = project.repoFullName.split("/")
                // 1) resolve artifact id for THIS run (retry: list can lag right after completion)
                var artifactId = -1L
                repeat(3) { attempt ->
                    try {
                        val arts = gh.api.artifacts(parts[0], parts[1]).getAsJsonArray("artifacts")
                        for (i in 0 until arts.size()) {
                            val a = arts.get(i).asJsonObject
                            val wr = a.get("workflow_run")?.takeIf { it.isJsonObject }?.asJsonObject
                            val wrId = wr?.get("id")?.takeIf { it.isJsonPrimitive }?.asLong ?: -1L
                            if (a.s("name") == "app-apk" && wrId == build.runId) {
                                artifactId = a.get("id").asLong; break
                            }
                        }
                    } catch (_: Exception) { }
                    if (artifactId < 0 && attempt < 2) delay(3000L * (attempt + 1))
                }
                if (artifactId < 0) {
                    say("Artifact 'app-apk' untuk run ini tidak ditemukan/expired — buka GitHub ↗")
                    onDone(null); return@launch
                }
                // 2) stream zip with retries; the redirect target is a signed Azure URL
                var lastErr: String? = null
                var ok = false
                repeat(3) { attempt ->
                    try {
                        val zipBody = gh.api.artifactZip(parts[0], parts[1], artifactId, "zip")
                        var found = false
                        ZipInputStream(zipBody.byteStream()).use { zis ->
                            var entry = zis.nextEntry
                            while (entry != null) {
                                if (entry.name.endsWith(".apk") && !entry.isDirectory) {
                                    FileOutputStream(out).use { fos -> zis.copyTo(fos) }
                                    found = true; break
                                }
                                entry = zis.nextEntry
                            }
                        }
                        // verify: non-empty + ZIP/APK magic
                        if (found && out.length() > 100_000) {
                            FileInputStream(out).use { fis ->
                                val magic = ByteArray(2); fis.read(magic)
                                if (magic[0] == 'P'.code.toByte() && magic[1] == 'K'.code.toByte()) ok = true
                            }
                        }
                        if (!ok) { out.delete(); lastErr = "APK tidak valid di artifact" }
                    } catch (e: Exception) {
                        out.delete() // never keep partial downloads
                        lastErr = e.message ?: e.javaClass.simpleName
                    }
                    if (!ok && attempt < 2) delay(2000L * (attempt + 1))
                }
                if (ok) {
                    db.builds().setApk(build.id, out.name, out.absolutePath, System.currentTimeMillis())
                    say("APK tersimpan: ${out.absolutePath}")
                    onDone(out)
                } else {
                    say("Download gagal: $lastErr — coba lagi atau buka GitHub ↗")
                    onDone(null)
                }
            } catch (e: Exception) {
                out.delete()
                say("Download gagal: ${e.message}")
                onDone(null)
            } finally { _busy.value = "" }
        }

    fun renameProject(id: Long, name: String) = viewModelScope.launch { db.projects().rename(id, name) }
    fun deleteProject(id: Long) = viewModelScope.launch {
        db.builds().deleteForProject(id); db.tasks().deleteForProject(id); db.projects().delete(id)
    }

    // ================= REPO FILE BROWSER =================

    /** List a directory in the project's repo. path="" lists root. Returns (name, isDir, path). */
    fun listRepoFiles(project: NexusProject, path: String,
                      onResult: (List<Triple<String, Boolean, String>>) -> Unit) =
        viewModelScope.launch {
            try {
                val parts = project.repoFullName.split("/")
                val p = path.trim('/')
                val el = gh.api.contents(parts[0], parts[1], p)
                val out = mutableListOf<Triple<String, Boolean, String>>()
                if (el.isJsonArray) {
                    el.asJsonArray.forEach { item ->
                        val o = item.asJsonObject
                        val name = o.s("name") ?: return@forEach
                        val type = o.s("type") ?: "file"
                        val itemPath = o.s("path") ?: "$p/$name".trim('/')
                        out += Triple(name, type == "dir", itemPath)
                    }
                } else if (el.isJsonObject) {
                    val o = el.asJsonObject
                    out += Triple(o.s("name") ?: path, o.s("type") != "dir", path)
                }
                out.sortWith(compareBy({ !it.second }, { it.first }))
                onResult(out)
            } catch (e: Exception) {
                say("Gagal list files: ${e.message}")
                onResult(emptyList())
            }
        }

    /** Read a text file from the repo (base64-decoded, capped at 60 KB). */
    fun readRepoFile(project: NexusProject, path: String, onResult: (String) -> Unit) =
        viewModelScope.launch {
            try {
                val parts = project.repoFullName.split("/")
                val o = gh.api.contents(parts[0], parts[1], path.trim('/')).asJsonObject
                val content = o.s("content")?.replace("\n", "") ?: ""
                val bytes = android.util.Base64.decode(content, android.util.Base64.DEFAULT)
                val text = String(bytes, Charsets.UTF_8)
                onResult(if (text.length > 60_000) text.take(60_000) + "\n…(dipotong)" else text)
            } catch (e: Exception) {
                onResult("Error: ${e.message}")
            }
        }

    /** Absolute path of a downloaded APK for this build, or null. */
    fun apkFile(build: BuildRecord): File? =
        build.apkPath.takeIf { it.isNotBlank() }?.let { File(it).takeIf { f -> f.exists() } }

    /** content:// URI for installing a downloaded APK via FileProvider. */
    fun apkContentUri(build: BuildRecord): android.net.Uri? {
        val f = apkFile(build) ?: return null
        return androidx.core.content.FileProvider.getUriForFile(
            getApplication(), "com.nexus.studio.fileprovider", f)
    }

    // ================= TASK ORCHESTRATION =================

    fun addTask(t: AgentTask) = viewModelScope.launch { db.tasks().insertTask(t) }
    fun deleteTask(id: Long) = viewModelScope.launch { db.tasks().deleteTask(id) }

    /** Dispatch all tasks whose dependencies are completed, up to `maxParallel` at once. */
    fun runReadyTasks(maxParallel: Int = 3) = viewModelScope.launch {
        val agents = db.agents().agents().first().filter { it.enabled }
        if (agents.isEmpty()) { say("Belum ada agent aktif — tambahkan agent dulu"); return@launch }
        var running = db.tasks().openTasks().count { it.status == "running" }
        for (t in db.tasks().openTasks().sortedBy { it.priority }) {
            if (running >= maxParallel) break
            if (t.status == "running") { running++; continue }
            if (!depsDone(t)) { db.tasks().updateProgress(t.id, "waiting", t.progress); continue }
            val agent = agents.firstOrNull { it.id == t.agentId && it.status != "working" }
                ?: agents.firstOrNull { it.status != "working" }
                ?: continue
            if (agent.id != t.agentId && t.agentId != 0L) continue // keep manual assignment strict
            launchTask(t.id, agent.id)
            running++
        }
    }

    private suspend fun depsDone(t: AgentTask): Boolean {
        if (t.dependsOn.isBlank()) return true
        return t.dependsOn.split(',').all { dep ->
            val d = dep.trim().toLongOrNull() ?: return@all true
            db.tasks().byId(d)?.status == "completed"
        }
    }

    private fun launchTask(taskId: Long, agentId: Long) {
        val job = viewModelScope.launch {
            val task = db.tasks().byId(taskId) ?: return@launch
            val agent = db.agents().agents().first().firstOrNull { it.id == agentId } ?: return@launch
            db.tasks().updateTask(taskId, "running", agentId, 10, "", System.currentTimeMillis(), 0)
            db.tasks().updateProgress(taskId, "running", 50)
            db.agents().setStatus(agentId, "working")
            try {
                val sysPrompt = buildString {
                    append(agent.systemPrompt.ifBlank { "You are a coding agent." })
                    append("\n\nTASK: ").append(task.title)
                    if (task.description.isNotBlank()) append("\n\n").append(task.description)
                    append("\n\nRespond with the implementation or concrete code changes. Be concise.")
                }
                val reply = agentClient.sendChat(agent.baseUrl,
                    settings.agentKey(agentId).ifBlank { agent.apiKey }, agent.model,
                    listOf("system" to sysPrompt, "user" to task.title))
                db.tasks().updateTask(taskId, "completed", agentId, 100, reply.take(4000),
                    task.startedAt, System.currentTimeMillis())
                db.agents().insertMessage(AgentMessage(agentId = agentId, role = "assistant",
                    content = "[task #$taskId] ${task.title}\n\n$reply"))
                db.agents().setStatus(agentId, "done")
            } catch (e: Exception) {
                db.tasks().updateTask(taskId, "failed", agentId, 0,
                    "Error: ${e.message ?: e.javaClass.simpleName}", task.startedAt, System.currentTimeMillis())
                db.agents().setStatus(agentId, "failed")
            } finally {
                agentJobs.remove(agentId)
                runReadyTasks()
            }
        }
        agentJobs[agentId] = job
    }

    /** Ask the architect-role agent to break a request into tasks (best-effort JSON parse). */
    fun autoPlan(agentId: Long, request: String) = viewModelScope.launch {
        val agent = db.agents().agents().first().firstOrNull { it.id == agentId } ?: return@launch
        _busy.value = "autoplan"
        try {
            val prompt = """Break this Android project request into 2-5 independent coding tasks.
Return ONLY a JSON array: [{"title":"...","description":"...","role":"architect|ui|backend","priority":1|2|3,"dependsOn":[]}]
Request: $request"""
            val reply = agentClient.sendChat(agent.baseUrl,
                settings.agentKey(agentId).ifBlank { agent.apiKey }, agent.model,
                listOf("system" to (agent.systemPrompt.ifBlank { "You are a project architect." }),
                       "user" to prompt))
            val json = reply.substringAfter("[", "[").substringBeforeLast("]", "]")
            val arr = try { com.google.gson.JsonParser.parseString("[$json]").asJsonArray } catch (_: Exception) { null }
            if (arr == null || arr.size() == 0) { say("Auto-plan: agent tidak mengembalikan JSON valid"); return@launch }
            val all = db.agents().agents().first()
            val newIds = mutableListOf<Long>()
            for (i in 0 until arr.size()) {
                val o = arr.get(i).asJsonObject
                val role = o.s("role") ?: "backend"
                val assignee = all.firstOrNull { it.role == role && it.enabled }
                    ?: all.firstOrNull { it.enabled }
                val prio = try { o.get("priority")?.asInt?.coerceIn(1, 3) } catch (_: Exception) { null } ?: 2
                val id = db.tasks().insertTask(AgentTask(
                    title = o.s("title") ?: "Task ${i+1}",
                    description = o.s("description") ?: "",
                    agentId = assignee?.id ?: 0,
                    priority = prio,
                ))
                newIds += id
            }
            // second pass: wire dependsOn indices -> task ids
            for (i in 0 until arr.size()) {
                val deps = arr.get(i).asJsonObject.getAsJsonArray("dependsOn") ?: continue
                val depIds = deps.mapNotNull { el ->
                    el.takeIf { it.isJsonPrimitive }?.asInt?.takeIf { it in newIds.indices }
                        ?.let { newIds[it] }
                }.joinToString(",")
                if (depIds.isNotBlank()) db.tasks().setDependsOn(newIds[i], depIds)
            }
            say("Auto-plan: ${arr.size()} task dibuat — tap 'Run ready' untuk eksekusi")
        } catch (e: Exception) {
            say("Auto-plan gagal: ${e.message}")
        } finally { _busy.value = "" }
    }
}

object NexusDatabaseHolder {
    @Volatile private var instance: NexusDatabase? = null
    fun get(app: Application): NexusDatabase =
        instance ?: synchronized(this) {
            instance ?: androidx.room.Room.databaseBuilder(app, NexusDatabase::class.java, "nexus.db")
                .addMigrations(NexusDatabase.MIGRATION_1_2)
                .build().also { instance = it }
        }
}

/** JsonNull-safe string getter for GitHub API objects. */
private fun com.google.gson.JsonObject.s(key: String): String? =
    get(key)?.takeIf { it.isJsonPrimitive }?.asString
