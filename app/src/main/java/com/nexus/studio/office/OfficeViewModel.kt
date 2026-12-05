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
import com.nexus.studio.NexusDatabaseHolder
import com.nexus.studio.data.AgentProfile
import com.nexus.studio.data.Settings
import com.nexus.studio.network.AgentClient
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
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
    var dir: Int = 0,                          // -1 left, +1 right, 0 front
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
    var showFeed by mutableStateOf(prefs.getBoolean("feed", true))
        private set
    var showTasks by mutableStateOf(prefs.getBoolean("tasks", true))
        private set
    var sfx by mutableStateOf(prefs.getBoolean("sfx", false))
        private set
    var perfMode by mutableStateOf(prefs.getBoolean("perf", false))
        private set
    var zoom by mutableStateOf(prefs.getFloat("zoom", 1.0f))
        private set
    /** Chosen office manager agent id; 0 = auto (architect → gemini → first). */
    var managerId by mutableStateOf(prefs.getLong("manager", 0L))
        private set

    fun updateAnimations(v: Boolean) = persist("anim", v) { animations = v }
    fun updateReducedMotion(v: Boolean) = persist("rm", v) { reducedMotion = v }
    fun updateShowLabels(v: Boolean) = persist("labels", v) { showLabels = v }
    fun updateShowFeed(v: Boolean) = persist("feed", v) { showFeed = v }
    fun updateShowTasks(v: Boolean) = persist("tasks", v) { showTasks = v }
    fun updateSfx(v: Boolean) = persist("sfx", v) { sfx = v }
    fun updatePerfMode(v: Boolean) = persist("perf", v) { perfMode = v }
    fun updateZoom(v: Float) = persistF("zoom", v.coerceIn(0.6f, 4f)) { zoom = v.coerceIn(0.6f, 4f) }
    fun updateManager(id: Long) {
        prefs.edit().putLong("manager", id).apply(); managerId = id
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

    init {
        viewModelScope.launch {
            combine(
                db.agents().agents(), db.tasks().tasks(),
                db.builds().recent(), db.projects().projects(),
            ) { a, t, b, p -> Quad(a, t, b, p) }
                .collect { q ->
                    lastInputs = q
                    _office.value = engine.reduce(q.agents, q.tasks, q.builds, q.projects,
                        System.currentTimeMillis())
                    maybeBeep(_office.value)
                }
        }
        viewModelScope.launch {
            var tick = 0
            while (isActive) {
                delay(if (perfMode) 200 else 120)
                tickActors()
                // periodically re-reduce so transient COMPLETED/FAILED decay to IDLE
                if (++tick % 10 == 0) lastInputs?.let { q ->
                    _office.value = engine.reduce(q.agents, q.tasks, q.builds, q.projects,
                        System.currentTimeMillis())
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
    private var meetingOnDone: ((String) -> Unit)? = null

    private fun postOfficeEvent(e: OfficeEvent) {
        engine.postEvent(e)
        lastInputs?.let { q ->
            _office.value = engine.reduce(q.agents, q.tasks, q.builds, q.projects,
                System.currentTimeMillis())
        }
    }

    /**
     * Real team meeting: every enabled agent calls its own chat endpoint in
     * parallel and gives an independent take on [request]. Replies are posted
     * to the office feed + head bubbles, then [onDone] gets the transcript.
     */
    fun startMeeting(request: String, onDone: (String) -> Unit) {
        if (meeting) return
        meeting = true
        meetingOnDone = onDone
        com.nexus.studio.Keeper.acquire(getApplication())
        gatherRoom = "meeting"
        gatherUntil = System.currentTimeMillis() + 150_000
        discussLines = emptyMap()
        postOfficeEvent(OfficeEvent(System.currentTimeMillis(), 0, "SYSTEM",
            EventKind.SYSTEM, "Rapat tim — semua agent berkumpul membahas project"))
        viewModelScope.launch {
            val participants = _office.value.agents.filter { it.agent.enabled }
            val said = HashMap<Long, Pair<String, String>>()   // id -> (name, line)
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
                        discussLines = discussLines +
                            (id to "(tidak bisa dihubungi)")
                        postOfficeEvent(OfficeEvent(System.currentTimeMillis(), id,
                            oa.agent.name, EventKind.FAIL,
                            "diskusi gagal: ${e.message?.take(60) ?: "timeout"}", 0))
                    }
                }
            }
            jobs.awaitAll()
            val transcript = participants.mapNotNull { oa ->
                said[oa.agent.id]?.let { "${it.first}: ${it.second}" }
            }.joinToString("\n")
            postOfficeEvent(OfficeEvent(System.currentTimeMillis(), 0, "SYSTEM",
                EventKind.SYSTEM,
                "Rapat selesai — ${said.size}/${participants.size} agent bicara"))
            gatherRoom = null
            meeting = false
            discussLines = emptyMap()
            meetingOnDone?.invoke(transcript)
            meetingOnDone = null
            com.nexus.studio.Keeper.release(getApplication())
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
                        // face travel direction (horizontal-dominant steps)
                        if (kotlin.math.abs(dx) > kotlin.math.abs(dy) * 0.6f)
                            a.dir = if (dx > 0) 1 else -1
                    }
                }
            } else {
                a.moving = false
                a.sit = sit && atTarget
                // arrived at a chosen seat → perch (sit) for a while
                if (a.wantPerch && a.path.isEmpty() && atTarget) {
                    a.perchUntil = now + Random.nextLong(4_000, 9_000)
                    a.wantPerch = false
                }
            }
        }
        _actors.value = cur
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
                    ?: OfficeMap.slotFor("bullpen", ordinal)
                    ?: return OfficeMap.spawnTile(oa.homeRoom, oa.agent.id) to false
                (s.x to s.y) to oa.status.isBusy
            }
        }
    }
}
