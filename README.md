# Counterproof

**Every coding tool asks you to fix code. Counterproof asks you to break it.**

Build an input, run it through competing implementations on a deterministic Kotlin VM, shrink it to the smallest input
where they disagree, and seal that as a proof that re-runs offline on Desktop and Android.

**[▶ Demo Video](https://www.youtube.com/watch?v=6sIKzs7ZucA)** · **[Download v1.0.0](https://github.com/1BRG/counterproof/releases/tag/v1.0.0)** · **[2-minute judge walkthrough](#2-minute-judge-walkthrough)** · **[Quick install & run](#quick-install--run)** · **[KMP architecture](#kotlin-multiplatform-architecture--verified-sharing)**

![Kotlin Multiplatform](https://img.shields.io/badge/Kotlin_Multiplatform-2.4.10-7F52FF?logo=kotlin&logoColor=white)
![Compose Multiplatform](https://img.shields.io/badge/Compose_Multiplatform-1.11.1-4285F4?logo=jetpackcompose&logoColor=white)
![JetBrains Koog](https://img.shields.io/badge/JetBrains_Koog-1.3.0-000000?logo=jetbrains&logoColor=white)
![Platforms](https://img.shields.io/badge/Platforms-Desktop_(JVM)_%2B_Android-3DDC84)
![License](https://img.shields.io/badge/License-MIT-lightgrey)

[![Counterproof demo video (4:07). Click to watch on YouTube](docs/media/demo-thumbnail.png)](https://www.youtube.com/watch?v=6sIKzs7ZucA)

▶ **[Watch the 4-minute Demo Video on YouTube](https://www.youtube.com/watch?v=6sIKzs7ZucA)** (1080p60 · 6 subtitle languages)

**▶ 4:07 demo** with subtitles in English, Deutsch, Polski, Čeština, Română and Español.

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

## Visual tour

### 1 · Tactile input builders & Auto-Shrink

Drag faders, stretch interval bars, wire graphs or step through code revisions until Buggy and Expected split. Auto-Shrink
then cuts the input down to a counterexample marked `✓ Minimal`.

![Four input builders: array faders, interval bars, graph canvas and version history, each showing a minimal counterexample](docs/media/promo-builders-collage.png)

### 2 · Forensic trace, Root Cause & What-If

A backward causal slice highlights only the lines that fed the wrong value. What-If forks the run mid-execution with one
variable changed and shows whether the outcome flips.

![Trace view with the violet Root Cause slice, Buggy and Expected lanes, and a What-If lane that flips the result from 3 to 2](docs/media/promo-forensic-trace.png)

### 3 · Oracle-free fuzzing & hash-verified Koog AI Lab

Compare & Vote fuzzes implementations against each other with no reference answer, then distills a minimal `kotlin.test`
suite. In AI Lab, every tool result an agent recorded is re-run on your local VM and checked by trace hash.

![Left: 184,320 fuzzed runs distilled into a 2-test kotlin.test file. Right: Koog agent strategy graph with 17 of 17 tool results reproduced](docs/media/promo-fuzz-and-ai.png)

### 4 · Native Android: stress sweeps, local bots & airplane-mode `.cproof`

The full engine runs on the phone: log-log complexity sweeps, Glicko-2 rated bot matches, and proofs verified offline in
airplane mode.

![Three Android phones: Quicksort log-log stress sweep, airplane-mode Proof Card with SealGlyph, and a won bot match](docs/media/promo-android-trio.png)

## 2-minute judge walkthrough

Steps 1–4 run 100% offline, with no account or API key. Desktop shown; Android works the same way.

1. **Find the Bug.** In **Puzzles**, open **Two-Server Load Balancing** and drag the faders to `[2, 3, 3, 4, 4]` (use
   **+ Add** for the fifth job). **Buggy: 9** splits from **Expected: 8** and Auto-Shrink reports `✓ Minimal`.
2. **Root Cause & What-If.** Open **Cover the Span by Longest Bar**, tap **Chain overlap** and stretch the first bar until
   the outputs disagree. Auto-Shrink takes 6 bars to 3. Open **Trace** (`Ctrl+J`), toggle **Root Cause**, then edit a
   variable such as `pos` to fork a What-If lane.
3. **AI Lab replay.** In **AI Lab**, open the bundled **Explainer** run and click **Replay**:
   `✓ 17 of 17 tool results reproduced`. Click an evidence chip such as **Step 3 · line 4** to jump into the trace.
4. **Offline proof.** On a solved puzzle, tap **Save Proof → Share Token**. Paste the `cp1.` token into **Progress →
   Import Proof** (`Ctrl+O`) and press **Verify**: `✓ Verified Offline on This Device`.
5. **Built-in help.** The `?` in the side rail opens a 16-page Field Guide, and **Tour This Page** starts any of 17
   Spotlight Tours.

## Quick install & run

Download from **[Releases](https://github.com/1BRG/counterproof/releases/tag/v1.0.0)**:

| Platform | File | Notes |
| --- | --- | --- |
| Windows | `.msi` | Run the installer. |
| macOS (Apple Silicon) | `.dmg` | Ad-hoc signed: after copying to Applications, run `xattr -cr /Applications/Counterproof.app`. |
| Android | `.apk` | Allow installs from unknown sources, then open the APK. |

**Build from source.** Needs **JDK 17+** (tests run on JDK 21, fetched automatically). Because `:shared` also
configures an Android target, every source build (Desktop and tests included) needs the Android SDK: set `ANDROID_HOME`, or copy
`MobileApp/local.properties.example` to `MobileApp/local.properties` and set `sdk.dir`. The prebuilt `.msi` / `.dmg`
installers have no prerequisites.

```bash
cd MobileApp
./gradlew :desktopApp:run            # Desktop (JVM)
./gradlew :androidApp:installDebug   # Android device or emulator
./gradlew :shared:jvmTest            # shared test suite
```

Live AI runs work out of the box through the hosted **Counterproof Server** (`contest-proxy/`): no API key, shared usage
limits. Bundled runs always replay offline.

<details>
<summary>Bring your own key or a local Ollama model</summary>

Go to **Settings → AI provider** and pick OpenAI, Anthropic, Google Gemini or OpenRouter, then paste your key. On
Desktop you can also point it at a local **Ollama** model. Keys are never written to logs, telemetry or `.cproof` files.

</details>

## Kotlin Multiplatform architecture & verified sharing

![98.2% Shared Kotlin architecture](docs/media/promo-kmp-architecture.png)

Physical lines in hand-written `.kt` files on `main` at `036a286` (tests, generated code and build outputs excluded):

| Source set | Lines | Share |
| --- | ---: | ---: |
| `shared/commonMain` | **75,543** | **98.2%** |
| `desktopApp` | 614 | 0.8% |
| `androidApp` + `shared/androidMain` | 504 | 0.7% |
| `shared/jvmMain` | 236 | 0.3% |

Total: **76,897** lines. Across all 7 Gradle modules (including the starter kit's `:designsystem` and
`:libs:subscription`), **97.0%** of **85,482** lines live in `commonMain`.

<details>
<summary>Reproduce these numbers</summary>

Run inside `MobileApp/`:

```bash
for d in shared/src/commonMain desktopApp/src "shared/src/androidMain androidApp/src" shared/src/jvmMain; do
  echo "$d: $(find $d -name '*.kt' -not -path '*/build/*' -exec cat {} + | wc -l)"
done
```

```powershell
'shared/src/commonMain','desktopApp/src','shared/src/androidMain','androidApp/src','shared/src/jvmMain' | % { "{0}: {1}" -f $_, @(Get-ChildItem $_ -Recurse -Filter *.kt | ? FullName -notmatch '\\build\\' | Get-Content).Count }
```

Expected (bash): `75543`, `614`, `504`, `236`.

</details>

<details>
<summary>Project structure</summary>

```
MobileApp/
├── shared/            # commonMain (engine, ai, data, domain, presentation) + androidMain + jvmMain
├── desktopApp/        # JVM Desktop entry point (.msi / .dmg / .deb packaging)
├── androidApp/        # Android application entry point
├── designsystem/      # Reusable Compose UI components
├── libs/subscription/ # Starter-kit modules (inactive: no paywall, no ads)
└── scripts/           # Scaffolding and store-screenshot scripts
contest-proxy/         # Counterproof Server (Cloudflare Worker, no client API key)
docs/media/            # README banners and video thumbnail
.github/workflows/     # PR quality gates
```

</details>

## Kotlin coding conventions & quality gates

- **Spotless + ktlint** format and lint every Kotlin and Gradle KTS file, following the
  [official Kotlin coding conventions](https://kotlinlang.org/docs/coding-conventions.html).
- **Immutable, unit-tested domain code.** For example,
  [`CounterproofMarkGeometry.kt`](MobileApp/shared/src/commonMain/kotlin/dev/counterproof/app/presentation/components/brand/CounterproofMarkGeometry.kt)
  is a pure-Kotlin object covered by `CounterproofMarkGeometryTest`, with no UI involved.
- **CI.** [`pr_checks.yml`](.github/workflows/pr_checks.yml) runs `spotlessCheck`, `:shared:jvmTest`,
  `:shared:testAndroidHostTest`, `:androidApp:assembleDebug` and `:desktopApp:compileKotlin` on every pull request.

```bash
cd MobileApp && ./gradlew spotlessCheck :shared:jvmTest
```

## License & acknowledgments

[MIT](LICENSE). Built on the Koko KMP Contest Starter Kit (its MIT notices are kept in `LICENSE`), with
[JetBrains Koog](https://github.com/JetBrains/koog), Compose Multiplatform, Room 3, DataStore and JetBrains Mono (SIL OFL).
