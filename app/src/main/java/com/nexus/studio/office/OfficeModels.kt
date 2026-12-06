package com.nexus.studio.office

import com.nexus.studio.data.AgentProfile
import com.nexus.studio.data.AgentTask
import com.nexus.studio.data.BuildRecord
import com.nexus.studio.data.NexusProject

/** Office-level activity status — derived ONLY from real NEXUS state. */
enum class OfficeStatus {
    OFFLINE, IDLE, RECEIVING_TASK, PLANNING, THINKING, WORKING, CODING,
    RESEARCHING, COMMUNICATING, REVIEWING, COMPLETED, FAILED,
    WAITING_FOR_APPROVAL, UNKNOWN;

    val label: String get() = when (this) {
        OFFLINE -> "OFFLINE"; IDLE -> "IDLE"; RECEIVING_TASK -> "RECEIVING"
        PLANNING -> "PLANNING"; THINKING -> "THINKING"; WORKING -> "WORKING"
        CODING -> "CODING"; RESEARCHING -> "RESEARCHING"; COMMUNICATING -> "COMMS"
        REVIEWING -> "REVIEWING"; COMPLETED -> "COMPLETED"; FAILED -> "FAILED"
        WAITING_FOR_APPROVAL -> "WAITING"; UNKNOWN -> "UNKNOWN"
    }

    /** True while the agent is actively doing something (drives work animation). */
    val isBusy: Boolean get() = this in BUSY_STATUSES

    companion object {
        val BUSY_STATUSES = setOf(
            RECEIVING_TASK, PLANNING, THINKING, WORKING, CODING, RESEARCHING,
            COMMUNICATING, REVIEWING, WAITING_FOR_APPROVAL)
    }
}

/** Office characters — one per agent family + generic overflow agents.
 *  [accent] is an ARGB int (same convention as OfficeMap.Room.accent). */
enum class Archetype(val label: String, val job: String, val accent: Int) {
    GEMINI("GEMINI", "CHIEF MANAGER", 0xFF4D8DFF.toInt()),
    OPENCODE("OPENCODE", "SOFTWARE DEVELOPER", 0xFF4ADE80.toInt()),
    DEVIN("DEVIN", "AI ENGINEER", 0xFFFFA94D.toInt()),
    GROQ("GROQ", "RESEARCHER", 0xFFF87171.toInt()),
    KILO("KILO", "AI ANALYST", 0xFF9D6BFF.toInt()),
    HERMES("HERMES", "AI ASSISTANT", 0xFF14B8A6.toInt()),
    GENERIC("AGENT", "TEAM MEMBER", 0xFF94A3B8.toInt());

    companion object {
        fun of(agent: AgentProfile): Archetype {
            val n = agent.name.lowercase()
            return when {
                "gemini" in n -> GEMINI
                "devin" in n -> DEVIN
                "opencode" in n || "open code" in n || "open-code" in n -> OPENCODE
                "kilo" in n -> KILO
                "hermes" in n -> HERMES
                "groq" in n || "grok" in n -> GROQ
                else -> GENERIC
            }
        }
    }
}

enum class EventKind { INFO, ASSIGN, START, DONE, FAIL, BUILD, MSG, SYSTEM }

/** Ambient idle activity — visual only, picked while an agent is IDLE. */
enum class IdleAct { NONE, COFFEE, SLEEP, GAME, READ, STRETCH, CHAT, PHONE }

data class OfficeEvent(
    val time: Long,
    val agentId: Long,
    val agentName: String,
    val kind: EventKind,
    val text: String,
    val taskId: Long = 0,
)

data class OfficeAgent(
    val agent: AgentProfile,
    val archetype: Archetype,
    val status: OfficeStatus,
    val task: AgentTask?,
    /** Room id the agent belongs to (home room). */
    val homeRoom: String,
)

data class OfficeState(
    val agents: List<OfficeAgent>,
    val events: List<OfficeEvent>,   // newest first
    val tasks: List<AgentTask>,
    val projects: List<NexusProject> = emptyList(),
    val builds: List<BuildRecord> = emptyList(),
    val runningCount: Int,
    val doneCount: Int,
    val failCount: Int,
)

/** Map an agent's real DB status + current task to an OfficeStatus. */
fun deriveStatus(agent: AgentProfile, task: AgentTask?): OfficeStatus {
    if (!agent.enabled) return OfficeStatus.OFFLINE
    if (task != null) {
        return when (task.status) {
            "running" -> when {
                agent.role == "architect" -> OfficeStatus.PLANNING
                agent.role == "backend" || agent.role == "ui" -> OfficeStatus.CODING
                Archetype.of(agent) == Archetype.GROQ -> OfficeStatus.RESEARCHING
                else -> OfficeStatus.WORKING
            }
            "assigned", "pending" -> OfficeStatus.RECEIVING_TASK
            "waiting" -> OfficeStatus.WAITING_FOR_APPROVAL
            "reviewing" -> OfficeStatus.REVIEWING
            else -> OfficeStatus.IDLE
        }
    }
    return when (agent.status) {
        "working" -> OfficeStatus.WORKING
        "done" -> OfficeStatus.COMPLETED
        "failed" -> OfficeStatus.FAILED
        "cancelled" -> OfficeStatus.IDLE
        else -> OfficeStatus.IDLE
    }
}

/** Human-readable one-liner for the activity feed. */
fun describeEvent(agent: AgentProfile, task: AgentTask?, kind: EventKind): String = when (kind) {
    EventKind.ASSIGN -> "${agent.name} menerima tugas: ${task?.title ?: ""}"
    EventKind.START -> "${agent.name} mulai mengerjakan ${task?.title ?: ""}"
    EventKind.DONE -> "${agent.name} menyelesaikan ${task?.title ?: "task"}"
    EventKind.FAIL -> "${agent.name} gagal pada ${task?.title ?: "task"}"
    EventKind.BUILD -> ""
    else -> ""
}

/** Build conclusion → office event, or null when nothing noteworthy changed. */
fun buildEvent(b: BuildRecord, projectName: String): OfficeEvent? {
    if (b.status != "completed") return null
    val ok = b.conclusion == "success"
    val fail = b.conclusion == "failure"
    if (!ok && !fail) return null
    return OfficeEvent(
        time = b.updatedAt.takeIf { it > 0 } ?: b.createdAt,
        agentId = 0, agentName = "CI",
        kind = if (ok) EventKind.BUILD else EventKind.FAIL,
        text = "Build #${b.runNumber} ${projectName}: ${b.conclusion}",
    )
}
