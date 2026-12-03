# Counterproof

**Every coding tool asks you to fix code. Counterproof asks you to break it.**

Counterproof is a verification bench for Desktop and Android. You build an input, run it through competing
implementations on a deterministic VM, find the smallest input where they disagree, and save the result as a proof that
re-runs offline on any device.

![Kotlin Multiplatform](https://img.shields.io/badge/Kotlin_Multiplatform-2.4.10-7F52FF?logo=kotlin&logoColor=white)
![Compose Multiplatform](https://img.shields.io/badge/Compose_Multiplatform-1.11.1-4285F4?logo=jetpackcompose&logoColor=white)
![JetBrains Koog](https://img.shields.io/badge/JetBrains_Koog-1.3.0-000000?logo=jetbrains&logoColor=white)
![Platforms](https://img.shields.io/badge/Platforms-Desktop_(JVM)_%2B_Android-3DDC84)
![License](https://img.shields.io/badge/License-MIT-lightgrey)

<!-- TODO: REPLACE_YOUTUBE_URL — replace the link target below with the YouTube video URL -->
[![Counterproof demo video (4:07). Click to watch on YouTube](docs/media/demo-thumbnail.png)](REPLACE_YOUTUBE_URL)

**▶ 4:07 demo on YouTube.** Subtitles in English plus five European languages (Deutsch, Polski, Čeština, Română,
Español), with clickable chapters.

<details>
<summary>Video chapters</summary>

| Time | Chapter |
| --- | --- |
| 0:00 | Intro & Hook |
| 0:20 | Desktop & Android Reveal + Two-Server Load Balancing (Greedy Counterexample) |
| 0:48 | Find the Bug Live on Kite VM |
| 1:20 | Auto-Shrink, Forensic Trace, Root Cause & What-If |
| 1:54 | Compare & Vote + kotlin.test Suite Export |
| 2:13 | Android Stress Test (Quicksort Complexity Sweep) |
| 2:32 | Version History & Local Android Bot Match |
| 2:43 | Verifiable JetBrains Koog AI Lab |
| 3:10 | Offline .cproof Transfer (Android → Desktop) |
| 3:31 | 98.2% Shared Kotlin & Coding Conventions |
| 3:54 | Visual Field Guide, Spotlight Tours & Outro |

</details>

---

## What Counterproof is (60-second overview)

Every puzzle runs on **Kite VM**, a bytecode interpreter written in pure Kotlin in `shared/commonMain`. It has no
floating point, no wall clock and no hash-ordered iteration, so the same input yields the same step count and trace hash
on Desktop and on Android. Puzzles run fully offline. The network is only used for live AI runs.

| Mode | What you do | What the engine does |
| --- | --- | --- |
| **Find the Bug + Auto-Shrink** | Edit the input with faders and pattern chips until the buggy code and the expected code disagree. | A hot-and-cold bar ("Warmer… Close! · Checkpoint 2 of 2 · 85%") tracks branch coverage toward the fault. Once the outputs split, Auto-Shrink cuts the input down to a minimal counterexample (`✓ Minimal`). |
| **Forensic Trace, Root Cause & What-If** | Open **Trace** to see both lanes step by step. | **Root Cause** runs a backward causal slice from the mismatch and highlights only the lines that fed the wrong value. **What-If** forks the run mid-execution with one variable changed and shows whether the outcome flips. |
| **Compare & Vote + `kotlin.test` Export** | Vote on inputs where several implementations disagree. No reference answer is given. | Oracle-free differential fuzzing (≈10k runs/s on desktop) finds the disagreements. Export then picks a minimal set of witnesses that covers every check and writes a ready-to-run `kotlin.test` file. |
| **Stress Test, Version History & Local Bots** | Sweep input patterns against a step budget, separate code revisions, or race a bot. | A log-log sweep of deterministic VM step counts fits the complexity (e.g. `~n^2, above n log n`). Version History asks for an input that tells each pair of revisions apart. Local bots play on the same VM, with Glicko-2 ratings. |
| **Hash-Verified JetBrains Koog AI Lab** | Run or replay three Koog agents: **Bug Hunter**, **Explainer** and **Puzzle Creator**. | Bundled runs replay 100% offline. Every recorded tool result is re-executed on your local VM and checked by trace hash (e.g. `✓ 17 of 17 tool results reproduced`). Live runs work with no setup through the hosted **Counterproof Server**, and no API key is needed. |
| **Offline `.cproof` Portability** | **Save Proof** on a solved puzzle, then share the `cp1.` token or `.cproof` file. | The receiving device re-runs the proof locally before keeping it. It shows `✓ Verified Offline on This Device`, the step count and a deterministic **SealGlyph** derived from the trace. It works in airplane mode on Desktop and Android. |

## Screenshots

**Desktop (JVM)**

| | |
| --- | --- |
| ![Two-Server Load Balancing solved: Buggy 9 vs Expected 8, Auto-Shrink ✓ Minimal](docs/media/desktop-solve.png) | ![Trace with Root Cause slice and a What-If lane that flips the outcome](docs/media/desktop-trace.png) |
| **Find the Bug.** `[2, 3, 3, 4, 4]` splits Buggy `9` from Expected `8`, and Auto-Shrink marks it `✓ Minimal`. | **Trace.** The Root Cause slice is in violet, and the What-If fork `pos = 2 at step 14` changes the outcome. |
| ![Compare & Vote on Merge intervals with 184,320 fuzzed runs and 24 open disagreements](docs/media/desktop-compare-vote.png) | ![Koog Explainer agent with 17 of 17 tool results reproduced](docs/media/desktop-ai-lab.png) |
| **Compare & Vote.** 184,320 fuzzed runs, 24 disagreements to vote on, and `Export kotlin.test Suite`. | **AI Lab.** A Koog Explainer run in Verified Replay, with `✓ 17 of 17 tool results reproduced`. |

**Android**

| Stress Test | Proof Card |
| --- | --- |
| <img src="docs/media/android-stress.png" alt="Android Stress Test: Quicksort sorted input exceeds the n log n budget at n = 64" width="320"> | <img src="docs/media/android-proof.png" alt="Android Proof Card verified offline in airplane mode" width="320"> |
| Quicksort on sorted input breaks the `64·n log n` budget at `n = 64` (fitted `~n^2`). | `✓ Verified Offline on This Device` in airplane mode, with SealGlyph and `cproof · DC88-CC5D-EC6A-7028`. |

## 2-minute try-it script for judges

No account, API key or network is needed for steps 1–4. Use the Desktop app (Android works the same way).

1. **Find the Bug.** In **Puzzles**, open **Two-Server Load Balancing**. Drag the faders (use **+ Add** for a fifth job)
   to `[2, 3, 3, 4, 4]`. Each release runs the input. Watch **Buggy: 9** split from **Expected: 8**, with
   `Auto-Shrink … ✓ Minimal`. Then open **Trace** (`Ctrl+J`).
2. **Shrink, Root Cause, What-If.** Open **Cover the Span by Longest Bar**. Tap **Chain overlap**, then stretch the first
   bar until Buggy and Expected disagree. Auto-Shrink starts on its own and reduces 6 bars to 3. Open **Trace**, toggle
   **Root Cause**, then tap a scalar in **Variables** (e.g. `pos`) and change its value. The What-If lane shows whether
   the outcome flips.
3. **AI Lab replay.** Open **AI Lab** and open the bundled **Explainer** run (*First occurrence in a sorted array*).
   Click **Replay** and watch `✓ 17 of 17 tool results reproduced` on your local VM by trace hash. No API key or network
   is used. Then click an evidence chip (e.g. **Step 3 · line 4**) to jump straight into Trace.
4. **Offline proof.** On any solved puzzle, tap **Save Proof**, then **Share Token** to get the `cp1.` token. Go to
   **Progress → + Import Proof** (`Ctrl+O`), paste the token and press **Verify**. You should see
   `✓ Verified Offline on This Device`.
5. **Built-in help.** The `?` button in the side rail (**How It Works**) opens **How Counterproof Works**, a 16-page
   Field Guide. It includes 17 interactive
   Spotlight Tours (**Tour This Page**) that walk through each screen in place.

## Quick install & run

### Prebuilt releases

<!-- TODO: REPLACE_RELEASES_URL — replace the link target below with the GitHub Releases URL -->
Download from **[Releases](REPLACE_RELEASES_URL)**:

| Platform | File | Notes |
| --- | --- | --- |
| Windows | `.msi` | Run the installer. |
| macOS | `.dmg` | Ad-hoc signed builds are blocked by Gatekeeper. After copying the app to Applications, run `xattr -cr /Applications/Counterproof.app`. You can also run from source with `./gradlew :desktopApp:run`. |
| Android | `.apk` | Allow installs from unknown sources, then open the APK. |

### Build & run from source

**Prerequisites**

- **JDK 17+** to run Gradle. All modules compile with `jvmToolchain(17)`. Tests run on a JDK 21 launcher, which the
  foojay toolchain resolver downloads automatically.
- **Android SDK** (Android target only). Copy `MobileApp/local.properties.example` to `MobileApp/local.properties` and
  set `sdk.dir`. Other keys in that file are optional.

All commands run from `MobileApp/`:

```bash
cd MobileApp

./gradlew :desktopApp:run            # launch the Desktop (JVM) app
./gradlew :androidApp:installDebug   # install on a connected Android device or emulator
./gradlew :shared:jvmTest            # run the shared test suite on the JVM
```

**AI Lab needs no setup.** The default provider is the hosted **Counterproof Server**, a managed Gemini proxy
(`contest-proxy/`) that needs no API key. Shared usage limits apply. To use your own key, go to **Settings → AI
provider** and pick OpenAI, Anthropic, Google Gemini or OpenRouter, or a local Ollama model on Desktop. Bundled runs
always replay offline.

## Kotlin Multiplatform architecture & verified code sharing

```
┌───────────────────────────── shared/commonMain (pure Kotlin) ─────────────────────────────┐
│  engine/        Kite VM · Auto-Shrinker · Causal Slicer · Fuzzer · Distiller · Glicko-2  │
│                 .cproof protocol (capsules + SealGlyph) · local bots                       │
│  ai/            3 JetBrains Koog agents · reflection-free SimpleTools · record/replay      │
│  data/ domain/  Room 3 + DataStore repositories · immutable models                         │
│  presentation/  Compose Multiplatform UI · Navigation 3 · adaptive layouts · Canvas       │
└───────────────────────────────────────────────────────────────────────────────────────────┘
        │                          │                                   │
  desktopApp/               androidApp/ + shared/androidMain      shared/jvmMain
  Window, menus, entry      Activity, Application, DB driver     DB, prefs, audio & OS adapters
```

`engine/` imports only `kotlin.*`, `kotlinx.coroutines.*` and `kotlinx.serialization.*`. The platform modules are thin
adapters. Everything a user sees or verifies is the same Kotlin code on both targets.

### Lines of code

Physical lines in hand-written `.kt` files, measured on `main` at `7fb8208`. Build outputs, generated code, test source
sets and `build-logic/` are excluded.

**Core app & shared module (4 source sets, 76,554 lines)**

| Source set | Lines | Share | Role |
| --- | ---: | ---: | --- |
| `shared/commonMain` | **75,200** | **98.2%** | Engine, AI agents, data, UI |
| `desktopApp` | 614 | 0.8% | Desktop entry point, window, menus |
| `androidApp` + `shared/androidMain` | 504 | 0.7% | Android entry point + platform adapters (125 + 379) |
| `shared/jvmMain` | 236 | 0.3% | DB, prefs, audio & OS adapters |
| **Total** | **76,554** | **100%** | |

**Whole repository (7 Gradle modules).** Including `:designsystem` and the `:libs:subscription` modules inherited from
the starter kit, there are **85,139** hand-written `.kt` lines, and **97.0%** of them are in `commonMain` source sets.

<details>
<summary>Reproduce these numbers</summary>

Run inside `MobileApp/`:

```bash
for d in shared/src/commonMain desktopApp/src "shared/src/androidMain androidApp/src" shared/src/jvmMain; do
  echo "$d: $(find $d -name '*.kt' -not -path '*/build/*' -exec cat {} + | wc -l)"
done
```

PowerShell:

```powershell
'shared/src/commonMain','desktopApp/src','shared/src/androidMain','androidApp/src','shared/src/jvmMain' | % { "{0}: {1}" -f $_, @(Get-ChildItem $_ -Recurse -Filter *.kt | ? FullName -notmatch '\\build\\' | Get-Content).Count }
```

Expected output (bash): `75200`, `614`, `504`, `236`.

</details>

## Kotlin coding conventions & quality gates

- Follows the [official Kotlin coding conventions](https://kotlinlang.org/docs/coding-conventions.html): naming, KDoc
  and trailing commas.
- **Spotless + ktlint** format and lint every Kotlin source and Gradle KTS file. Rule overrides are listed in
  `MobileApp/build.gradle.kts`.
- **Pure-Kotlin, immutable models.** Domain and geometry types are plain data classes and objects that are unit-tested
  without UI. One example is
  [`CounterproofMarkGeometry.kt`](MobileApp/shared/src/commonMain/kotlin/dev/counterproof/app/presentation/components/brand/CounterproofMarkGeometry.kt),
  covered by `CounterproofMarkGeometryTest`.
- **CI.** [`pr_checks.yml`](.github/workflows/pr_checks.yml) runs `spotlessCheck`, `:shared:jvmTest`,
  `:shared:testAndroidHostTest`, `:androidApp:assembleDebug` and `:desktopApp:compileKotlin` on every pull request.

To verify locally:

```bash
cd MobileApp
./gradlew spotlessCheck :shared:jvmTest
```

## Project structure

```
MobileApp/
├── shared/            # KMP library: commonMain (engine, ai, data, domain, presentation) + androidMain + jvmMain
├── desktopApp/        # JVM Desktop entry point (Compose window, menus, packaging: .msi / .dmg / .deb)
├── androidApp/        # Android application entry point
├── designsystem/      # Reusable Compose UI components
├── libs/subscription/ # Starter-kit subscription modules (inactive: no paywall, no ads)
└── scripts/           # Scaffolding and store-screenshot scripts
contest-proxy/         # Counterproof Server: Cloudflare Worker relaying Gemini calls (no client API key)
docs/media/            # README screenshots and video thumbnail
.github/workflows/     # PR quality gates
```

## License & acknowledgments

Released under the [MIT License](LICENSE).

- Built on the **Koko KMP Contest Starter Kit** from the Kotlin Foundation. The starter kit's MIT copyright notices are
  kept in [`LICENSE`](LICENSE).
- AI agents use **[JetBrains Koog](https://github.com/JetBrains/koog)**. UI uses **Compose Multiplatform**, and storage
  uses **Room 3** and **DataStore**.
- Code is set in **JetBrains Mono** (SIL Open Font License, bundled with `OFL.txt`).
