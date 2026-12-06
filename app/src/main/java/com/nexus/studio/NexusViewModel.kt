package com.nexus.studio

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.google.gson.JsonObject
import com.nexus.studio.data.AgentEvent
import com.nexus.studio.data.Collaboration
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
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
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
    /** 0..100 while an APK artifact streams in; -1 when idle. */
    private val _apkProgress = MutableStateFlow(-1)
    val apkProgress: StateFlow<Int> = _apkProgress
    private val _notice = MutableStateFlow("")
    val notice: StateFlow<String> = _notice
    private fun say(msg: String) { _notice.value = msg }

    /** Insert a task AND emit TASK_CREATED — keeps the event feed complete
     *  no matter which flow created the task. */
    private suspend fun insertTaskEv(t: AgentTask): Long {
        val id = db.tasks().insertTask(t)
        ev("TASK_CREATED", agentId = t.agentId, projectId = t.projectId, taskId = id,
            status = t.status, desc = t.title.take(200),
            meta = """{"priority":${t.priority}}""")
        return id
    }

    /** Unified ecosystem event (agent_events) — single source for Office,
     *  Observer, Timeline and Task Board. Never throws, never stores secrets. */
    private suspend fun ev(
        type: String, agentId: Long = 0, projectId: Long = 0, taskId: Long = 0,
        commandId: Long = 0, status: String = "", desc: String = "", meta: String = "",
    ) {
        runCatching {
            db.events().insertEvent(AgentEvent(
                agentId = agentId, projectId = projectId, taskId = taskId,
                commandId = commandId, eventType = type, status = status,
                description = desc.take(500), metadata = meta.take(2000)))
        }
    }

    // In-flight agent HTTP jobs so cancel actually aborts the request.
    private val agentJobs = mutableMapOf<Long, Job>()

    // ---- Slice 6: non-secret UI prefs (plain SharedPreferences) ----
    private val uiPrefs = app.getSharedPreferences("nexus_ui", android.content.Context.MODE_PRIVATE)
    /** Max agents executing tasks at once — real queue cap, not cosmetic. */
    private val _maxParallel = MutableStateFlow(uiPrefs.getInt("max_parallel", 3).coerceIn(1, 6))
    val maxParallel: StateFlow<Int> = _maxParallel
    fun setMaxParallel(n: Int) {
        val v = n.coerceIn(1, 6)
        uiPrefs.edit().putInt("max_parallel", v).apply()
        _maxParallel.value = v
    }
    /** Slice 6B: supervisor review gate for repo-writing tasks (default on). */
    private val _reviewGate = MutableStateFlow(uiPrefs.getBoolean("review_gate", true))
    val reviewGate: StateFlow<Boolean> = _reviewGate
    fun setReviewGate(on: Boolean) {
        uiPrefs.edit().putBoolean("review_gate", on).apply()
        _reviewGate.value = on
    }

    init {
        // If the process died mid-task, don't leave agents/tasks stuck.
        viewModelScope.launch {
            db.agents().agents().first().filter { it.status == "working" }.forEach {
                db.agents().setStatus(it.id, "failed")
            }
            // tasks orphaned in "running" would consume maxParallel forever
            db.tasks().runningTasks().forEach { t ->
                db.tasks().updateTask(t.id, "pending", t.agentId, 0, t.result, 0, 0)
            }
            // resume pipelines the dead process took down: dispatch pending
            // tasks and restart build pollers for projects with recent builds
            runReadyTasks()
            db.projects().projects().first()
                .filter { p -> p.repoFullName.isNotBlank() }
                .forEach { p ->
                    val recent = db.builds().builds(p.id).first()
                        .any { System.currentTimeMillis() - it.createdAt < 2 * 3600_000L }
                    if (recent) pollBuilds(p)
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
            root.get("execToken")?.takeIf { it.isJsonPrimitive }?.asString
                ?.takeIf { it.isNotBlank() }?.let { settings.setExecToken(it) }
            root.get("execUrl")?.takeIf { it.isJsonPrimitive }?.asString
                ?.takeIf { it.isNotBlank() }?.let { settings.setExecUrl(it) }
            val arr = root.getAsJsonArray("agents") ?: run { f.delete(); return }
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

    /** Models advertised by an agent's OpenAI-compatible endpoint (GET /models). */
    suspend fun fetchAgentModels(baseUrl: String, apiKey: String): List<String> =
        agentClient.listModels(baseUrl, apiKey)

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
            ev("AGENT_MESSAGE", agentId = agentId, status = "user", desc = text.take(200))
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
                ev("AGENT_MESSAGE", agentId = agentId, status = "assistant", desc = reply.take(200))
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
                ev("BUILD_TRIGGERED", projectId = project.id, status = "queued",
                    desc = "Build #${build.runNumber}",
                    meta = """{"runId":${build.runId},"repo":"${project.repoFullName}"}""")
                say("Build #${build.runNumber} ter-trigger")
                onResult(build)
            } catch (e: Exception) {
                say("Gagal trigger build: ${e.message}")
                onResult(null)
            } finally { _busy.value = "" }
        }

    /** Projects with an active pollBuilds loop (prevent duplicate pollers). */
    private val pollingProjects = mutableSetOf<Long>()

    /** Poll GitHub for the state of every non-finished build of a project. Capped at ~2 h
     *  (auto-fix cycles need build+agent+rebuild ≈ 10 min each). Keeps polling even when
     *  idle so builds triggered later are still picked up. */
    fun pollBuilds(project: NexusProject) = viewModelScope.launch {
        if (project.repoFullName.isBlank()) return@launch
        if (!pollingProjects.add(project.id)) return@launch
        // build polling runs for hours — hold the foreground service so the
        // process (and this poller) isn't killed while builds are in flight
        Keeper.acquire(getApplication())
        try {
            val parts = project.repoFullName.split("/")
            val iso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
            }
            var idleRounds = 0
            var round = 0
            while (round++ < 720) {
                var sawActivity = false
                // Discover runs not yet in the DB (e.g. triggered by git push).
                try {
                    val arr = gh.api.runs(parts[0], parts[1], 10)
                        .get("workflow_runs")?.takeIf { it.isJsonArray }?.asJsonArray
                    if (arr != null) {
                        val known = db.builds().builds(project.id).first().map { it.runId }.toSet()
                        // a burst of pushes creates several failed runs for the
                        // same problem — only auto-fix the newest one
                        val newestFailedAt = arr.mapNotNull { el ->
                            val o = el.asJsonObject
                            o.get("created_at")?.takeIf { it.isJsonPrimitive }?.asString
                                ?.takeIf { o.s("conclusion") == "failure" }
                        }.maxOrNull() ?: ""
                        for (i in 0 until arr.size()) {
                            val r = arr.get(i).asJsonObject
                            val id = r.get("id")?.asLong ?: continue
                            if (id in known) continue
                            val rec = BuildRecord(
                                projectId = project.id,
                                runId = id,
                                runNumber = r.get("run_number")?.asInt ?: 0,
                                status = r.s("status") ?: "queued",
                                conclusion = r.s("conclusion") ?: "",
                                htmlUrl = r.get("html_url")?.asString ?: "",
                            )
                            db.builds().insertBuild(rec)
                            sawActivity = true
                            // Auto-fix only fresh failures — skip stale runs so an
                            // old failed build doesn't burn the fix budget on open.
                            val created = r.get("created_at")?.asString ?: ""
                            val t = try { iso.parse(created)?.time ?: 0L } catch (_: Exception) { 0L }
                            val recent = t > 0 && System.currentTimeMillis() - t < 60 * 60_000L
                            if (recent && created == newestFailedAt &&
                                rec.status == "completed" && rec.conclusion == "failure") {
                                autoFixBuild(project, rec)
                            }
                        }
                    }
                } catch (_: Exception) { }
                db.builds().builds(project.id).first().forEach { b ->
                    if (b.status != "completed") {
                        try {
                            val run = gh.api.run(parts[0], parts[1], b.runId)
                            val status = run.s("status") ?: "queued"
                            val conclusion = run.s("conclusion") ?: ""
                            if (status == "completed" || b.status != status || b.conclusion != conclusion) {
                                sawActivity = true
                                db.builds().updateBuild(b.id, b.runId, b.runNumber, status, conclusion, b.htmlUrl,
                                    System.currentTimeMillis())
                                if (status == "completed") {
                                    ev(if (conclusion == "success") "BUILD_COMPLETED" else "BUILD_FAILED",
                                        projectId = project.id, status = conclusion,
                                        desc = "Build #${b.runNumber} ${project.name}",
                                        meta = """{"runId":${b.runId},"conclusion":"$conclusion"}""")
                                }
                                if (status == "completed" && conclusion == "failure" && b.conclusion != "failure") {
                                    autoFixBuild(project, b.copy(status = status, conclusion = conclusion))
                                } else if (status == "completed" && conclusion == "success") {
                                    autoFixCount.remove(project.id)
                                }
                            }
                        } catch (_: Exception) { }
                    }
                }
                // stop early once nothing has changed for ~10 min — no point
                // holding the foreground service (and battery) any longer
                idleRounds = if (sawActivity) 0 else idleRounds + 1
                if (idleRounds >= 60) break
                delay(10000)
            }
        } finally {
            Keeper.release(getApplication())
            pollingProjects.remove(project.id)
        }
    }

    /** Recent commits touching [path] in [project]'s repo — powers the
     *  Observer File Inspector. Returns (fullSha, subject, isoDate). */
    fun fileCommits(project: NexusProject, path: String,
                    onResult: (List<Triple<String, String, String>>) -> Unit) =
        viewModelScope.launch {
            try {
                val parts = project.repoFullName.split("/")
                if (parts.size != 2) { onResult(emptyList()); return@launch }
                val arr = gh.api.commits(parts[0], parts[1], path, 5)
                val out = (0 until arr.size()).map { i ->
                    val c = arr.get(i).asJsonObject
                    val sha = c.get("sha")?.takeIf { it.isJsonPrimitive }?.asString ?: "?"
                    val commit = c.get("commit")?.takeIf { it.isJsonObject }?.asJsonObject
                    val msg = commit?.get("message")?.takeIf { it.isJsonPrimitive }
                        ?.asString?.lineSequence()?.firstOrNull() ?: ""
                    val date = commit?.get("author")?.takeIf { it.isJsonObject }
                        ?.asJsonObject?.get("date")?.takeIf { it.isJsonPrimitive }
                        ?.asString ?: ""
                    Triple(sha, msg, date)
                }
                onResult(out)
            } catch (e: Exception) {
                onResult(emptyList())
            }
        }

    /**
     * Unified diff for [path] at commit [sha] — Observer File Inspector.
     * onResult: null = diff tidak tersedia (binary/too large/no patch/API error),
     * list = parsed lines. Nothing is fabricated.
     */
    fun filePatch(project: NexusProject, path: String, sha: String,
                  onResult: (List<com.nexus.studio.network.DiffLine>?) -> Unit) =
        viewModelScope.launch {
            try {
                val parts = project.repoFullName.split("/")
                if (parts.size != 2 || sha.isBlank()) { onResult(null); return@launch }
                val detail = gh.api.commitDetail(parts[0], parts[1], sha)
                val files = detail.getAsJsonArray("files") ?: run { onResult(null); return@launch }
                var patch: String? = null
                var fileStatus = ""
                var prevName: String? = null
                var parentSha: String? = null
                for (i in 0 until files.size()) {
                    val f = files.get(i).asJsonObject
                    val name = f.get("filename")?.takeIf { it.isJsonPrimitive }?.asString ?: continue
                    if (name == path || name.endsWith("/$path") || path.endsWith("/$name")) {
                        patch = f.get("patch")?.takeIf { it.isJsonPrimitive }?.asString
                        fileStatus = f.get("status")?.takeIf { it.isJsonPrimitive }?.asString ?: ""
                        prevName = f.get("previous_filename")
                            ?.takeIf { it.isJsonPrimitive }?.asString
                        val parents = detail.getAsJsonArray("parents")
                        if (parents != null && parents.size() > 0) {
                            parentSha = parents.get(0).asJsonObject
                                .get("sha")?.takeIf { it.isJsonPrimitive }?.asString
                        }
                        break
                    }
                }
                if (!patch.isNullOrBlank()) {
                    onResult(parseUnifiedDiff(patch))
                    return@launch
                }
                // §5 fallback: no GitHub patch → fetch before/after contents
                // and compute a local diff. Only when BOTH sides are reachable
                // (added/deleted files legitimately have one empty side).
                val local = localFileDiff(parts[0], parts[1], path, sha,
                    parentSha, fileStatus, prevName)
                onResult(local)
            } catch (e: Exception) {
                onResult(null)
            }
        }

    /** Parse a unified diff body into numbered lines for the diff viewer. */
    private fun parseUnifiedDiff(patch: String): List<com.nexus.studio.network.DiffLine> {
        val out = mutableListOf<com.nexus.studio.network.DiffLine>()
        var oldNo = 0; var newNo = 0
        for (raw in patch.lineSequence()) {
            when {
                raw.startsWith("@@") -> {
                    val m = Regex("@@ -(\\d+)(?:,\\d+)? \\+(\\d+)(?:,\\d+)? @@")
                        .find(raw)
                    oldNo = m?.groupValues?.get(1)?.toIntOrNull() ?: 0
                    newNo = m?.groupValues?.get(2)?.toIntOrNull() ?: 0
                    out += com.nexus.studio.network.DiffLine('@', 0, 0, redactSecrets(raw))
                }
                raw.startsWith("+++") || raw.startsWith("---") ->
                    out += com.nexus.studio.network.DiffLine('@', 0, 0, redactSecrets(raw))
                raw.startsWith("+") -> {
                    out += com.nexus.studio.network.DiffLine('+', 0, newNo++, redactSecrets(raw.drop(1)))
                }
                raw.startsWith("-") -> {
                    out += com.nexus.studio.network.DiffLine('-', oldNo++, 0, redactSecrets(raw.drop(1)))
                }
                raw.startsWith("\\") -> { /* "\ No newline" marker */ }
                else -> {
                    out += com.nexus.studio.network.DiffLine(' ', oldNo++, newNo++, redactSecrets(raw.drop(1)))
                }
            }
        }
        return out
    }

    /**
     * §5 diff fallback: fetch file contents at commit and parent, compute a
     * local line diff. Returns null (= UNAVAILABLE) for binary files, missing
     * refs, oversized files, or API errors — never fabricates.
     */
    private suspend fun localFileDiff(
        owner: String, repo: String, path: String, sha: String,
        parentSha: String?, fileStatus: String, prevName: String?,
    ): List<com.nexus.studio.network.DiffLine>? {
        suspend fun textAt(p: String, ref: String?): String? {
            return try {
                val el = gh.api.contents(owner, repo, p, ref)
                val o = el.takeIf { it.isJsonObject }?.asJsonObject ?: return null
                // directory listing or symlink/submodule → not a text file
                if (o.has("content").not()) return null
                val enc = o.get("encoding")?.takeIf { it.isJsonPrimitive }?.asString
                if (enc != "base64") return null          // binary → unavailable
                val b64 = o.get("content")?.takeIf { it.isJsonPrimitive }?.asString
                    ?: return null
                String(android.util.Base64.decode(b64, android.util.Base64.DEFAULT))
            } catch (e: Exception) { null }
        }

        val isAdded = fileStatus == "added"
        val isRemoved = fileStatus == "removed"
        // missing parent ref on a non-add → previous version unreachable
        if (!isAdded && parentSha == null) return null
        val oldPath = prevName ?: path
        val oldText = if (isAdded) "" else textAt(oldPath, parentSha!!) ?: return null
        val newText = if (isRemoved) "" else textAt(path, sha) ?: return null
        if (oldText == newText) return null
        return diffLinesLcs(oldText, newText)
    }

    /** LCS line diff → DiffLine list (source LOCALLY_COMPUTED_DIFF). Bounded. */
    private fun diffLinesLcs(old: String, new: String): List<com.nexus.studio.network.DiffLine>? {
        val a = old.lines(); val b = new.lines()
        val n = a.size; val m = b.size
        if (n + m > 1600 || n * m > 400_000) return null   // too large → unavailable
        val dp = Array(n + 1) { IntArray(m + 1) }
        for (i in n - 1 downTo 0) for (j in m - 1 downTo 0) {
            dp[i][j] = if (a[i] == b[j]) dp[i + 1][j + 1] + 1
                       else maxOf(dp[i + 1][j], dp[i][j + 1])
        }
        val out = mutableListOf<com.nexus.studio.network.DiffLine>()
        var i = 0; var j = 0; var oldNo = 1; var newNo = 1
        while (i < n && j < m) {
            when {
                a[i] == b[j] -> {
                    out += com.nexus.studio.network.DiffLine(' ', oldNo++, newNo++,
                        redactSecrets(a[i]), "LOCALLY_COMPUTED_DIFF"); i++; j++
                }
                dp[i + 1][j] >= dp[i][j + 1] -> {
                    out += com.nexus.studio.network.DiffLine('-', oldNo++, 0,
                        redactSecrets(a[i]), "LOCALLY_COMPUTED_DIFF"); i++
                }
                else -> {
                    out += com.nexus.studio.network.DiffLine('+', 0, newNo++,
                        redactSecrets(b[j]), "LOCALLY_COMPUTED_DIFF"); j++
                }
            }
        }
        while (i < n) {
            out += com.nexus.studio.network.DiffLine('-', oldNo++, 0,
                redactSecrets(a[i]), "LOCALLY_COMPUTED_DIFF"); i++
        }
        while (j < m) {
            out += com.nexus.studio.network.DiffLine('+', 0, newNo++,
                redactSecrets(b[j]), "LOCALLY_COMPUTED_DIFF"); j++
        }
        return out
    }

    /** Display-side secret redaction — never show tokens/keys in any panel. */
    fun redactSecrets(s: String): String = s
        .replace(Regex("(?i)bearer\\s+[A-Za-z0-9._\\-]+"), "Bearer •••")
        .replace(Regex("(?i)(api[_-]?key|token|secret|password|authorization)([\"']?\\s*[:=]\\s*[\"']?)[^\\s\"',}]+"), "$1$2•••")
        .replace(Regex("ghp_[A-Za-z0-9]+|github_pat_[A-Za-z0-9_]+|sk-[A-Za-z0-9]{10,}"), "•••")

    // ================= EXECUTION BRIDGE (Slice 3.5) =================

    private val execBridge = com.nexus.studio.network.ExecBridge(
        { settings.execUrl.value }, { settings.execToken.value })

    /**
     * Request a command execution. NEVER runs immediately — the record is
     * created as awaiting_approval and only [approveExecution] runs it.
     * If the bridge isn't configured the record is stored as `unsupported`
     * so the UI can show the real setup state instead of faking a terminal.
     */
    fun requestExecution(agentId: Long, projectId: Long, taskId: Long,
                         commandId: Long, command: String, cwd: String = "") {
        val cmd = command.trim()
        if (cmd.isEmpty() || cmd.length > 4000) return
        viewModelScope.launch {
            val supported = settings.hasExecBridge
            val id = db.executions().insertExecution(com.nexus.studio.data.AgentExecution(
                agentId = agentId, projectId = projectId, taskId = taskId,
                commandId = commandId, command = cmd.take(2000), cwd = cwd,
                status = if (supported) "awaiting_approval" else "unsupported",
                error = if (supported) "" else "ExecBridge belum dikonfigurasi (token di Settings)"))
            ev(if (supported) "EXECUTION_APPROVAL_REQUIRED" else "EXECUTION_REQUESTED",
                agentId = agentId, projectId = projectId, taskId = taskId,
                commandId = id, status = if (supported) "awaiting_approval" else "unsupported",
                desc = "exec#$id: ${cmd.take(160)}",
                meta = """{"execId":$id}""")
            if (supported) say("Execution #$id menunggu approval — buka Observer → Terminal")
        }
    }

    /** User approved → run for real through the bridge. */
    fun approveExecution(id: Long) {
        viewModelScope.launch {
            val rec = db.executions().byId(id) ?: return@launch
            if (rec.status != "awaiting_approval") return@launch
            val now = System.currentTimeMillis()
            db.executions().updateExecution(id, "running", "", "", -1, "",
                approvedAt = now, startedAt = now, endedAt = 0)
            ev("EXECUTION_APPROVED", agentId = rec.agentId, projectId = rec.projectId,
                taskId = rec.taskId, commandId = id, status = "running",
                desc = "exec#$id approved", meta = """{"execId":$id}""")
            ev("EXECUTION_STARTED", agentId = rec.agentId, projectId = rec.projectId,
                taskId = rec.taskId, commandId = id, status = "running",
                desc = rec.command.take(200), meta = """{"execId":$id,"cwd":"${rec.cwd}"}""")
            runExecution(rec.copy(status = "running", approvedAt = now, startedAt = now))
        }
    }

    fun rejectExecution(id: Long) {
        viewModelScope.launch {
            val rec = db.executions().byId(id) ?: return@launch
            if (rec.status != "awaiting_approval") return@launch
            db.executions().updateExecution(id, "cancelled", "", "", -1,
                "ditolak oleh user", 0, 0, System.currentTimeMillis())
            ev("EXECUTION_CANCELLED", agentId = rec.agentId, projectId = rec.projectId,
                taskId = rec.taskId, commandId = id, status = "cancelled",
                desc = "exec#$id rejected", meta = """{"execId":$id}""")
        }
    }

    /** Cancel a queued/running execution — asks the bridge to kill the pgid. */
    fun cancelExecution(id: Long) {
        viewModelScope.launch {
            val rec = db.executions().byId(id) ?: return@launch
            if (rec.status !in listOf("awaiting_approval", "running")) return@launch
            if (rec.status == "awaiting_approval") {
                rejectExecution(id); return@launch
            }
            execBridge.cancel("nexus-$id")
            // the in-flight HTTP call will also return "cancelled"; if the
            // bridge is gone we still mark it locally so UI stays truthful
            db.executions().updateExecution(id, "cancelled",
                rec.stdout.take(4000), rec.stderr.take(4000), rec.exitCode,
                "dibatalkan oleh user", rec.approvedAt, rec.startedAt,
                System.currentTimeMillis())
            ev("EXECUTION_CANCELLED", agentId = rec.agentId, projectId = rec.projectId,
                taskId = rec.taskId, commandId = id, status = "cancelled",
                desc = "exec#$id cancelled", meta = """{"execId":$id}""")
        }
    }

    private suspend fun runExecution(rec: com.nexus.studio.data.AgentExecution) {
        val id = rec.id
        try {
            val r = execBridge.exec(rec.command, rec.cwd, 60, "nexus-$id")
            val out = r.stdout.take(8000); val err = r.stderr.take(8000)
            db.executions().updateExecution(id, r.status, out, err, r.exitCode, "",
                rec.approvedAt, rec.startedAt, System.currentTimeMillis())
            ev("EXECUTION_OUTPUT", agentId = rec.agentId, projectId = rec.projectId,
                taskId = rec.taskId, commandId = id, status = r.status,
                desc = "exit=${r.exitCode} ${r.durationMs / 1000}s" +
                    (if (r.stdoutTruncated || r.stderrTruncated) " (output dipotong)" else ""),
                meta = """{"execId":$id,"exitCode":${r.exitCode},"durationMs":${r.durationMs}}""")
            ev(when (r.status) {
                "completed" -> "EXECUTION_COMPLETED"
                "timeout" -> "EXECUTION_TIMEOUT"
                "cancelled" -> "EXECUTION_CANCELLED"
                else -> "EXECUTION_FAILED"
            }, agentId = rec.agentId, projectId = rec.projectId, taskId = rec.taskId,
                commandId = id, status = r.status,
                desc = "exec#$id ${r.status} exit=${r.exitCode}",
                meta = """{"execId":$id,"exitCode":${r.exitCode}}""")
        } catch (e: Exception) {
            db.executions().updateExecution(id, "failed", "", "",
                -1, redactSecrets(e.message ?: "exec failed").take(500),
                rec.approvedAt, rec.startedAt, System.currentTimeMillis())
            ev("EXECUTION_FAILED", agentId = rec.agentId, projectId = rec.projectId,
                taskId = rec.taskId, commandId = id, status = "failed",
                desc = "exec#$id ${redactSecrets(e.message ?: "error").take(150)}",
                meta = """{"execId":$id}""")
        }
    }

    /** Agent `===EXEC: cmd===` requests → awaiting_approval records (never auto-run). */
    private fun parseExecRequests(text: String): List<String> {
        val out = mutableListOf<String>()
        val re = Regex("""===EXEC:\s*(.+?)\s*===""")
        for (m in re.findAll(text)) {
            val cmd = m.groupValues[1].trim()
            // hard block on obviously destructive patterns — approval UI is
            // the second gate, this is the first
            if (cmd.isNotEmpty() && cmd.length <= 2000 &&
                !cmd.matches(Regex("(?i).*(rm\\s+-rf\\s+/|mkfs|dd\\s+if=|:(){:|:&};:).*"))) {
                out += cmd
            }
            if (out.size >= 3) break
        }
        return out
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
            _apkProgress.value = 0
            val dir = File(getApplication<Application>().getExternalFilesDir(null), "apks").apply { mkdirs() }
            val out = File(dir, "${project.name}-${build.runNumber}.apk")
            // hard cap: a stalled artifact stream must never wedge the busy flag
            val finished = withTimeoutOrNull(180_000L) {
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
                    onDone(null); return@withTimeoutOrNull true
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
                                    val total = entry.size
                                    FileOutputStream(out).use { fos ->
                                        val buf = ByteArray(64 * 1024)
                                        var read = 0L
                                        while (true) {
                                            val n = zis.read(buf)
                                            if (n < 0) break
                                            fos.write(buf, 0, n)
                                            read += n
                                            if (total > 0)
                                                _apkProgress.value =
                                                    (read * 100 / total).toInt().coerceIn(0, 99)
                                        }
                                    }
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
            } catch (ce: CancellationException) {
                out.delete(); throw ce
            } catch (e: Exception) {
                out.delete()
                say("Download gagal: ${e.message}")
                onDone(null)
            }
            true
            }
            if (finished == null) {
                // the APK bytes may already be fully on disk — only delete if invalid
                val usable = out.length() > 100_000 && runCatching {
                    FileInputStream(out).use { fis ->
                        val magic = ByteArray(2); fis.read(magic)
                        magic[0] == 'P'.code.toByte() && magic[1] == 'K'.code.toByte()
                    }
                }.getOrDefault(false)
                if (usable) {
                    db.builds().setApk(build.id, out.name, out.absolutePath,
                        System.currentTimeMillis())
                    say("APK tersimpan: ${out.absolutePath}")
                    onDone(out)
                } else {
                    out.delete()
                    say("Download timeout — koneksi ke GitHub lambat, coba lagi")
                    onDone(null)
                }
            }
            _apkProgress.value = -1
            _busy.value = ""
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

    fun addTask(t: AgentTask) = viewModelScope.launch { insertTaskEv(t) }
    fun deleteTask(id: Long) = viewModelScope.launch { db.tasks().deleteTask(id) }

    /** Dispatch ready tasks — capped by [maxParallel] so a big plan can't
     *  fire every agent at once. Overflow stays queued until a slot frees. */
    fun runReadyTasks(maxParallel: Int = -1) = viewModelScope.launch {
        val cap = if (maxParallel >= 0) maxParallel else _maxParallel.value
        val agents = db.agents().agents().first().filter { it.enabled }
        if (agents.isEmpty()) { say("Belum ada agent aktif — tambahkan agent dulu"); return@launch }
        var running = db.tasks().openTasks().count { it.status == "running" }
        val busyAgents = mutableSetOf<Long>()
        // Slice 6: tasks inside a paused collaboration stay queued.
        val pausedCollabs = db.collaborations().collaborations().first()
            .filter { it.status == "paused" }.map { it.id }.toSet()
        for (t in db.tasks().openTasks().sortedBy { it.priority }) {
            if (t.collaborationId in pausedCollabs) continue
            if (running >= cap) break
            if (t.status == "running") { running++; continue }
            // unassigned tasks wait for self-assign / manual assignment —
            // never let a dispatcher steal them mid-planning. Stale ones
            // (>10 min, e.g. planning crashed) get auto-assigned so they
            // can't strand forever.
            if (t.agentId == 0L) {
                if (System.currentTimeMillis() - t.createdAt < 10 * 60_000) continue
                val fallback = agents.firstOrNull {
                    it.id !in busyAgents && it.status != "working"
                } ?: continue
                db.tasks().updateTask(t.id, t.status, fallback.id, t.progress,
                    t.result, t.startedAt, t.completedAt)
                launchTask(t.id, fallback.id)
                busyAgents += fallback.id
                running++
                continue
            }
            if (!depsDone(t)) { db.tasks().updateProgress(t.id, "waiting", t.progress); continue }
            // assignee first; if it's busy, any free agent may substitute
            // (same role preferred) so work never waits on one busy agent
            val assignee = agents.firstOrNull { it.id == t.agentId }
            val agent = agents.firstOrNull {
                it.id == t.agentId && it.id !in busyAgents && it.status != "working"
            } ?: agents.filter { it.id !in busyAgents && it.status != "working" }
                .sortedByDescending { it.role.isNotBlank() && it.role == assignee?.role }
                .firstOrNull() ?: continue
            launchTask(t.id, agent.id)
            busyAgents += agent.id
            running++
        }
    }

    private suspend fun depsDone(t: AgentTask): Boolean {
        // self-references are ignored — a task can never depend on itself
        val deps = t.dependsOn.split(',').map { it.trim() }
            .filter { it.isNotBlank() && it.toLongOrNull() != t.id }
        if (deps.isEmpty()) return true
        return deps.all { dep ->
            val d = dep.toLongOrNull() ?: return@all true
            db.tasks().byId(d)?.status == "completed"
        }
    }

    // ================= SLICE 6: COLLABORATION =================

    /** All collaboration sessions, newest first (for dashboard). */
    fun collaborations() = db.collaborations().collaborations()
    fun collaborationsFor(projectId: Long) = db.collaborations().forProject(projectId)

    /**
     * Start a supervised collaboration: creates the session row, then runs
     * the existing autoPlan decomposition with [collaborationId] stamped on
     * every generated task. The supervisor is the configured manager agent
     * (or the caller's pick) — never impersonated.
     */
    fun startCollaboration(projectId: Long, request: String, supervisorId: Long) =
        viewModelScope.launch {
            val sup = db.agents().agents().first()
                .firstOrNull { it.id == supervisorId && it.enabled }
                ?: db.agents().agents().first().firstOrNull {
                    it.role == "architect" && it.enabled } ?: return@launch say(
                    "Collaboration butuh supervisor agent yang enabled")
            if (sup.baseUrl.isBlank()) return@launch say(
                "Supervisor ${sup.name} belum punya baseUrl — tidak bisa dipakai")
            val cid = db.collaborations().insertCollaboration(Collaboration(
                projectId = projectId, supervisorId = sup.id,
                request = request.take(500), status = "planning"))
            ev("COLLABORATION_CREATED", agentId = sup.id, projectId = projectId,
                commandId = cid, desc = "Collaboration #$cid: ${request.take(120)}")
            // autoPlan launches its own coroutine; stamp happens via param
            autoPlan(sup.id, request, projectId, selfAssign = true,
                collaborationId = cid)
        }

    /** Recompute a session's status from its member tasks — single source
     *  of truth is agent_tasks, the row only mirrors it. */
    suspend fun refreshCollaborationStatus(cid: Long) {
        val c = db.collaborations().byId(cid) ?: return
        if (c.status == "cancelled") return
        val tasks = db.tasks().tasks().first()
            .filter { it.collaborationId == cid }
        val status = when {
            tasks.isEmpty() -> "planning"
            tasks.all { it.status == "completed" } -> "completed"
            tasks.any { it.status == "failed" } &&
                tasks.none { it.status in listOf("pending","assigned","waiting","running","reviewing") } -> "failed"
            tasks.any { it.status == "running" || it.status == "waiting" ||
                it.status == "assigned" || it.status == "pending" } -> "running"
            else -> "review"
        }
        if (status != c.status)
            db.collaborations().updateStatus(cid, status, System.currentTimeMillis())
    }

    /** Pause/resume/cancel a whole session by flipping member task states. */
    fun setCollaborationStatus(cid: Long, status: String) = viewModelScope.launch {
        when (status) {
            "cancelled" -> {
                db.tasks().tasks().first().filter { it.collaborationId == cid }
                    .filter { it.status in listOf("pending","assigned","waiting") }
                    .forEach { db.tasks().deleteTask(it.id) }
                ev("COLLABORATION_FAILED", commandId = cid,
                    desc = "Collaboration #$cid cancelled oleh user", status = "cancelled")
            }
            "paused" -> ev("SYSTEM", commandId = cid,
                desc = "Collaboration #$cid paused", status = "paused")
            else -> {}
        }
        db.collaborations().updateStatus(cid, status, System.currentTimeMillis())
    }

    data class AgentReliability(val done: Int, val failed: Int, val cancelled: Int) {
        val total get() = done + failed + cancelled
        val rate get() = if (total == 0) -1f else done.toFloat() / total
    }

    /** Real success history from agent_tasks — never assumed from the name. */
    suspend fun agentReliability(agentId: Long): AgentReliability {
        val ts = db.tasks().tasks().first().filter { it.agentId == agentId }
        return AgentReliability(
            done = ts.count { it.status == "completed" },
            failed = ts.count { it.status == "failed" },
            cancelled = ts.count { it.status == "cancelled" })
    }

    /** Live connectivity probe: GET /models with a hard timeout. Returns
     *  null on timeout/failure — callers must show UNKNOWN honestly. */
    suspend fun testAgentConnection(agent: AgentProfile): Boolean? =
        kotlinx.coroutines.withTimeoutOrNull(10_000) {
            runCatching {
                agentClient.listModels(agent.baseUrl,
                    settings.agentKey(agent.id).ifBlank { agent.apiKey })
                true
            }.getOrNull()
        }

    /** Max agent fallbacks per task launch (prevents infinite retry loops). */
    private val taskFallbackCount = mutableMapOf<Long, Int>()
    private val MAX_FALLBACKS = 4
    /** Projects that already auto-triggered a build this session. */
    private val autoBuiltProjects = mutableSetOf<Long>()
    /** Auto-fix attempts per project (reset on successful build). */
    private val autoFixCount = mutableMapOf<Long, Int>()
    private val MAX_AUTO_FIX = 3
    /** Task ids that should trigger a rebuild when they complete (auto-fix flow). */
    private val rebuildAfterTask = mutableSetOf<Long>()
    /** Build runIds that already spawned an auto-fix (dedupe across pollers). */
    private val autoFixLaunched = mutableSetOf<Long>()

    private fun launchTask(taskId: Long, agentId: Long) {
        Keeper.acquire(getApplication())
        val job = viewModelScope.launch {
            val tried = mutableSetOf<Long>()
            var currentAgentId = agentId
            var lastError = ""
            var attempt = 0
            try {
                while (true) {
                    val task = db.tasks().byId(taskId) ?: return@launch
                    val agent = db.agents().agents().first()
                        .firstOrNull { it.id == currentAgentId && it.enabled } ?: run {
                        failTask(taskId, agentId,
                            "Semua agent gagal/cabut — task dihentikan. $lastError")
                        return@launch
                    }
                    tried += agent.id
                    attempt++
                    if (attempt > 1) {
                        db.tasks().updateTask(taskId, "running", agent.id, 20,
                            "Fallback → ${agent.name} (percobaan $attempt)", task.startedAt, 0)
                        ev("TASK_ASSIGNED", agentId = agent.id, projectId = task.projectId,
                            taskId = taskId, status = "running",
                            desc = "fallback → ${agent.name} (attempt $attempt)")
                        db.agents().insertMessage(AgentMessage(agentId = agent.id, role = "system",
                            content = "[task #$taskId] fallback dari agent sebelumnya ($lastError)"))
                    } else {
                        db.tasks().updateTask(taskId, "running", agent.id, 10, "", System.currentTimeMillis(), 0)
                        ev("TASK_STARTED", agentId = agent.id, projectId = task.projectId,
                            taskId = taskId, status = "running", desc = task.title.take(200))
                    }
                    db.agents().setStatus(agent.id, "working")
                    agentJobs[agent.id] = coroutineContext.job
                    try {
                        // hard cap: agent endpoints can hang silently — without
                        // this a task sits "running" forever and blocks its agent
                        val outcome = withTimeoutOrNull(10 * 60_000) {
                            runAgentTask(task, agent)
                        } ?: throw RuntimeException("agent timeout 10 menit")
                        // Slice 6B review gate: tasks that committed repo files
                        // wait in "reviewing" while the supervisor checks output.
                        // Dependents stay blocked (depsDone needs "completed").
                        if (outcome.committedFiles.isNotEmpty() && _reviewGate.value) {
                            db.tasks().updateTask(taskId, "reviewing", agent.id, 95,
                                outcome.summary.take(4000), task.startedAt, 0)
                            ev("REVIEW_REQUESTED", agentId = agent.id,
                                projectId = task.projectId, taskId = taskId,
                                desc = "${task.title.take(120)} — ${outcome.committedFiles.size} file")
                            db.agents().insertMessage(AgentMessage(agentId = agent.id, role = "assistant",
                                content = "[task #$taskId] ${task.title}\n\n${outcome.agentReply}"))
                            ev("AGENT_MESSAGE", agentId = agent.id, projectId = task.projectId,
                                taskId = taskId, status = "assistant",
                                desc = "[task #$taskId] ${outcome.agentReply.take(180)}")
                            db.agents().setStatus(agent.id, "done")
                            val revProject = if (task.projectId != 0L)
                                db.projects().byId(task.projectId) else null
                            viewModelScope.launch {
                                reviewTaskOutput(taskId, agent, task, revProject, outcome)
                            }
                            break
                        }
                        db.tasks().updateTask(taskId, "completed", agent.id, 100, outcome.summary.take(4000),
                            task.startedAt, System.currentTimeMillis())
                        ev("TASK_COMPLETED", agentId = agent.id, projectId = task.projectId,
                            taskId = taskId, status = "completed", desc = task.title.take(200))
                        db.agents().insertMessage(AgentMessage(agentId = agent.id, role = "assistant",
                            content = "[task #$taskId] ${task.title}\n\n${outcome.agentReply}"))
                        ev("AGENT_MESSAGE", agentId = agent.id, projectId = task.projectId,
                            taskId = taskId, status = "assistant",
                            desc = "[task #$taskId] ${outcome.agentReply.take(180)}")
                        db.agents().setStatus(agent.id, "done")
                        val isRebuild = taskId in rebuildAfterTask
                        if (!isRebuild) maybeAutoBuild(task.projectId)
                        if (isRebuild) {
                            rebuildAfterTask.remove(taskId)
                            val proj = if (task.projectId != 0L) db.projects().byId(task.projectId) else null
                            if (proj != null && proj.repoFullName.isNotBlank()) {
                                say("Auto-fix selesai — rebuild ${proj.name}")
                                triggerBuild(proj)
                                pollBuilds(proj)
                            }
                        }
                        if (task.collaborationId != 0L)
                            refreshCollaborationStatus(task.collaborationId)
                        break
                    } catch (e: CancellationException) {
                        db.tasks().updateTask(taskId, "cancelled", agent.id, 0,
                            "Dibatalkan", task.startedAt, System.currentTimeMillis())
                        ev("TASK_CANCELLED", agentId = agent.id, projectId = task.projectId,
                            taskId = taskId, status = "cancelled", desc = task.title.take(200))
                        db.agents().setStatus(agent.id, "cancelled")
                        throw e
                    } catch (e: Exception) {
                        lastError = "${agent.name}: ${e.message ?: e.javaClass.simpleName}"
                        db.agents().setStatus(agent.id, "failed")
                        db.agents().insertMessage(AgentMessage(agentId = agent.id, role = "assistant",
                            content = "[task #$taskId] gagal: ${e.message ?: e.javaClass.simpleName}"))
                        agentJobs.remove(agent.id)
                        val fallbacks = taskFallbackCount.getOrDefault(taskId, 0)
                        if (fallbacks >= MAX_FALLBACKS) {
                            failTask(taskId, agentId,
                                "Semua agent dicoba ($attempt×) — terakhir: $lastError")
                            break
                        }
                        taskFallbackCount[taskId] = fallbacks + 1
                        val next = pickFallbackAgent(agent, tried)
                        if (next == null) {
                            failTask(taskId, agentId,
                                "Tidak ada agent cadangan — terakhir: $lastError")
                            break
                        }
                        db.agents().insertMessage(AgentMessage(agentId = next.id, role = "system",
                            content = "[task #$taskId] mengambil alih: ${task.title}"))
                        currentAgentId = next.id
                    }
                }
            } finally {
                tried.forEach { agentJobs.remove(it) }
                taskFallbackCount.remove(taskId)
                Keeper.release(getApplication())
                runReadyTasks()
            }
        }
        agentJobs[agentId] = job
    }

    /**
     * Slice 6B — supervisor quality gate. Only runs for tasks that actually
     * committed files. Verdicts: APPROVED → completed; NEEDS_REVISION →
     * spawn revision task; REJECTED → failed; review errors never block —
     * the task completes with an honest REVIEW_COMPLETED error verdict.
     */
    private suspend fun reviewTaskOutput(
        taskId: Long, worker: AgentProfile, task: AgentTask,
        project: NexusProject?, outcome: TaskOutcome,
    ) {
        val collab = if (task.collaborationId != 0L)
            db.collaborations().byId(task.collaborationId) else null
        val agents = db.agents().agents().first().filter { it.enabled }
        val supervisor = agents.firstOrNull { it.id == collab?.supervisorId }
            ?: agents.firstOrNull { it.role == "architect" }
            ?: agents.firstOrNull { it.id != worker.id }
        suspend fun approve() {
            db.tasks().updateTask(taskId, "completed", worker.id, 100,
                outcome.summary.take(4000), task.startedAt, System.currentTimeMillis())
            ev("TASK_COMPLETED", agentId = worker.id, projectId = task.projectId,
                taskId = taskId, status = "completed", desc = task.title.take(200))
            // rebuild-after-autofix must fire here too — the review gate
            // bypasses the normal completion path in launchTask
            if (taskId in rebuildAfterTask) {
                rebuildAfterTask.remove(taskId)
                val proj = if (task.projectId != 0L) db.projects().byId(task.projectId) else null
                if (proj != null && proj.repoFullName.isNotBlank()) {
                    say("Auto-fix selesai — rebuild ${proj.name}")
                    triggerBuild(proj)
                    pollBuilds(proj)
                }
            } else {
                maybeAutoBuild(task.projectId)
            }
        }
        if (supervisor == null) {
            approve()
            ev("REVIEW_COMPLETED", taskId = taskId, projectId = task.projectId,
                status = "skipped", desc = "no supervisor available")
            if (task.collaborationId != 0L) refreshCollaborationStatus(task.collaborationId)
            return
        }
        try {
            val prompt = """You are the review supervisor for an agent task that committed files to a repo.
Decide if the output is acceptable.

TASK: ${task.title}
${task.description.take(600)}

FILES COMMITTED: ${outcome.committedFiles.joinToString(", ")}
${if (outcome.conflictFiles.isNotEmpty()) "FILE CONFLICTS (also touched by other tasks — check for overwrite/contradiction): ${outcome.conflictFiles.joinToString(", ")}" else ""}

AGENT SUMMARY:
${outcome.summary.take(2500)}

AGENT REPLY (tail):
${outcome.agentReply.takeLast(3000)}

Reply with ONLY a JSON object:
{"verdict":"APPROVED|NEEDS_REVISION|REJECTED","feedback":"one-paragraph actionable feedback or empty"}
Use APPROVED only if the work looks complete and consistent. Use NEEDS_REVISION for fixable issues. Use REJECTED for fundamentally wrong/dangerous output."""
            val reply = withTimeoutOrNull(120_000) {
                agentClient.sendChat(supervisor.baseUrl,
                    settings.agentKey(supervisor.id).ifBlank { supervisor.apiKey },
                    supervisor.model,
                    listOf("system" to "You are a strict code reviewer. Output JSON only.",
                           "user" to prompt))
            } ?: throw RuntimeException("review timeout")
            val verdict = when {
                reply.contains("NEEDS_REVISION") -> "NEEDS_REVISION"
                reply.contains("REJECTED") -> "REJECTED"
                reply.contains("APPROVED") -> "APPROVED"
                else -> "ERROR"
            }
            val feedback = try {
                reply.substringAfter("\"feedback\"").substringAfter(":")
                    .trim().trim('"').removeSuffix("}").trim().take(800)
            } catch (_: Exception) { reply.take(300) }
            ev("REVIEW_COMPLETED", agentId = supervisor.id, projectId = task.projectId,
                taskId = taskId, status = verdict, desc = feedback.take(200))
            when (verdict) {
                "APPROVED" -> approve()
                "NEEDS_REVISION" -> {
                    db.tasks().updateTask(taskId, "completed", worker.id, 100,
                        (outcome.summary.take(3500) + "\n\n[review: needs_revision → revision task]").take(4000),
                        task.startedAt, System.currentTimeMillis())
                    val revId = insertTaskEv(AgentTask(
                        projectId = task.projectId, agentId = worker.id,
                        title = "Revision: ${task.title.take(80)}",
                        description = task.description.take(800) +
                            "\n\n--- REVIEW FEEDBACK (wajib diperbaiki) ---\n$feedback" +
                            "\n\nFiles committed sebelumnya: " +
                            outcome.committedFiles.joinToString(", ") +
                            " — perbaiki dan commit versi revisi.",
                        priority = task.priority,
                        collaborationId = task.collaborationId,
                    ))
                    ev("REVISION_REQUESTED", agentId = supervisor.id,
                        projectId = task.projectId, taskId = revId,
                        desc = "revision of #$taskId")
                    runReadyTasks()
                }
                "REJECTED" -> {
                    db.tasks().updateTask(taskId, "failed", worker.id, 0,
                        "Review REJECTED: $feedback".take(4000),
                        task.startedAt, System.currentTimeMillis())
                    ev("TASK_FAILED", agentId = worker.id, projectId = task.projectId,
                        taskId = taskId, status = "failed",
                        desc = "review rejected #$taskId")
                }
                else -> approve() // ERROR — never block completion on reviewer failure
            }
            if (task.collaborationId != 0L) refreshCollaborationStatus(task.collaborationId)
        } catch (e: Exception) {
            approve()
            ev("REVIEW_COMPLETED", agentId = supervisor.id, projectId = task.projectId,
                taskId = taskId, status = "error",
                desc = "review gagal: ${e.message?.take(120)}")
            if (task.collaborationId != 0L) refreshCollaborationStatus(task.collaborationId)
        }
    }

    private suspend fun failTask(taskId: Long, agentId: Long, reason: String) {
        val task = db.tasks().byId(taskId) ?: return
        db.tasks().updateTask(taskId, "failed", agentId, 0, reason, task.startedAt, System.currentTimeMillis())
        ev("TASK_FAILED", agentId = agentId, projectId = task.projectId, taskId = taskId,
            status = "failed", desc = "${task.title.take(150)} — ${reason.take(200)}")
        if (task.collaborationId != 0L)
            refreshCollaborationStatus(task.collaborationId)
    }

    /** Pick next enabled agent: same role first, then any other enabled agent not currently working. */
    private suspend fun pickFallbackAgent(failed: AgentProfile, exclude: Set<Long>): AgentProfile? {
        val agents = db.agents().agents().first().filter { it.enabled && it.id !in exclude }
        return agents.firstOrNull { it.role.isNotBlank() && it.role == failed.role }
            ?: agents.firstOrNull { it.status != "working" }
            ?: agents.firstOrNull()
    }

    private data class TaskOutcome(val agentReply: String, val summary: String,
                                    val committedFiles: List<String> = emptyList(),
                                    val conflictFiles: List<String> = emptyList())

    /** One agent attempt: chat → optional repo commits → summary. Throws on agent/HTTP failure. */
    private suspend fun runAgentTask(task: AgentTask, agent: AgentProfile): TaskOutcome {
        val project = if (task.projectId != 0L) db.projects().byId(task.projectId) else null
        val sysPrompt = buildString {
            append(agent.systemPrompt.ifBlank { "You are a coding agent." })
            append("\n\nTASK: ").append(task.title)
            if (task.description.isNotBlank()) append("\n\n").append(task.description)
            if (project != null && project.repoFullName.isNotBlank()) {
                append("\n\nPROJECT: ").append(project.name)
                    .append(" (package ").append(project.packageName).append(")")
                    .append(" repo: ").append(project.repoFullName)
                    .append(" language: ").append(project.language)
                    .append(" UI: ").append(project.ui)
                append("\n\nYou MUST respond with complete file contents in this exact format, one block per file:")
                append("\n===FILE: path/relative/to/repo/root===")
                append("\n<full file content>")
                append("\n===END===")
                append("\nWrite real, complete, compilable code — not snippets or explanations.")
                append(" If the task only needs a small change, still output the FULL updated file.")
                append(" NEVER output build.gradle.kts, settings.gradle.kts, gradle.properties or version-catalog files — build config is managed centrally.")
                append(fetchRepoContext(project, task))
                append(dependencyContext(task))
            } else {
                append("\n\nRespond with the implementation or concrete code changes. Be concise.")
            }
            if (settings.hasExecBridge) {
                append("\n\nIf a shell command is genuinely required, emit " +
                    "===EXEC: command=== on its own line (max 3). Commands always " +
                    "require explicit user approval — never emit destructive commands.")
            }
        }
        // Live progress: stream the reply and map real received chars onto
        // 12–78%; the file-commit phase below adds the real per-file count.
        val isProjectTask = project != null && project.repoFullName.isNotBlank()
        val estChars = if (isProjectTask) 16_000 else 1_500
        var genChars = 0
        var lastPct = 10
        val progressJob = viewModelScope.launch {
            while (isActive) {
                delay(700)
                val pct = (12 + (kotlin.math.sqrt(genChars.toDouble() / estChars) * 66).toInt())
                    .coerceAtMost(78)
                if (pct > lastPct) {
                    lastPct = pct
                    db.tasks().updateProgress(task.id, "running", pct)
                    ev("TASK_PROGRESS", agentId = agent.id, projectId = task.projectId,
                        taskId = task.id, status = "running", desc = "${pct}%",
                        meta = """{"progress":$pct}""")
                }
            }
        }
        val reply = try {
            agentClient.sendChatStream(agent.baseUrl,
                settings.agentKey(agent.id).ifBlank { agent.apiKey }, agent.model,
                listOf("system" to sysPrompt, "user" to task.title)) { n -> genChars = n }
        } catch (e: Exception) {
            // endpoint without SSE support → plain completion, progress stalls
            agentClient.sendChat(agent.baseUrl,
                settings.agentKey(agent.id).ifBlank { agent.apiKey }, agent.model,
                listOf("system" to sysPrompt, "user" to task.title))
        } finally {
            progressJob.cancel()
        }

        // ===EXEC: requests → awaiting_approval records. Never auto-run.
        parseExecRequests(reply).forEach { cmd ->
            requestExecution(agent.id, task.projectId, task.id, commandId = 0, command = cmd)
        }

        // Parse ===FILE: path=== blocks and commit them to the project repo.
        var summary = ""
        val committed = mutableListOf<String>()
        val conflicts = mutableListOf<String>()
        if (project != null && project.repoFullName.isNotBlank()) {
            val files = parseFileBlocks(reply)
            if (files.isEmpty()) {
                summary = "Agent selesai tapi tidak ada blok ===FILE=== yang valid.\n${reply.take(1500)}"
            } else {
                val errors = mutableListOf<String>()
                val skipped = mutableListOf<String>()
                // Build config is owned by the Factory template / auto-fix —
                // feature tasks must not rewrite it (agents emit stale Gradle
                // setups that break the build, e.g. legacy composeOptions)
                val isAutoFix = task.title.startsWith("Auto-fix", ignoreCase = true)
                fun isBuildCritical(p: String) =
                    p.endsWith("build.gradle.kts") || p.endsWith("build.gradle") ||
                    p.endsWith("settings.gradle.kts") || p.endsWith("settings.gradle") ||
                    p.endsWith("gradle.properties") || p.contains("libs.versions.toml")
                val toWrite = files.take(20)
                // Slice 6C: file ownership — a path committed by a DIFFERENT
                // task is a conflict (GitHub history keeps both, but the
                // reviewer and dashboard must see it).
                val priorCommits = db.events().eventsOfType("FILE_COMMITTED")
                    .first().filter { it.taskId != task.id }
                for ((fi, pair) in toWrite.withIndex()) {
                    val (path, content) = pair
                    val conflictWith = priorCommits.firstOrNull { it.description == path }
                    if (conflictWith != null) {
                        conflicts += path
                        ev("FILE_CONFLICT_DETECTED", agentId = agent.id,
                            projectId = project.id, taskId = task.id,
                            desc = path,
                            meta = "{\"conflictWithTask\":" + conflictWith.taskId + "}")
                    }
                    if (isBuildCritical(path) && !isAutoFix) {
                        skipped += path
                    } else {
                        try {
                            commitRepoFile(project, path, content,
                                "task #${task.id}: ${task.title.take(60)}")
                            committed += path
                            ev("FILE_COMMITTED", agentId = agent.id, projectId = project.id,
                                taskId = task.id, status = "committed",
                                desc = path, meta = """{"repo":"${project.repoFullName}"}""")
                        } catch (e: Exception) {
                            errors += "$path: ${e.message}"
                        }
                    }
                    // real per-file commit progress: 80 → 98
                    val cp = 80 + ((fi + 1) * 18) / toWrite.size.coerceAtLeast(1)
                    db.tasks().updateProgress(task.id, "running", cp)
                }
                summary = buildString {
                    append("Committed ${committed.size} file ke ${project.repoFullName}:\n")
                    committed.forEach { append("• ").append(it).append('\n') }
                    if (skipped.isNotEmpty()) {
                        append("\nBuild config dilewati (milik template/auto-fix):\n")
                        skipped.forEach { append("• ").append(it).append('\n') }
                    }
                    if (errors.isNotEmpty()) {
                        append("\nGagal commit:\n")
                        errors.forEach { append("• ").append(it).append('\n') }
                    }
                    if (conflicts.isNotEmpty()) {
                        append("\nFILE CONFLICT — also touched by other tasks:\n")
                        conflicts.forEach { append("• ").append(it).append('\n') }
                    }
                }
            }
        } else {
            summary = reply.take(2000)
        }
        return TaskOutcome(reply, summary, committed, conflicts)
    }

    /** Parse `===FILE: path=== ... ===END===` blocks from agent output. */
    private fun parseFileBlocks(text: String): List<Pair<String, String>> {
        val out = mutableListOf<Pair<String, String>>()
        val re = Regex("""===FILE:\s*(\S+)\s*===\s*\n(.*?)===END===""", RegexOption.DOT_MATCHES_ALL)
        for (m in re.findAll(text)) {
            val path = m.groupValues[1].trim().trimStart('/')
            if (path.contains("..") || path.isBlank()) continue
            out += path to m.groupValues[2].trim('\n')
        }
        return out
    }

    /**
     * Fetch the repo's current file tree and inject the most relevant file
     * contents into the agent prompt, so parallel/dependent tasks see the
     * real APIs instead of guessing. Always includes API_CONTRACT.md/README.
     */
    private suspend fun fetchRepoContext(project: NexusProject, task: AgentTask): String {
        try {
            val parts = project.repoFullName.split("/")
            if (parts.size != 2) return ""
            val ref = gh.api.gitRef(parts[0], parts[1], "heads/main")
            val sha = ref.getAsJsonObject("object")?.get("sha")?.asString ?: return ""
            val tree = gh.api.tree(parts[0], parts[1], sha)
            val paths = tree.getAsJsonArray("tree")?.mapNotNull {
                it.asJsonObject.takeIf { o -> o.get("type")?.asString == "blob" }
                    ?.get("path")?.asString
            } ?: return ""
            if (paths.isEmpty()) return ""

            val keywords = (task.title + " " + task.description).lowercase()
                .split(Regex("\\W+")).filter { it.length > 3 }.toSet()
            fun score(p: String) = keywords.count { p.lowercase().contains(it) }
            // build config first — agents must see the real Gradle setup before
            // writing code, and must not rewrite it (see commit guard)
            val must = paths.filter {
                it.endsWith("build.gradle.kts") || it.endsWith("settings.gradle.kts") ||
                it.endsWith("gradle.properties")
            } + paths.filter {
                it == "API_CONTRACT.md" || it == "README.md" || it.endsWith("/README.md")
            }
            val rest = paths.filter { it !in must }
                .sortedByDescending { score(it) }.take(5)
            val chosen = (must + rest).distinct().take(7)

            val sb = StringBuilder(
                "\n\nREPO CONTEXT — files that already exist in the repo. " +
                    "Keep your code consistent with their APIs" +
                    (if ("API_CONTRACT.md" in chosen) "; API_CONTRACT.md is the shared contract — follow it exactly" else "") +
                    ":\n")
            var budget = 24000
            for (p in chosen) {
                if (budget <= 0) break
                try {
                    val el = gh.api.contents(parts[0], parts[1], p)
                    if (!el.isJsonObject) continue
                    val b64 = el.asJsonObject.get("content")?.asString ?: continue
                    val text = String(android.util.Base64.decode(b64, android.util.Base64.DEFAULT))
                    if (text.isBlank()) continue
                    val show = text.take(6000)
                    budget -= show.length
                    sb.append("\n--- ").append(p).append(" ---\n").append(show).append('\n')
                } catch (_: Exception) { }
            }
            return if (sb.length > 120) sb.toString() else ""
        } catch (_: Exception) { return "" }
    }

    /** Summaries of completed dependency tasks so dependents build on them. */
    private suspend fun dependencyContext(task: AgentTask): String {
        if (task.dependsOn.isBlank()) return ""
        val deps = task.dependsOn.split(',').mapNotNull { it.trim().toLongOrNull() }
            .mapNotNull { db.tasks().byId(it) }
            .filter { it.status == "completed" && it.result.isNotBlank() }
        if (deps.isEmpty()) return ""
        return buildString {
            append("\n\nCOMPLETED DEPENDENCY TASKS — their outputs are already committed to the repo; build on them and do not contradict their APIs:\n")
            deps.take(4).forEach { d ->
                append("• #").append(d.id).append(' ').append(d.title)
                    .append(": ").append(d.result.take(800)).append('\n')
            }
        }
    }

    /** Create or update a file in the project repo via GitHub Contents API. */
    private suspend fun commitRepoFile(project: NexusProject, path: String, content: String, message: String) {
        val parts = project.repoFullName.split("/")
        val body = JsonObject().apply {
            addProperty("message", message)
            addProperty("content", ProjectTemplate.encode(content))
        }
        // Existing files need their blob sha for update.
        try {
            val el = gh.api.contents(parts[0], parts[1], path)
            if (el.isJsonObject) {
                el.asJsonObject.get("sha")?.takeIf { it.isJsonPrimitive }?.asString
                    ?.let { body.addProperty("sha", it) }
            }
        } catch (_: Exception) { }
        gh.api.putFile(parts[0], parts[1], path, message, body)
    }

    /** When every task of a project is completed, auto-trigger a build once. */
    private suspend fun maybeAutoBuild(projectId: Long) {
        if (projectId == 0L || projectId in autoBuiltProjects) return
        val tasks = db.tasks().tasksFor(projectId).first()
        if (tasks.isEmpty() || tasks.any { it.status != "completed" }) return
        val project = db.projects().byId(projectId) ?: return
        if (project.repoFullName.isBlank()) return
        autoBuiltProjects += projectId
        say("Semua task '${project.name}' selesai — auto-trigger build")
        triggerBuild(project)
        pollBuilds(project)
    }

    /**
     * Build failed → fetch logs → create a visible "Auto-fix" task for an agent →
     * agent commits fixes → rebuild automatically. Capped at MAX_AUTO_FIX per project
     * per session, reset on a successful build.
     */
    private fun autoFixBuild(project: NexusProject, build: BuildRecord) = viewModelScope.launch {
        if (!autoFixLaunched.add(build.runId)) return@launch
        val count = autoFixCount.getOrDefault(project.id, 0)
        if (count >= MAX_AUTO_FIX) {
            say("Auto-fix ${project.name}: batas ${MAX_AUTO_FIX}x tercapai")
            return@launch
        }
        autoFixCount[project.id] = count + 1
        val agents = db.agents().agents().first().filter { it.enabled }
        // Prefer cloud agents for auto-fix: local CLI agents (127.0.0.1 bridge)
        // are agentic and can take 10+ min per attempt, stalling the loop.
        fun AgentProfile.isLocal() = baseUrl.contains("127.0.0.1") || baseUrl.contains("localhost")
        val cloud = agents.filter { !it.isLocal() }
        val pool = cloud.ifEmpty { agents }
        val agent = pool.firstOrNull { it.role == "backend" && it.status != "working" }
            ?: pool.firstOrNull { it.status != "working" }
        if (agent == null) {
            say("Build #${build.runNumber} gagal tapi tidak ada agent tersedia untuk auto-fix")
            return@launch
        }
        val parts = project.repoFullName.split("/")
        if (parts.size != 2) return@launch
        try {
            val jobs = gh.api.jobs(parts[0], parts[1], build.runId).getAsJsonArray("jobs")
            if (jobs.size() == 0) return@launch
            val jobId = jobs.get(0).asJsonObject.get("id").asLong
            val logText = gh.api.jobLogs(parts[0], parts[1], jobId).string()
            val tail = if (logText.length > 12000) logText.takeLast(12000) else logText
            // Give the agent the actual contents of files named in compile errors —
            // agents can't see the repo, so blind fixes usually break other files.
            val context = StringBuilder()
            extractErrorFiles(tail).take(3).forEach { path ->
                try {
                    val el = gh.api.contents(parts[0], parts[1], path)
                    if (el.isJsonObject) {
                        val b64 = el.asJsonObject.get("content")?.takeIf { it.isJsonPrimitive }
                            ?.asString?.replace("\n", "") ?: return@forEach
                        val text = String(android.util.Base64.decode(b64, android.util.Base64.DEFAULT), Charsets.UTF_8)
                        context.append("\n\n=== CURRENT $path ===\n")
                            .append(if (text.length > 8000) text.take(8000) + "\n…(dipotong)" else text)
                    }
                } catch (_: Exception) { }
            }
            val taskId = insertTaskEv(AgentTask(
                projectId = project.id,
                agentId = agent.id,
                title = "Auto-fix build #${build.runNumber}",
                description = "Build ${project.repoFullName} #${build.runNumber} gagal. " +
                    "Perbaiki error compile berikut dengan meng-commit file yang diperbaiki " +
                    "(format ===FILE: path=== seperti biasa). Pertahankan API/signature yang " +
                    "dipakai file lain — jangan mengubah constructor, nama field, atau signature " +
                    "yang sudah dipakai di tempat lain tanpa meng-update semua pemakainya." +
                    "\n```\n$tail\n```" + context,
                status = "running",
                priority = 1,
            ))
            rebuildAfterTask += taskId
            say("Build #${build.runNumber} gagal — auto-fix oleh ${agent.name} (${count + 1}/$MAX_AUTO_FIX)")
            launchTask(taskId, agent.id)
        } catch (e: Exception) {
            say("Auto-fix gagal ambil logs: ${e.message}")
        }
    }

    /** Extract repo-relative file paths from Kotlin/Gradle compile errors in logs. */
    private fun extractErrorFiles(logs: String): List<String> {
        val re = Regex("""file:///\S*?/work/\S+?/\S+?/(\S+?\.(?:kt|java|kts|xml)):\d+""")
        return re.findAll(logs).map { it.groupValues[1] }.distinct().toList()
    }

    /**
     * Ask the architect-role agent to break a request into tasks (best-effort JSON parse).
     * selfAssign=true: tasks are created unassigned, then every enabled agent claims
     * the ones matching its own capability via its chat endpoint.
     */
    fun autoPlan(agentId: Long, request: String, projectId: Long = 0L,
                 selfAssign: Boolean = false, collaborationId: Long = 0L) = viewModelScope.launch {
        val agent = db.agents().agents().first().firstOrNull { it.id == agentId } ?: return@launch
        _busy.value = "autoplan"
        Keeper.acquire(getApplication())
        try {
            val project = if (projectId != 0L) db.projects().byId(projectId) else null
            val prompt = """Break this Android project request into 2-5 independent coding tasks.
Return ONLY a JSON array: [{"title":"...","description":"...","role":"architect|ui|backend","priority":1|2|3,"dependsOn":[]}]
${project?.let { "Project: ${it.name} (package ${it.packageName}, ${it.language}, UI ${it.ui}). Tasks will write real files into its repo.\n" } ?: ""}Request: $request"""
            val reply = agentClient.sendChat(agent.baseUrl,
                settings.agentKey(agentId).ifBlank { agent.apiKey }, agent.model,
                listOf("system" to (agent.systemPrompt.ifBlank { "You are a project architect." }),
                       "user" to prompt))
            val json = reply.substringAfter("[", "[").substringBeforeLast("]", "]")
            val arr = try { com.google.gson.JsonParser.parseString("[$json]").asJsonArray } catch (_: Exception) { null }
            if (arr == null || arr.size() == 0) { say("Auto-plan: agent tidak mengembalikan JSON valid"); return@launch }
            val all = db.agents().agents().first()
            val newIds = mutableListOf<Long>()
            val plannedRoles = mutableListOf<String>()
            // Contract-first: when bound to a project, an architect task writes
            // API_CONTRACT.md first; every other task depends on it so all agents
            // share the same API surface via repo context.
            var contractId = 0L
            if (projectId != 0L) {
                val architect = all.firstOrNull { it.role == "architect" && it.enabled }
                    ?: all.firstOrNull { it.enabled }
                contractId = insertTaskEv(AgentTask(
                    title = "API Contract",
                    description = "Analyze this request and produce the shared API contract for the whole project. " +
                        "Output MUST be a single ===FILE: API_CONTRACT.md=== block containing: package name, " +
                        "module/class list, public function signatures, data model fields, and file ownership per task area. " +
                        "All other tasks will code against this contract.\n\nRequest: $request",
                    agentId = architect?.id ?: 0,
                    projectId = projectId,
                    priority = 1,
                    collaborationId = collaborationId,
                ))
            }
            for (i in 0 until arr.size()) {
                val o = arr.get(i).asJsonObject
                val role = o.s("role") ?: "backend"
                // self-assign mode leaves tasks unassigned — agents claim them later
                val assignee = if (selfAssign) null
                    else all.firstOrNull { it.role == role && it.enabled }
                        ?: all.firstOrNull { it.enabled }
                val prio = try { o.get("priority")?.asInt?.coerceIn(1, 3) } catch (_: Exception) { null } ?: 2
                val id = insertTaskEv(AgentTask(
                    title = o.s("title") ?: "Task ${i+1}",
                    description = o.s("description") ?: "",
                    agentId = assignee?.id ?: 0,
                    projectId = projectId,
                    priority = prio,
                    collaborationId = collaborationId,
                ))
                newIds += id
                plannedRoles += role
            }
            // dependency wiring must never take down self-assign/dispatch
            try {
            // second pass: wire dependsOn indices -> task ids
            for (i in 0 until arr.size()) {
                val deps = arr.get(i).asJsonObject.get("dependsOn")
                    ?.takeIf { it.isJsonArray }?.asJsonArray ?: continue
                val depIds = deps.mapNotNull { el ->
                    el.takeIf { it.isJsonPrimitive }?.asInt?.takeIf { it in newIds.indices }
                        ?.let { newIds[it] }
                }.filter { it != newIds[i] }   // never self-depend (deadlock)
                    .joinToString(",")
                if (depIds.isNotBlank()) db.tasks().setDependsOn(newIds[i], depIds)
            }
            // Every generated task waits for the contract task.
            if (contractId != 0L) {
                for (id in newIds) {
                    val t = db.tasks().byId(id) ?: continue
                    val deps = (t.dependsOn.split(',').map { it.trim() }
                        .filter { it.isNotBlank() } + contractId.toString()).distinct().joinToString(",")
                    db.tasks().setDependsOn(id, deps)
                }
            }
            } catch (e: Exception) {
                say("Auto-plan wiring sebagian gagal: ${e.message?.take(50)}")
            }
            if (selfAssign && newIds.isNotEmpty()) {
                try {
                    selfAssignTasks(all, newIds, plannedRoles, request,
                        project?.name ?: "")
                } catch (e: Exception) {
                    say("Self-assign gagal: ${e.message?.take(60)} — fallback role")
                }
            }
            // dispatch whatever is ready now that planning+assignment settled
            runReadyTasks()
            say("Auto-plan: ${arr.size() + if (contractId != 0L) 1 else 0} task dibuat — eksekusi dimulai")
        } catch (e: Exception) {
            say("Auto-plan gagal: ${e.message}")
        } finally { _busy.value = ""; Keeper.release(getApplication()) }
    }

    /**
     * Execute a user-approved plan: [stagesJson] is a JSON array of
     * {title, role, description}. Creates the contract task (when bound to a
     * project), one task per stage, self-assigns, and dispatches.
     * Returns taskIds in stage order so the caller can persist the mapping.
     */
    suspend fun planStagesNow(
        request: String, stagesJson: String, projectId: Long,
        specJson: String = "",
    ): List<Long> {
        val arr = try {
            com.google.gson.JsonParser.parseString(stagesJson).asJsonArray
        } catch (_: Exception) { null } ?: return emptyList()
        if (arr.size() == 0) return emptyList()
        val all = db.agents().agents().first()
        val project = if (projectId != 0L) db.projects().byId(projectId) else null
        val newIds = mutableListOf<Long>()
        val roles = mutableListOf<String>()
        var contractId = 0L
        if (projectId != 0L) {
            val architect = all.firstOrNull { it.role == "architect" && it.enabled }
                ?: all.firstOrNull { it.enabled }
            contractId = insertTaskEv(AgentTask(
                title = "API Contract",
                description = "Analyze this request and produce the shared API contract for the whole project. " +
                    "Output MUST be a single ===FILE: API_CONTRACT.md=== block containing: package name, " +
                    "module/class list, public function signatures, data model fields, and file ownership per task area. " +
                    "All other tasks will code against this contract.\n\nRequest: $request" +
                    if (specJson.isBlank()) "" else
                        "\n\n--- BLUEPRINT YANG DISETUJUI USER (wajib ikuti) ---\n$specJson",
                agentId = architect?.id ?: 0,
                projectId = projectId,
                priority = 1,
            ))
        }
        for (i in 0 until arr.size()) {
            val o = arr.get(i).asJsonObject
            val role = o.s("role") ?: "backend"
            val id = insertTaskEv(AgentTask(
                title = o.s("title") ?: "Stage ${i + 1}",
                description = (o.s("description") ?: "") +
                    "\n\n--- RENCANA TERPILIH ---\n$request" +
                    if (specJson.isBlank()) "" else
                        "\n\n--- BLUEPRINT UI (wajib ikuti persis) ---\n$specJson",
                agentId = 0,
                projectId = projectId,
                priority = 2,
            ))
            newIds += id
            roles += role
        }
        // contract gates every stage; stages otherwise run in parallel
        if (contractId != 0L) {
            for (id in newIds) {
                val t = db.tasks().byId(id) ?: continue
                db.tasks().setDependsOn(id,
                    (t.dependsOn.split(',').map { it.trim() }
                        .filter { it.isNotBlank() } + contractId.toString())
                        .distinct().joinToString(","))
            }
        }
        try {
            selfAssignTasks(all, newIds, roles, request, project?.name ?: "")
        } catch (e: Exception) {
            say("Self-assign gagal: ${e.message?.take(60)} — fallback role")
        }
        runReadyTasks()
        return newIds
    }

    /**
     * Self-assignment round: every enabled agent is asked (via its own chat
     * endpoint, in parallel) which of the freshly planned tasks match its
     * capability. First claimant wins; leftovers fall back to role matching.
     */
    private suspend fun selfAssignTasks(
        all: List<AgentProfile>, taskIds: List<Long>, plannedRoles: List<String>,
        request: String, projectName: String,
    ) {
        val tasks = taskIds.mapNotNull { db.tasks().byId(it) }
        if (tasks.isEmpty()) return
        val listTxt = tasks.mapIndexed { i, t ->
            "${i}. ${t.title} — ${t.description.take(90)}"
        }.joinToString("\n")
        // leftovers → spread across the least-loaded agents so work
        // doesn't pile onto whoever matches the role first
        suspend fun leastLoaded(role: String): AgentProfile? {
            val load = db.tasks().openTasks()
                .groupingBy { it.agentId }.eachCount()
            val enabled = all.filter { it.enabled }
            val roleMatch = enabled.filter {
                it.role.isNotBlank() && it.role == role }
            return (roleMatch.ifEmpty { enabled })
                .minByOrNull { load[it.id] ?: 0 }
        }
        try {
        val claims = kotlinx.coroutines.coroutineScope {
            all.filter { it.enabled }.map { a ->
                async {
                try {
                    val reply = withTimeout(60_000) {
                        agentClient.sendChat(
                            a.baseUrl,
                            settings.agentKey(a.id).ifBlank { a.apiKey },
                            a.model,
                            listOf(
                                "system" to (a.systemPrompt.ifBlank {
                                    "You are ${a.name}, role=${a.role.ifBlank { "agent" }} on a dev team."
                                } + "\nReply ONLY with a JSON array of numbers — no other text."),
                                "user" to """Project: ${projectName.ifBlank { request.take(80) }}
Request: $request

Planned tasks:
$listTxt

You are ${a.name} (role: ${a.role.ifBlank { "agent" }}). Pick 1-2 task numbers that best match YOUR capabilities. Reply a JSON array like [0,2] or [] if none fit.""",
                            ),
                        )
                    }
                    val arrTxt = Regex("""\[[\d,\s]*\]""").find(reply)?.value
                    val idx = arrTxt?.let {
                        Regex("\\d+").findAll(it).map { e -> e.value.toInt() }.toList()
                    } ?: emptyList()
                    a to idx.filter { it in tasks.indices }
                } catch (_: Exception) { a to emptyList() }
                }
            }.awaitAll()
        }

        val taken = mutableSetOf<Int>()
        for ((agent, idxs) in claims) {
            for (i in idxs) {
                if (i in taken) continue
                val t = tasks[i]
                val cur = db.tasks().byId(t.id) ?: continue
                if (cur.agentId != 0L) continue
                taken += i
                db.tasks().updateTask(t.id, cur.status, agent.id, cur.progress,
                    cur.result, cur.startedAt, cur.completedAt)
                db.agents().insertMessage(AgentMessage(
                    agentId = agent.id, role = "system",
                    content = "[self-assign] ${agent.name} mengambil: ${t.title}"))
            }
        }
        // leftovers → least-loaded agents (helper declared above try)
        for ((i, t) in tasks.withIndex()) {
            if (i in taken) continue
            val cur = db.tasks().byId(t.id) ?: continue
            if (cur.agentId != 0L) continue
            val role = plannedRoles.getOrElse(i) { "backend" }
            val assignee = leastLoaded(role) ?: continue
            db.tasks().updateTask(t.id, cur.status, assignee.id, cur.progress,
                cur.result, cur.startedAt, cur.completedAt)
        }
        if (taken.isEmpty())
            say("Self-assign: tidak ada agent yang claim — task dibagi by role")
        } catch (e: Exception) {
            // last-resort: role-assign anything still unclaimed
            for ((i, t) in tasks.withIndex()) {
                val cur = db.tasks().byId(t.id) ?: continue
                if (cur.agentId != 0L) continue
                val role = plannedRoles.getOrElse(i) { "backend" }
                val assignee = leastLoaded(role) ?: continue
                db.tasks().updateTask(t.id, cur.status, assignee.id, cur.progress,
                    cur.result, cur.startedAt, cur.completedAt)
            }
        }
    }
}

object NexusDatabaseHolder {
    @Volatile private var instance: NexusDatabase? = null
    fun get(app: Application): NexusDatabase =
        instance ?: synchronized(this) {
            instance ?: androidx.room.Room.databaseBuilder(app, NexusDatabase::class.java, "nexus.db")
                .addMigrations(NexusDatabase.MIGRATION_1_2, NexusDatabase.MIGRATION_2_3, NexusDatabase.MIGRATION_3_4, NexusDatabase.MIGRATION_4_5, NexusDatabase.MIGRATION_5_6)
                .build().also { instance = it }
        }
}

/** JsonNull-safe string getter for GitHub API objects. */
private fun com.google.gson.JsonObject.s(key: String): String? =
    get(key)?.takeIf { it.isJsonPrimitive }?.asString
