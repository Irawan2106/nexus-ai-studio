# NEXUS AI Studio — agent notes

- Kotlin + Jetpack Compose (BOM 2024.12.01), minSdk 26, targetSdk 35.
- Build ONLY via GitHub Actions (`.github/workflows/build.yml`); local builds impractical on device.
- Package: `com.nexus.studio`. Room DB `nexus.db`, secrets in EncryptedSharedPreferences (`nexus_secrets`).
- GitHub API client: `network/GitHub.kt` — token injected by OkHttp interceptor from `Settings`.
- Agent chat: OpenAI-compatible `POST {baseUrl}/chat/completions` (`AgentClient`).
- APK Factory templates: `factory/Template.kt` — generates real Gradle project + `build.yml` workflow.
- JsonNull-safe GitHub field reads: private `JsonObject.s(key)` in NexusViewModel.kt.
- Kotlin raw strings in Template.kt: escape `$` as `${'$'}` for shell vars in generated YAML.
- Verify APK: `gh run list` / `gh run download <id> -n nexus-apk`.
