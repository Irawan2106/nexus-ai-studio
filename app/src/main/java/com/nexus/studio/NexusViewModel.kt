package com.nexus.studio

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.google.gson.JsonObject
import com.nexus.studio.data.AgentMessage
import com.nexus.studio.data.AgentProfile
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
import kotlinx.coroutines.flow.first
import java.io.File
import java.io.FileOutputStream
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

    // ================= AGENTS =================

    fun saveAgent(a: AgentProfile) = viewModelScope.launch {
        if (a.id == 0L) db.agents().insertAgent(a) else
            db.agents().updateAgent(a.id, a.name, a.baseUrl, a.apiKey, a.model, a.systemPrompt)
    }

    fun deleteAgent(id: Long) = viewModelScope.launch {
        db.agents().deleteAgent(id); db.agents().clearMessages(id)
    }

    fun sendTask(agentId: Long, text: String) = viewModelScope.launch {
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
            val reply = agentClient.sendChat(agent.baseUrl, agent.apiKey, agent.model, history)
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
        }
    }

    fun cancelTask(agentId: Long) = viewModelScope.launch {
        db.agents().setStatus(agentId, "cancelled")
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
                gh.dispatch(parts[0], parts[1])
                // find the run that just started
                delay(4000)
                val runsJson = gh.api.runs(parts[0], parts[1], 1)
                val run = runsJson.getAsJsonArray("workflow_runs").get(0).asJsonObject
                val build = BuildRecord(
                    projectId = project.id,
                    runId = run.get("id").asLong,
                    runNumber = run.get("run_number").asInt,
                    status = run.s("status") ?: "queued",
                    conclusion = run.s("conclusion") ?: "",
                    htmlUrl = run.get("html_url")?.asString ?: "",
                )
                db.builds().insertBuild(build)
                say("Build #${build.runNumber} ter-trigger")
                onResult(build)
            } catch (e: Exception) {
                say("Gagal trigger build: ${e.message}")
                onResult(null)
            } finally { _busy.value = "" }
        }

    /** Poll GitHub for the latest state of every non-finished build of a project. */
    fun pollBuilds(project: NexusProject) = viewModelScope.launch {
        val parts = project.repoFullName.split("/")
        // collect current builds
        var active = true
        while (active) {
            active = false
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
            if (active) delay(10000)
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

    fun downloadApk(build: BuildRecord, project: NexusProject, onDone: (File?) -> Unit) =
        viewModelScope.launch {
            _busy.value = "download-apk"
            try {
                val parts = project.repoFullName.split("/")
                val arts = gh.api.artifacts(parts[0], parts[1]).getAsJsonArray("artifacts")
                var artifactId = -1L
                for (i in 0 until arts.size()) {
                    val a = arts.get(i).asJsonObject
                    if (a.s("name") == "app-apk") { artifactId = a.get("id").asLong; break }
                }
                if (artifactId < 0) { say("Artifact 'app-apk' tidak ditemukan"); onDone(null); return@launch }
                val zipBody = gh.api.artifactZip(parts[0], parts[1], artifactId, "zip")
                val dir = File(getApplication<Application>().getExternalFilesDir(null), "apks").apply { mkdirs() }
                val out = File(dir, "${project.name}-${build.runNumber}.apk")
                ZipInputStream(zipBody.byteStream()).use { zis ->
                    var entry = zis.nextEntry
                    while (entry != null) {
                        if (entry.name.endsWith(".apk") && !entry.isDirectory) {
                            FileOutputStream(out).use { fos -> zis.copyTo(fos) }
                            break
                        }
                        entry = zis.nextEntry
                    }
                }
                if (out.exists() && out.length() > 0) {
                    db.builds().setApk(build.id, out.name, out.absolutePath, System.currentTimeMillis())
                    say("APK tersimpan: ${out.absolutePath}")
                    onDone(out)
                } else { say("APK tidak ada di artifact"); onDone(null) }
            } catch (e: Exception) {
                say("Download gagal: ${e.message}")
                onDone(null)
            } finally { _busy.value = "" }
        }

    fun renameProject(id: Long, name: String) = viewModelScope.launch { db.projects().rename(id, name) }
    fun deleteProject(id: Long) = viewModelScope.launch { db.projects().delete(id) }
}

object NexusDatabaseHolder {
    @Volatile private var instance: NexusDatabase? = null
    fun get(app: Application): NexusDatabase =
        instance ?: synchronized(this) {
            instance ?: androidx.room.Room.databaseBuilder(app, NexusDatabase::class.java, "nexus.db")
                .build().also { instance = it }
        }
}

/** JsonNull-safe string getter for GitHub API objects. */
private fun com.google.gson.JsonObject.s(key: String): String? =
    get(key)?.takeIf { it.isJsonPrimitive }?.asString
