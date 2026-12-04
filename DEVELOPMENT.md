# NEXUS AI Studio — Development Log

## Stage status

- [x] Stage 1: Environment inspected (Arch ARM proot, gh CLI authed as Irawan2106)
- [x] Stage 2: Project structure created (Kotlin + Compose + Room + Retrofit)
- [x] Stage 3: UI + navigation (6 destinations: Home, Agents, Factory, Projects, Console, Settings)
- [x] Stage 4: Room DB — agents, messages, projects, builds
- [x] Stage 5: AI Agent management — CRUD + OpenAI-compatible chat via Retrofit
- [x] Stage 6: GitHub integration — PAT in EncryptedSharedPreferences, REST API for repos/contents/actions
- [x] Stage 7: APK Factory — project template generator + GitHub repo scaffold + workflow dispatch
- [x] Stage 8: Build monitoring — run polling, job logs fetch, artifact zip → APK extract to app files dir
- [x] Stage 9: API contract verified against live GitHub (`gh api`): contents array/object
  shape, `workflow_run.id` on artifacts, `created_at`/`event` on runs — all match client code.
  Full on-device E2E still needs a GitHub PAT entered in Settings.
- [x] Stage 10: APK artifact — GitHub Actions `nexus-apk`, delivered to /sdcard/Download.
      v1.1 adds adaptive launcher icon + versionCode 2.

## Audit fixes (v1.1)

- `downloadApk` now matches the `app-apk` artifact to the specific workflow run
  (`workflow_run.id == build.runId`) — previously picked any artifact with that name.
- `repoFullName` returns "" when repo is unset; trigger/files/install buttons disable correctly.
- `triggerBuild` matches the dispatched run by `created_at` + `workflow_dispatch` event
  (retries 6×5s) instead of grabbing the latest run blindly.
- `pollBuilds` capped at 240 iterations (~40 min) instead of polling forever.
- Agent cancel now really cancels the in-flight HTTP job (`agentJobs` map); one active
  task per agent; stale "working" statuses reset to "failed" on app start.
- Agent API keys moved out of Room into EncryptedSharedPreferences (`agent_key_<id>`);
  edit form keeps the stored key when the field is left blank. Field uses password mask.
- Agent delete button added (edit dialog). Project rename/delete UI added; delete cascades builds.
- Repo file browser added (GitHub Contents API): browse dirs, view text files (base64, 60 KB cap).
- Downloaded APKs can be installed directly via FileProvider (`Install` button on build card).
- Package ID validated before repo creation; agent baseUrl auto-prepends `https://`.
- Dashboard "Recent activity" shows project names instead of raw IDs.

## Known limitations

- Agent "tasks" are single-turn chat calls to an OpenAI-compatible endpoint; no persistent agent
  process. Cancel aborts the HTTP request and marks status cancelled.
- GitHub token is required for Factory/Projects features; stored encrypted via EncryptedSharedPreferences.
- Build logs fetched per-job via `/actions/jobs/{id}/logs`; run-level zip logs not implemented.
- APK download extracts the `.apk` entry from the `app-apk` artifact zip to
  `Android/data/com.nexus.studio/files/apks/`; install via FileProvider intent.
- Generated template projects are minimal (single-activity Compose or XML).
- Room `agents.apiKey` column is legacy/unused — real keys live in encrypted prefs.

## Build

GitHub Actions `build` workflow compiles `assembleDebug` on ubuntu-latest and uploads
`nexus-apk` artifact. Download: repo → Actions → latest run → Artifacts.

## V2 — Dashboard + Multi-Agent Orchestration (v1.2)

- **Dashboard rewrite**: greeting + GitHub status indicator, stat cards (projects/agents/running tasks/OK builds), quick actions, sections for active agents, open tasks, recent projects, recent builds. All data from Room Flows — reactive, no hardcoded stats. Empty states with CTAs.
- **Agent roles**: `AgentProfile.role` (architect|ui|backend|custom) + `enabled` flag. Role presets auto-fill system prompts in the agent form.
- **Task board**: new `agent_tasks` table + `TasksScreen` (route `tasks`). Statuses: pending/assigned/running/waiting/reviewing/completed/failed/cancelled; priority 1-3; `dependsOn` comma-separated task ids; branch name metadata; progress 0-100; result stored on completion.
- **Orchestration engine** (NexusViewModel): `addTask`/`deleteTask`, `runReadyTasks(maxParallel=3)` — dispatches tasks whose deps are completed, up to concurrency cap, assigns enabled non-working agents; `autoPlan(agentId, request)` — asks architect-role agent for a JSON task array, parses it, creates tasks, wires `dependsOn` by index.
- **Honest limitation**: execution is chat-based via OpenAI-compatible endpoints — agents return text, there is no file/git isolation or merge. Branch/worktree isolation requires a real agent runtime (e.g. Devin API or a local executor) which does not exist yet.
- **APK download fix**: artifact resolution retried 3× with backoff; zip streaming retried 3×; partial files deleted on failure; APK verified (>100KB + PK magic); error message includes retry hint + GitHub fallback; OkHttp readTimeout raised to 120s for artifact zips.
- **Build concurrency**: generated factory workflow now includes a `concurrency` group per ref (no duplicate builds); app itself tracks builds independently per project.
- DB version 2 via `AutoMigration(1,2)` adding `role`/`enabled` columns and `agent_tasks` table.
