## 1. Product identity, features and flows

### 1.1 Name, core concept and vocabulary

Counterproof is a verification bench: you prove a claim about code false with the smallest input that makes its lanes part ways. Tagline: "Find where code parts ways. Prove it."

The whole product is three nouns and one verb chain. **Lanes** are programs mounted side by side. A **Probe** is one structured input. A **Trace** is what each lane did with it. The chain is always Probe, Run, Split, Reduce, Seal.

**Claim kinds.** These are data on a case, not modes in the UI.

| Kind | Lanes | Claim under test | A witness is | Absorbs |
| --- | --- | --- | --- | --- |
| Refute | one Suspect, one sealed Reference | "The suspect is correct." | a probe where the two outputs differ | Hackmate |
| Arbitrate | three to seven Variants, no reference | "These variants are equivalent." | a probe that partitions the lanes; you issue a Ruling | Dissent |
| Stress | one to three lanes with a Budget | "This lane stays within c·g(n) steps." | an input family and size where steps exceed the budget | Wind Tunnel |
| Lineage | revisions S1 to Sk, in order | "Each revision fixed what it claimed." | one probe per adjacent pair that separates them | repair chains |

**Glossary.** Use these names in code, strings and the README.

| Term | Meaning |
| --- | --- |
| Case | A contract, its lanes and one claim. The unit of content. |
| Contract | The input schema plus a `contract(...)` function of `require` rules. A probe that fails it is Out of Contract. |
| Lane | One program in a case. Roles: Suspect, Reference, Variant, Revision. A **sealed** lane hides its source until the case is closed. |
| Probe | One input, built from structure with the Structure Builder. Each release of a drag or keypad commit is one probe. |
| Brush | A one-tap generator or transform for a probe value: sorted, all-equal, bamboo, touching, collision pair. |
| Gate | One atomic condition on the path to a split, such as `a[i] == a[i-1]` on line 9. |
| Proximity Gauge | A segmented ladder, one segment per gate. Passed gates are full; the current gate fills as its branch distance falls. |
| Split | The point where lanes part ways: different output, different state at an aligned step, or cost over budget. |
| Witness | A valid probe that produces a split. A **Minimal Witness** cannot be reduced further. |
| Reduce | Shrinking a witness step by step while the split survives. |
| Trace Replay | The time-scrubbing view of every lane's execution, with the split marked. |
| Slice | The steps and lines that causally produced the wrong output. Everything else dims. |
| Debrief | The post-session report: every probe graded, Efficiency, rating change, reference witness. |
| Rigor | Glicko-2 rating of whoever probes: you, a Prober or an Agent. |
| Resilience | Glicko-2 rating of a case: how hard its lanes are to break. |
| Bout | A race between you and a Prober or Agent on the same case. |
| Prober | A local deterministic bot: Scatter, Edgewalker, Gradient, Saboteur. |
| Agent | A Koog agent: Adversary (finds witnesses), Foundry (writes variants), Detective (explains splits). |
| Ruling | Your decision on one minimal disagreement in an Arbitrate case. |
| Open Clause | A ruling of "both acceptable": the specification is silent here. |
| Struck | A lane eliminated by a ruling or a guard. |
| Guard | A property a lane must satisfy with no vote: idempotent, order-insensitive, length-preserving, complexity-bounded. |
| Distill | Greedy set cover that reduces all witnesses to a minimal `kotlin.test` suite. |
| Proof Capsule | A self-verifying token holding lanes, probe and trace hashes. Any device replays it and checks the hashes. |
| Seal | The act of creating a capsule, and the glyph drawn from its trace hash. |
| Docket, Ledger, Lab | The three places besides the Bench: the case library, your record, and tools (agents, forge, import, settings). |

**Grades.** Each probe in a Debrief gets exactly one, by the rules in Section 4.5.

| Grade | Glyph | One-line rule |
| --- | --- | --- |
| Minimal Witness | solid diamond | Produces a split and cannot be reduced. |
| Witness | hollow diamond | Produces a split; the Debrief states how much it reduces. |
| Near Miss | three-quarter ring | No split, but proximity reached 0.90 or more for the first time. |
| Advance | up chevron | Raised the best proximity so far. |
| Hold | dash | Valid, new path, no gain. |
| Echo | triple bar | Same path and proximity as an earlier probe. No new information. |
| Drift | down chevron | Moved away from the split. |
| Out of Contract | slashed circle | Failed a `require`. The failing rule is shown. |

**Rigor bands.** Observer below 900, Tester 900 to 1199, Prober 1200 to 1499, Auditor 1500 to 1799, Red-Teamer 1800 to 2099, Falsifier 2100 and above.

**Visual system.** An instrument panel, not a game board. Dark neutral surfaces, one colour per lane from a seven-colour set that survives colour-blind simulation, and a single signal colour reserved for splits. Glyphs are plain geometry. Source and values use JetBrains Mono, which ships under the SIL Open Font License; add its licence file beside the font.

### 1.2 Complete feature specification

Eighteen features, all reached from the same Bench. P0 must ship, P1 should ship, P2 is cut first.

| ID | Feature | Sub-features | Priority |
| --- | --- | --- | --- |
| F1 | Bench | Structure Builder (array bars, scalar stepper, string cells, intervals); Brush strip; probe undo and redo; probe history strip; Lanes pane with source, line heat and sealed lanes; Proximity Gauge; Run bar (Run, Reduce, Seal, Reveal gate); live Execution Lanes; verdict banner | P0 |
| F1b | Graph and tree builders | Touch canvas with force layout, edge drawing, weight edit | P1 |
| F2 | Reduce | Hierarchical shrinker; reduction animation frame by frame; minimality badge | P0 |
| F3 | Trace Replay | Scrub, step, jump to split; watch values; line heat; first-divergence marker; Slice overlay | P0 |
| F3b | What-if fork | Edit a value at a step and run a third track | P1 |
| F4 | Debrief | One grade per probe; Efficiency; reference witness comparison; rating change; fault family; link into Replay | P0 |
| F5 | Ratings | Glicko-2 Rigor and Resilience; history chart with deviation band; bands; per-family grid | P0 |
| F6 | Arbitrate | Deterministic differential fuzzer; disagreement classes; Ruling deck; struck lanes; Open Clauses; Guards with a majority-is-wrong badge; class list | P0 |
| F7 | Distill | Kill matrix; greedy set cover; `kotlin.test` emitter; copy and file export | P0 |
| F8 | Wind Tunnel | Size sweep per input family; log-log plot; complexity class fit; budget check | P0 |
| F8b | Saboteur search | Evolves a worst-case structure at fixed size | P1 |
| F9 | Proof Capsules | Seal; token and `.cproof` file; import by paste, file or Android share intent; per-lane hash verification; seal glyph; bundled capsules sealed on the other platform | P0 |
| F10 | Probers and Bouts | Four rated local bots; bout view with the bot's probes beside yours | P1 |
| F11 | Agents | Adversary with record and replay (P0); Detective (P1); Foundry (P1); provider settings; Ollama on desktop; de-identification | P0 / P1 |
| F12 | Docket | 40 bundled cases; filters by claim kind, family and Resilience; Daily Case; solved state | P0 |
| F13 | Lineage view | Revision ladder with the witness that separates each adjacent pair | P1 |
| F14 | Forge | Mutates a correct lane into suspects; keeps mutants that survive Scatter but fall to Gradient | P2 |
| F15 | Telemetry | Opt-in; raw event viewer; JSONL export (P0); desktop import and thesis summary CSV (P1) | P0 / P1 |
| F16 | Ghost replay | A scripted solve that drives the real engine on first launch | P0 |
| F17 | Settings | AI provider, haptics, reduced motion, fuzz parallelism, data deletion | P0 |
| F18 | Dataset importer | Desktop import of cases as JSONL | P1 |

**One workflow.** Every case, whatever its claim kind, moves through the same seven steps.

1. **Open** a case from the Docket. The Bench loads its lanes and an empty probe.
2. **Probe.** Build an input. While you drag, the engine re-runs every lane and the Gauge moves. On release the probe is committed and graded.
3. **Split.** When lanes part ways the lane view marks it. Arbitrate cases reach this step by fuzzing and hand you Ruling cards.
4. **Reduce.** The shrinker collapses the witness on screen to a minimal one.
5. **Replay.** Scrub the traces, jump to the split, turn on the Slice.
6. **Seal.** The capsule stores lanes, probe and trace hashes. Share it or keep it in the Ledger.
7. **Debrief.** Grades, Efficiency and the Rigor change. From here, Distill the case's witnesses into a test suite or start a Bout.

Stress cases change only what the x-axis means: the Trace view plots steps against input size. Lineage cases repeat steps 2 to 6 once per adjacent revision pair.

**The judge's first 15 seconds.** No splash beyond the system one, no sign-in, no key. The app opens on the Bench with the Daily Case "Longest increasing run". A ghost replay starts at once: nine array bars shift, the Gauge fills two of its three gates, one bar drops level with its neighbour, and the two lanes split at line 6. The witness collapses from nine elements to `[0, 0]`. The banner reads "Your turn". Any touch skips the replay.

**The first 90 seconds.** The judge drags a bar. The Gauge follows the finger and the phone ticks as each gate passes. Releasing commits the probe; a grade chip appears in the history strip. On a split, Reduce runs, then the Debrief sheet slides up: grades, Efficiency, "Rigor 1500 to 1562". Seal shows the capsule card with its glyph and two ticks: verified on this device, and matches the hash sealed on the other platform.

**The first four minutes.** From the Docket the judge opens "Merge intervals" (Arbitrate). Seven lanes run a fuzzer with a live executions-per-second counter. A Ruling card rises: "`[[1,2],[2,3]]`: five lanes say one interval, two say two." A swipe strikes two lanes. Distill collapses a kill matrix to a handful of tests and shows the generated `kotlin.test` source. Next, "Quicksort, first pivot" (Stress): tapping the sorted Brush bends the curve from n log n to n squared. Last, Lab, Agents: a recorded Adversary run replays through Koog with the note "12 of 12 tool results reproduced". On desktop the same four minutes happen in one window with three panes, and a local Ollama model can run the Adversary live.

### 1.3 Adaptive UX across Android and Desktop

One `AdaptiveRoot` composable in `commonMain` reads the window size class and picks one of three layouts. No layout code lives in a platform source set.

```kotlin
enum class AppWindowClass { Compact, Medium, Expanded }

@Composable
fun rememberAppWindowClass(): AppWindowClass {
    val size = currentWindowAdaptiveInfo().windowSizeClass
    return when {
        size.isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_EXPANDED_LOWER_BOUND) -> AppWindowClass.Expanded
        size.isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND) -> AppWindowClass.Medium
        else -> AppWindowClass.Compact
    }
}
```

Breakpoints are the Material ones: 600 dp and 840 dp. This file is the only place the adaptive artifact is imported.

**Layout by window class**

| Surface | Compact (phone portrait) | Medium (tablet portrait, narrow window) | Expanded (desktop, tablet landscape) |
| --- | --- | --- | --- |
| Navigation | Koko's `BottomNavigationBar`: Bench, Docket, Ledger, Lab | Material 3 `NavigationRail`, icons only | `NavigationRail` with labels |
| Bench | One column. A segmented switch selects Source, Probe or Trace. Gauge and Run bar stay pinned in the thumb zone. | Two panes: Lanes over Trace on the left, Probe on the right | Three panes with draggable splitters: Lanes 30%, Probe with Gauge and Run bar 36%, Inspector 34% |
| Inspector content | Pushed routes and bottom sheets | Right pane tabs | Tabs: Trace, Debrief, Rulings, Tunnel, Capsule |
| Debrief | Modal bottom sheet | Side sheet | Inspector tab |
| Ruling deck | Full-screen swipe cards | Cards in the right pane | Cards in the Inspector, answered by key |
| Trace Replay | Full-screen route, horizontal timeline, pinch to zoom | Lower half of the left pane | Timeline docked across the bottom of all three panes |
| Docket | Single-column list | Two-column grid | Grid with a preview pane |

**Interaction by device**

| Capability | Android | Desktop JVM |
| --- | --- | --- |
| Editing a value | Drag a bar with one thumb. Long-press opens a numeric keypad for exact values. | Drag, or scroll the wheel over a bar for plus or minus 1 (Shift for 10). Right-click offers min, max, duplicate, delete. |
| Inspection | Tap a line or a timeline step | Hover a variable to see its value at the playhead and highlight it in every lane |
| Haptics | Tick per gate passed, confirm on split, reject on Out of Contract, through `LocalHapticFeedback` | None |
| Zoom | Pinch on timeline, graph and plot | Ctrl with wheel |
| Fuzz workers | `min(4, cores - 1)`; paused when the app is backgrounded | `cores - 1`; live executions-per-second readout |
| Agents | Cloud providers with a key; bundled replays | The same, plus local Ollama at `http://localhost:11434` with a Test connection button, and recording of new runs |
| Capsules out | System share sheet | Copy token, or save a `.cproof` file |
| Capsules in | Share intent or opening a `.cproof` file | Paste, File menu, or the file picker |
| Thesis tools | Export own telemetry JSONL | Import JSONL from many devices, thesis summary CSV, dataset importer, Prober calibration report |
| Window | Rotation allowed; tablet landscape gets Expanded | Minimum 1024 by 700, default 1440 by 900, title shows the open case |

**Keyboard map.** Implemented once with `Modifier.onPreviewKeyEvent` on the Bench root, so hardware keyboards on Android tablets get it too.

| Key | Action |
| --- | --- |
| Space | Run the current probe |
| R | Reduce the current witness |
| S | Seal |
| Left, Right | Step the playhead by 1 (Shift for 10) |
| J, K, L | Scrub back, pause, scrub forward |
| Home, End | First step, last step |
| D | Jump to the split |
| X | Toggle the Slice |
| 1 to 7 | Show or hide a lane |
| B | Open the Brush strip |
| F | Start or stop the fuzzer |
| Ctrl+Z, Ctrl+Shift+Z | Undo, redo a probe edit |
| Ctrl+O, Ctrl+E | Import a capsule, export telemetry |
| A, D, W, S in the Ruling deck | Left answer, right answer, both acceptable, neither |

**Where the non-shared code sits.** `androidApp` gains one intent filter and forwards incoming text or files to a shared `IncomingCapsuleBus`. `desktopApp/Main.kt` sets the window title, sizes and a File menu. In `:shared`, `androidMain` and `jvmMain` each gain one `actual` function and one `shareText` method. Everything else is `commonMain`.

## 2. Project structure and file-by-file architecture
