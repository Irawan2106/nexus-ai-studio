# Architecture — NEXUS AI Studio

Status: foundation in place (2026-12-05). This document is the contract for how the
app grows; update it before changing the rules below.

## Goals

- Keep the app buildable by many small, independent Gradle modules so a change in one
  feature cannot break another by accident.
- One place for build configuration, versions, design tokens and UI state primitives.
- A clear dependency direction, so long-term features can be added (and deleted)
  without touching unrelated code.
- Pay down the current `NexusViewModel` monolith incrementally — no big-bang rewrite.

## Module layout

```
:app                     entry point: Application, MainActivity, navigation graph, DI wiring
:core:common             UDF/arch primitives (no UI, no Android resources)
:core:designsystem       theme, colors, typography, reusable composables
:core:model       (next) pure Kotlin models/enums, no Android dependencies
:core:data        (next) Room, DataStore, settings, repositories
:core:network     (next) Retrofit/OkHttp clients (GitHub, agent endpoints)
:feature:<name>   (next) one screen/flow per module: dashboard, agents, tasks, ...
```

Dependency direction is strictly one-way:

```
:app ──► :feature:* ──► :core:data ──► :core:model
  │           │              │              ▲
  └───────────┴──► :core:designsystem      │
              └──► :core:common ───────────┘
```

Rules:

1. `:app` may depend on anything; **nothing may depend on `:app`**.
2. Feature modules must not depend on each other. Shared code moves down to a `:core:*`
   module instead.
3. `:core:common` stays UI-free and Android-resource-free (coroutines + lifecycle only).
4. `:core:designsystem` owns all colours, typography and shared composables. It never
   knows about business models.
5. Data/network types stay out of UI modules; expose domain models and `DataResult`.

## Build logic and versions

- `gradle/libs.versions.toml` is the single source of truth for plugins and dependencies.
- `build-logic/` is an included Gradle build with convention plugins:

  | Plugin | Applies | Sets |
  |---|---|---|
  | `nexus.android.application` | AGP application + Kotlin Android | compileSdk 35, minSdk 26, targetSdk 35, Java/Kotlin 17 |
  | `nexus.android.library` | AGP library + Kotlin Android | compileSdk 35, minSdk 26, Java/Kotlin 17 |

  A module build file therefore only contains its namespace and dependencies.

### Adding a module

```kotlin
// settings.gradle.kts
include(":feature:dashboard")
```

```kotlin
// feature/dashboard/build.gradle.kts
plugins {
    alias(libs.plugins.nexus.android.library)
    alias(libs.plugins.kotlin.compose)   // only if the module has UI
}

android {
    namespace = "com.nexus.studio.feature.dashboard"
    buildFeatures { compose = true }
}

dependencies {
    implementation(project(":core:common"))
    implementation(project(":core:designsystem"))
}
```

Then add one line to `settings.gradle.kts` and open a PR. CI builds every module, so a
new module is validated automatically.

## UI architecture (MVVM + UDF)

Every feature follows the same shape:

- `FooUiState` — immutable `data class` (or a `UiState<T>` from `:core:common`).
- `FooIntent` — sealed interface of user actions.
- `FooViewModel : BaseViewModel<FooUiState, FooIntent>` — reduces intents into state,
  emits one-shot `UiEffect`s, never exposes mutable state.
- `FooScreen` — stateless composable that takes state + `onIntent`; previewable.
- `FooRoute` — collects `state`/`effects`, wires the ViewModel.

`BaseViewModel`, `UiState`, `DataResult` and `DispatcherProvider` live in
`:core:common`; do not redefine them per feature.

Repositories return `DataResult<T>` and are injected via constructor (manual wiring in
`:app`, or Hilt later — the constructor contracts do not change).

## Testing strategy

- Unit-test ViewModels on `StandardTestDispatcher` with fake repositories; assert state
  transitions and effects.
- Test repositories against in-memory Room / MockWebServer.
- Compose UI tests live in the feature module that owns the screen.

## Migration roadmap (from the current single module)

1. **Foundation (done)** — version catalog, convention plugins, `:core:common`,
   `:core:designsystem` (theme moved out of `:app`).
2. **Data layer** — extract Room entities/DAOs into `:core:model` + `:core:data`;
   move `Settings` and repository logic out of `NexusViewModel`.
3. **Feature split** — move one screen at a time to `:feature:<name>`; each gets its own
   ViewModel slice. Start with a leaf screen (Settings, Console), finish with Dashboard.
4. **Office** — `:feature:office` once it no longer reaches into `NexusViewModel`.
5. Delete the leftover pieces of `NexusViewModel`; `:app` keeps only navigation, DI and
   application-level services (`KeeperService`).

Each step must keep `gradle assembleDebug` green; do not mix a migration step with a
behaviour change.
