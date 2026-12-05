package com.nexus.studio.capability

import com.nexus.studio.data.AgentProfile

/** Capability verification state — never assumed, always sourced. */
enum class CapState { SUPPORTED, PARTIAL, UNSUPPORTED, UNKNOWN }

data class Capability(
    val name: String,
    val state: CapState,
    /** Where this verdict comes from — integration code path or config. */
    val source: String,
)

/**
 * Unified capability registry (Slice 3.5 §1). Verdicts are computed from the
 * REAL integration paths in this codebase — not from agent names:
 *
 *  - CHAT/STREAMING        → AgentClient.sendChat / sendChatStream (all agents)
 *  - FILE_GENERATION/EDIT  → ===FILE=== contract + commitRepoFile (needs repo)
 *  - REPOSITORY_ACCESS     → GitHubClient (needs GitHub token)
 *  - COMMAND/TERMINAL      → ExecBridge /v1/exec (needs exec token)
 *  - TEST_EXECUTION        → via approved exec only → PARTIAL when bridge on
 *  - BUILD_EXECUTION       → GitHub Actions dispatch+poll (needs token+repo)
 *  - TOOL_CALLING          → no tool-call API usage anywhere → UNSUPPORTED
 */
fun capabilitiesFor(
    agent: AgentProfile,
    hasGithubToken: Boolean,
    hasExecBridge: Boolean,
): List<Capability> {
    val chatReady = agent.enabled && agent.baseUrl.isNotBlank()
    return listOf(
        Capability("CHAT", if (chatReady) CapState.SUPPORTED else CapState.UNSUPPORTED,
            "AgentClient.sendChat — provider ${agent.baseUrl.ifBlank { "unset" }}"),
        Capability("STREAMING", if (chatReady) CapState.SUPPORTED else CapState.UNSUPPORTED,
            "AgentClient.sendChatStream (SSE, fallback ke sendChat)"),
        Capability("FILE_GENERATION", CapState.PARTIAL,
            "Kontrak ===FILE=== + commitRepoFile — butuh project dengan repo GitHub"),
        Capability("FILE_EDITING", CapState.PARTIAL,
            "commitRepoFile menimpa file via Contents API (sha-aware) — butuh repo"),
        Capability("REPOSITORY_ACCESS",
            if (hasGithubToken) CapState.SUPPORTED else CapState.UNSUPPORTED,
            if (hasGithubToken) "GitHubClient + PAT di Settings"
            else "GitHub token belum diset di Settings"),
        Capability("COMMAND_EXECUTION",
            if (hasExecBridge) CapState.SUPPORTED else CapState.UNSUPPORTED,
            if (hasExecBridge) "ExecBridge POST /v1/exec (approval wajib)"
            else "ExecBridge token belum diset — /v1/exec nonaktif"),
        Capability("TERMINAL_ACCESS",
            if (hasExecBridge) CapState.SUPPORTED else CapState.UNSUPPORTED,
            "Sama dengan COMMAND_EXECUTION — via bridge, bukan shell agent"),
        Capability("TEST_EXECUTION",
            if (hasExecBridge) CapState.PARTIAL else CapState.UNSUPPORTED,
            if (hasExecBridge) "Bisa via exec yang di-approve manual — tidak otomatis"
            else "Butuh ExecBridge"),
        Capability("BUILD_EXECUTION",
            if (hasGithubToken) CapState.SUPPORTED else CapState.UNSUPPORTED,
            if (hasGithubToken) "GitHub Actions dispatch + pollBuilds"
            else "Butuh GitHub token"),
        Capability("TOOL_CALLING", CapState.UNSUPPORTED,
            "AgentClient tidak memakai tool-calling API — chat completion saja"),
    )
}
