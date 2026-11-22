## Active Branch Directive (`code-arena`): Tactile Arena UI Overhaul

This branch refactors the **presentation layer only** for 5-second clarity, guided by `blueprint/UI_CODE_ARENA_PLAN.md` and tracked across independent sessions in `PROGRESS_CODE_ARENA.md`. Use the `kmp-ui-craft` skill for all UI work on this branch.

### Hard Freeze Boundary
- **READ-ONLY (DO NOT MODIFY):** `engine/`, `ai/`, `data/`, `domain/`, Room entities/DAOs, `files/corpus/`, `files/capsules/`, `Kite.VM_VERSION` (`1`), `corpusVersion` (`5`), and telemetry event schemas/keys.
- **EDITABLE:** `presentation/`, `designsystem/`, `composeResources/values/strings.xml`, `composeResources/drawable/`, `shared/src/commonTest/.../presentation/`, and `shared/src/jvmTest/.../ui/`.
- **Stable Internal Symbols:** Keep existing Navigation 3 route classes, ViewModel classes, and `AttemptGrade` enum identifiers intact so DI, navigation, and non-UI tests require zero churn. Refactor only layout hierarchy, visual tokens, composable structure, and user-facing copy.

### Structural UI Laws & Banned Patterns
1. **70% Hero Stage:** On `BenchScreen`, the interactive workspace (`StructureBuilder` / `ReductionTheatre`, or active mode canvas) must command ~65–70% of the viewport.
2. **Unified Code + Input on Compact:** On phone portrait (`Compact`), NEVER separate Source Code and Input Builder into mutually exclusive `Source | Probe | Trace` tabs. Render a compact, 1-tap-expandable Code Plate (3–4 active lines + live `Buggy vs Expected` output pill) directly above the input workspace.
3. **Vertical Proximity Rail:** Render `ProximityGauge` as a slim vertical meter (`18–22.dp` wide) pinned to the left edge of the input workspace, rising `0% -> 100%` with checkpoint ticks and flashing `Signal` (`#FF5A36`) on divergence.
4. **3-Control Bottom Thumb Dock (Compact):** Keep the primary bottom dock to one calm row: `[Presets]` · `[Primary CTA: Test Input]` · `[Hint]`. Demote `Undo`/`Redo` to subtle inline builder header icons and move `Abandon`, `Replay`, `Shrink`, and `Share Proof` to overflow or post-solve Review.
5. **2-Column Asymmetric Desktop Arena (`Expanded`):** Left/center main stage (~62%) stacks the full Code Plate over the Vertical Rail + Input Workspace + inline Presets. Right column (~38%) holds a tabbed `Moves | Review | Replay | Proof` panel (adapting cleanly for Compare & Vote and Speed Test cases).
6. **Banned Patterns:** No nested cards inside cards; no decorative gradients/glows; max 1 filled primary CTA per screen; no 5–6 button horizontal toolbars on Compact; zero internal jargon in `strings.xml`.

### Independent Session Handoff Rule
- At the end of every phase, append a concise **Handoff Note** to `PROGRESS_CODE_ARENA.md` listing any newly created tokens, shared composables (with signatures), and semantic/label updates so the next fresh `/clear` session starts with zero ambiguity.

---
## Project Overview & Target Scope

- **Package**: `dev.counterproof.app` (refactored from `dev.counterproof.app` via `./scripts/refactor_package.sh --app-id dev.counterproof.app --app-name Counterproof`)
- **Targets (Strictly 2)**: **Android (`androidMain`)** and **JVM Desktop (`jvmMain`)**.
  - iOS (`iosMain`, `iosApp/`) and Web (`wasmJs`, `js`, `webMain`, `:webApp`, `Web/`) are removed in Epic 0.
  - Keep `commonMain` 100% free of `java.*` imports so all shared code remains pure multiplatform Kotlin.
- **Tech Stack (Authoritative in `MobileApp/gradle/libs.versions.toml` — do NOT downgrade)**:
  - Kotlin `2.4.10`, Compose Multiplatform `1.11.1`, AGP `9.3.1`, Gradle `9.7.1`
  - Navigation 3 `1.1.1` (`NavDisplay`, `Routes.kt`, `Navigator`)
  - Koin `4.2.2`, Room `3.0.1` (`androidx.room3.*`) + SQLite `2.7.0` (`BundledSQLiteDriver`)
  - DataStore `1.3.0-alpha10`, Ktor `3.5.2`, Spotless `8.10.0` + ktlint `1.8.0`
  - Koog `ai.koog:koog-agents:1.3.0`
  - Adaptive layouts `org.jetbrains.compose.material3.adaptive:adaptive:1.2.0`

## Repository Structure

```
MobileApp/
├── androidApp/              # Android Application entry point (.AppActivity, .AndroidApp)
├── desktopApp/              # JVM Desktop entry point (main.kt — Window, title, sizes, File menu)
├── shared/                  # Shared KMP library (androidMain + jvmMain sharing commonMain)
│   ├── src/commonMain/
│   │   ├── kotlin/dev/counterproof/app/
│   │   │   ├── engine/      # Pure Kotlin verification engine (Kite AST/VM, proximity, fuzzer, shrinker, slicer, distill, tunnel, Glicko-2, capsules, bots)
│   │   │   ├── ai/          # JetBrains Koog 1.3.0 agents, reflection-free SimpleTool classes, record/replay executors
│   │   │   ├── data/        # Room 3 entities/DAOs, DataStore preferences, repositories, corpus installer, telemetry
│   │   │   ├── domain/      # Plain immutable data classes (no @Serializable) & multi-repo use cases
│   │   │   ├── presentation/# AdaptiveRoot, Navigation 3 routes, theme, screens, ViewModels, 60fps Canvas components
│   │   │   ├── root/        # App.kt, AppConfiguration.kt, AppInitializer.kt, Di.kt
│   │   │   └── util/        # Platform.kt, EnginePlatform.kt, IncomingCapsuleBus.kt, AppUtil.kt
│   │   └── composeResources/# strings.xml, JetBrains Mono font + OFL.txt, files/{corpus,ghosts,agent_runs,capsules}/
│   ├── src/androidMain/     # EnginePlatform.android.kt, AppUtilImpl.kt, DatabaseProviderImpl (BundledSQLiteDriver)
│   ├── src/jvmMain/         # EnginePlatform.jvm.kt, AppUtilImpl.jvm.kt, DatabaseProviderImpl (under user.home, NOT tmpdir)
│   ├── src/commonTest/      # Fast unit tests for engine/, corpus/, ai/, data/, presentation/
│   ├── src/jvmTest/         # DAO tests, headless Compose UI tests (runComposeUiTest), BotCalibrationReport, GoldenHashWriter
│   └── src/androidHostTest/ # Robolectric host tests + PreviewScreenshotTest
├── designsystem/            # Reusable UI components library
└── scripts/                 # refactor_package.sh, generate_screen.sh, make_local.sh, generate_store_screenshots.sh
blueprint/                   # Modular technical specifications by Epic + API_SURFACE.md
PROGRESS_FEATURES.md         # Master checklist of Epics 0–14 at the git repository root
```

## Five-Layer Architecture & Strict Dependency Rules

1. **`engine/` (`dev/counterproof/app/engine/`)**:
   - Pure Kotlin only: imports **only** `kotlin.*`, `kotlinx.coroutines.*`, and `kotlinx.serialization.*`.
   - `@Serializable` is permitted here for AST/bytecode, probes, corpus manifests, and capsules.
   - **BANNED in `engine/`**: Compose, Koin, Room, DataStore, Ktor, `java.*`, wall-clock time, hash-ordered iteration, `kotlin.random.Random` (always use `engine/probe/Rng.kt`), and floating-point math inside the VM or trace hasher (`Double` is allowed *only* in `CurveFitter` and `Glicko2`).
   - `BenchEngine` is the single facade into `engine/` called by ViewModels, bots, and agent tools.
2. **`ai/` (`dev/counterproof/app/ai/`)**:
   - Imports `engine/` and Koog (`ai.koog:koog-agents:1.3.0`).
   - All tools extend `SimpleTool<Args>` with `@Serializable` `Args` and `typeToken<Args>()` (zero JVM reflection, no `@Tool` annotations).
   - Never leaks API keys to logs, telemetry, or capsules.
3. **`domain/` (`dev/counterproof/app/domain/`)**:
   - Plain immutable `data class` models (**no `@Serializable` annotations** in `domain/`).
   - No pass-through use cases: only create a use case when coordinating 2+ repositories with `engine/`.
4. **`data/` (`dev/counterproof/app/data/`)**:
   - Concrete repositories wrapping Room DAOs (`androidx.room3.*`) and `UserPreferences` (DataStore) via `BackgroundExecutor`.
   - Never wrap `backgroundExecutor.execute { ... }` in a redundant `try-catch` (it already catches and logs).
   - Structured Room columns store JSON strings via `kotlinx.serialization`; no Room TypeConverters or foreign keys (indices only).
5. **`presentation/` (`dev/counterproof/app/presentation/`)**:
   - Zero engine logic in ViewModels or Composables.
   - Reaches Koog only through `RunAgentUseCase` and Room only through repositories.
   - Every screen exposes two overloads: `XScreen(viewModel, ...)` and a pure `XScreen(uiState, onUiEvent, windowClass, ...)` for `@Preview` and headless UI tests.
   - Keep `AppConfiguration.PREMIUM_FEATURES_ENABLED = false` (no paywall, auth, or ads).

## Testing, Validation Gates & Guardrails

All Gradle commands run from `MobileApp/`. Use `-q` (`--quiet`) to keep Gradle status noise out of context:

### Scoped Validation Gates (Never run `build`, `check`, or `clean build`)
- **While iterating on a package (fast loop, ~3s)**:
  ```bash
  ./gradlew -q :shared:jvmTest --tests "dev.counterproof.app.engine.vm.*"
  ```
- **Before every commit (the 5 mandatory gates)**:
  ```bash
  ./gradlew -q spotlessApply
  ./gradlew -q :shared:jvmTest
  ./gradlew -q :shared:testAndroidHostTest
  ./gradlew -q :androidApp:assembleDebug
  ./gradlew -q :desktopApp:compileKotlin
  ```
  *(Note: If a `-q` test run fails without printing the assertion message, re-run only the failing test class without `-q`.)*
- **Store screenshots (Epic 13)**: `./scripts/generate_store_screenshots.sh`
- **Desktop distribution (Epic 14)**: `./gradlew -q :desktopApp:packageDistributionForCurrentOS`

### Guardrails
- **NEVER run `check`, `build`, or `clean build`.** They pull in every target and task unnecessarily.
- **Coroutines & Flows**: Inject dispatchers (never hardcode `Dispatchers.IO`). Use `kotlinx-coroutines-test` (`runTest`, `StandardTestDispatcher`). **No Turbine** — collect flows via `launch { flow.toList(emissions) }`.
- **`assembleDebug` succeeding IS the Android validation.** Do not loop on `adb` launch polling.
- **Run tasks (`:desktopApp:run`, `:androidApp:installDebug`) never exit.** Do not block a session waiting for them to return.
- **One Gradle invocation at a time.** Never run concurrent `./gradlew` processes in subagents; they contend on the daemon lock.
- **Tests run on JDK 21** (`tasks.withType<Test>` in `shared/build.gradle.kts`) while code compiles against JDK 17 (required because `filekit` ships Java 21 bytecode).
- **VM Semantics Rule**: Any change to Kite VM semantics or instruction costs MUST bump `Kite.VM_VERSION`, re-run `GoldenHashWriter`, and re-seal bundled capsules.

## Scaffolding Scripts & Agent Working Rules

- **Token & Context Efficiency**:
    - Before starting work, check `PROGRESS_FEATURES.md` at the git repo root (`../PROGRESS_FEATURES.md` when inside `MobileApp/`).
    - Read **ONLY** the specific `blueprint/<epic>.md` file relevant to the current Epic. Never read all blueprint files at once.
    - Read `blueprint/API_SURFACE.md` for signatures of already-built `engine/`, `data/`, and `domain/` classes instead of re-reading their source files.
    - At the end of each session, append newly created public class/method signatures to `blueprint/API_SURFACE.md` and tick completed items in `PROGRESS_FEATURES.md`.
- **Sequential Scaffolding (NEVER parallelize these scripts)**:
    - New screen: `./scripts/generate_screen.sh ScreenName` (from `MobileApp/`)
    - New Room entity/DAO/model: `./scripts/make_local.sh ModelName` (from `MobileApp/`)
    - Both scripts patch shared files (`Routes.kt`, `AppNavigation.kt`, `root/Di.kt`, `AppDatabase.kt`, `DatabaseModule.kt`) at insertion markers. Run them **one at a time, sequentially**.
    - Note for Linux/Windows Git Bash: if `sed -i ''` fails in `scripts/*.sh`, use `sed -i` without `''`.
- **Parallel Subagent File-Ownership Rule**:
    - When fanning out across disjoint files (e.g., multiple engine passes, brushes, or screens), each subagent may edit **only** files it exclusively owns.
    - Shared single-instance files (`Routes.kt`, `AppNavigation.kt`, `root/Di.kt`, `AppDatabase.kt`, `DatabaseModule.kt`, `composeResources/values/strings.xml`, `build.gradle.kts`) must be edited **only by the orchestrating agent**.

## Key Code & UI Conventions

- **`@Preview` annotation**: Always use `androidx.compose.ui.tooling.preview.Preview` (NEVER the deprecated `org.jetbrains.compose.ui.tooling.preview.Preview`).
- **`composeResources/values/strings.xml`**: Parsed as plain XML, NOT Android `aapt`. Do **not** backslash-escape apostrophes (`couldn't` or `couldn’t`, never `couldn\'t`). Only escape `&amp;` and `&lt;`.
- **60fps Canvas Rules**:
    - Draw with `Modifier.drawWithCache`; allocate zero objects inside draw lambdas.
    - Pass fast-changing values (`proximity: () -> Float`, `playhead: () -> Long`) as lambdas read only in the draw phase.
    - Attach `semantics` (`contentDescription`, `stateDescription`, `progressBarRangeInfo`) to every custom Canvas for headless UI tests and accessibility.
