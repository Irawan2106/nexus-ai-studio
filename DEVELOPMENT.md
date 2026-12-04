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
- [ ] Stage 9: E2E test (requires GitHub PAT on device)
- [ ] Stage 10: APK artifact (GitHub Actions)

## Known limitations

- Agent "tasks" are single-turn chat calls to an OpenAI-compatible endpoint; no persistent agent
  process or cancellation of in-flight HTTP (cancel marks status only).
- GitHub token is required for Factory/Projects features; stored encrypted via EncryptedSharedPreferences.
- Build logs fetched per-job via `/actions/jobs/{id}/logs`; run-level zip logs not implemented.
- APK download extracts `app-debug.apk` from the `app-apk` artifact zip to
  `Android/data/com.nexus.studio/files/apks/`.
- Generated template projects are minimal (single-activity Compose or XML).

## Build

GitHub Actions `build` workflow compiles `assembleDebug` on ubuntu-latest and uploads
`nexus-apk` artifact. Download: repo → Actions → latest run → Artifacts.
