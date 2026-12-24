# Metal Prism pipeline migration checklist

Final acceptance for roadmap P1.7 Metal-first macOS startup. On 2026-10-29 owner
chose Spaces reliability over measured latency costs, including failed publication:
default activation candidate authorized without more tuning, remaining checks not
passed. Historical `fail`, `inconclusive` and rejected results are unchanged.

JavaFX 26 macOS defaults to `es2,mtl,sw`. ES2 may hide off-Space completed frames
after return; controlled `-Dprism.order=mtl` trials did not reproduce it.
[Timing results](../../benchmarks/PRISM_PIPELINE_RESULTS.md).

## 1. Design decisions before implementation

Shared plain-Java `FractalLauncher` handles Maven/native development/jpackage.
Before `Application.launch(FractalFxApplication.class, args)`, set
`prism.order=mtl,es2,sw` on macOS only if absent; preserve even empty overrides.
Other-platform defaults stay. No extra experimental app switch. Focus-repaint
decision awaits final-candidate section 4 trials.

- [x] **Single selection point that runs before toolkit startup.** `FractalLauncher`,
  the compatibility `FractalApplication` main class and the three graphical Maven
  benchmark main classes are plain Java. They route startup through
  `FractalLauncher.launch` before `Application.launch`. `FractalFxApplication` owns the
  production JavaFX lifecycle; benchmarks use dedicated lifecycle adapters. Tests and
  specialized probes starting JavaFX directly must still select the intended pipeline
  explicitly.
- [x] **macOS only, user override preserved.** Set the order only on macOS and
  only when `prism.order` is not already defined, so `-Dprism.order=es2` in
  JVM options or `JAVA_TOOL_OPTIONS` still wins. Windows and Linux keep the
  JavaFX default.
- [x] **Fallback chain `mtl,es2,sw`, with a precise guarantee.** Local isolated
  library-load failure checks selected ES2 and then SW; see the specialized
  acceptance record below. If Metal fails
  to initialize, JavaFX may use ES2; if ES2 also fails, SW. Do not require ES2
  specifically: in the recorded VirtualBuddy Sonoma guest ES2 did not
  initialize either (see [runtime packaging](../packaging/RUNTIME_PACKAGING.md)).
  The chain covers initialization failure only. It does not recover from a
  native crash or hang of an already running Metal pipeline; the VirtualBuddy
  Metal crash (`newArgumentEncoderWithLayout:` in `libprism_mtl.dylib`) is a
  separate known limitation and must be rechecked, not assumed fixed.
- [ ] **Minimum macOS of the whole delivery.** Determine it for JDK, JavaFX
  Metal pipeline, the AppKit bridge library and the launcher together. The
  source `Info.plist` has no `LSMinimumSystemVersion`; inspect the generated
  application bundle as well, and document the result. Packaging now sets the
  generated application plist to the observed 11.0 binary floor before signing;
  see the [metadata correction](../packaging/RUNTIME_PACKAGING.md#deployment-metadata-correction-2026-10-29).
  Minimum-OS execution and vendor support acceptance remain open. The bootstrap
  preparation's [binary/metadata inspection](../packaging/RUNTIME_PACKAGING.md#startup-and-macos-deployment-floor)
  found an 11.0 binary floor but a generated plist claiming 10.11. A supported
  minimum is still open; neither value alone establishes runtime support.
- [x] **Focus repaint decision (2026-12-13).** The owner confirmed that the
  earlier workaround was tested before it was left out of the shipped build.
  Restore it for the active macOS ES2 pipeline only, including automatic
  fallback. Keep Metal and SW unchanged. See [scope](MACOS_UI.md#es2-focus-repaint).

## 2. Frame correctness

Two different equality criteria apply:

- [ ] **Computed data is exact.** Iteration data and ARGB buffers must match the
  ES2 run exactly; the Prism pipeline must not affect them. The paired
  campaign fingerprints already cover the measured fixtures.
- [ ] **Displayed image is checked visually.** Compare the same scenes on ES2
  and Metal on screen: overview, deep zoom, antialiasing, every palette and
  coloring mode. This covers filtering, scaling, gamma/color profile and the
  fractal actually displayed, which buffer fingerprints cannot.
- [ ] No seams, bands or mixed frames during progressive rendering and frame
  reuse: pan in every direction, zoom, resize, iteration-limit change, Reset
  View and fractal change.
- [ ] Loading screen disappears only after `RenderStatus.COMPLETE` and finishes
  correctly on `FAILED`.
- [x] **PNG export, including tiled high-resolution export:** compare decoded
  pixels and dimensions with an ES2 export of the same scene. Byte-identical
  files are not required; encoding and metadata may differ for the same image.

## 3. Windows and displays

- [x] Resize: slow, fast, down to the minimum size (owner-reported acceptance).
- [x] Fullscreen: enter, exit, switch between fullscreen apps (owner-reported
  acceptance). See the development Mac results for
  [intermediate AA on enlargement and keyboard exit](../roadmap/COMPLETED.md#metal-acceptance-already-recorded-p17-partial).
- [ ] Move the window between Retina and non-Retina displays and between
  displays with different refresh rates.
- [ ] **Large frames.** ES2 is clamped to 4096 texture size in the pinned
  JavaFX version and Metal reports 16384, but `ImageView` can split a large
  image into several textures, so the texture limit does not by itself crop the
  frame. Criterion: a full frame with no seams or errors and no unacceptable
  memory use for a window above 4096 physical pixels (5K/6K or a full external
  display).
- [ ] Connect and disconnect an external display while the window is open.
- [x] Minimize to the Dock and restore (owner-reported window-checklist result).

## 4. Original defect and window lifecycle

Use the trial matrix and verdict rules of the
[Spaces presentation validation](../../benchmarks/SPACE_SWITCH_VALIDATION.md)
for the first two checks on ES2 and default startup with confirmed Metal.
Keep the owner-reported SW comparison separate from the controlled matrix. See the
[development Mac follow-up](#development-mac-follow-up-2026-12-13).

Prototype result, not a tick for the final candidate: with `-Dprism.order`
on one Mac, ES2 reproduced the defect in every controlled trial with a
verdict and Metal showed the complete frame in the window, the Mission Control
thumbnail and a partial swipe
([result and limits](../../benchmarks/SPACE_SWITCH_VALIDATION.md#result-2026-10-28)).
Record final-build observations separately from the prototype results.

- [x] **Window return with production behavior:** pan, switch
  to another Space before the frame completes, let it complete there, return
  without any further input. The full completed frame must be visible.
  Record whether the window regained focus on ES2. Metal has no focus workaround.
  The owner's manual checks of 2026-12-13 (default Metal and log-confirmed ES2,
  full completed frame visible on return) are recorded in
  [Spaces and focus](#spaces-and-focus). They do not record ES2 focus return
  and do not replace the controlled trial matrix.
  Default Metal passed 11 of 11 controlled trials on
  [2026-12-23](../../benchmarks/SPACE_SWITCH_VALIDATION.md#metal-trials-on-the-production-startup-order-2026-12-23).
  Accepted for default Metal. Controlled ES2 trials with the restored focus repaint
  were not run and the owner [waived them](../roadmap/COMPLETED.md#metal-spaces-acceptance).
- [x] Separately: the Mission Control thumbnail and a partial Space swipe show
  the completed frame. Default Metal passed 5 of 5 trials for each on 2026-12-23.
  The owner waived the ES2 trials, so ES2 remains unverified on the current build.
- [x] Sleep and wake with an open window and after a completed render
  (owner-reported acceptance).
- [x] Screen lock and unlock (owner-reported acceptance).
- [x] Light/dark appearance change with the window open (owner-reported acceptance).

## 5. Native AppKit integration

- [ ] Native status badge (`FractalStatusBadge.m`, an NSView above the content
  view) draws above the Metal layer without flicker or loss during resize and
  fullscreen.
- [ ] Native context menu: position relative to the window, cancellation on
  resize, window movement, focus loss and close.
- [x] Native Settings parameter sheet on the development Mac: initial focus,
  Enter, Escape, Cancel, Apply and validation errors (2026-12-13).
- [x] Visible Dock tooltip `FractalLens` for the installed app on the development
  Mac (owner check, 2026-11-13).
- [ ] macOS application menu on the installed build.
- [x] JavaFX fallbacks still work when the native bridge is unavailable
  (three independent desktop fallback tests passed on Metal).

## 6. Application features

- [x] Session restore, bookmarks, undo/redo and dialogs (Render Settings, Help):
  owner-reported acceptance on the activation candidate.
- [x] **Vulkan/MoltenVK together with JavaFX Metal.** Production GPU dispatch
  and completed presentation were checked locally; see the specialized record.
  `-Pgpu-smoke` alone does
  not prove that both Metal clients work in one process. Run the application
  manually with both
  `-Dfractal.gpu.enabled=true -Dfractal.gpu.mandelbrot.enabled=true` and
  confirm that GPU work actually ran (diagnostics or logs); a successful CPU
  fallback does not prove compatibility. Also run `./mvnw -Pgpu-smoke test`.
  This does not promote the GPU compute backend, which keeps its own roadmap
  gates.

## 7. Launch and packaging

- [x] `./mvnw compile javafx:run` starts on Metal: `-Dprism.verbose=true`
  reports `MTLPipeline`.
- [x] Native launcher contract tests and manual Finder launch with the installed
  Dock tooltip check on the development Mac.
- [x] DMG from `python3 scripts/packaging/package_runtime.py`: the app installed
  in `/Applications` on the development Mac runs on Metal.
- [ ] Verify clean-machine installation and Gatekeeper acceptance. See the
  [installed-build evidence below](#development-mac-installed-dmg-check-2026-11-11).
- [x] Fallback: with Metal unavailable to initialization, the app starts on the
  next available pipeline (ES2 or SW) as defined in section 1.
- [x] The user override `-Dprism.order=es2` still selects ES2.
- [ ] Windows and Linux are not affected: no pipeline is selected there.
- [ ] Recheck the VirtualBuddy macOS guest and record the result separately; do
  not infer physical Mac behavior from it.

## 8. Automated checks

- [x] Full portable suite: `./mvnw clean test`.
- [x] JavaFX integration tests with Metal selected explicitly on the development
  Mac, because tests start the toolkit themselves:

  The recorded run predates the mandatory desktop wrapper. For current
  integration checks use `scripts/ci/run-fx-tests` as described in
  [AGENTS.md](../../AGENTS.md). A wrapper run without verbose pipeline
  evidence does not establish Metal coverage. Confirm the actual pipeline
  in each fork before attributing results. A skipped test is not a pass.
- [x] A separate targeted JavaFX run with `-Dprism.order=sw` for the declared
  fallback.
- [x] Unit tests for pipeline selection: macOS only, user value preserved,
  fallback chain set.
- [ ] Script tests for every changed `scripts/` directory: `scripts/packaging/`
  (`python3 scripts/packaging/test_package_runtime.py`), `scripts/macos/`
  (`python3 scripts/macos/test_macos_launcher.py`), `scripts/publication/`
  (`python3 -m unittest discover -s scripts/publication -p 'test_*.py'`).
- [ ] For new evidence: `check_public_data.py`, `check_secrets.py` and
  `check_secrets.py --tree`.
- [ ] Green CI (Linux, macOS, Windows) on the final version of the change.

## 9. Performance gate

[Prism protocol](../../benchmarks/PRISM_PIPELINE_BENCHMARK.md) sets 1.05 per-group
limit; owner decision supersedes activation gating, not verdicts. First campaign:
66/103 pass, none fail, 37 `inconclusive` (10 publication, 27 screen). Unperformed
measurements remain gaps; owner decision needs no further confirmation.

- [ ] Resolve all 37 inconclusive groups of both campaigns with a predeclared
  confirmation campaign in a new output directory. Selecting only groups with a
  median ratio above 1.00 is not sufficient: a favorable median can still have
  an interval that allows a substantial slowdown.
  The [confirmation policies and stopping rule](../../benchmarks/PRISM_PIPELINE_BENCHMARK.md#predeclared-confirmation-campaign-p17)
  retain all 103 groups. The publication confirmation campaign ended `fail`
  with one failing group (3024x1964 Refined first visible publish), which
  fails the performance gate (subsequently accepted as a trade-off by the
  owner); the screen-latency confirmation
  campaign was not executed. See
  [the confirmation results](../../benchmarks/PRISM_PIPELINE_RESULTS.md#confirmation-campaign-p17-2026-10-28).
  A post-change campaign on revision `2a19472`, after the frame-preparation
  fix, also ended `fail` with a different failing group (1512x982 Refined first
  visible publish); see
  [the post-change results](../../benchmarks/PRISM_PIPELINE_RESULTS.md#post-change-publication-campaign-p17-2026-10-28).
- [ ] Explain the occasional slow Metal first visible publish at 3024x1964 with
  the JFR pulse phases of that fixture.
- [ ] Compare memory (RSS and GPU memory) during a long session with large
  windows.
- [x] **Owner decision, 2026-10-29:** accept Metal for the Spaces reliability
  improvement despite the measured latency trade-off and the failing publication gate.
  The post-change failing group was 1512x982 Refined first visible publish: pooled
  medians 1.03 ms ES2 and 1.13 ms Metal; matched ratio 1.119, interval 1.064–1.243.
  Screen-latency confirmation and long-session memory comparison remain unperformed.
  This acceptance does not prove a uniform <=5% slowdown, waive other checklist sections
  or relabel any result as a pass.

## 10. Coverage matrix and documentation

Record the configuration of every check. Unlisted configurations are
unverified.

| Configuration | Status |
| --- | --- |
| Apple M3 Pro, macOS 27.2, built-in Retina display | historical timing; current local automated, owner manual and specialized checks below |
| Apple M3 Pro, macOS 27.2.1, built-in Retina display | December follow-up below; [controlled Metal Spaces trials](../../benchmarks/SPACE_SWITCH_VALIDATION.md#metal-trials-on-the-production-startup-order-2026-12-23) passed 2026-12-23, ES2 trials waived by the owner |
| External non-Retina or different refresh-rate display | not checked |
| 5K/6K or large external display | not checked |
| Other Apple Silicon generations | not checked |
| Intel Mac (integrated or AMD GPU) | not checked |
| VirtualBuddy macOS guest | historical Metal crash; current guest check deferred, local VM library empty |
| Windows, Linux | startup selection unit contracts only for this candidate; platform execution deferred |

Bootstrap preparation: macOS 27.2 ARM64, normal Maven and JDK 25 app image.
Maven confirmed `ES2Pipeline`/unchanged `es2,mtl,sw`. Tests cover entry structure/
Maven-jpackage agreement. Production smoke passed unset and separate explicit
`mtl`/`es2`/`sw` forks, with actual pipelines in verbose logs; focus, packaging
contracts/native launcher also passed. Preparation only: automatic selection,
displayed comparison, initialization fallback, Spaces, installed DMG, VM,
minimum OS/performance remain open.

- [x] Update `docs/platform/MACOS_RUN.md` and `docs/platform/MACOS_UI.md`: the
  selected pipeline, how it is selected and how to return to ES2.
- [x] Document the packaged pipeline and observed binary floor in
  [runtime packaging](../packaging/RUNTIME_PACKAGING.md).
- [ ] Document the supported runtime minimum once section 1 passes.
- [ ] State the verified configurations from the matrix above; one Mac does not
  validate the switch for every Mac.

## Initial activation candidate developer checks (2026-10-29)

These checks predate the entry-point correction below. They do not validate
the changed lifecycle adapters or replace their graphical acceptance.

Based on revision `ba05a0ce5017c9de888fc1e5e1411fb0b6c95fa2`, on macOS 27.2
ARM64 with the JDK and JavaFX configuration from `pom.xml`:

- Targeted launcher/module unit tests: 6 tests, no failures or skips.
- `./mvnw clean test` in the active IDE desktop: 639 tests, 134 opt-in skips, no
  failures/errors. The earlier restricted-shell attempt had six
  `ExportFailureMessageTest` errors caused by `No toolkit found`; the unchanged full
  command passed in the desktop session. This is an environment limit, not a repaired
  product defect.
- Production-entry-point smoke with `prism.order` absent: 1 test, no skips;
  verbose output confirmed `MTLPipeline` and the smoke verified CPU completion.
- Full Metal JavaFX command from section 8: 657 tests, 13 conditional skips, no
  failures/errors. All 14 executed `*FxTest` classes reported `MTLPipeline`. The skips
  include three fullscreen checks, the separate no-native-bridge configuration, and
  other opt-in benchmark/GPU checks. Skipped scenarios are not accepted by this result.
- Explicit ES2 launcher smoke: 1 test; software launcher/startup tests: 2 tests;
  no skips or failures. Verbose output confirmed `ES2Pipeline` and `SWPipeline`
  respectively. This validates overrides, not failed-Metal initialization.
- Clean build with `-P!macos-native-menu`, `-Dfractal.fallback.tests=true`,
  `-Dprism.order=mtl`, `-DreuseForks=false` and
  `-Dtest=DialogRoutingFallbackFxTest`: 3 tests, no skips or failures; Metal
  confirmed in the log. JavaFX dialogs worked without the native bridge.
- `python3 scripts/macos/test_macos_launcher.py`: 3 tests passed;
  `python3 scripts/packaging/test_package_runtime.py`: 10 tests passed.
- `./mvnw -Pgpu-smoke test`: 5 tests passed without skips. This does not prove
  Vulkan and JavaFX Metal coexistence within one process.
- Normal `./mvnw compile javafx:run`, with only `prism.verbose` added through
  JVM options: logged `mtl es2 sw` and `MTLPipeline`. The restored deep-zoom
  frame and native status badge were visibly complete in the running window;
  application exit was successful. This limited inspection does not cover the
  controlled Spaces matrix, image comparisons, Dock tooltip or all UI scenarios.

Final-candidate Spaces/thumbnail trials, initialization failure fallback, fullscreen
acceptance, light/dark comparison, display changes, PNG comparison, long-session memory,
GPU coexistence, installed DMG, VM, supported minimum OS, other Macs, Windows/Linux
execution and final CI are unverified. The earlier bootstrap checks and historical
measurements above retain their own scope.

## Entry-point correction developer checks (2026-10-29)

Plain compatibility `FractalApplication` delegates `FractalLauncher`;
`FractalFxApplication` keeps production lifecycle. Graphical benchmark mains also
bootstrap dedicated adapters. Open `ui` only to `javafx.graphics` for construction;
export no implementation package. Cold startup uses new lifecycle; frozen-build
compatibility is in benchmark index.

Final-source developer checks on macOS 27.2 ARM64, JDK 26.0.1, and the JavaFX
version pinned in `pom.xml`:

- `./mvnw clean test` in the active IDE desktop: 640 tests, 135 opt-in skips,
  no errors or failures. Launcher/module contract tests cover all six plain
  main classes. The compatibility smoke has its own opt-in annotation;
  JUnit's class-level condition is not inherited from the shared test class.
- The full Metal JavaFX command in section 8: 658 tests, 13 conditional skips,
  no errors or failures. This includes both launcher smokes and production
  startup. Skipped fullscreen, separate fallback and benchmark/GPU scenarios
  remain outside that result.
- Separate `FractalLauncherFxTest,FractalCompatibilityLauncherFxTest` forks
  with `prism.order` absent: 2 tests passed without skips; both initialized
  `MTLPipeline`. The same pair with `prism.order=sw`: 2 tests passed without
  skips and initialized `SWPipeline`. Both forward application arguments and
  verify CPU completion and shutdown.
- Native launcher script: 3 tests passed. Packaging script: 10 tests passed.
- A restricted-shell full-suite attempt with `prism.order=sw` failed while extracting
  JavaFX natives: the default cache `.lock` was not writable, followed by six
  `ExportFailureMessageTest` initialization errors. The unchanged final suite passed in
  the desktop session. These errors do not prove a product defect and were not hidden by
  changing assertions.

Six real `compile javafx:run` smoke processes additionally passed. Every
process logged the expected initialized pipeline and exited successfully:

| Main class or profile | Pipeline request | Initialized pipeline |
| --- | --- | --- |
| `FractalApplication` main-class override | absent | Metal |
| `FractalApplication` main-class override | `es2` | ES2 |
| `palette-benchmark` | absent | Metal |
| `interaction-latency` | absent | Metal |
| `gpu-render-benchmark` | absent | Metal |
| `palette-benchmark` | `sw` | SW |

Compatibility runs used `javafx.args` with
`--package-smoke-test=${TEMP_DIR}/report.properties`, confirming CPU completion.
Palette/GPU: CPU-only 32x24, one warmup/sample, GPU scene `overview`. Interaction:
320x240 logical, one sample, zero warmup, `wheel`, `fractal.latency.noScreen=true`.
All isolated JavaFX caches/private outputs/verbose logs. CSV records requested,
logs actual pipeline. Functional startup only, no performance/GPU coexistence
acceptance or historical rerun.

The normal `./mvnw compile javafx:run` also initialized Metal with the absent
pipeline property. The completed restored deep-zoom frame and native status
badge were inspected in the running window; application exit succeeded. This
limited check does not close the remaining Spaces, Dock-tooltip, appearance,
export, display, initialization-fallback, packaged/VM or platform acceptance.
Raw logs, CSVs and smoke reports remain private.

### Cold-startup probe integrity correction (2026-10-29)

Probe identity includes nested lifecycle: new `probe_hash_scope=class-family-v1`
definitions record main/nested/anonymous `probe_files` and combined `probe_sha256`.
Before summary, compare entire map; reject byte changes/additions/deletions.
Index defines semantics; historical single-class identities remain.

101 benchmark script tests passed, seven new cold-startup regressions. Real
runner's unchanged probe drives 60 simulated launches, checking map/identity.
Mutated/added/deleted nested or deleted main classes reject without summaries;
separate tests cover cross-campaign changes/prelaunch missing main. Nested mutation
regression fails original runner (missing expected integrity error). No JavaFX or
measurement campaign ran; unchanged Java/application suites were not repeated.

## Local specialized acceptance (2026-10-29)

Owner requested available local checks; external display/minimum macOS/
Windows/Linux/additional Macs deferred to roadmap, P1.7 open. Apple M3 Pro,
macOS 27.2 ARM64, Microsoft OpenJDK 25 (update 4, vendor patch 1), `pom.xml` JavaFX.
Activation working tree base `ba05a0ce5017c9de888fc1e5e1411fb0b6c95fa2`;
previous CLEAN content `sha256:5678ea1e228e26cc88ea1666058430e10bd7ce0a87df4b7a1bb780da84e374e3`.
Only docs changed during recording; old identity neither identifies nor reviews
the expanded documentation.

### Functional launch and GPU coexistence

All commands ran in the active desktop session with isolated JavaFX caches and
`prism.verbose=true`. All three changed Maven profiles ran through
`./mvnw -P<profile> compile javafx:run`, with no `prism.order` override, confirmed
`MTLPipeline`, produced CSV output and exited successfully:

| Profile | Functional inputs and coverage |
| --- | --- |
| `palette-benchmark` | 64x48; one warmup and one sample; CPU/GPU comparison, actual GPU recoloring required by the existing harness |
| `gpu-render-benchmark` | 256x192; `overview,overview-aa`; one warmup and one sample; both GPU flags enabled and existing CPU conformance gates retained |
| `interaction-latency` | 320x240 logical canvas; `wheel`; zero warmup, one sample; `noScreen=true`, so physical display latency was not measured |

The GPU-render CSV contains six GPU rows with `fallback=false`; every row
certified 46,424 of 49,152 pixels, with the remaining pixels handled by the
existing exact CPU recovery path. No precision gates or tolerances were changed.
These are startup/functional smokes, not a performance campaign or promotion of
GPU compute to the default.

A temporary module-patched diagnostic launched the unchanged production
`FractalFxApplication` lifecycle through `FractalLauncher`, with both
`fractal.gpu.enabled=true` and `fractal.gpu.mandelbrot.enabled=true`. An isolated
home selected the default Mandelbrot overview. The diagnostic read the existing
backend's statistics without replacing the production render service:

- Completed frame: 2592x1674, 4,339,008 dispatched pixels, 4,128,844 certified
  pixels, 210,164 recovered pixels, `cpuFallback=false`.
- The initialized pipeline was Metal. The actual completed overview and native
  status badge were visually inspected in the running application.
- Application shutdown succeeded. `./mvnw -Pgpu-smoke test` additionally passed
  five tests without skips under this JDK.

Separate desktop run: `fractal.fx.tests=true`, `fractal.fx.fullscreen=true`,
`prism.order=mtl`, `reuseForks=false`;
`MacContextMenuFxTest#nativeMenuTracksOnAvailableDisplaysAndInFullScreen`,
`FractalResizeFxTest#reportedTrackpadZoomFullscreenCase+nativeFullscreenZoomMustFillEntireImage`.
Four cases pass without skips, Metal in both forks. Local display only; external
coverage deferred. Original suite skips remain historical; these are new executions.

Current `ColdStartupBenchmark` main/nested lifecycle plus compatible app/dependencies
copied to private snapshot. Real process initialized Metal, emitted exactly one
stage-shown and one later first-layout-pulse marker, exited successfully.
Single-build functionality, not paired timing/recomputed historical verdict.

### Initialization-failure controls

Private graphics copies omitted `libprism_mtl.dylib`, or both it and
`libprism_es2.dylib`. App classes/policy/original cache unchanged. Each used empty
cache, absent `prism.order`, production CPU-only flags and `--package-smoke-test`.

Both final runs exit successfully: JavaFX/AppKit/CPU fallback/complete CPU frame.
Expected load errors precede `ES2Pipeline`, then `SWPipeline` respectively.
Proves host library-load initialization fallback, not crash/hang recovery or all
device initialization failures.

Private early diagnostics: renamed native JARs caused LWJGL search warning;
adding native libraries exposed missing `fractal.gpu.enabled=false`, violating
CPU-only smoke precondition. Corrected final commands set CPU-only flags/explicit
LWJGL native directory; no product/assertion edits to pass.

### Exact PNG comparison

A temporary JavaFX diagnostic initialized each explicit pipeline in a separate
process, then invoked the production `AdaptivePngExportService` with identical
immutable scenes. JDK ImageIO decoded both outputs and compared every ARGB
pixel and both dimensions exactly. All seven pairs matched:

- Five fractal presets at 321x239, Fire palette, 80 iterations.
- Mandelbrot at 65x49, Ice palette, decimal center
  `(-0.743643887037151, 0.13182590420533)`, scale `1e-20`, 120 iterations.
- Mandelbrot overview at 4098x258, Ice palette, 80 iterations, using production
  tiled adaptive export.

Both processes exited successfully and logged their actual ES2/Metal pipeline.
The wide export is an offscreen file check, not a large external-display check.
This establishes equality of these exported pixels, not all palettes/modes,
raw sample-plane equality or displayed-image equivalence.

### Packaging, owner acceptance and deferred coverage

`python3 scripts/packaging/package_runtime.py --version 1.0.0` built and
smoke-tested a DMG using JDK 25. It was mounted read-only, its application copied
to a temporary installation directory, and all 132 copied regular-file hashes
matched the mounted app. The image was detached before execution.

Copied-app smoke passed without `JAVA_HOME`, system-only PATH: Metal/AppKit/
CPU fallback/complete frame. Normal launch showed restored deep frame/badge;
native context menu opened/Escape closed it, shutdown zero. Development-host
copied-DMG check only; Applications install, installed Dock tooltip, Gatekeeper/
notarization/clean-machine remain unverified.

All 35 loose Mach-O files (JDK/launcher/bridge included) and eight JavaFX graphics
natives specify `minos 11.0`; plist claims `LSMinimumSystemVersion=10.11`.
Unresolved discrepancy, not macOS 11 support. Microsoft
[OpenJDK policy](https://learn.microsoft.com/en-us/java/openjdk/support) covers
maintained OSs receiving security fixes; neither policy nor metadata proves a
tested product minimum.

Owner reported activation-candidate startup/shutdown/Dock, Spaces/Mission Control/
partial swipe, progressive rendering/scenes, resize/fullscreen/native UI, light/
dark, lock/sleep/wake, bookmarks/Undo/Redo/restore. No inferred trial counts;
owner declined another ES2 visual comparison. Enlargement AA/fullscreen keyboard
exit remain separate follow-ups.

VirtualBuddy had no listed VMs: guest not run. [P1.7](../roadmap/ACCEPTANCE.md#p17-evaluate-metal-as-the-default-macos-prism-pipeline) defers external
displays, other Macs, Windows/Linux/minimum OS. Guest Metal crash, standard/clean
install, fallback focus repaint, final image comparison/CI remain open. Raw logs,
diagnostic sources/CSVs/PNGs stay private, not selected benchmark evidence.

## Development Mac installed DMG check (2026-11-11)

Built `FractalLens-1.0.dmg` from clean revision `d4c2b7f18e0da0a27d506b4959a59e3925698d55`
on macOS 27.2 ARM64 with Microsoft OpenJDK 25 (update 4, vendor patch 1) and
JavaFX 26.0.2. The app-image smoke passed JavaFX, AppKit, CPU fallback and a
completed CPU render. The mounted DMG bundle and its copy in `/Applications`
both passed `codesign --verify --deep --strict`. The file comparison found no
differences before the image was detached.

The installed app launched through Launch Services with an isolated Java user
home and JavaFX cache and with verbose Prism logging. The default pipeline
initialized as `MTLPipeline`. The window displayed a completed Mandelbrot
overview, then completed after keyboard zoom and pan. The fullscreen shortcut
entered fullscreen, and Escape returned to the window with a completed frame.
Quitting shut down the renderer. A transition to another Space and back was
not observable in this developer run. On 2026-11-13 the owner confirmed direct
Finder launch, the visible `FractalLens` Dock tooltip and Spaces switching.
The owner check does not add trials to the controlled Spaces campaign.

Gatekeeper assessments were enabled. `spctl --assess --type execute` rejected
the installed bundle with exit status 3. The bundle had an ad hoc signature,
no team identifier and no quarantine attribute. Launch Services nevertheless
started the local copy without changing security settings or using an override.
The owner deferred clean-machine installation and additional configurations on
2026-11-13. Release signing/notarization remains open.

Developer checks on the same revision:

- `./mvnw test`: 762 reported, 176 conditional skips, no failures or errors.
- The Metal JavaFX command in section 8: 789 reported, 13 conditional skips,
  no failures or errors. All 21 logged Prism initializations selected Metal.
  The skips were the separate fullscreen and no-native-bridge configurations,
  opt-in GPU tests and the Julia latency test.
- A separate Metal run enabled the fullscreen scenarios in
  `MacContextMenuFxTest` and `FractalResizeFxTest`: four passed without skips.
- Separate `FractalLauncherFxTest` runs with explicit `es2` and `sw` passed one
  case each without skips and logged `ES2Pipeline` and `SWPipeline`, respectively.
  These runs exercised the override, without inducing an initialization failure
  or testing fallback focus repaint.
- The packaging contract suite reported 17 tests with one Windows-only skip.
  All three native launcher tests passed.

The build, graphical smoke and Maven test runs used command-scoped
`caffeinate -di` with both assertions verified and the unlocked console checked
during graphical runs. The owned assertions were gone at completion. Raw output
remains private.

### Antialiased display enlargement check (2026-11-13)

On the installed Metal build with an isolated profile, Settings confirmed
Antialiased display for standard zoom. A completed Mandelbrot scene at about
2.44x was expanded from the regular window to fullscreen. With Wide preview
enabled, intermediate captures showed a sharp retained center and coarse image
along newly exposed edges. With Wide preview disabled, a control after panning
showed the sharp retained center surrounded by blank pending edges during base
rendering. The control reached Complete. This observation distinguishes the
coarse preview from publication of base-render tiles for the observed frames.

Window > Zoom also enlarged the regular window from 2592x1730 to 3296x2168
captured pixels, including decoration. Captures after this menu action first
showed Complete with a filled image. The publication sequence during ordinary
window enlargement and drag resizing remain unverified.

## Development Mac follow-up (2026-12-13)

Apple M3 Pro, macOS 27.2.1 arm64, built-in Retina at 2x, JDK 26.0.1,
JavaFX 26.0.2. Production sources at `e079246` with the updated test probe
on the same build. Each process used a private session and cache, CPU
Mandelbrot, Antialiased display, Wide preview on and `caffeinate -di`.
All three exited normally. The installed application was absent from
`/Applications`. The probe exercises production startup selection and
`MainView`, not installed application identity or its application menu.

### Spaces and focus

The owner confirmed on 2026-12-13 that repeated manual comparisons of ES2
and SW with Metal included leaving during rendering and waiting for completion
on the other Space before returning. Metal showed the completed frame.
The earlier owner report also described correct presentation on SW.
The [October ES2 trials](../../benchmarks/SPACE_SWITCH_VALIDATION.md#result-2026-10-28)
document stale content on return. The manual observations establish local
coverage without adding controlled trials or identifying a final build.

**Current-candidate owner checks (2026-12-13).** On the development Mac the
owner rerendered with the current candidate sources, which include the restored
ES2 focus repaint. In each check rendering was left running on another Space,
completed there, and the owner returned without further input.

| Launch | Pipeline evidence | Observation on return |
| --- | --- | --- |
| Regular build, default order | Default Metal as reported by the owner | Full completed frame visible |
| `JAVA_TOOL_OPTIONS="-Dprism.order=es2 -Dprism.verbose=true" ./mvnw compile javafx:run` | Log: `Initialized prism pipeline: com.sun.prism.es2.ES2Pipeline` | Full completed frame visible |

Not recorded: the number of attempts, whether the window regained focus on
return, the Mission Control thumbnail and a partial swipe, and the installed
DMG on ES2. These are owner manual checks, not controlled trials, and add no
counts to the [trial results](../../benchmarks/SPACE_SWITCH_VALIDATION.md#owner-manual-checks-2026-12-13).
Without a recorded focus event they confirm the visible ES2 result but not
which mechanism produced it. They do not replace the controlled matrix: the
window-return item and the thumbnail and partial-swipe item in section 4 stay
open.

**December automated attempts.** Verbose initialization confirmed each pipeline. Each F8 attempt dragged
120 points right. No adjacent Space was independently observed.

| Request / actual pipeline | Canvas in points | Observation invalidating the attempt |
| --- | --- | --- |
| es2 / ES2 | 1200×760 | No focus loss before the 30 s timeout. The error sheet appeared before the logged release. |
| sw / SW | 1200×760 | After minimizing, focus returned before release and completion. |
| unset / Metal | 1648×1052 | After minimizing, promotion and completion occurred unfocused. Minimization does not establish a Space transition. |

These attempts yielded no valid Spaces verdict and do not invalidate the
manual checks. No natural attempts were made in this automated run.
These attempts preceded restoration of the ES2 workaround. Its listener
only addresses the returning window. The thumbnail and partial swipe are
visible before focus returns.

### Window and settings on default Metal

- At 1.5625×, Window > Zoom enlarged the window. The first capture already
  showed a filled frame and Complete badge. Intermediate base versus AA
  publication and drag enlargement still need visible inspection.
- Control-Command-F entered fullscreen and toggled back on a second cycle,
  consistent with [Apple keyboard shortcuts](https://support.apple.com/102650).
  Escape returned to windowed mode after dismissing the View menu on the
  first cycle. The menu changed from Exit to Enter Full Screen and the
  windowed zoom returned to 1.12859605326× with Complete. Keep both bindings.
- Settings selected the base iteration count. Enter on zero retained the
  selected invalid draft with an error. Correcting to 300 and clicking Apply
  closed the sheet. Cancel discarded an edit on reopening. Valid Enter and
  Escape also closed the sheet.

### Automated coverage

The desktop wrapper with `-Dfractal.fx.fullscreen=true` passed 105 tests
without skips across FractalResize, MacContextMenu, MacStatusBadge,
MacSystemMenu, MacLoadingMaterial, FractalSwitchFrameRetention,
PersistentAntialiasing and WidePreview (`*FxTest`). In particular,
`resizePublishesOnlyTheSelectedPresentation` checks the hidden base layer,
transparent pending borders and retained AA center on a synthetic surface.
This does not observe intermediate compositor frames. The wrapper did not
identify the Prism pipeline of each fork. Only the probe runs above have
confirmed pipeline identities for this follow-up.

## Window enlargement on Metal

On 2026-12-19 the development Mac ran revision `3b538eb2c414` on macOS
27.2.1 (arm64), Oracle JDK 26.0.1, Retina 2×. Both processes used
`FractalLauncher` with no Prism override and logged `MTLPipeline`.
This follows the [fullscreen observations](#antialiased-display-enlargement-check-2026-11-13).

To reproduce the inspection, use the
[desktop probe launch setup](../../benchmarks/SPACE_SWITCH_VALIDATION.md#build-and-launch)
with the following changes. The temporary driver and raw logs stayed private.

1. Use an isolated session per Wide preview setting (off, then 2× at 8 px).
   Open production `MainView` at 880×560 content points. Select Antialiased
   display and zoom in three times from Mandelbrot home, waiting for each
   render. Start at center (−0.75, 0), scale 1.2288, 348 iterations.
2. Replace the focus gate with a delay **after** the direct-double backend
   returns its frame. Forward all tile and timing callbacks unchanged. For
   widths above 1800 physical pixels, hold the result on the render thread
   for up to 100 intervals of 100 ms, checking cancellation each interval.
   This exposes the screen after base calculation and before backend return.
3. Choose Window > Zoom, capture the window while Rendering, wait for
   completion and restore with Zoom. From the completed original size,
   drag the window border outward and repeat the inspection.

| Action | Wide preview | Canvas in pixels | Badge | Newly exposed area |
| --- | --- | --- | --- | --- |
| Window > Zoom | Off | 3288×2104 | Rendering 64% | Uniform background on four sides |
| Window > Zoom | On | 3288×2104 | Rendering 64% | Coarse preview around the center |
| Right edge drag | Off | 1960×1120 | Rendering 94% | Two blank 100 px strips |
| Lower right corner drag | On | 1978×1286 | Rendering 88% | Coarse preview on the expanded border |

All four captures retained the sharp 1760×1120 center. No base tiles were
visible in the pending area with preview disabled. The matched Zoom pair
isolates the effect of Wide preview. The two drag geometries differ.
All four holds ended without cancellation and the view became idle with
a completed frame at the target size. This checks sampled intermediate
states only. The deliberate delay precludes timing conclusions.

The companion run of
`scripts/ci/run-fx-tests FractalResizeFxTest#resizePublishesOnlyTheSelectedPresentation+resizeMustFinishUnpublishedRefinementEvenWhenAllSamplesAreReady`
passed all four cases without skips. Pipeline identification above applies
to the two visual runs only.

### Repeated enlargement run (2026-12-19)

A second run of the same procedure and revision by a separate session is
recorded here and does not replace the table above. Both processes logged
`MTLPipeline` and all four holds ended without cancellation. The final frame
matched the retained center in every action.

| Action | Wide preview | Canvas in pixels | Badge | Newly exposed area |
| --- | --- | --- | --- | --- |
| Window > Zoom | Off | 3296×2104 | Rendering 64% | Uniform background |
| Window > Zoom | On | 3296×2104 | Rendering 64% | Coarse preview |
| Right edge drag (from 1768×1120) | Off | 1958×1120 | Rendering 95% | Two blank strips of about 95 px |
| Lower right corner drag | On | 1976×1284 | Rendering 88% | Coarse preview |

Two sampled captures differed from the held state. In the Zoom run with
preview enabled, one capture taken after the hold showed AA delivered to only
part of the new border. In the corner run, one capture showed the old frame
at the top left with white in the uncovered area. The next inspected captures
were normal.

### White flash and corrected build (2026-12-19)

The white area was a product defect, not a capture artifact. macOS can show
the resized window before JavaFX presents matching content, which exposes the
white native background. [PR #147](https://github.com/romanshangin/FractalLens/pull/147)
makes the content layer black
([behavior](MACOS_UI.md#commands)).

The corner drag was repeated with real mouse input on the corrected revision
`2359990` and on control revision `3b538eb2c414`, each with its own rebuilt
AppKit bridge, the same driver, Wide preview enabled and confirmed Metal. A
screen recording covered a fixed region around the window. Every second pixel
in both directions was sampled in each recorded frame. A sample is near-white
when all channels exceed 235. A frame counts as white when near-white samples
exceed 1% of the region. Text and fractal detail kept every other frame
between 0.04% and 0.49%.

| Recording | Control: white frames | Corrected: white frames |
| --- | ---: | ---: |
| One corner enlargement | Not run | 0 of 1568 |
| Short series of corner reversals | 1 of 716 | 0 of 836 |
| Long series with eight enlargements | 7 of 933 | 0 of 1027 (437 before overlap) |

White covered 24–31% of the recorded region in the affected control frames.
Totals include idle frames before and after the drags. In the long corrected
series, another application window covered up to a third of the region from
frame 437 onward, after the last enlargement. Only the first 437 frames are
evidence for that series. In all recordings another window also occupied a
narrow strip at the right edge of the region, which the largest window sizes
reached.
The pointer path of each series matched, but the starting window size did not.
Recording samples the screen and cannot exclude a shorter flash. The frame
counts are not a rate or a timing result.

During the single corrected enlargement from 1760×1120 to 1958×1254, held
captures retained the center exactly and showed no white area. They differed
from the completed frame in 2.75% of pixels (more than 2 levels in any
channel) until the hold ended without cancellation, then matched it within
the same tolerance. Window > Zoom and the right edge drag were not
repeated on the corrected revision. Raw recordings and logs stayed private.
Other Macs and macOS versions were not checked.

## Focus and Spaces follow-up (2026-12-19)

Same development build and environment as the
[enlargement check](#window-enlargement-on-metal). The following desktop
wrapper runs passed with zero skips. Counts include overlapping coverage.

| Run | Cases | Scope |
| --- | ---: | --- |
| Desktop | 113 | Launcher, SpaceSwitchProbe, resize, fullscreen, native menus and indicators, frame retention, AA and Wide preview |
| Focus | 3 | One fresh process per requested and confirmed pipeline |
| Without the AppKit bridge | 20 | Dialog routing, resize presentation and refinement, Wide preview and ES2 focus |

Reproduce from the repository root with these selectors.

```sh
scripts/ci/run-fx-tests SpaceSwitchProbeTest,FractalLauncherFxTest,FractalResizeFxTest,MacContextMenuFxTest,MacStatusBadgeFxTest,MacSystemMenuFxTest,MacLoadingMaterialFxTest,FractalSwitchFrameRetentionFxTest,PersistentAntialiasingFxTest,WidePreviewFxTest -Dfractal.fx.fullscreen=true -Dfractal.fx.newton=true

scripts/ci/run-fx-tests MacEs2FocusFxTest -Dfractal.test.focusOrder=mtl -Dfractal.test.expectedPipeline=MTLPipeline
scripts/ci/run-fx-tests MacEs2FocusFxTest -Dfractal.test.focusOrder=es2 -Dfractal.test.expectedPipeline=ES2Pipeline
scripts/ci/run-fx-tests MacEs2FocusFxTest -Dfractal.test.focusOrder=sw -Dfractal.test.expectedPipeline=SWPipeline

scripts/ci/run-fx-tests --fallback DialogRoutingFallbackFxTest,FractalResizeFxTest#resizePublishesOnlyTheSelectedPresentation+resizeMustFinishUnpublishedRefinementEvenWhenAllSamplesAreReady,WidePreviewFxTest,MacEs2FocusFxTest -Dfractal.test.focusOrder=es2 -Dfractal.test.expectedPipeline=ES2Pipeline
```

Only the focus test reads the two focus properties. It exercises the window
focus property and checks image invalidation on ES2 only. Other test forks
do not inherit a verified pipeline identity from that test. The trackpad
case reported matching buffer and display sizes of 3456×2168. The trackpad
and 60/120-step fullscreen snapshots showed filled frames. These are JavaFX
surface observations. The JDK emitted native-access warnings and the fallback
build reported the unavailable native menu as expected.

### Controlled attempts

Using the [Spaces protocol](../../benchmarks/SPACE_SWITCH_VALIDATION.md),
each fresh process started at the overview, zoomed by wheel to 1.5625×
and used F8 once (120 points right, 1200×760 content points at 2×).

- Default order `mtl,es2,sw`, confirmed Metal. Control-Right, Control-Left
  and Control-Up did not produce focus loss within the 30-second gate.
  The timeout sheet appeared. Focus loss came 30.15 seconds after waiting,
  followed by release without completion. Invalid trial.
- Explicit ES2, confirmed ES2. Control-Left left the probe waiting with
  focus. Selecting Hide FractalLens produced focus loss, then release,
  promotion and completion while unfocused. After Raise the window capture
  showed the fractal and Complete. The log had no focus gain yet. After
  title-bar activation and F9, the log showed focus gain followed by a
  checkpoint matching the completed 2400×1520 viewport and iteration limit.
  This is a hide/restore observation only. It cannot isolate the effect of
  the focus listener. Invalid Spaces trial.

Neither attempt independently established a desktop switch. The available
window capture excludes the Mission Control desktop strip and the input
interface cannot hold a partial trackpad swipe. There were zero valid
Spaces trials and no ungated attempts. The directional, natural gesture,
thumbnail and partial-swipe checks remain open.
