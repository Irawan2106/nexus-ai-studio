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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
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
)

class OfficeViewModel(app: Application) : AndroidViewModel(app) {

    val db = NexusDatabaseHolder.get(app)
    private val engine = OfficeEngine()
    private val prefs = app.getSharedPreferences("nexus_office", Context.MODE_PRIVATE)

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

    fun updateAnimations(v: Boolean) = persist("anim", v) { animations = v }
    fun updateReducedMotion(v: Boolean) = persist("rm", v) { reducedMotion = v }
    fun updateShowLabels(v: Boolean) = persist("labels", v) { showLabels = v }
    fun updateShowFeed(v: Boolean) = persist("feed", v) { showFeed = v }
    fun updateShowTasks(v: Boolean) = persist("tasks", v) { showTasks = v }
    fun updateSfx(v: Boolean) = persist("sfx", v) { sfx = v }
    fun updatePerfMode(v: Boolean) = persist("perf", v) { perfMode = v }
    fun updateZoom(v: Float) = persistF("zoom", v.coerceIn(0.6f, 4f)) { zoom = v.coerceIn(0.6f, 4f) }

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

    fun summon(roomId: String) {
        gatherRoom = roomId
        gatherUntil = System.currentTimeMillis() + 45_000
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
        val st = _office.value
        val agents = st.agents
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
                    nextWander = System.currentTimeMillis() + Random.nextLong(8_000, 20_000),
                )
            }
        }
        // ordinal per room for desk slot assignment
        val ordinal = HashMap<String, Int>()
        agents.sortedBy { it.agent.id }.forEach { oa ->
            val n = ordinal.getOrDefault(oa.homeRoom, 0)
            ordinal[oa.homeRoom] = n + 1
            val a = cur[oa.agent.id] ?: return@forEach
            val (tt, sit) = targetFor(oa, n, System.currentTimeMillis(), a)
            val (wtx, wty) = OfficeMap.nearestWalkable(tt.first, tt.second)
            val atTarget = a.x.toInt() == wtx && a.y.toInt() == wty
            if (wtx != a.tx || wty != a.ty ||
                (!a.moving && a.path.isEmpty() && !atTarget)) {
                a.tx = wtx; a.ty = wty
                val fromX = a.x.toInt(); val fromY = a.y.toInt()
                a.path = if (fromX == wtx && fromY == wty) emptyList()
                    else OfficeMap.findPath(fromX, fromY, wtx, wty)
                a.moving = a.path.isNotEmpty()
            }
            // advance along path (~3 tiles/sec at 120 ms tick)
            if (a.moving && a.path.isNotEmpty()) {
                val (nx, ny) = a.path.first()
                val gx = nx + 0.5f; val gy = ny + 0.5f
                val dx = gx - a.x; val dy = gy - a.y
                val dist = sqrt(dx * dx + dy * dy)
                val step = 0.36f
                if (dist <= step) {
                    a.x = gx; a.y = gy
                    a.path = a.path.drop(1)
                    if (a.path.isEmpty()) { a.moving = false }
                } else {
                    a.x += dx / dist * step
                    a.y += dy / dist * step
                }
            } else {
                a.moving = false
                a.sit = sit && atTarget
            }
        }
        _actors.value = cur
    }

    /** Where an agent should be for its current office status. */
    private fun targetFor(
        oa: OfficeAgent, ordinal: Int, now: Long, a: ActorState,
    ): Pair<Pair<Int, Int>, Boolean> {
        // active summon overrides normal routing until it expires
        val g = gatherRoom
        if (g != null) {
            if (now < gatherUntil) {
                val spots = OfficeMap.idleSpots(g)
                if (spots.isNotEmpty())
                    return spots[(oa.agent.id % spots.size).toInt()] to false
            } else gatherRoom = null
        }
        return when (oa.status) {
            OfficeStatus.COMPLETED -> {
                val seats = OfficeMap.breakSeats
                seats[(oa.agent.id % seats.size).toInt()] to false
            }
            OfficeStatus.IDLE -> {
                // gentle ambient wander inside the home room
                val spots = OfficeMap.idleSpots(oa.homeRoom)
                if (spots.isEmpty()) return OfficeMap.boardGather.first() to false
                if (!a.moving && a.path.isEmpty() && now >= a.nextWander) {
                    a.nextWander = now + Random.nextLong(10_000, 25_000)
                    val s = spots[Random.nextInt(spots.size)]
                    return s to false
                }
                val cur = a.tx to a.ty
                if (cur in spots) cur to false else spots[0] to false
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
