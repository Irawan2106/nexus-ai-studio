# NEXUS AI Studio — agent notes

- Architecture (see `docs/architecture.md`): modular Gradle build. Versions live in
  `gradle/libs.versions.toml`; build config lives in `build-logic/` convention plugins
  (`nexus.android.application`, `nexus.android.library`) — modules only declare namespace
  + dependencies. Modules: `:app`, `:core:common` (UiState/BaseViewModel/DataResult/
  DispatcherProvider), `:core:designsystem` (theme/tokens). New feature = new
  `:feature:<name>` module; features never depend on each other or on `:app`.
- Kotlin + Jetpack Compose (BOM 2024.12.01), minSdk 26, targetSdk 35.
- Build ONLY via GitHub Actions (`.github/workflows/build.yml`); local builds impractical on device.
- Package: `com.nexus.studio`. Room DB `nexus.db`, secrets in EncryptedSharedPreferences (`nexus_secrets`).
- GitHub API client: `network/GitHub.kt` — token injected by OkHttp interceptor from `Settings`.
- Agent chat: OpenAI-compatible `POST {baseUrl}/chat/completions` (`AgentClient`).
- APK Factory templates: `factory/Template.kt` — generates real Gradle project + `build.yml` workflow.
- JsonNull-safe GitHub field reads: private `JsonObject.s(key)` in NexusViewModel.kt.
- Kotlin raw strings in Template.kt: escape `$` as `${'$'}` for shell vars in generated YAML.
- Verify APK: `gh run list` / `gh run download <id> -n nexus-apk`.
- V2: `agent_tasks` table + `tasks` nav route (Tasks.kt). Task execution is chat-based (OpenAI-compatible endpoints) — no real git/file isolation; `branch` field is metadata only. `runReadyTasks`/`autoPlan`/`launchTask` live in NexusViewModel. Agent roles: architect|ui|backend, `enabled` toggle, API keys stay in EncryptedSharedPreferences (`agent_key_<id>`).
- Dashboard (ui/Dashboard.kt) collects all Room Flows directly — keep it reactive, no fake stats.
- Task execution (`launchTask`/`runAgentTask` in NexusViewModel.kt): chat-based, but tasks with a `projectId`+repo get a `===FILE: path===…===END===` output contract — parsed by `parseFileBlocks` and committed via `commitRepoFile` (Contents API, fetches `sha` for updates). On agent failure, `pickFallbackAgent` retries with another enabled agent (same role first, max `MAX_FALLBACKS`=4). When all of a project's tasks complete, `maybeAutoBuild` auto-triggers a build once per session (`autoBuiltProjects`). `autoPlan(agentId, request, projectId)` binds generated tasks to a project. Auto-fix loop: `pollBuilds` detects a newly-failed build → `autoFixBuild` creates a priority-1 "Auto-fix build #N" task (status `running` so `runReadyTasks` can't double-pick it) with the job-log tail in the description → `launchTask` runs it (with agent fallback) → on success `rebuildAfterTask` triggers `triggerBuild`+`pollBuilds` again. Caps: `MAX_AUTO_FIX`=3 per project per session (`autoFixCount`, reset on success), `autoFixLaunched` dedupes by runId. Rebuild tasks skip `maybeAutoBuild` to avoid double-dispatch.

## Slice 5 — Communication Hub + Shared Memory (ACC'd, NOT started)

User approved slice 5 + will send slice 6 prompt; keep discussing first,
do NOT implement until user says go. Open decisions from discussion:
- Agent participation model in channels: @mention + task-channel auto
  (user to confirm), not all-members auto-reply.
- Old agent_messages: keep for Agents screen; optionally import as DM
  channels in hub (user to confirm).
- Memory approval: agent-proposed -> pending, user/system -> approved.
- Build order: 5A DB+hub UI+user->agent real send; 5B mediation +
  delivery states + events; 5C shared memory + retrieval; 5D office/
  observer wiring. Each slice separately acc'd & built.
- Reuse: AgentClient.sendChat transport, agent_events (eventType is
  free String), office_commands managerId as Gemini coordinator,
  agent_messages stays for Agents screen. New tables -> DB v6 additive.

## Office 4.2 — pending slice (user will send prompt)

Live: 40x72 portrait map, ObliqueArt 2.5D renderer, Kenney CC0 sprites
(app/src/main/assets/kenney_chars.png, 96px cells, 6 chars x 3 anim rows
x 4 dirs), walk anim + overlay cues, ambient env anims. Branch
feature/big-update.

TODO next slice (fix together when user sends prompt):
- Non-walk poses still use Kenney idle frame — need dedicated pose art
  or overlay system for work/think/talk/celebrate/fail (prompt 4.1 §3).
- Sit-at-desk: furniture is flat (top-down style) so y-sort can't fake
  "behind desk" — needs upright furniture sprites or accept standing.
- Per-agent accent identity (tint/ring) — 6 Kenney chars assigned per
  archetype but no per-agent color coding yet.
- Prompt 4.1 §12 still owes: close-up sprite screenshots, 4-dir walk
  frames capture, per-room verification shots.

## Feature backlog (user-requested ideas, NOT started)

- **PR review agent** — agent reads PR diff via GitHub API, posts review
  comments (bugs, style, missing tests), optional approve/merge.
- **Issue → Task pipeline** — turn GitHub issues into task board items,
  agent executes, opens PR back.
- **Release pipeline** — tag repo → auto build → GitHub Release +
  generated changelog.
- **Repo doctor** — scan repo for outdated deps, TODO/FIXME, test
  coverage gaps, security warnings → feed into task board.
- **Agent scheduler/cron** — recurring tasks (e.g. "check Dependabot
  every morning", "summarize last night's commits").
- **Multi-agent channel** — several agents debate/collaborate in one
  channel (overlaps slice 5 Communication Hub — pending user go).
- **Observer deep-dive** — live tool-call streaming, token usage,
  cost per agent on the Observer screen.
- **Home-screen widget** — office/agent status in omalauncher widget.
- **Tap-agent-to-chat** — talk to office agents directly from the map
  without opening the Agents screen.
- Slice 5 (Communication Hub + shared memory) still pending user go.
- **Real background tasks** — run agent tasks via foreground service +
  WorkManager so they survive app swipe-kill (currently die with the
  process). KeeperService exists; wire task execution into it.
- **Local LLM** — run a small model (llama.cpp / MLC) on-device for
  light tasks; keep API keys for heavy work. Offline-capable + cheaper.
- **Agent shows real work** — office sprites reflect actual task state:
  typing when writing code, red bug on monitor when debugging, progress
  bar over head during builds.
- **Realtime meetings** — summoned agents walk to the room, sit, and
  scroll real discussion bubbles (extend discussLines into a proper
  transcript view).
- **Day/night cycle** — room lighting follows time of day; agents go
  home earlier at night.
- **Smart notifications** — notify on task done / build failed, with
  action buttons (e.g. "auto-fix") straight from the notification.
- **Share APK from Factory** — install build artifacts via FileProvider
  without leaving the app.
- **Multi-device sync** — office state + settings sync across devices
  via a private GitHub repo.
- **Team mode** — multiple users share one office; each person's agents
  are visible together.
- **Agent marketplace** — share/import agent configs (prompt + endpoint)
  as templates others can use.
- **Project templates** — starter kits ("agent that can X") cloneable
  into new projects.
