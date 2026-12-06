package com.nexus.studio.office

import com.nexus.studio.data.AgentProfile
import com.nexus.studio.data.AgentTask
import com.nexus.studio.data.BuildRecord
import com.nexus.studio.data.NexusProject

/**
 * Reduces real Room state (agents / tasks / builds) into OfficeState and a
 * bounded event feed. Pure observation — never mutates NEXUS data and never
 * invents activity: every event corresponds to an actual DB transition.
 */
class OfficeEngine {

    private val events = ArrayDeque<OfficeEvent>()
    private val prevAgentStatus = HashMap<Long, String>()
    private val prevTaskStatus = HashMap<Long, String>()
    private val prevBuildKey = HashMap<Long, String>()
    private val statusSince = HashMap<Long, Long>()   // agentId -> when current db status began
    private val TRANSIENT_MS = 7_000L

    private fun push(e: OfficeEvent) {
        events.addFirst(e)
        while (events.size > MAX_EVENTS) events.removeLast()
    }

    /** Post a VM-generated event (e.g. meeting chatter) into the feed. */
    fun postEvent(e: OfficeEvent) = push(e)

    fun reduce(
        agents: List<AgentProfile>,
        tasks: List<AgentTask>,
        builds: List<BuildRecord>,
        projects: List<NexusProject>,
        now: Long,
    ): OfficeState {
        val projectName = projects.associate { it.id to it.name }
        fun rank(s: String) = when (s) {
            "running" -> 0; "reviewing" -> 1; "waiting" -> 2; "assigned" -> 3; else -> 4
        }
        val taskByAgent = tasks.filter { it.status in ACTIVE_TASK }
            .sortedWith(compareBy({ rank(it.status) }, { it.priority }, { it.id }))
            .groupBy { it.agentId }
            .mapValues { it.value.first() }

        // ---- diff agents ----
        for (a in agents) {
            val prev = prevAgentStatus[a.id]
            if (prev != a.status) {
                if (prev != null) {
                    val t = taskByAgent[a.id]
                    when {
                        a.status == "working" && prev != "working" -> {
                            if (t != null) push(OfficeEvent(now, a.id, a.name, EventKind.START,
                                describeEvent(a, t, EventKind.START), t.id))
                        }
                        a.status == "done" && prev == "working" -> {
                            val done = tasks.firstOrNull { it.agentId == a.id && it.status == "completed" }
                            push(OfficeEvent(now, a.id, a.name, EventKind.DONE,
                                done?.let { "${a.name} menyelesaikan ${it.title}" } ?: "${a.name} selesai",
                                done?.id ?: 0))
                        }
                        a.status == "failed" && prev == "working" -> {
                            push(OfficeEvent(now, a.id, a.name, EventKind.FAIL,
                                "${a.name} mengalami error", 0))
                        }
                    }
                }
                prevAgentStatus[a.id] = a.status
                statusSince[a.id] = now
            }
        }

        // ---- diff tasks ----
        for (t in tasks) {
            val prev = prevTaskStatus[t.id]
            if (prev != t.status) {
                val agent = agents.firstOrNull { it.id == t.agentId }
                if (prev != null && agent != null) {
                    when {
                        t.status == "running" && prev != "running" ->
                            push(OfficeEvent(now, agent.id, agent.name, EventKind.START,
                                describeEvent(agent, t, EventKind.START), t.id))
                        t.status == "completed" && prev != "completed" ->
                            push(OfficeEvent(now, agent.id, agent.name, EventKind.DONE,
                                describeEvent(agent, t, EventKind.DONE), t.id))
                        t.status == "failed" && prev != "failed" ->
                            push(OfficeEvent(now, agent.id, agent.name, EventKind.FAIL,
                                describeEvent(agent, t, EventKind.FAIL), t.id))
                        (t.status == "assigned" || t.status == "pending") && prev == "pending" -> Unit
                    }
                }
                prevTaskStatus[t.id] = t.status
            }
        }

        // ---- diff builds ----
        for (b in builds) {
            val key = "${b.status}/${b.conclusion}"
            val prev = prevBuildKey[b.id]
            if (prev != key) {
                if (prev != null) {
                    buildEvent(b, projectName[b.projectId] ?: "project")?.let { push(it) }
                }
                prevBuildKey[b.id] = key
            }
        }

        // ---- derive office agents ----
        val officeAgents = agents.map { a ->
            val task = taskByAgent[a.id]
            var status = deriveStatus(a, task)
            // transient celebration / error states decay back to idle
            if (status == OfficeStatus.COMPLETED || status == OfficeStatus.FAILED) {
                val since = statusSince[a.id] ?: now
                if (now - since > TRANSIENT_MS) status = OfficeStatus.IDLE
            }
            OfficeAgent(
                agent = a,
                archetype = Archetype.of(a),
                status = status,
                task = task,
                homeRoom = homeRoomFor(a),
            )
        }

        val running = officeAgents.count { it.status.isBusy }
        val done = tasks.count { it.status == "completed" }
        val fail = tasks.count { it.status == "failed" }

        return OfficeState(
            agents = officeAgents,
            events = events.toList(),
            tasks = tasks,
            projects = projects,
            builds = builds,
            runningCount = running,
            doneCount = done,
            failCount = fail,
        )
    }

    fun clear() {
        events.clear(); prevAgentStatus.clear(); prevTaskStatus.clear()
        prevBuildKey.clear(); statusSince.clear()
    }

    companion object {
        const val MAX_EVENTS = 60
        private val ACTIVE_TASK = setOf("pending", "assigned", "running", "waiting", "reviewing")

        /** Which room an agent belongs to (2-room office: dev + meeting). */
        fun homeRoomFor(a: AgentProfile): String = when (Archetype.of(a)) {
            Archetype.GEMINI -> "meeting"   // chief runs meetings
            Archetype.KILO -> "meeting"     // analyst watches the big screen
            Archetype.HERMES -> "meeting"   // coordinator floats between rooms
            else -> "dev"                   // builders live at the desks
        }
    }
}
