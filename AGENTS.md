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
