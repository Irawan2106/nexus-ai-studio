package com.nexus.studio.office

import android.app.Application
import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.nexus.studio.Keeper
import com.nexus.studio.NexusDatabaseHolder
import com.nexus.studio.ViewModelHolder
import com.nexus.studio.data.AgentProfile
import com.nexus.studio.data.AgentEvent
import com.nexus.studio.data.OfficeCommand
import com.nexus.studio.data.Settings
import com.google.gson.JsonObject
import com.nexus.studio.network.AgentClient
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.sqrt
import kotlin.random.Random

/** Per-agent on-map actor: tile-space position + remaining path. */
data class ActorState(
    val id: Long,
    var x: Float, var y: Float,               // tile coords (tile index + 0.5 = center)
    var path: List<Pair<Int, Int>>,
    var tx: Int, var ty: Int,                 // current target tile
    var moving: Boolean = false,
    var sit: Boolean = false,
    var nextWander: Long = 0,
    // ambient idle activity
    var act: IdleAct = IdleAct.NONE,
    var actUntil: Long = 0,          // activity clock starts on arrival
    var actTravelUntil: Long = 0,    // give-up deadline while walking to spot
    var nextAct: Long = 0,
    var actSpot: Int = 0,
    // human-ish movement
    var speedMul: Float = 1f,
    var dir: Int = 0,     // facing: 0=front(S) 1=right(E) 2=back(N) 3=left(W)
    var pauseUntil: Long = 0,
    // render interpolation: position at last logic tick + tick timestamp
    var fx: Float = 0f, var fy: Float = 0f, var ft: Long = 0,
    // idle perch: walk to a seat, then sit for a while
    var wantPerch: Boolean = false,
    var perchUntil: Long = 0,
)

class OfficeViewModel(app: Application) : AndroidViewModel(app) {

    val db = NexusDatabaseHolder.get(app)
    private val engine = OfficeEngine()
    private val prefs = app.getSharedPreferences("nexus_office", Context.MODE_PRIVATE)
    private val agentClient = AgentClient()
    private val secrets = Settings(app)

    /** Logic tick interval — rendering interpolates between ticks for 60fps. */
    val tickIntervalMs: Int get() = if (perfMode) 200 else 120

    // ---------- office settings (isolated from main Settings) ----------
    var animations by mutableStateOf(prefs.getBoolean("anim", true))
        private set
    var reducedMotion by mutableStateOf(prefs.getBoolean("rm", false))
        private set
    var showLabels by mutableStateOf(prefs.getBoolean("labels", true))
        private set
    var showRoomLabels by mutableStateOf(prefs.getBoolean("roomlabels", true))
        private set
    var showFeed by mutableStateOf(prefs.getBoolean("feed", true))
        private set
    var showTasks by mutableStateOf(prefs.getBoolean("tasks", true))
        private set
    var sfx by mutableStateOf(prefs.getBoolean("sfx", false))
        private set
    var perfMode by mutableStateOf(prefs.getBoolean("perf", false))
        private set
    var zoom by mutableStateOf(prefs.getFloat("zoom_iso", 1.0f))
        private set
    /** Chosen office manager agent id; 0 = auto (architect → gemini → first). */
    var managerId by mutableStateOf(prefs.getLong("manager", 0L))
        private set

    fun updateAnimations(v: Boolean) = persist("anim", v) { animations = v }
    fun updateReducedMotion(v: Boolean) = persist("rm", v) { reducedMotion = v }
    fun updateShowLabels(v: Boolean) = persist("labels", v) { showLabels = v }
    fun updateShowRoomLabels(v: Boolean) = persist("roomlabels", v) { showRoomLabels = v }
    fun updateShowFeed(v: Boolean) = persist("feed", v) { showFeed = v }
    fun updateShowTasks(v: Boolean) = persist("tasks", v) { showTasks = v }
    fun updateSfx(v: Boolean) = persist("sfx", v) { sfx = v }
    fun updatePerfMode(v: Boolean) = persist("perf", v) { perfMode = v }
    fun updateZoom(v: Float) = persistF("zoom_iso", v.coerceIn(0.6f, 4f)) { zoom = v.coerceIn(0.6f, 4f) }
    fun updateManager(id: Long) {
        prefs.edit().putLong("manager", id).apply(); managerId = id
    }

    // ---- APK-ready notifications (persisted so popups don't repeat) ----
    private val apkSeen = HashSet(
        prefs.getStringSet("apk_seen", emptySet()).orEmpty().mapNotNull {
            it.toLongOrNull() })

    fun isApkNotified(buildId: Long) = buildId in apkSeen

    fun markApkNotified(ids: Collection<Long>) {
        if (ids.isEmpty()) return
        apkSeen.addAll(ids)
        prefs.edit().putStringSet("apk_seen",
            apkSeen.map { it.toString() }.toSet()).apply()
    }

    private fun persist(key: String, v: Boolean, apply: () -> Unit) {
        prefs.edit().putBoolean(key, v).apply(); apply()
    }
    private fun persistF(key: String, v: Float, apply: () -> Unit) {
        prefs.edit().putFloat(key, v).apply(); apply()
    }

    // ---------- state ----------
    private val _office = MutableStateFlow(
        OfficeState(agents = emptyList(), events = emptyList(), tasks = emptyList(),
            runningCount = 0, doneCount = 0, failCount = 0))
    val office: StateFlow<OfficeState> = _office

    private val _actors = MutableStateFlow<Map<Long, ActorState>>(emptyMap())
    val actors: StateFlow<Map<Long, ActorState>> = _actors

    // ---------- persisted command queue ----------
    private val _commands = MutableStateFlow<List<OfficeCommand>>(emptyList())
    val commands: StateFlow<List<OfficeCommand>> = _commands
    private var processingCommand = false

    // ---------- agent health: real reachability probe ----------
    private val _unreachable = MutableStateFlow<Set<Long>>(emptySet())

    // ---------- user-triggered emotes: agentId -> (emoji, expiresAtMs) ----------
    private val _emotes = MutableStateFlow<Map<Long, Pair<String, Long>>>(emptyMap())
    val emotes: StateFlow<Map<Long, Pair<String, Long>>> = _emotes

    /** Show [emoji] floating over the agent's head for ~8 seconds. */
    fun emote(agentId: Long, emoji: String) {
        _emotes.value = _emotes.value +
            (agentId to (emoji to System.currentTimeMillis() + 8_000))
    }

    fun liveEmotes(now: Long): Map<Long, String> =
        _emotes.value.mapNotNull { (id, p) ->
            if (p.second > now) id to p.first else null
        }.toMap()

    /** Publish reduced state with unreachable agents flipped to OFFLINE. */
    private fun publishOffice(st: OfficeState) {
        val un = _unreachable.value
        _office.value = if (un.isEmpty()) st else st.copy(
            agents = st.agents.map {
                if (it.agent.id in un) it.copy(status = OfficeStatus.OFFLINE) else it
            })
    }

    private var lastInputs: Quad? = null
    private class Quad(
        val agents: List<AgentProfile>,
        val tasks: List<com.nexus.studio.data.AgentTask>,
        val builds: List<com.nexus.studio.data.BuildRecord>,
        val projects: List<com.nexus.studio.data.NexusProject>,
    )

    private var toneGen: ToneGenerator? = null
    private var lastEventTime = 0L
    var officeVisible = false   // set by the screen; gates SFX

    /** True while the 3D (Godot) office view is composed — gates the
     *  office_state.json snapshot the embedded engine polls. */
    var godotActive = false
    private var godotTick = 0

    init {
        viewModelScope.launch {
            combine(
                db.agents().agents(), db.tasks().tasks(),
                db.builds().recent(), db.projects().projects(),
            ) { a, t, b, p -> Quad(a, t, b, p) }
                .collect { q ->
                    lastInputs = q
                    publishOffice(engine.reduce(q.agents, q.tasks, q.builds, q.projects,
                        System.currentTimeMillis()))
                    maybeBeep(_office.value)
                }
        }
        viewModelScope.launch {
            db.commands().commands().collect { _commands.value = it }
        }
        viewModelScope.launch {
            // unified event stream (Slice 1/3.5): fresh agent_events drive
            // office reactions — emotes, feed notes, meeting gather. Replayed
            // history on launch is skipped via the seen-id watermark.
            var seenMax = 0L
            db.events().recentEvents(80).collect { evs ->
                val maxId = evs.maxOfOrNull { it.id } ?: 0L
                if (seenMax == 0L) { seenMax = maxId; return@collect }
                if (maxId <= seenMax) return@collect
                val fresh = evs.filter { it.id > seenMax }.sortedBy { it.id }
                seenMax = maxId
                fresh.takeLast(10).forEach { reactToAgentEvent(it) }
            }
        }
        viewModelScope.launch {
            // probe every agent endpoint; dead gateways show as OFFLINE and
            // feed events announce the transitions (auto-recovery is handled
            // by the agent bridge watchdog on the host)
            delay(3_000)
            while (isActive) {
                checkAgentHealth()
                delay(60_000)
            }
        }
        viewModelScope.launch {
            // resume commands the dead process left mid-pipeline, and watch
            // executing plans so they flip to done/failed when stages finish
            db.commands().resumable().forEach { processCommand(it.id) }
            db.tasks().tasks().collect { ts -> checkPlanFinished(ts) }
        }
        viewModelScope.launch {
            var tick = 0
            while (isActive) {
                delay(if (perfMode) 200 else 120)
                tickActors()
                maybeChatter(System.currentTimeMillis())
                // periodically re-reduce so transient COMPLETED/FAILED decay to IDLE
                if (++tick % 10 == 0) lastInputs?.let { q ->
                    publishOffice(engine.reduce(q.agents, q.tasks, q.builds, q.projects,
                        System.currentTimeMillis()))
                }
            }
        }
    }

    // ---- summon: pull every agent into a room for ~45 s (visual only) ----
    var gatherRoom by mutableStateOf<String?>(null)
        private set
    var gatherUntil by mutableStateOf(0L)
        private set

    fun summon(roomId: String, durationMs: Long = 45_000) {
        gatherRoom = roomId
        gatherUntil = System.currentTimeMillis() + durationMs
    }

    // ---- team meeting: real LLM discussion before planning ----
    var meeting by mutableStateOf(false)
        private set
    /** agentId -> latest thing they said (drives TALK pose + bubble). */
    var discussLines by mutableStateOf<Map<Long, String>>(emptyMap())
        private set

    private fun postOfficeEvent(e: OfficeEvent) {
        engine.postEvent(e)
        lastInputs?.let { q ->
            publishOffice(engine.reduce(q.agents, q.tasks, q.builds, q.projects,
                System.currentTimeMillis()))
        }
    }

    // ================= UNIFIED EVENT REACTIONS =================
    // Slice 4 §6: agent_events → office animation. Emotes are the visible
    // reaction; feed notes only for event kinds the engine doesn't already
    // produce (file commits, executions) so nothing is duplicated.

    private fun agentNameOf(id: Long): String =
        _office.value.agents.firstOrNull { it.agent.id == id }?.agent?.name ?: "agent"

    private fun reactToAgentEvent(e: AgentEvent) {
        val now = System.currentTimeMillis()
        // ignore stale rows — replayed history must not animate the office
        if (now - e.createdAt > 20_000) return
        val emoji = when (e.eventType) {
            "FILE_COMMITTED" -> "💾"
            "EXECUTION_REQUESTED", "EXECUTION_APPROVAL_REQUIRED" -> "⏳"
            "EXECUTION_STARTED" -> "⌨️"
            "EXECUTION_COMPLETED" -> "✅"
            "EXECUTION_FAILED", "EXECUTION_TIMEOUT", "EXECUTION_CANCELLED" -> "❌"
            "BUILD_TRIGGERED" -> "🔨"
            "BUILD_COMPLETED" -> "🎉"
            "BUILD_FAILED" -> "🚨"
            "AGENT_MESSAGE" -> "💬"
            "TASK_ASSIGNED", "COMMAND_RECEIVED" -> "📥"
            "PLAN_PROPOSED" -> "🧠"
            "PLAN_CHOSEN" -> "📋"
            "MEETING_STARTED" -> "🗣️"
            else -> null
        }
        if (e.agentId != 0L && emoji != null) emote(e.agentId, emoji)
        val name = if (e.agentId != 0L) agentNameOf(e.agentId) else ""
        fun note(kind: EventKind, text: String) = postOfficeEvent(OfficeEvent(
            now, e.agentId, name, kind,
            nexus().redactSecrets(text).take(160), e.taskId))
        when (e.eventType) {
            "MEETING_STARTED" -> if (gatherRoom == null) {
                gatherRoom = "meeting"
                gatherUntil = now + 120_000
            }
            "FILE_COMMITTED" -> {
                val path = Regex(""""path"\s*:\s*"([^"]+)"""")
                    .find(e.metadata)?.groupValues?.get(1)
                    ?: e.description.substringAfterLast('/').take(40)
                note(EventKind.INFO, "📄 ${path.ifBlank { "file" }} committed")
            }
            "EXECUTION_STARTED" ->
                note(EventKind.INFO, "⌨️ menjalankan: ${e.description.take(60)}")
            "EXECUTION_COMPLETED" ->
                note(EventKind.INFO, "✅ command selesai")
            "EXECUTION_FAILED", "EXECUTION_TIMEOUT" ->
                note(EventKind.FAIL, "❌ command gagal/timeout")
            else -> {}
        }
    }

    /** GET /models per enabled agent (6 s cap, parallel) → unreachable set. */
    private suspend fun checkAgentHealth() {
        val agents = try {
            db.agents().agents().first().filter { it.enabled }
        } catch (_: Exception) { return }
        if (agents.isEmpty()) { _unreachable.value = emptySet(); return }
        val down = coroutineScope {
            agents.map { a -> async {
                val ok = try {
                    withTimeoutOrNull(6_000) {
                        agentClient.listModels(a.baseUrl,
                            secrets.agentKey(a.id).ifBlank { a.apiKey })
                        true
                    } ?: false
                } catch (_: Exception) { false }
                a.id to ok
            } }.awaitAll()
        }.toMap().filterValues { !it }.keys
        val prev = _unreachable.value
        if (down == prev) return
        _unreachable.value = down
        val now = System.currentTimeMillis()
        (prev - down).forEach { id ->
            agents.firstOrNull { it.id == id }?.let {
                postOfficeEvent(OfficeEvent(now, id, it.name, EventKind.SYSTEM,
                    "${it.name} online kembali"))
            }
        }
        (down - prev).forEach { id ->
            agents.firstOrNull { it.id == id }?.let {
                postOfficeEvent(OfficeEvent(now, id, it.name, EventKind.FAIL,
                    "${it.name} offline — endpoint tidak terjangkau"))
            }
        }
        lastInputs?.let { q ->
            publishOffice(engine.reduce(q.agents, q.tasks, q.builds, q.projects, now))
        }
    }

    private fun nexus() = ViewModelHolder.nexus(getApplication())

    private suspend fun evCmd(id: Long, status: String, desc: String = "", meta: String = "") {
        runCatching {
            val cur = db.commands().byId(id)
            val type = when (status) {
                "meeting" -> "MEETING_STARTED"
                "proposing" -> "PLAN_PROPOSED"
                "approved" -> "PLAN_CHOSEN"
                else -> "COMMAND_STATUS"
            }
            db.events().insertEvent(AgentEvent(
                commandId = id, projectId = cur?.projectId ?: 0,
                eventType = type, status = status,
                description = (desc.ifBlank { cur?.request?.take(180) ?: "" }).take(500),
                metadata = meta.take(2000)))
        }
    }

    private suspend fun updateCmd(id: Long, status: String, transcript: String = "",
                                   optionsJson: String = "", chosenIndex: Int = -1,
                                   stagesJson: String = "") {
        val cur = db.commands().byId(id) ?: return
        db.commands().updateCommand(id, status,
            transcript.ifBlank { cur.transcript },
            optionsJson.ifBlank { cur.optionsJson },
            if (chosenIndex >= 0) chosenIndex else cur.chosenIndex,
            stagesJson.ifBlank { cur.stagesJson },
            System.currentTimeMillis())
        val extra = if (status == "approved" && chosenIndex >= 0)
            """{"chosenIndex":$chosenIndex}""" else ""
        evCmd(id, status, meta = extra)
    }

    // ================= COMMAND PIPELINE =================
    // queued → meeting? → planning → proposing →(user picks)→ approved →
    // executing → done/failed. Every transition is persisted so a dead
    // process resumes exactly where it left off.

    fun submitCommand(request: String, projectId: Long, managerId: Long,
                      skipMeeting: Boolean) {
        if (request.isBlank()) return
        viewModelScope.launch {
            val id = db.commands().insertCommand(OfficeCommand(
                request = request.trim(), projectId = projectId,
                managerId = managerId, skipMeeting = skipMeeting))
            runCatching {
                db.events().insertEvent(AgentEvent(
                    agentId = managerId, projectId = projectId, commandId = id,
                    eventType = "COMMAND_RECEIVED", status = "queued",
                    description = request.trim().take(300)))
            }
            processCommand(id)
        }
    }

    private val cmdQueue = ArrayDeque<Long>()

    private suspend fun processCommand(id: Long) {
        cmdQueue.add(id)
        if (processingCommand) return
        processingCommand = true
        com.nexus.studio.Keeper.acquire(getApplication())
        try {
            while (cmdQueue.isNotEmpty()) {
                val cid = cmdQueue.removeFirst()
                val cmd = db.commands().byId(cid) ?: continue
                try {
                    when {
                        // user already picked — (re)execute the chosen plan
                        cmd.status == "approved" && cmd.chosenIndex >= 0 ->
                            executeChosen(cmd)
                        // meeting already held (or skipped) → straight to proposals;
                        // "planning" means the transcript was saved even if empty
                        cmd.skipMeeting || cmd.status == "planning" ||
                            cmd.transcript.isNotBlank() -> {
                            if (cmd.optionsJson.isBlank()) proposePlans(cmd)
                            else updateCmd(cid, "proposing")
                        }
                        // fresh command → hold the meeting first
                        else -> {
                            updateCmd(cid, "meeting")
                            val transcript = conductMeeting(cmd.request)
                            updateCmd(cid, "planning", transcript = transcript)
                            proposePlans(db.commands().byId(cid) ?: cmd)
                        }
                    }
                } catch (e: Exception) {
                    updateCmd(cid, "failed")
                    postOfficeEvent(OfficeEvent(System.currentTimeMillis(), 0,
                        "SYSTEM", EventKind.FAIL,
                        "Perintah gagal: ${e.message?.take(60)}"))
                }
            }
        } finally {
            processingCommand = false
            com.nexus.studio.Keeper.release(getApplication())
        }
    }

    /** Real team meeting — every agent calls its own endpoint in parallel. */
    private suspend fun conductMeeting(request: String): String {
        meeting = true
        gatherRoom = "meeting"
        gatherUntil = System.currentTimeMillis() + 150_000
        discussLines = emptyMap()
        postOfficeEvent(OfficeEvent(System.currentTimeMillis(), 0, "SYSTEM",
            EventKind.SYSTEM, "Rapat tim — semua agent berkumpul membahas project"))
        val participants = _office.value.agents.filter { it.agent.enabled }
        val said = HashMap<Long, Pair<String, String>>()
        val transcript = coroutineScope {
        val jobs = participants.map { oa ->
            async {
                val id = oa.agent.id
                val now = System.currentTimeMillis()
                discussLines = discussLines + (id to "…menyusun pendapat")
                postOfficeEvent(OfficeEvent(now, id, oa.agent.name,
                    EventKind.MSG, "…menyusun pendapat soal project", 0))
                try {
                    val reply = withTimeout(75_000) {
                        agentClient.sendChat(
                            oa.agent.baseUrl,
                            secrets.agentKey(id).ifBlank { oa.agent.apiKey },
                            oa.agent.model,
                            listOf("system" to meetPrompt(oa),
                                   "user" to request))
                    }
                    val line = reply.trim().replace(Regex("\\s+"), " ").take(400)
                    said[id] = oa.agent.name to line
                    discussLines = discussLines + (id to line)
                    postOfficeEvent(OfficeEvent(System.currentTimeMillis(), id,
                        oa.agent.name, EventKind.MSG, line.take(200), 0))
                } catch (e: Exception) {
                    discussLines = discussLines + (id to "(tidak bisa dihubungi)")
                    postOfficeEvent(OfficeEvent(System.currentTimeMillis(), id,
                        oa.agent.name, EventKind.FAIL,
                        "diskusi gagal: ${e.message?.take(60) ?: "timeout"}", 0))
                }
            }
        }
        jobs.awaitAll()
        participants.mapNotNull { oa ->
            said[oa.agent.id]?.let { "${it.first}: ${it.second}" }
        }.joinToString("\n")
        }
        postOfficeEvent(OfficeEvent(System.currentTimeMillis(), 0, "SYSTEM",
            EventKind.SYSTEM,
            "Rapat selesai — ${said.size}/${participants.size} agent bicara"))
        gatherRoom = null
        meeting = false
        discussLines = emptyMap()
        return transcript
    }

    /** Manager turns the discussion into 2-3 concrete plan options. */
    private suspend fun proposePlans(cmd: OfficeCommand) {
        val agents = db.agents().agents().first().filter { it.enabled }
        val manager = agents.firstOrNull { it.id == cmd.managerId }
            ?: agents.firstOrNull { it.role == "architect" }
            ?: agents.firstOrNull()
        if (manager == null) {
            updateCmd(cmd.id, "failed")
            postOfficeEvent(OfficeEvent(System.currentTimeMillis(), 0, "SYSTEM",
                EventKind.FAIL, "Tidak ada agent untuk menyusun rencana"))
            return
        }
        postOfficeEvent(OfficeEvent(System.currentTimeMillis(), manager.id,
            manager.name, EventKind.MSG, "menyusun opsi rencana…", 0))
        val project = if (cmd.projectId != 0L) db.projects().byId(cmd.projectId) else null
        val discussion = cmd.transcript.ifBlank { "(tanpa diskusi — langsung rencana)" }
        val prompt = """Tim baru saja selesai membahas request project ini.
Susun TEPAT 3 opsi rencana APLIKASI yang berbeda dan SPESIFIK (misal: A=versi minimal cepat, B=fitur lengkap, C=pendekatan alternatif). Setiap opsi harus punya blueprint UI detail — jangan vague, agent yang mengerjakan harus bisa langsung membangun dari spec ini.

Return ONLY a JSON array of 3 objects, no other text:
[{"key":"A","title":"nama pendek","appName":"nama aplikasi final","vision":"2-3 kalimat: seperti apa aplikasinya, fitur utama, kesan visualnya","features":["fitur konkret 1","fitur konkret 2"],"screens":[{"name":"nama layar","elements":[{"type":"button|field|input|text|card|list|icon|image","label":"teks/label elemen","pos":"top|upper|center|lower|bottom|left|right"}]}],"style":"gaya visual detail: tema warna, font, mood","agentPrompt":"instruksi detail untuk agent pembangun: apa yang harus dibuat persis","stages":[{"title":"tahap kerja","role":"architect|ui|backend","description":"detail singkat tahap ini"}]}]

Aturan: tiap opsi 3-6 stages berurutan logis; role harus architect/ui/backend; vision dalam Bahasa Indonesia; screens 2-4 layar per opsi dengan 3-8 elemen per layar; pos menentukan posisi elemen di layar; agentPrompt harus spesifik (layout, komponen, data yang tampil).
Project: ${project?.let { "${it.name} (package ${it.packageName}, ${it.language}, UI ${it.ui})" } ?: "belum terikat project"}
Request: ${cmd.request}

--- HASIL DISKUSI TIM ---
$discussion"""
        val optionsJson = try {
            val reply = withTimeout(180_000) {
                agentClient.sendChat(manager.baseUrl,
                    secrets.agentKey(manager.id).ifBlank { manager.apiKey },
                    manager.model,
                    listOf("system" to (manager.systemPrompt.ifBlank {
                        "You are the engineering manager. Output strict JSON only." }),
                           "user" to prompt))
            }
            normalizeOptions(reply)
        } catch (e: Exception) {
            "[]"
        }
        // fallback: manager gagal → satu opsi otomatis (pipeline lama)
        val finalJson = optionsJson.ifBlank {
            """[{"key":"A","title":"Otomatis","vision":"Manager menyusun rencana sendiri dari request","stages":[]}]"""
        }
        updateCmd(cmd.id, "proposing", optionsJson = finalJson)
        postOfficeEvent(OfficeEvent(System.currentTimeMillis(), manager.id,
            manager.name, EventKind.SYSTEM,
            "3 opsi rencana siap — pilih A/B/C untuk mulai", 0))
    }

    /** Parse + sanitize the manager's options JSON; "" when unrecoverable. */
    private fun normalizeOptions(reply: String): String {
        fun JsonObject.s(key: String): String? =
            get(key)?.takeIf { it.isJsonPrimitive }?.asString
        fun strings(el: com.google.gson.JsonElement?, cap: Int, len: Int): com.google.gson.JsonArray {
            val out = com.google.gson.JsonArray()
            el?.takeIf { it.isJsonArray }?.asJsonArray?.let { a ->
                for (i in 0 until minOf(a.size(), cap)) {
                    val v = a.get(i)
                    if (v.isJsonPrimitive) out.add(v.asString.take(len))
                }
            }
            return out
        }
        val elemTypes = setOf("button","field","input","text","card","list","icon","image")
        val elemPos = setOf("top","upper","center","lower","bottom","left","right")
        return try {
            val raw = reply.substringAfter("[").substringBeforeLast("]")
            val arr = com.google.gson.JsonParser.parseString("[$raw]").asJsonArray
            val out = com.google.gson.JsonArray()
            for (i in 0 until minOf(arr.size(), 3)) {
                val o = arr.get(i).asJsonObject
                val stages = com.google.gson.JsonArray()
                o.getAsJsonArray("stages")?.let { sa ->
                    for (j in 0 until minOf(sa.size(), 8)) {
                        val s = sa.get(j).asJsonObject
                        stages.add(com.google.gson.JsonObject().apply {
                            addProperty("title", s.s("title") ?: "Stage ${j + 1}")
                            addProperty("role", s.s("role") ?: "backend")
                            addProperty("description", s.s("description") ?: "")
                        })
                    }
                }
                // blueprint UI: bounded screens/elements so the picker can draw mockups
                val screens = com.google.gson.JsonArray()
                o.getAsJsonArray("screens")?.let { sa ->
                    for (j in 0 until minOf(sa.size(), 4)) {
                        val sc = sa.get(j).asJsonObject
                        val elems = com.google.gson.JsonArray()
                        sc.getAsJsonArray("elements")?.let { ea ->
                            for (k in 0 until minOf(ea.size(), 8)) {
                                val e = ea.get(k).asJsonObject
                                val type = e.s("type")?.lowercase() ?: "text"
                                elems.add(com.google.gson.JsonObject().apply {
                                    addProperty("type", if (type in elemTypes) type else "text")
                                    addProperty("label", e.s("label") ?: "")
                                    val pos = e.s("pos")?.lowercase() ?: "center"
                                    addProperty("pos", if (pos in elemPos) pos else "center")
                                })
                            }
                        }
                        screens.add(com.google.gson.JsonObject().apply {
                            addProperty("name", sc.s("name") ?: "Layar ${j + 1}")
                            add("elements", elems)
                        })
                    }
                }
                out.add(com.google.gson.JsonObject().apply {
                    addProperty("key", o.s("key") ?: ('A' + i).toString())
                    addProperty("title", o.s("title") ?: "Opsi ${'A' + i}")
                    addProperty("vision", o.s("vision") ?: "")
                    addProperty("appName", o.s("appName") ?: "")
                    add("features", strings(o.get("features"), 8, 90))
                    add("screens", screens)
                    addProperty("style", o.s("style") ?: "")
                    addProperty("agentPrompt", o.s("agentPrompt") ?: "")
                    add("stages", stages)
                })
            }
            if (out.size() == 0) "" else out.toString()
        } catch (_: Exception) { "" }
    }

    /** User picked plan [index] for command [cmdId] — build & dispatch it. */
    fun choosePlan(cmdId: Long, index: Int) {
        viewModelScope.launch {
            val cmd = db.commands().byId(cmdId) ?: return@launch
            if (cmd.status != "proposing") return@launch
            updateCmd(cmdId, "approved", chosenIndex = index)
            db.commands().byId(cmdId)?.let { executeChosen(it) }
        }
    }

    /** (Re)run the approved plan — shared by choosePlan and crash resume. */
    private suspend fun executeChosen(cmd: OfficeCommand) {
        Keeper.acquire(getApplication())
        try {
            val options = try {
                com.google.gson.JsonParser.parseString(cmd.optionsJson).asJsonArray
            } catch (_: Exception) { null }
            val opt = options?.let {
                if (cmd.chosenIndex in 0 until it.size())
                    it.get(cmd.chosenIndex).asJsonObject else null
            }
            val stages = opt?.getAsJsonArray("stages")
            if (opt == null || stages == null || stages.size() == 0) {
                // "Otomatis" / empty plan → legacy autoPlan path
                val enriched = cmd.request + if (cmd.transcript.isBlank()) ""
                    else "\n\n--- HASIL DISKUSI TIM ---\n${cmd.transcript}"
                nexus().autoPlan(cmd.managerId, enriched,
                    projectId = cmd.projectId, selfAssign = true)
                updateCmd(cmd.id, "executing")
            } else {
                // blueprint (everything except stages) rides along into every
                // task description so agents build to the agreed spec
                val spec = opt.deepCopy().asJsonObject.apply { remove("stages") }.toString()
                val ids = nexus().planStagesNow(cmd.request, stages.toString(),
                    cmd.projectId, specJson = spec)
                if (ids.isEmpty()) {
                    updateCmd(cmd.id, "failed")
                } else {
                    // persist stage→task mapping for the plan board
                    val mapped = com.google.gson.JsonArray()
                    for (i in 0 until stages.size()) {
                        val s = stages.get(i).asJsonObject
                        mapped.add(com.google.gson.JsonObject().apply {
                            addProperty("title", s.s("title") ?: "Stage ${i + 1}")
                            addProperty("role", s.s("role") ?: "")
                            addProperty("taskId", ids.getOrNull(i) ?: 0L)
                        })
                    }
                    updateCmd(cmd.id, "executing", stagesJson = mapped.toString())
                    postOfficeEvent(OfficeEvent(System.currentTimeMillis(), 0,
                        "SYSTEM", EventKind.SYSTEM,
                        "Rencana ${opt.s("key") ?: ('A' + cmd.chosenIndex)} disetujui — eksekusi dimulai"))
                }
            }
        } catch (e: Exception) {
            updateCmd(cmd.id, "failed")
            postOfficeEvent(OfficeEvent(System.currentTimeMillis(), 0, "SYSTEM",
                EventKind.FAIL, "Eksekusi rencana gagal: ${e.message?.take(60)}"))
        } finally {
            Keeper.release(getApplication())
        }
    }

    /** Flip executing commands to done/failed once every stage task ends. */
    private suspend fun checkPlanFinished(tasks: List<com.nexus.studio.data.AgentTask>) {
        val cmd = _commands.value.firstOrNull { it.status == "executing" } ?: return
        val ids = try {
            com.google.gson.JsonParser.parseString(cmd.stagesJson).asJsonArray
                .mapNotNull {
                    it.asJsonObject.get("taskId")
                        ?.takeIf { e -> e.isJsonPrimitive }?.asLong
                        ?.takeIf { id -> id > 0 }
                }
        } catch (_: Exception) { emptyList() }
        // autoPlan path has no stage map — consider it finished when no
        // pending/running tasks remain for this command's project era
        if (ids.isEmpty()) {
            val recent = tasks.filter { it.createdAt >= cmd.createdAt }
            if (recent.isNotEmpty() && recent.all {
                    it.status in setOf("completed", "failed", "cancelled") }) {
                updateCmd(cmd.id, "done")
            }
            return
        }
        val related = tasks.filter { it.id in ids }
        if (related.size == ids.size &&
            related.all { it.status in setOf("completed", "failed", "cancelled") }) {
            val failed = related.any { it.status == "failed" }
            updateCmd(cmd.id, if (failed) "failed" else "done")
            postOfficeEvent(OfficeEvent(System.currentTimeMillis(), 0, "SYSTEM",
                if (failed) EventKind.FAIL else EventKind.DONE,
                "Rencana selesai${if (failed) " (ada stage gagal)" else ""}"))
        }
    }

    private fun meetPrompt(oa: OfficeAgent): String = buildString {
        append(oa.agent.systemPrompt.ifBlank {
            "You are ${oa.agent.name}, ${oa.archetype.job} in an AI engineering team." })
        append("\n\nYou are in a team meeting. A new project request was just announced. ")
        append("Give YOUR independent take in 2-3 short sentences, Bahasa Indonesia, ")
        append("concrete and honest — your role's perspective: strongest idea or main risk. ")
        append("No markdown, no bullet lists, just speak like a teammate.")
    }

    private fun maybeBeep(st: OfficeState) {
        if (!sfx || !officeVisible) return
        val newest = st.events.firstOrNull() ?: return
        if (newest.time == lastEventTime) return
        lastEventTime = newest.time
        try {
            if (toneGen == null) toneGen = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 60)
            toneGen?.startTone(ToneGenerator.TONE_PROP_ACK, 120)
        } catch (_: Exception) { }
    }

    // ================= AMBIENT CHATTER =================
    // When the office is quiet, idle agents occasionally mutter what they're
    // doing — keeps the feed and speech bubbles alive without faking work.

    private var nextChatterAt = System.currentTimeMillis() + 25_000L

    private fun maybeChatter(now: Long) {
        if (now < nextChatterAt) return
        nextChatterAt = now + Random.nextLong(35_000, 80_000)
        val st = _office.value
        if (meeting) return
        val newest = st.events.firstOrNull()?.time ?: 0L
        if (now - newest < 60_000) return      // real events are fresher — stay quiet
        val idle = st.agents.filter {
            it.status == OfficeStatus.IDLE && it.agent.enabled &&
                it.agent.id !in _unreachable.value
        }
        if (idle.size < 2) return
        val oa = idle[Random.nextInt(idle.size)]
        postOfficeEvent(OfficeEvent(now, oa.agent.id, oa.agent.name,
            EventKind.MSG, chatterLine(oa.archetype)))
    }

    private fun chatterLine(arch: Archetype): String = when (arch) {
        Archetype.GEMINI -> listOf(
            "review prioritas sprint", "cek anomaly di data",
            "rapikan backlog", "istirahat minum kopi").random()
        Archetype.OPENCODE -> listOf(
            "refactor modul lama", "baca issue baru",
            "coba prompt baru", "kompilasi ulang").random()
        Archetype.DEVIN -> listOf(
            "review PR teman", "merge branch stabil",
            "tambah test coverage", "cek CI runner").random()
        Archetype.GROQ -> listOf(
            "riset tren AI", "baca paper baru",
            "cek benchmark", "scroll timeline").random()
        Archetype.KILO -> listOf(
            "ukur latency gateway", "prune cache model",
            "batch kecil dulu", "cek sisa kuota").random()
        Archetype.HERMES -> listOf(
            "proses antrean pesan", "cek cron job",
            "ringkas log error", "sinkron memori").random()
        Archetype.GENERIC -> listOf(
            "baca dokumentasi", "istirahat sebentar",
            "cek notifikasi", "rapikan meja").random()
    }

    // ================= MOVEMENT =================

    private fun tickActors() {
        val now = System.currentTimeMillis()
        val st = _office.value
        val agents = st.agents
        val idleCount = agents.count { it.status == OfficeStatus.IDLE }
        val cur = _actors.value.toMutableMap()
        // drop actors for removed agents
        cur.keys.retainAll(agents.map { it.agent.id }.toSet())
        // spawn missing
        for (oa in agents) {
            if (!cur.containsKey(oa.agent.id)) {
                val (sx, sy) = OfficeMap.spawnTile(oa.homeRoom, oa.agent.id)
                cur[oa.agent.id] = ActorState(
                    id = oa.agent.id,
                    x = sx + 0.5f, y = sy + 0.5f,
                    path = emptyList(), tx = sx, ty = sy,
                    nextWander = now + Random.nextLong(8_000, 20_000),
                    nextAct = now + Random.nextLong(5_000, 18_000),
                    speedMul = 0.78f + (oa.agent.id % 6) * 0.09f,   // 0.78–1.23
                )
            }
        }
        // ordinal per room for desk slot assignment
        val ordinal = HashMap<String, Int>()
        agents.sortedBy { it.agent.id }.forEach { oa ->
            val n = ordinal.getOrDefault(oa.homeRoom, 0)
            ordinal[oa.homeRoom] = n + 1
            val a = cur[oa.agent.id] ?: return@forEach
            val (tt, sit) = targetFor(oa, n, now, a, idleCount)
            val (wtx, wty) = OfficeMap.nearestWalkable(tt.first, tt.second)
            val atTarget = a.x.toInt() == wtx && a.y.toInt() == wty
            if (wtx != a.tx || wty != a.ty ||
                (!a.moving && a.path.isEmpty() && !atTarget)) {
                a.tx = wtx; a.ty = wty
                val fromX = a.x.toInt(); val fromY = a.y.toInt()
                a.path = if (fromX == wtx && fromY == wty) emptyList()
                    else OfficeMap.findPath(fromX, fromY, wtx, wty)
                a.moving = a.path.isNotEmpty()
                // occasional hesitation before setting off
                if (a.moving && Random.nextFloat() < 0.15f)
                    a.pauseUntil = now + Random.nextLong(350, 1_000)
            }
            // snapshot position for render interpolation, then advance
            a.fx = a.x; a.fy = a.y; a.ft = now
            // advance along path (~3 tiles/sec at 120 ms tick, per-agent speed)
            if (a.moving && a.path.isNotEmpty()) {
                if (now >= a.pauseUntil) {
                    val (nx, ny) = a.path.first()
                    val gx = nx + 0.5f; val gy = ny + 0.5f
                    val dx = gx - a.x; val dy = gy - a.y
                    val dist = sqrt(dx * dx + dy * dy)
                    val step = 0.36f * a.speedMul
                    if (dist <= step) {
                        a.x = gx; a.y = gy
                        a.path = a.path.drop(1)
                        if (a.path.isEmpty()) { a.moving = false }
                        else if (Random.nextFloat() < 0.10f)
                            a.pauseUntil = now + Random.nextLong(200, 550)  // mid-walk pause
                    } else {
                        a.x += dx / dist * step
                        a.y += dy / dist * step
                        // face travel direction — dominant axis, 4-way
                        if (kotlin.math.abs(dx) > kotlin.math.abs(dy))
                            a.dir = if (dx > 0) 1 else 3
                        else
                            a.dir = if (dy > 0) 0 else 2
                    }
                }
            } else {
                a.moving = false
                a.sit = sit && atTarget
                // seated agents face whatever they're sitting at (desk, table…)
                if (a.sit) {
                    val fd = OfficeMap.faceDir(a.x.toInt(), a.y.toInt())
                    if (fd >= 0) a.dir = fd
                }
                // arrived at a chosen seat → perch (sit) for a while
                if (a.wantPerch && a.path.isEmpty() && atTarget) {
                    a.perchUntil = now + Random.nextLong(4_000, 9_000)
                    a.wantPerch = false
                }
            }
        }
        _actors.value = cur
        if (godotActive && ++godotTick % 3 == 0) exportGodotState(cur)
    }

    /** Snapshot of live actors for the embedded Godot office. Written to
     *  filesDir/office_state.json (atomically) at ~8 Hz while the 3D view
     *  is on screen; the engine polls user://office_state.json. */
    private fun exportGodotState(cur: Map<Long, ActorState>) {
        try {
            val st = _office.value
            val arr = com.google.gson.JsonArray()
            for (oa in st.agents) {
                val a = cur[oa.agent.id] ?: continue
                arr.add(com.google.gson.JsonObject().apply {
                    addProperty("id", oa.agent.id)
                    addProperty("name", oa.agent.name)
                    addProperty("status", oa.status.name)
                    addProperty("act", a.act.name)
                    addProperty("x", a.x.toDouble())
                    addProperty("y", a.y.toDouble())
                    addProperty("dir", a.dir)
                    addProperty("sit", a.sit)
                    addProperty("moving", a.moving)
                    addProperty("perch", a.perchUntil > System.currentTimeMillis())
                    addProperty("talk", discussLines.containsKey(oa.agent.id))
                })
            }
            val root = com.google.gson.JsonObject().apply {
                addProperty("t", System.currentTimeMillis())
                add("agents", arr)
            }
            val dir = getApplication<Application>().filesDir
            val tmp = java.io.File(dir, "office_state.json.tmp")
            tmp.writeText(root.toString())
            tmp.renameTo(java.io.File(dir, "office_state.json"))
        } catch (_: Exception) { }
    }

    /** Where an agent should be for its current office status. */
    private fun targetFor(
        oa: OfficeAgent, ordinal: Int, now: Long, a: ActorState, idleCount: Int,
    ): Pair<Pair<Int, Int>, Boolean> {
        // active summon/meeting overrides normal routing until it expires —
        // agents take actual seats when the room has them
        val g = gatherRoom
        if (g != null) {
            if (now < gatherUntil) {
                val seats = OfficeMap.seatSpots(g)
                // rooms with enough chairs (meeting, break, plaza…) → everyone
                // sits; sparse rooms mix seats + floor spots, seats first
                val spots = if (seats.size >= 5) seats
                    else (seats + OfficeMap.idleSpots(g)).distinct()
                if (spots.isNotEmpty()) {
                    val t = spots[(oa.agent.id % spots.size).toInt()]
                    return t to (t in seats)
                }
            } else gatherRoom = null
        }
        return when (oa.status) {
            OfficeStatus.COMPLETED -> {
                val seats = OfficeMap.breakSeats
                seats[(oa.agent.id % seats.size).toInt()] to false
            }
            OfficeStatus.IDLE -> {
                val homeSpots = OfficeMap.idleSpots(oa.homeRoom)
                if (homeSpots.isEmpty()) return OfficeMap.boardGather.first() to false
                // active ambient activity — walk to the spot first, the
                // activity clock only starts once the agent has arrived
                if (a.act != IdleAct.NONE) {
                    val list = OfficeMap.actSpots(a.act).ifEmpty { homeSpots }
                    val target = list[a.actSpot % list.size]
                    val cur = a.tx to a.ty
                    val arrived = cur == target && !a.moving && a.path.isEmpty()
                    when {
                        a.actUntil == 0L && now > a.actTravelUntil -> {
                            a.act = IdleAct.NONE; a.actTravelUntil = 0
                        }
                        a.actUntil == 0L -> {
                            if (arrived)
                                a.actUntil = now + Random.nextLong(14_000, 34_000)
                            return (if (cur == target || a.moving || a.path.isNotEmpty())
                                cur else target) to false
                        }
                        now < a.actUntil -> return (if (cur == target ||
                            a.moving || a.path.isNotEmpty()) cur else target) to false
                        else -> {
                            a.act = IdleAct.NONE; a.actUntil = 0; a.actTravelUntil = 0
                        }
                    }
                }
                // pick a new ambient activity every so often
                if (now >= a.nextAct) {
                    a.nextAct = now + Random.nextLong(4_000, 9_000)
                    val roll = Random.nextFloat()
                    val act = when {
                        roll < 0.15f -> IdleAct.COFFEE
                        roll < 0.27f -> IdleAct.SLEEP
                        roll < 0.45f -> IdleAct.GAME
                        roll < 0.58f -> IdleAct.READ
                        roll < 0.68f -> IdleAct.STRETCH
                        roll < 0.80f -> if (idleCount >= 2) IdleAct.CHAT else IdleAct.PHONE
                        else -> IdleAct.PHONE
                    }
                    val spots = OfficeMap.actSpots(act).ifEmpty { homeSpots }
                    a.act = act
                    a.actUntil = 0
                    a.actTravelUntil = now + 45_000
                    a.wantPerch = false
                    a.actSpot = if (act == IdleAct.CHAT)
                        Random.nextInt(3) * 2 + (oa.agent.id % 2).toInt()
                    else Random.nextInt(spots.size)
                    return spots[a.actSpot % spots.size] to false
                }
                // gentle ambient wander inside the home room — sometimes to
                // a seat so the agent sits for a while instead of pacing
                if (!a.moving && a.path.isEmpty() && now >= a.nextWander) {
                    a.nextWander = now + Random.nextLong(10_000, 25_000)
                    val seats = OfficeMap.seatSpots(oa.homeRoom)
                    if (seats.isNotEmpty() && Random.nextFloat() < 0.3f) {
                        a.wantPerch = true
                        return seats[Random.nextInt(seats.size)] to false
                    }
                    a.wantPerch = false
                    val s = homeSpots[Random.nextInt(homeSpots.size)]
                    return s to false
                }
                val cur = a.tx to a.ty
                if (cur in homeSpots) cur to false else homeSpots[0] to false
            }
            OfficeStatus.OFFLINE -> {
                val s = OfficeMap.slotFor(oa.homeRoom, ordinal)
                    ?: return OfficeMap.boardGather.first() to false
                (s.x to s.y) to false
            }
            else -> {
                // busy / failed / unknown → own desk, sitting when working
                val s = OfficeMap.slotFor(oa.homeRoom, ordinal)
                    ?: OfficeMap.slotFor("plaza", ordinal)
                    ?: return OfficeMap.spawnTile(oa.homeRoom, oa.agent.id) to false
                (s.x to s.y) to oa.status.isBusy
            }
        }
    }
}

/** JsonNull-safe string getter (mirrors the one in NexusViewModel). */
private fun com.google.gson.JsonObject.s(key: String): String? =
    get(key)?.takeIf { it.isJsonPrimitive }?.asString
