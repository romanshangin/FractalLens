# Implementation and acceptance history

[Execution order](../../ROADMAP.md#execution-order) · [Open checks](ACCEPTANCE.md)

Historical results retain their original code, platform and validation scope.
Moving these records does not repeat a check or close outstanding work.
Evidence selection and archive limits follow the
[publication policy](../development/PUBLICATION.md).

## Contents

- [Build and reliability](#build-delivery-and-reliability-p0-p11p16-sections-13)
- [User workflows](#user-workflows-and-rendering-p04-p21p26-sections-46)
- [Deep zoom](#deep-zoom-7177), [GPU](#gpu-groundwork-and-decisions-8187)
  and [performance](#measurement-cpu-aa-and-wide-preview-9192-99)
- [Metal](#metal-acceptance-already-recorded-p17-partial)
- [Exploration](#4-exploration-and-comparison-workflows)
- [Render persistence](#51-completed-render-retention-and-persistence-p27)
- [Julia video](#animation-and-video-export), [Mac acceptance](#julia-video-acceptance),
  [UX-1–9](#explore-julia-and-animation-export-ux), [UX-10](#julia-projects-on-macos),
  [UX-15](#julia-export-frame-preview-on-macos)
  and [editor integration](#julia-editor-integration-on-macos)
- [Newton](#newton), [Burning Ship Julia](#burning-ship-julia-on-macos)
  and [Nova](#nova-on-macos), [parameter change frames](#parameter-change-frames-on-macos),
  [Magnet Type I](#magnet-type-i-on-macos), [L-system](#l-system-on-macos),
  [Lyapunov and Barnsley Fern](#lyapunov-and-barnsley-fern-on-macos)
- [Review workflow](#review-workflow-on-macos)
- [Maintenance](#codebase-maintenance)

## Build, delivery and reliability (P0, P1.1–P1.6; sections 1–3)

- [x] **P0.1/P0.5:** portable macOS/Windows CPU CI and opt-in native lanes;
  Apple Silicon GPU and Windows CPU-fallback reports retained privately.
  Windows/Intel-Mac GPU acceptance remains open. [CI](../development/CI.md).
- [x] **P0.2:** versioned runtime artifacts and Windows clean-machine launch.
  Owner accepted the VirtualBuddy/Sonoma exception: default Metal launch crashes,
  explicit software launch works. Physical-Mac clean-machine acceptance remains
  open; signing/release is separate. [Packaging](../packaging/RUNTIME_PACKAGING.md).
- [x] **P0.3:** bounded-validity-mask candidate rejected/removed: exactness and
  retained-frame gains passed, aggregate controls remained inconclusive.
  [Decision](../../benchmarks/VALIDITY_MASK_OPTIMIZATION.md).
- [x] **P1.1:** application errors, keyboard navigation and whole-frame progress.
  **P1.2/P1.3:** retained-snapshot on-demand coloring and queued-callback
  coalescing rejected/removed at their timing gates.
  [Snapshot](../../benchmarks/RETAINED_SNAPSHOT_PREPARATION.md),
  [publication](../../benchmarks/FX_PUBLICATION_P1_3.md).
- [x] **P1.4/P1.5:** deep-allocation profile completed; CPU AA promotion passed
  exactness, timing, startup and applicable portable/macOS FX/native/sustained
  checks. Owner accepted the existing retained-Julia first-tile cost (~5 ms);
  attempted first-tile improvements were removed. Optimization remains open.
  [Allocation](../../benchmarks/ALLOCATION_PROFILE_9_4.md),
  [promotion](../../benchmarks/P1_5_PROMOTION_VALIDATION.md).
- [x] **P1.6:** full-project IDEA inspection triaged and export discrepancies
  reconciled; no confirmed Critical/Major remains. CSS/SVG errors were dialect/
  schema findings, not demonstrated product errors. Noncritical findings remain;
  no narrower inspection profile was validated.
- [x] Stable portable build, cancellation/reuse regressions and separate profiling;
  measured 1080p/HiDPI pan reuse, immediate ready-row publication and missing-span
  calculation. CPU retains exact cardioid/period-2 rejection, conjugate symmetry,
  32-pixel tiles and `CPU - 1` workers. Periodicity, manual square caching,
  two-lane Vector API and specialized Julia rewrites were rejected.
  [CPU results](../../benchmarks/FORMULA_BENCHMARK_RESULTS.md).

## User workflows and rendering (P0.4, P2.1–P2.6; sections 4–6)

- [x] **P0.4/P2.2:** immutable scene/independent render target, versioned JSON
  with atomic recovery, last-session parameters, Undo/Redo, bookmarks and shared
  presets. These do not persist calculated frames. Owner accepted workflows
  2026-10-14. [Scene format](../architecture/SESSION_FORMAT.md).
- [x] **P2.1:** atomic iteration/Julia editors, exact drafts, validation and session
  restore; portable/macOS desktop checks passed.
  [Acceptance](../platform/MACOS_UI.md#p21-acceptance).
- [x] **P2.3:** cancellable tiled CPU PNG export with independent resolution,
  precise deep coordinates, AA/histogram/traps, bounded memory and destination
  preservation on failure/cancel. Owner accepted 2026-10-27; no separate
  independent review/verification. [Contract](../architecture/PNG_EXPORT.md).
- [x] **P2.4:** native macOS menus/forms/alerts, nonmodal palette/Help, gestures,
  focus/validation and JavaFX fallback. Owner accepted 2026-10-27, including
  light/dark, accessibility and mixed-DPI negative-origin display checks.
  Accepted limitation: a bottom-corner context menu can leave its display beside
  a taller display. No separate independent review/verification.
  [Acceptance](../platform/MACOS_UI.md#p24-acceptance).
- [x] **P2.5:** Julia scaled subnormal deltas: 640x400 at `1e-310` improved from
  113 s exact to ~1.5 s; selected PNGs byte-identical. Independent review and
  Apple Silicon verification passed.
  [Results](../development/JULIA_DEEP_ZOOM_PERFORMANCE.md#subnormal-deltas-p25).
- [x] **P2.6:** separate standard/deep Base only, FAST and REFINED settings;
  compatible completed-frame mode switches reuse base/AA. Owner accepted
  2026-10-27; independent Apple Silicon verification passed. Accepted limitation:
  Histogram/Orbit Trap loses finished AA after a Base-only pan.
  [Settings/acceptance](../platform/MACOS_UI.md#p26-acceptance).
- [x] Five presets, smooth OKLab coloring, editable palettes/traps, histogram,
  palette animation and adaptive AA; optional jitter removed after comparison.
  Exact LRU reverse reuse, compatible pan/resize base/AA reuse and approximate
  zoom-out reprojection implemented. Analytic distance/image-edge detection is
  combined; Burning Ship/Tricorn retain their nonanalytic detector.
- Platform boundary: workflow acceptance above is primarily macOS; P2.3–P2.6
  Windows/Linux/Intel Mac have portable CI only, not equivalent visible acceptance.

## Deep zoom (7.1–7.7)

- [x] Backend-neutral jobs/storage, exact decimal navigation/grids and
  capability-based CPU selection; restoration/navigation no longer accumulates
  guard digits and render grids retain their required precision.
- [x] Mandelbrot reference perturbation, bounded orbit caching, multi-reference
  recovery and BigDecimal fallback; scaled-exponent deltas preserve deep range.
  Sample/frame correctness and performance gates completed before GPU work.

### 7.6. [x] Evaluate secondary deep-zoom optimizations

- [x] Standard-double Mandelbrot rebasing/BLA in base and precise AA;
  scalar tails/fallbacks retained. Cubic-series skips rejected (small gain or
  smooth-tolerance failure); scaled rebasing/BLA remains research in 9.4.
  Wheel debounce 30 ms, pinch completion flush and immediate first batch reduce
  interaction delay. [Results](../../benchmarks/FORMULA_BENCHMARK_RESULTS.md).
- [x] Julia uses pixel `z0`, fixed binary-double `c`, its own shared-reference
  perturbation/scaled deltas and BigDecimal recovery in base/AA/export;
  critical-point contraction is covered. No Mandelbrot cardioid/rebasing/BLA
  assumptions apply. [Julia](../development/JULIA_DEEP_ZOOM_PERFORMANCE.md).

## GPU groundwork and decisions (8.1–8.7)

- [x] Optional LWJGL/Vulkan/MoltenVK runtime, bounded ownership/cancellation,
  device-loss handling and portable CPU fallback; initial Apple M3 Pro checks.
  Windows x64 runtime/packaging implemented; Windows 11 lifecycle/injected-loss/
  fallback checks and five GTX 1650 Max-Q smoke tests passed. This is not full
  Windows GPU acceptance. [Runtime/platform scope](../platform/GPU_RUNTIME.md).
- [x] GPU palette animation validated; repeated Retina pairs favor GPU only for
  large AA. CPU stays default. [Results](../../benchmarks/PALETTE_BENCHMARK_RESULTS.md).
- [x] Opt-in certified FP32 Mandelbrot with exact CPU recovery and progressive
  readback: exact iterations/escape, smooth error <= 0.01 in measured native gates.
  Whole-frame unchecked FP32 is rejected; histogram/traps/deep remain on CPU.
  [Precision](../../benchmarks/GPU_FP32_PRECISION.md), [native](../../benchmarks/GPU_FP32_NATIVE.md).
- [x] **8.4/8.5:** correctness passed, all ten workload/size cases slower on GPU
  after host/kernel optimization. **8.6:** resident spike failed the 15% cross-scene
  gate; base/color-only, pre-JavaFX gains do not establish AA/sample conformance.
  Candidate detection alone cannot close the deficit. Centered-error FP32 and
  double-single recovery rejected/removed; CPU default and residency gates stand.
  [8.4](../../benchmarks/GPU_RENDER_BENCHMARK_RESULTS.md),
  [8.5](../../benchmarks/GPU_RENDER_BENCHMARK_8_5_RESULTS.md),
  [residency](../../benchmarks/GPU_RESIDENCY_8_6_DECISION.md),
  [spike](../../benchmarks/GPU_RESIDENT_SPIKE_RESULTS.md).

## Measurement, CPU AA and wide preview (9.1–9.2, 9.9)

- [x] Exact fixture matrix, separate headless/ARGB/FX/input scopes, scheduling/
  cancellation tracing, paired runner and A/A calibration. Sustained allocation/
  memory diagnostics and detached-surface listener fix validated. Physical
  scanout, energy/temperature and all-platform/full-matrix soaks remain unmeasured.
  [Matrix](../../benchmarks/BASELINE_BENCHMARK.md),
  [FX](../../benchmarks/BASELINE_FX_VALIDATION.md),
  [input](../../benchmarks/BASELINE_INPUT_VALIDATION.md),
  [scheduling](../../benchmarks/BASELINE_SCHEDULING_VALIDATION.md),
  [memory](../../benchmarks/BASELINE_MEMORY_VALIDATION.md),
  [pairs](../../benchmarks/BASELINE_PAIRS_VALIDATION.md).
- [x] CPU AA immutable snapshots, worker-local batches and generation-checked
  admission removed measured map contention; exact compared pixels, 2.05–6.46x
  AA-only gains in recorded direct workloads. No meaningful deep-AA gain.
  [Results](../../benchmarks/CPU_AA_OPTIMIZATION_RESULTS.md).
- [x] AA cache accounting corrected; 512 MiB budget retains every measured
  3024x1964 AA frame. Primitive/distance-only AA experiments remain out of
  production after RSS rejection or inconclusive follow-up.
  [Memory evidence](../../benchmarks/AA_MEMORY_VALIDATION.md).
- [x] Off-FX spare frame preparation retained under timing gate v2 with fixed
  pair counts (without A/A calibration) and memory gate v2; this is not a new
  Prism-pipeline verdict. [Results](../../benchmarks/SPARE_FRAME_STORAGE_RESULTS.md).
- [x] CPU low-resolution wide preview enabled by default after TG2-4: all 56
  timing groups, memory v2 G1/G2, availability/thermal and exact controls passed;
  overall ratio 0.973 (0.946–0.997). Settings override persists; reserve uses the
  visible iteration limit. Earlier rejected/inconclusive/aborted campaigns stand.
  QB2 subsequently retained the 256 MiB/continued-work policy at default settings
  on the measured Apple Silicon matrix, with active-desktop and inhibitor-cleanup
  checks. Other preview settings/platforms/sessions remain open in 9.9.
  [QB2 decision](../../benchmarks/WIDE_PREVIEW_VALIDATION.md#byte-budget-comparison-qb2-with-sleep-inhibition-2026-11-0910).
  [Decision/history](../../benchmarks/WIDE_PREVIEW_VALIDATION.md#follow-up-campaigns-tg2-3-aborted-and-tg2-4-retain),
  [timing gate](../../benchmarks/TIMING_GATE_V2.md), [memory gate](../../benchmarks/MEMORY_GATE_V2.md).

## Metal acceptance already recorded (P1.7, partial)

- [x] Owner selected Metal for Spaces reliability on 2026-10-29 and accepted the
  latency trade-off; historical performance `fail`/`inconclusive` results stand.
  ES2 stale-frame reproduction versus Metal's successful trials is bounded
  one-host evidence, not proof. Owner manual activation checks passed on M3 Pro;
  no new controlled ES2 comparison. [Results](../../benchmarks/PRISM_PIPELINE_RESULTS.md),
  [Spaces scope](../../benchmarks/SPACE_SWITCH_VALIDATION.md).
- [x] Local fallback initialization (missing Metal -> ES2; missing both -> SW),
  Metal/Vulkan coexistence, graphical profiles/cold-startup functional smokes,
  seven exact exported-PNG pairs and four previously skipped fullscreen cases
  passed. Packaged temporary-location smoke passed without a development JDK;
  it is not clean-machine/standard-location acceptance. Generated deployment
  metadata corrected to observed binary floor 11.0; minimum-OS runtime support
  remains unverified. [Checklist/evidence](../platform/METAL_MIGRATION_CHECKLIST.md),
  [metadata](../packaging/RUNTIME_PACKAGING.md#deployment-metadata-correction-2026-10-29).

**Accepted on the development Mac**

- [x] Owner compared ES2 and SW with Metal, switching Spaces during rendering
  and waiting for completion before returning. Metal and SW showed the
  completed frame. The October controlled trials, before the restored focus
  repaint, documented an ES2 stale-frame defect. See the
  [evidence and scope](../platform/METAL_MIGRATION_CHECKLIST.md#spaces-and-focus).
- [x] Owner manual check (2026-12-13) of the restored macOS ES2 focus
  repaint on the current candidate sources: after off-Space completion, both
  default Metal and log-confirmed ES2 showed the full completed frame on
  return. Attempt counts, focus return and the installed DMG on ES2 were not
  recorded. These are owner observations, not controlled trials. The
  checklist's Spaces items stayed open until the
  [2026-12-23 acceptance](#metal-spaces-acceptance)
  ([evidence and scope](../platform/METAL_MIGRATION_CHECKLIST.md#spaces-and-focus)).
- [x] Intermediate AA during Window > Zoom and drag resize on the development
  Mac (2026-12-19). After the owner's base-before-AA report and the resize
  mode correction in PR #56, the installed build had shown coarse preview
  edges or blank pending edges in fullscreen. The
  [windowed checks](../platform/METAL_MIGRATION_CHECKLIST.md#window-enlargement-on-metal)
  now show the same distinction on the development build.
  A repeated run exposed a white flash during the corner drag, corrected in
  PR #147. The [corrected build](../platform/METAL_MIGRATION_CHECKLIST.md#white-flash-and-corrected-build-2026-12-19)
  showed no white frames in repeated mouse corner drags.
- [x] Keyboard exit on Metal: Escape and Control-Command-F restored windowed
  mode in the development probe. Native Settings focus, validation and
  dismissal checked in the [December follow-up](../platform/METAL_MIGRATION_CHECKLIST.md#development-mac-follow-up-2026-12-13).

- [x] Install the DMG app in `/Applications` on the development Mac and verify
  that the installed bundle launches on Metal and presents a completed frame.
  [Installed-build evidence](../platform/METAL_MIGRATION_CHECKLIST.md#development-mac-installed-dmg-check-2026-11-11).
- [x] Owner checked Finder launch, the visible `FractalLens` Dock tooltip and
  Spaces switching on the development Mac (2026-11-13).

### Metal Spaces acceptance

**P1.7 on the development Mac.** Accepted by the owner on 2026-12-23.
[Other environments and final delivery](ACCEPTANCE.md#p17-evaluate-metal-as-the-default-macos-prism-pipeline)
stay open.

- [x] Default Metal passed the [controlled trials](../../benchmarks/SPACE_SWITCH_VALIDATION.md#metal-trials-on-the-production-startup-order-2026-12-23)
  in all four drag directions: window return 11 of 11, Mission Control
  thumbnail 5 of 5 and partial swipe 5 of 5. One natural attempt also passed.
- [x] **Owner waiver for ES2.** ES2 is the fallback when Metal cannot
  initialize. The controlled ES2 trials were not repeated on the current
  build. Its window return rests on the owner's manual check of 2026-12-13.
  The thumbnail and partial swipe remain unverified there. They failed in
  [October](../../benchmarks/SPACE_SWITCH_VALIDATION.md#result-2026-10-28), and the
  [focus repaint](../platform/MACOS_UI.md#es2-focus-repaint) cannot refresh them
  before focus returns. The waiver is not a pass.

## 4. Exploration and comparison workflows

- [x] **Mandelbrot -> Julia at a selected point:** Mandelbrot canvas menu
  Open Julia Set Here (Julia's initial view) and Open Julia Set Here at Same Zoom
  (centered on `z = c` at the source scale). Selection stays exact decimal on the
  render grid and is rounded once to the binary64 constant; the supported
  precision and the Same Zoom boundary (pixel spacing well above one ULP of `c`)
  are documented in [Mandelbrot to Julia](../platform/MACOS_UI.md#mandelbrot-to-julia).
  One history step, cancellation without stale pixels, stale selections ignored;
  covered by center/edge/Retina/pan/zoom, deep-coordinate, history, loading and
  JavaFX fallback menu tests. Owner accepted delivery with remaining gaps: native
  menu in light appearance, a real keyboard-invoked menu and real Windows/Linux
  runs. Live Julia preview has [separate acceptance](ACCEPTANCE.md#exploration-acceptance).

### EXPLORE Mac capture

On 2026-12-19 the [M1 software capture check](../../benchmarks/JULIA_EXPLORER_LATENCY_RESULTS.md#m1-captured-response-on-the-development-mac)
passed on the development Mac at `fdb07dd` under the revised synthetic
AppKit protocol. The run excluded WindowServer input delivery and drag backlog. CPU capture
overhead at 3360×2000 remains [inconclusive](../../benchmarks/JULIA_EXPLORER_LATENCY_RESULTS.md#full-repeats-at-3360x2000).
All 1,920 measured drag events matched captured markers across the four
configurations. The report records paired controls, unreadable samples and repeats.
This completes [EXPLORE](ACCEPTANCE.md#development-mac-checks) on this
Mac. The [owner decisions](#explore-owner-decisions) followed on 2026-12-23.
[Physical panel timing](PERFORMANCE.md#optional-live-julia-panel-timing)
is optional.

### EXPLORE Mac evidence review

On 2026-12-19, reviewed the [recorded Mac checks](ACCEPTANCE.md#exploration-evidence)
and ran 41 targeted tests through `scripts/ci/run-fx-tests` at `fdb07dd`
(macOS 27.2.1 arm64, JDK 26.0.1, JavaFX 26.0.2, AppKit). All passed
without skips. The timing results below belong to the earlier builds.

**Live Julia.** Compared the [1000-iteration drag summaries at 46e5a25](../../benchmarks/JULIA_EXPLORER_LATENCY_RESULTS.md#exploration-acceptance-at-1000-iterations)
against both provisional limits independently. Each cell shows observed
p95 / limit in milliseconds. No raw traces were reprocessed.

| Engine | Retina pixels | Input to publication | Publication interval |
| --- | --- | ---: | ---: |
| GPU | 2400×1520 | 24.7 / 40 | 17.2 / 25 |
| GPU | 3360×2000 | 32.9 / 40 | 18.7 / 25 |
| CPU | 2400×1520 | 50.5 / 100 | 30.4 / 40 |
| CPU | 3360×2000 | 83.2 / 100 | 29.7 / 40 |

All eight comparisons pass. CPU intervals peaked at 86.2 and 116.3 ms.
Median release to commit (961–995 ms) includes paced motion and excludes
subsequent exact rendering. Neither metric measures physical panel latency.
`FractalView.settleExplorerPoint` requests exact replacement for CPU previews
(median grid scales 3 and 4 in the recorded run). GPU mode commits the
constant but retains approximate pixels. The 12 selected `JuliaGpuModeFxTest`
cases covered click and drag pacing, CPU settlement, GPU display and
fallback on refusal, exception, disable and resize with a test GPU runtime.
They do not measure native GPU performance. The [owner decisions](#explore-owner-decisions)
on limits, fallback and exact GPU settlement followed on 2026-12-23.

**Interesting Places.** The recorded Right, Down, Up sequence ends on the
second Mandelbrot entry, Seahorse. Its scale gives 2.4 / 0.016 = 150 and
300 + floor(50 × log₂ 150) = 661 iterations. The three added Newton entries
leave this order intact. `MacGalleryPanelFxTest` checked all previews, Right,
Return, exact scene restoration on Undo and Escape on the native panel.
`SceneGalleryExportFxTest` checked PNG export. The full keyboard sequence
and return to Julia are from the earlier system Light run.

**Histogram.** Compared both archived [progressive pan buffers](../../benchmarks/HISTOGRAM_AA_REUSE_RESULTS.md#progressive-pan-captures)
as ARGB at 640×480. Differences in columns 0–479 (185,346) and 480–639
(30,071) match the reported deficits against the shifted source and prior
histogram respectively. The probe source digest matches the replay protocol.
The [November screen comparison](#implemented-exploration-features-and-evidence)
supports unchanged first preview (~34 ms) and seam removal only for that
series. Completion took longer. No screen timing was repeated.
`HistogramInteractionColorsFxTest` checked progressive pan, overlap, wide
preview and revisits. `PersistentAntialiasingFxTest` confirmed bit-exact
histogram AA after a Base only restart.

### EXPLORE owner decisions

**EXPLORE-OWNER.** Decided by the owner on 2026-12-23 from the
[evidence review](#explore-mac-evidence-review). No measurement or check was
repeated. The decisions apply to the development Mac.

- [x] **Limits approved unchanged.** At 1000 iterations and each Retina size,
  p95 input to publication is at most 40 ms on GPU and 100 ms on CPU, and p95
  publication interval at most 25 ms on GPU and 40 ms on CPU. They cover
  software publication only. Isolated CPU gaps up to 116.3 ms are accepted
  without a separate maximum.
- [x] **CPU preview fallback accepted.** Motion uses the coarser grid (median
  scales 3 and 4 in the recorded run) and settles on the exact CPU frame.
- [x] **GPU motion must settle on the exact CPU frame.** The code at the time of
  the decision kept approximate pixels. M1 required the change, completed as
  [EXPLORE-SETTLE](#exact-frame-after-gpu-motion).
- [x] **Interesting Places accepted** without corrections. The full keyboard
  sequence was recorded in light appearance only. Windows and Linux
  [remain open](ACCEPTANCE.md#other-exploration-environments).

### Exact frame after GPU motion

**EXPLORE-SETTLE.** Accepted on the development Mac on 2026-12-24 and merged in
[PR 165](https://github.com/romanshangin/FractalLens/pull/165). When a GPU map
gesture in Explore Julia Parameters settles, the exact CPU frame replaces the
approximate frame, as the [CPU map](../platform/MACOS_UI.md#cpu-parameter-map)
already did. Render > Julia GPU used outside the map is unchanged.
`JuliaGpuModeFxTest` covers the first three criteria with a test GPU runtime.

- [x] Keep the last GPU preview on screen until the exact CPU frame of the
  settled point replaces it. The completed frame matched a standalone CPU
  render in Base only, Fast and Refined quality and was exported to PNG.
- [x] Record one history entry per gesture. A new gesture cancels the exact
  render and no frame of the previous point appeared afterwards.
- [x] Cover click and drag, GPU refusal and exceptions, resize, closing the
  map during the exact render and unsupported scenes. The
  [UI](../platform/MACOS_UI.md#julia-gpu) and
  [GPU runtime](../platform/GPU_RUNTIME.md#julia-gpu-paths) contracts are updated.
- [x] Repeat the 1000-iteration drag run on GPU at both Retina sizes. All
  [recorded AC-power runs](../../benchmarks/JULIA_EXPLORER_LATENCY_RESULTS.md#exact-frame-after-gpu-motion)
  met the approved limits. The time from release to the exact frame is reported
  there separately. One further run of the final candidate, recorded in the PR,
  also met them.

Settling, a new gesture and closing the map were also checked in the running app.
Resize during the exact render was checked by automated tests only. Earlier runs
on battery power with a video playing exceeded the limits with and without the
change and were not used for acceptance. Two of three such runs of the change
had one gap of 563 and 769 ms whose cause is unknown. It did not recur on AC
power. [Other devices](ACCEPTANCE.md#other-exploration-environments) stay open.

### Comparison budget on macOS

**COMPARE.** Completed on the development Mac on 2026-12-21. Comparison mode itself
is not implemented. The [protocol, results and limits](../../benchmarks/COMPARISON_BUDGET.md)
apply to this Mac only.

- [x] Fixed a reproducible workload with two canvas sizes at display scale 2, three
  scenes, iteration limits, quality and a pan/zoom sequence. Measured each view alone
  on CPU: p95 from gesture to first visible change, peak workers and peak memory.
  Two unmodified views side by side were measured the same way for reference.
- [x] Set numeric limits for combined workers, memory and latency per view before
  implementation. The owner accepted them on 2026-12-21. The admission estimate accounts for both surfaces, preview and AA
  buffers, draining work and resize peaks. Its per-pixel allowance is an assumption
  that comparison acceptance must check. A refusal leaves the original view unchanged.

### Independent views on macOS

**COMPARE-VIEWS.** Accepted on the development Mac on 2026-12-23 with one display
(macOS 27.2.1, Apple M3 Pro, JDK 26.0.1, JavaFX 26.0.2). The
[second-view contract](../platform/MACOS_UI.md#second-view) describes the behavior.
`ComparisonViewsFxTest` covers the criteria below with AppKit and on the JavaFX fallback.
[Mixed-scale displays, Windows and Linux](ACCEPTANCE.md#comparison-view-pausing) stay open.

- [x] Show two side-by-side views. Change formula, Julia parameter, palette
  and display quality in either view without changing the other. The other view keeps
  its scene, history and canvas pixels.
- [x] Route focus, keyboard actions and undo/redo to the active view.
  Switching focus preserves both histories and unfinished renders. Navigation keys were
  checked in both views. Acceptance found that a fractal chosen within the 75 ms resize
  settle delay of a new view was missing from its history. This is fixed with a regression test.
- [x] Bound shared workers and memory. Cancel or close either view during
  rendering. Only its own current generation publishes to each canvas: after both views
  replaced running renders, each canvas matched a frame calculated while the other view
  was paused. `RenderBudgetTest` checks the shared worker limit. Refusal leaves the
  original view usable and unchanged. Pause, switching and resume on resize passed.

In the running app with the AppKit menu bar, opening the second view, switching the
active view, Page Up, palette, Undo and closing a view affected only the active view.
This check preceded the history fix, which only the automated tests cover.
Dark appearance only. Peak memory, worker counts and gesture latency with both views
rendering belong to [comparison acceptance](#comparison-acceptance-on-macos).

### Linked navigation on macOS

**COMPARE-LINK.** Accepted on the development Mac on 2026-12-24 with one display.
The [UI contract](../platform/MACOS_UI.md#linked-navigation) defines gestures,
Undo/Redo, pausing, closing and when linking ends.
The camera model supports pairs within each group, including the same preset.

| Pixel represents | Compatible presets |
| --- | --- |
| Parameter `c` | Mandelbrot, cubic Multibrot, Tricorn |
| Parameter with reflected imaginary input | Burning Ship only |
| Initial value `z0` | Julia (any fixed constant), cubic Newton |

Use the proposed source center unchanged. For physical render heights
`Hs` and `Ht`, the target scale is `sourceScale × (Ht − 1) / (Hs − 1)`.
Round once in the source viewport's decimal context. Output scaling is
already included in the render dimensions. Width changes horizontal
coverage, and even dimensions place the center between samples.
Preflight both grids with the camera precision rules before changing
either view or recording history. Refuse cross-group moves and unreachable
destinations without clamping. Only the viewport transfers.

- [x] Document supported pairs and map center and pixel spacing across
  unequal sizes and scales. Test decimal coordinates at deep zoom.
  Reject incompatible pairs without changing either camera or history.
- [x] Make linking explicit. Pan and zoom from either side without feedback
  loops. Check mapped coordinates and define undo/redo for linked moves.
  Unlink and verify that subsequent navigation affects one view only.
- [x] Pan and zoom linked views from either side with a real trackpad and
  mouse wheel, including scroll momentum.

`LinkedCameraTest` and `ComparisonViewsFxTest` cover the first two items.
The third is an owner check in the running app on 2026-12-24: both views moved
together without stutter, and leftover momentum in one view did not move them
after the other took over. The owner reported no problems. This is an
observation, not a controlled trial.
[Other displays and hosts](ACCEPTANCE.md#comparison-view-pausing) stay open.

### Comparison acceptance on macOS

**COMPARE-CHECK.** Accepted on the development Mac on 2026-12-24 for CPU
rendering on one display. [Results and scope](../../benchmarks/COMPARISON_CHECK_RESULTS.md).

- [x] In independent and linked modes, resize, switch active views and
  close either side mid-render. Compare completed CPU frames with
  standalone renders.
- [x] Inspect both canvases visually for transient stale or mixed pixels
  during the same operations in both modes.
- [x] Repeat the control workload with both sides rendering. Report p95
  gesture-to-visible latency per view and combined peak workers and memory.
  Require all recorded limits to hold and workers to drain after close.
  Resize while both render and check the memory allowance per pixel.

### Implemented exploration features and evidence

- **Live Julia preview from a Mandelbrot point.** Click or drag on the map in
  Explore Julia to steer Julia's `c`. GPU movement uses the full-size
  renderer and a bright-point filter. Since 2026-12-24 the settled point renders
  as the [exact CPU frame](#exact-frame-after-gpu-motion) without that filter. See
  [GPU Julia results](../../benchmarks/GPU_JULIA_RESULTS.md) and the follow-up for
  [direct GPU presentation](PERFORMANCE.md#98-keep-hardware-and-api-alternatives-conditional).
  Measured on the M3 Pro Retina display (2026-11-23,
  [results](../../benchmarks/JULIA_EXPLORER_LATENCY_RESULTS.md)), before the local
  [thresholds](ACCEPTANCE.md#exploration-acceptance) were proposed: warm drag input reaches a published frame in 12–21 ms median
  (26–32 ms p95) at 2400x1520 and 3360x2000, 300 and 1000 iterations, with frames
  every 10–17 ms. The first frame after opening takes about 170 ms (kernel
  creation about 100 ms), and a gesture started at once waits up to about 130 ms.
  Clicks and drags across the measured 72-point path took 7–10 s to settle at the
  selected point because the pacing slowed near changing edges. Per the owner's
  decision (2026-11-22), the click speed no longer depends on the distance: 40 map
  points per second in quiet areas, slowing to no less than 10 where frames change
  quickly and, in proportion to the distance from the Mandelbrot set's boundary,
  to 3 points per second on the boundary. The measured path follows the main
  cardioid's boundary, so its click arrives about 9.7 s after release (previously
  5.4–8 s;
  [map pacing](../../benchmarks/JULIA_EXPLORER_LATENCY_RESULTS.md#follow-up-map-pacing)).
  Since 2026-11-26 a drag instead advances 5% of the remaining distance per frame
  (per 8.33 ms since 2026-11-28, see below), also after release, and arrives on
  the same path about 1.05 s after release
  ([drag motion](../../benchmarks/JULIA_EXPLORER_LATENCY_RESULTS.md#follow-up-separate-drag-and-click-motion)).
  The map is drawn in the main scene's palette and is colored again when the
  palette changes.
  The bright-point filter then moved to a second GPU pass (retained,
  bit-exact against the CPU reference): at 3360x2000 the software frame fell from
  about 12.4 to 6.6 ms and now fits one 120 Hz pulse, drag input → pulse improved
  up to 46%, and settling took 8–32% less time; the first frame after opening the
  map became slower (cold about 160 → 260 ms, n = 3). The kernel is now warmed
  once a GPU-supported Julia view finishes rendering (retained, 2026-11-27,
  [warm-up](../../benchmarks/JULIA_EXPLORER_LATENCY_RESULTS.md#follow-up-kernel-warm-up-after-the-julia-view-renders)):
  at 3360x2000 and 300 iterations the first frame after opening the map fell from
  208 to 52 ms median, and a drag started at once from 132 to 25 ms p95 input →
  published frame. A map opened during the view's first render or its warm-up
  still waits for the kernel. CPU fallback implemented (2026-11-28) and
  [accepted by the owner](#explore-owner-decisions) on 2026-12-23: where the GPU kernel cannot render the view, the
  map renders on the CPU at a coarser grid (scale 1–8, chosen to keep each frame
  within 25 ms) with the same filter, and the settled point renders exactly
  through the normal CPU pipeline; see
  [CPU parameter map](../platform/MACOS_UI.md#cpu-parameter-map). With the GPU
  disabled on the M3 Pro it shows 40–57 frames per second at 2400x1520 and
  3360x2000 (scale 2–4) and 29–37 ms median drag input → published frame
  ([CPU map](../../benchmarks/JULIA_EXPLORER_LATENCY_RESULTS.md#follow-up-cpu-parameter-map-without-the-gpu)).
  Per the owner's decision (2026-11-28) a drag now closes 5% of the remaining
  distance per 8.33 ms instead of per frame, so it settles 0.95–1.00 s after
  release on both engines (GPU previously 0.98–1.53 s depending on frame rate,
  CPU 3.1–3.7 s;
  [time-based drag](../../benchmarks/JULIA_EXPLORER_LATENCY_RESULTS.md#follow-up-time-based-drag-pacing)).
  The CPU map was not run on Windows or Linux. The owner
  [approved the limits](#explore-owner-decisions) on 2026-12-23. Still open:
  physical input and display timing, other hardware.
- **Map click speed in Explore Julia Parameters:** the map window offers
  Very slow (0.25×), Slow (0.5×), Default (1×), Fast (2×), and Very fast (4×).
  The preset scales adaptive click motion, including its speed near the
  boundary, and takes effect on the next click. Dragging keeps its own
  pacing (5% of the remaining distance per 8.33 ms). The application remembers
  the preset across launches.
- **Interesting-places gallery.** The catalog uses the scene/history pipeline,
  preserves exact coordinates and parameters and keeps bookmarks independent.
  Acceptance covers missing or invalid entries, navigation, visible loading
  and supported render/export modes.
  Implemented (2026-11-17) and [accepted by the owner](#explore-owner-decisions)
  on 2026-12-23: Go to →
  Interesting Places…, 19 places in a versioned bundled catalog with
  background-rendered previews, shown in a native AppKit panel on macOS with a
  JavaFX fallback window; see
  [Interesting Places gallery](../architecture/SCENE_GALLERY.md). Every
  place is tested with interactive antialiasing and PNG export. The initial
  light snapshot forced the window's color scheme. See [Exploration acceptance](ACCEPTANCE.md#exploration-acceptance) for the later system check.
- **Histogram-consistent colors during interaction.** Previously, progressive
  tiles and wide preview used the plain palette. Reused AA pixels could also
  retain the previous histogram after completion and on disk. Acceptance covers
  palette, offset and orbit-trap changes, smooth-iteration range shifts, stale
  generations, atomic publication and AA reuse. Compare progressive tiles,
  wide preview, pan overlap and revisits at pixel level. Require before/after
  screenshots and gesture-to-visible latency within the control budget.
  Implemented (2026-11-18): progressive
  tiles, pan-reused pixels and the wide-preview reserve use the last completed
  frame's histogram of the same fractal; values outside its range continue the
  palette position linearly (one sweep per range width) instead of clamping. The
  completed frame drops AA pixels shifted from another frame and antialiases them
  again under its own histogram, and a crop on window shrink is colored from its
  own histogram instead of completing synchronously; `ANTIALIAS_VERSION` 5
  discards stored AA that could mix mappings. See [Histogram Coloring](../platform/MACOS_UI.md).
  `HistogramInteractionColorsFxTest` covers progressive tiles, wide preview, the
  pan overlap in both AA modes, revisits and the crop. The initial implementation lacked
  before/after screenshots and a gesture-to-visible latency comparison against the control;
  a pan with Histogram Coloring recolors the whole frame's AA after completion
  (see the sample reuse below, which limits new samples to revealed candidates). Independent verification
  (2026-11-18, macOS arm64, 2400x1520, Histogram Coloring and Wide preview, one
  screen-observed series of 10 pans per build against `main`): the first preview
  is unchanged (~34 ms), the completed frame grows from 137 to 161 ms in Base
  only, from 133 to 351 ms in Base, then antialiasing, and from 161 to 350 ms in
  Antialiased display; the base build shows a seam at the pan border that the
  candidate removes. No numeric budget is defined, so the latency acceptance
  stays with the owner. `BaselineInputBenchmark`'s control now refines shifted
  histogram AA again. Then (2026-11-18) histogram AA passes keep their subpixel
  samples and distance tests across pans and publish bit-exactly what a fresh pass
  would. Completion after a pan dropped by about 75% (about 610 to about 140 ms at
  2400x1520, two ABBA pairs, gates not run; against `main`, which keeps the
  seam, independent verification measured completion 151 → 252 ms in FAST,
  161 → 252 ms in REFINED and 149 → 150 ms in Base only; the owner accepted
  this remaining cost on 2026-11-18); see
  [Histogram AA sample reuse](../../benchmarks/HISTOGRAM_AA_REUSE_RESULTS.md). Review fixes: a reserve of the
  older histogram is hidden until colored again, AA of an unchanged displayed grid
  is kept, and a single-value histogram keeps its color during interaction.

## 5. History and render persistence

### 5.1. Completed-render retention and persistence (P2.7)

Goal: returning to a retained view, including after application restart, reuses
calculated samples instead of repeating base and antialiasing work. A bounded
cache cannot guarantee that every previously calculated sample survives eviction
or remains compatible with a new scale, target size or iteration limit.

Planning baseline (2026-11-08): `RenderFrameCache` retains completed base frames
with a 192 MiB budget but is cleared when the formula changes. Last-session
storage saves scene parameters only. AA samples have a separate current-frame
lifecycle. Fractal selection resets the viewport to the preset's home view, so
retaining frames alone will not restore the user's previous exploration.
Update (2026-11-10): each fractal's last view (exact center and scale) is now
remembered on leaving it, restored from the Fractal menu and saved across
launches in `fractal-views.properties`; render results are not yet retained.
Update (2026-11-10): the frame cache is no longer cleared on formula switches.
Completed base frames of all fractals share its one 192 MiB LRU budget and hit
only for the same formula and parameters (including the Julia constant), orbit
trap, sample accuracy, viewport, render size and iteration limit, so returning to
a remembered view, by the Fractal menu or Undo/Redo, reuses its base samples.
Reset View (selecting the active fractal) stays an explicit home-view render;
Julia constant edits and changed iteration/render settings miss and render
normally. Finished AA is retained beside its cached frame under the same budget
(base and AA bytes per entry): displayed AA colors with their coloring plus
palette-independent AA samples. When space runs short, samples go first (least
recently used frames first, never displacing a frame), then least recently used
frames together with their AA colors.
Independent verification (2026-11-11, M3 Pro, 807x569 pt Retina window) found the
samples of one realistic frame larger than the whole budget (~1.0 M sample
entries, over 240 MB by heap estimate), which then dropped the AA entirely; the
colors (~8 MiB there) are now kept without them. A palette change on a frame
shown from colors alone samples its AA again in place, since recoloring needs the
samples. A
hit with the same coloring performs no AA candidate detection or supersampling;
another palette of the same color scale reuses the samples; its candidate scan
finds no new pixels unless the palette is steeper than the built-in ones, because
smooth-palette candidates follow base phases rather than displayed colors (see
`docs/platform/MACOS_UI.md`, "Antialiasing candidates"). The flat AA sample cache
holds a whole Retina window's candidates; one that overflows it samples the rejected
candidates again on each palette change. Retained AA survives later visits that add
none (Base only, a cancelled or failed pass). AA that was cancelled before it
finished is not retained; a pass during which a recolor was published keeps only
its samples, never its mixed display colors. The
192 MiB default was not resized: the same verification saw the default-size
window (1296x869 pt Retina) evict even another fractal's base frame, so how many
fractals stay retained needs the measured budgets below. Re-verification then saw
a fully compatible return still take about 1 s, spent in per-tile readiness
scans of the complete frame; a complete-mask fast path was
[retained](../../benchmarks/RETAINED_RETURN_SCAN_RESULTS.md) for those scans only
(isolated scans).
Follow-up on the merged candidate (2026-11-13, Apple Silicon, Metal): at
1696x1188, the median switch to the post-layout observation was 40 ms on a
compatible retained Mandelbrot view and 264 ms after clearing the frame cache.
At 3024x1964, the 192 MiB cache retained one frame in the tested switch sequence
and recalculated on return. A test-only 320 MiB cap kept two frames with AA colors
and restored the target without recalculation. See the
[Stage A validation](../../benchmarks/STAGE_A_RETENTION_VALIDATION.md) for correctness,
timings and memory observations. Two mixed-scene windowed process pairs with
default Wide Preview met their screening limits at 320 MiB, with about 79 MiB
more post-GC heap and peak RSS increases of 1–8%. A subsequent six-pair run
with pan met its timing and memory screening limits, but 320 MiB failed
exact ARGB conformance at two palette-change checkpoints in every pair.
The native macOS menu walkthrough completed. After PR #70, the same six-pair
comparison passed all sample and ARGB checkpoints and the timing and memory
screening limits. The first Fire recolor after a colors-only restore still
took 691–775 ms with 320 MiB in the measured workload. The owner accepted
320 MiB as the default, prioritizing faster fractal returns and accepting
this recolor trade-off. Windows and Linux desktop validation will run
separately, outside the scope of this macOS acceptance.

- [x] **Stage A: retain results within one process (macOS acceptance).** Reuse the existing cache
  and compatibility planner across formula switches; keep one shared memory
  budget rather than allocating a full cache budget per fractal. **Remember each
  fractal's last view** (coordinates, scale and parameters) and restore it on
  return; keep Reset View explicit and
  define how Julia parameter edits, history and current application render
  settings interact with restored scenes. Retain compatible AA data alongside
  its base frame, with explicit ownership and eviction accounting.
- [x] **Stage B: persist completed results across launches (macOS acceptance).** Store numerical
  base samples and the original render grid, including exact decimal values,
  offsets and symmetry metadata; a PNG alone cannot support palette changes or
  exact navigation reuse. Add AA persistence after base-frame persistence.
  Version the cache format and calculation semantics independently of scene
  JSON; key compatibility by formula/parameters, viewport/grid, render dimensions,
  iteration limit and sample accuracy. Include AA pattern/quality and encoding
  dependencies such as color scale where applicable. Palette changes may reuse
  only data whose representation supports them.
  Implemented, not accepted (2026-11-14): the main view stores completed base
  frames in the platform cache directory and restores an exactly matching
  empty frame inside the normal render call; see
  [Stored completed frames](../architecture/SESSION_FORMAT.md#stored-completed-frames-p27-stage-b).
  Covered by portable unit tests only. Pan-reused frames (shifted grids) are
  not stored. AA persistence implemented, not accepted (2026-11-15): finished
  AA colors with their coloring and the palette-independent AA samples are
  stored beside the base frame under their own format and `ANTIALIAS_VERSION`
  and restored with it, so an exact hit after a restart runs no candidate
  detection or supersampling; covered by portable unit tests and a JavaFX
  restart test on macOS. macOS validation (2026-11-16, M3 Pro): the
  predeclared restart limits pass at 1696x1188 and 3024x1964 for standard
  Refined and deep Base only views (disk hits 14–35% of the cold miss
  render, no base or AA work, bit-identical samples and ARGB, palette changes
  exact without AA work); uniform Deflate compression is rejected and the
  1 GiB budget retained; see the
  [Stage B validation](../../benchmarks/STAGE_B_PERSISTENCE_VALIDATION.md).
  Independent verification (2026-11-16) found it incomplete; see the open
  items under correctness acceptance: a display scale (DPI) change between
  launches and Windows and Linux validation.
  Accepted on macOS (2026-11-17, owner decision): with the DPI item done, the
  correctness and performance acceptance below pass on macOS. As for Stage A,
  Windows and Linux validation is outside this macOS acceptance and stays open
  in [open checks](ACCEPTANCE.md#render-persistence).
- [x] **Zero-candidate AA after a restart.** AA samples were kept only when a
  pass supersampled at least one pixel, so a frame without AA candidates
  (deep Julia at `1e-16`, 1696x1188) restored colors only, and its first
  palette change after a restart tested every pixel again (270 ms there;
  exact result). Done (2026-11-16): a finished pass without candidates keeps
  an empty, complete sample set in memory and on disk
  (`REFINEMENT_FORMAT_VERSION` 2); the same palette change after a restart
  now takes about 21 ms with no AA work, with unchanged ARGB.
- [x] Use background, bounded I/O with lazy loading and explicit disk eviction.
  Prefer writing after frame completion instead of starting a large save at exit.
  Publish complete files atomically, validate metadata, lengths and integrity
  before allocation, and reject incomplete, corrupt or incompatible entries.
  Cache misses, unavailable storage and write failures fall back to normal
  rendering without damaging scene persistence. Define bounded shutdown and
  cancellation; immutable snapshots must never mix render generations.
  Done (2026-11-16): a single background writer after a 1 s settle delay,
  loading only inside the render of an exactly matching empty frame, LRU
  disk eviction, atomic moves, bounded headers, lengths and CRC-32 checked
  before allocation, fallback to calculation on misses, rejected entries
  and unavailable or read-only storage, and a close bounded at 3 s (measured
  at most 129 ms); see
  [Stored completed frames](../architecture/SESSION_FORMAT.md#stored-completed-frames-p27-stage-b).
- [x] Establish memory/disk budgets from actual retained data, including AA,
  temporary snapshots and loading buffers. At 3024x1964, direct CPU sample arrays
  alone are approximately 74 MiB without orbit-trap distances or 119 MiB with
  them, before masks, AA and other overhead. Compression gains and I/O latency
  require measurement; these sizes are arithmetic estimates, not RSS evidence.
  Measured (2026-11-16): files match the estimates (73.6 MiB, 118.9 MiB with
  orbit-trap distances, plus 38 MiB of AA for a Refined 3024x1964 view);
  warm-cache reads take 17–36 ms at 3024x1964; peak RSS on a disk hit was
  21–63% below the cold miss. Deflate halves typical frames but inflating
  them takes 8–10 times the read, so compression is rejected; 1 GiB (about
  nine such views with AA) is retained. See the
  [Stage B validation](../../benchmarks/STAGE_B_PERSISTENCE_VALIDATION.md#disk-sizes-compression-and-read-latency).
- [x] **Investigate nondeterministic AA recalculation.** Found during AA
  persistence verification (2026-11-15, macOS, deep Mandelbrot in Fast mode at
  2592x1674): two AA passes over the same restored base frame produced
  different colors at 1,687 pixels (up to 7/255 per channel), and two launches
  with an empty frame store differed as well, so persistence is not the cause.
  Find the source (for example the merge order of concurrent sample batches,
  candidate selection that depends on tile completion order, or sample-cache
  budget rejection), then make the AA output deterministic for an unchanged
  frame, coloring and mode, or document and bound any accepted difference.
  Add a regression test that compares repeated passes pixel by pixel, including
  deep zoom. Correctness acceptance below compares restored AA with recalculated
  AA and depends on this item.
  Resolved (2026-11-15): the deep AA samplers chose recovery references by
  worker scheduling. Mandelbrot's precise sampler shared a pool of references
  built at whichever glitched samples came first, bounded by a first-come
  count; Julia kept per-worker references. A glitched sample's value therefore
  depended on timing. Both now use the recovery reference of a fixed lattice
  point near the sample (16 pixels apart, cached within a bounded count that
  affects only rebuilding), then exact iteration. Batch merge order, candidate
  selection and sample-cache rejection do not change colors. Portable tests
  sample a glitch-heavy Mandelbrot view (`-2`, `1e-14`) and a Julia recovery
  view in opposite orders, and compare repeated multi-worker deep and standard
  AA passes pixel by pixel; the order tests fail on the previous samplers. The
  deep Mandelbrot base render then still shared a scheduling-dependent
  reference pool; see the next item.
- [x] **Make deep Mandelbrot base rendering deterministic.** The perturbation
  backend's shared recovery reference pool is filled in glitch-discovery order
  and capped at 64 references, so two cold renders of a glitch-heavy view can
  differ in a few pixels (seen as differing AA candidate counts after cold
  starts during AA persistence verification, 2026-11-15). Apply a
  coordinate-determined recovery choice like the deep AA samplers, measure
  first-visible latency and completion on glitch-heavy and BLA-friendly scenes
  against the current backend, and add a repeated-render pixel comparison.
  Done (2026-11-16): a glitched base pixel uses the recovery reference of its
  fixed lattice point, like the deep AA samplers (the origin point reuses the
  primary orbit), then exact iteration. Scalar and scaled-delta perturbation
  track a rounding bound on `z` while it stays within 1e-12 of `|z|` and send
  escape decisions inside it to exact iteration; independent review found that
  the lattice references otherwise accepted wrong first-iteration decisions near
  the escape radius (161x97 at `-2.000000000000001`, `7e-15`: 388 wrong pixels
  against 222 on the previous backend; none remain), and that deep AA samples
  whose offset loses pixel resolution as a double were decided wrongly (now
  scaled deltas with exact conversion). Stored frames and AA moved to version 3.
  Portable tests require bit-identical samples across tile orders and worker
  counts and compare complete glitch-heavy frames with exact iteration. In the
  JavaFX pipeline (matrix 9.1-v4, which adds the antenna view `-2`, `1e-14` as
  `deep-antenna`), completion passes non-inferiority on `deep-bla` and
  `deep-glitch` (+1.9%), first visible publication keeps equal 3-5 ms medians
  with inconclusive intervals, and on `deep-antenna` the previous backend
  rendered a different frame on every render while the candidate rendered one
  verified frame, 860 ms against 1,028 ms by median (exploratory). Frames
  beyond double range cost about 14% more in screening. See the
  [results](../../benchmarks/DEEP_BASE_DETERMINISM_RESULTS.md).
- [x] **Decide uncertain escapes in deep Mandelbrot perturbation.** Found while
  making base rendering deterministic (2026-11-16): the BLA loop accepts an
  escape decision even when `|z|^2` lies within rounding error of 4, and the
  scalar and scaled loops stop checking once their rounding bound exceeds 1e-12
  of `|z|` on long chaotic orbits, where they rely on the glitch criterion. Bound
  the state error as the deep Julia sampler does, or treat near-radius
  decisions as unreliable, and send them to recovery or exact iteration;
  measure the cost on the deep matrix fixtures and compare complete frames
  with exact iteration.
  Done (2026-11-17): reference orbits take the exact sign of `|Z|^2 - 4` (a
  rounded margin made the antenna reference `-2 - 2e-59 i` escape at 62
  instead of 1) and continue while `|Z| <= 4` after escaping; BLA blocks skip
  no escape test where the reference is near the radius, bound their own
  error, and a pixel whose untracked BLA pass reaches an escape test within
  1e-4 of the radius is redone with the error bound; decisions inside the bound
  are settled from the exact reference margin before recovery or exact
  iteration; the bound stays informative up to 1e-6 instead of 1e-12, and
  recovery results count only within their own bound. Stored frames and AA
  moved to version 4. Complete 161x97 frames match exact iteration on
  `deep-bla`, `deep-boundary` and `c = 2` at `1e-400`, and Newton-placed
  near-radius pixels (wrong in 18 of 32 cases before) all match. A full Julia-style
  rejection was not adopted: almost every `deep-glitch` pixel exceeds the bound
  long before escape. Chaotic divergence of double iteration is unchanged and
  is a limit of double paths, not of the escape decision: 9 of 15,617
  `deep-glitch` pixels differ from exact iteration, like direct double
  rendering at standard zoom. Timing (paired non-inferiority, 1512x982):
  completion passes on `deep-glitch` (+0.8%) and is inconclusive on `deep-bla`
  (B/A 0.995, interval to 1.052); first new region is inconclusive on both,
  about 0.1 ms (4%) later on `deep-bla` with an interval above 1.0.
  Exploratory: `deep-boundary` unchanged, the antenna view about 5 times faster
  (872 to 163 ms) since almost no pixel needs exact iteration. See the
  [results](../../benchmarks/UNCERTAIN_DEEP_ESCAPES_RESULTS.md).
- [x] **Correctness acceptance (macOS):** compare stored/restored samples and complete
  displayed frames with their source, including deep Mandelbrot and Julia,
  other presets, palette changes, all display modes and parameter changes.
  Cover exact hits, eviction/misses, pan in all directions, zero/no overlap,
  resize/DPI changes, iteration changes, rapid switching, cancellation and close
  during writes. Prove fully compatible hits perform no base or AA resampling;
  partial AA retention computes only missing work. Test format invalidation,
  interrupted/corrupt writes and read-only/unavailable storage. Run portable
  and relevant JavaFX tests plus manual switch/restart checks; report platform
  coverage separately.
  macOS status (2026-11-16): automated restarts of the production main view
  matched samples and ARGB across store disabled, miss, hit and palette
  changes for standard, deep Mandelbrot and deep Julia views with and without
  Wide Preview; portable tests now also cover every preset, deep Julia,
  read-only storage and close during a write. Independent verification
  (2026-11-16, macOS only) reran the checks and the manual restart scenario,
  and left two items open: the DPI change below, and Windows and Linux,
  now tracked as a separate item in [open checks](ACCEPTANCE.md#render-persistence).
  - [x] **DPI change between launches.** Only same-scale resizes were
    covered. Store a frame at one display scale, launch at another, and
    confirm that the incompatible stored frame and its AA are not used and
    the scene renders again correctly at the new scale.
    Done (2026-11-17, macOS, JavaFX test): a restored view keeps its exact
    viewport, so the render size follows the display scale. Restarting the
    same 160x100 pt window at another scale (1x to 2x, 2x to 1x, 1x to
    1.5x, 1.25x to 1x) calculates and antialiases the view again, with
    samples and ARGB identical to a launch without a store, and keeps the
    first scale's entry, which a return to that scale restores without base
    or AA work. A scale change that keeps the pixel size (320x200 pt at 1x
    and 160x100 pt at 2x, either way, or 240x150 pt at 1x and 160x100 pt at
    1.5x) has the same render grid and is an exact hit with no base or AA
    work and identical samples and ARGB. A launch in a shown window, whose
    surface takes the scale the window reports at startup, covers both cases
    after a frame stored at the other scale (1x or 2x): every calculated and
    every shown frame uses the window's scale and the exact restored viewport,
    a frame stored at another render size is never shown, and a matching one
    is the only frame shown, with its AA and no AA work; a check that applies
    the window's scale late fails both. A miss depends on the rounded render size (logical size times
    scale, up to even pixels), not on the scale itself. A launch after
    changing the system display scale or on another physical display was not
    run.
- [x] **Performance acceptance:** predeclare limits and compare cold misses,
  warm memory hits and disk hits at realistic window sizes, including deep
  zoom. Measure switch/startup-to-visible latency, full completion, shutdown,
  peak RSS, retained memory and disk usage. Cache overhead must remain bounded;
  publish a retain/reject decision before marking either stage complete.
  Stage B restart limits on macOS (2026-11-16): retained. Every predeclared
  restart limit passed for cold misses and disk hits, each in a new JVM (the
  deep 1696x1188 miss overhead after a predeclared confirmatory rerun);
  closes took at most 129 ms. See the
  [Stage B validation](../../benchmarks/STAGE_B_PERSISTENCE_VALIDATION.md).
  Warm memory hits on the same scenarios (2026-11-16, returns within one
  launch): every predeclared limit passed. Memory hits are exact and do no
  base or AA work, with a store cost of −7.0% to +0.7%. Disk hits take
  10.3–28.0% of the cold miss, and memory hits 47.6–124.6% of the disk hit
  (deep differences are within one display refresh). Windows and Linux
  measurements are separate.

Preliminary engineering estimates, including tests and application checks:

| Increment | Estimated effort |
| --- | --- |
| Retain base frames across fractal switches | 1–2 days |
| Retain AA across switches | Additional 2–3 days |
| Persist completed base frames | Additional 3–5 days |
| Persist AA data | Additional 2–4 days |

These are planning ranges from code inspection, not measured commitments.
Include last-scene restoration in Stage A planning and refine the estimate after
its history/settings semantics and the snapshot/serialization design are fixed.

## Animation and video export

### Journey video on macOS

JOURNEY · 2026-12-15 · `bca2f891` · macOS 27.2.1, Apple M3 Pro.
[Journey v1](../architecture/JOURNEY_VIDEO.md) uses CPU rendering and JDK
ImageIO. [Other platforms](ACCEPTANCE.md#journey-video-export) remain open.

Surefire recorded Oracle JDK 26.0.1 for all five test classes (27 non-FX
and 46 FX tests). The manual editor fixture, export and recovery runs,
time and RSS measurements, and `ImageIcon` playback used Microsoft OpenJDK
25.0.4 (patch 1, build +1-LTS, Microsoft-14951866), selected with
`/usr/libexec/java_home -v 25`. The Apple ImageIO checks ran separately in Swift.

- [x] **Editor and file panels.** In a temporary launcher fixture, supply
  `JourneyWindow` with two Mandelbrot ICE snapshots, home (−0.75, 0, span 2.4)
  and (−0.6, 0.15, span 0.6). Capture each with Add Current View. In system
  dark and process-local light appearance, Open, Save As and Export GIF
  opened standalone AppKit windows with all buttons visible. Escape preserved
  the draft. Save As, remove the second capture, toggle Antialias and reopen.
  Both cameras, 5 s, 24 fps, 640×360 and quality (dark Antialiased, light
  Base) matched. The fixture replaced main-window navigation only.
- [x] **Timeline and output.** Run `./mvnw -Dtest=JourneyExportTest,JourneyWindowChooserTest,JuliaVideoGifExportTest test`
  and `scripts/ci/run-fx-tests MainMenuBarFxTest,MacSystemMenuFxTest`.
  The [Journey tests](../../src/test/java/com/shangin/fractal/export/JourneyExportTest.java)
  cover exact anchors, reversible deep zoom, Julia and palette interpolation,
  formula cuts, invalid inputs and all three decoded 16×16 AA frames against
  standalone PNGs. The FX tests cover menu integration, committed captures,
  appearance changes and cancellation. Shared GIF tests inject frame and
  trailer write failures.
- [x] **Recovery and failures.** Save the same cameras with Base quality at
  1280×720, 5 s, 24 fps. Start with an existing GIF destination containing
  sentinel bytes. Cancel `JourneyExport.export` at 40 completed frames.
  Flip one bit at byte offset 20,000,000 of the cache and truncate one byte
  from its end. Making the cache read-only caused `AccessDeniedException`.
  The sentinel survived cancellation and failure. Restore write access,
  reopen the project and export into the same directory. Both the repaired
  cache and GIF matched clean output byte for byte. The cache tests also
  reject incompatible projects and retain intact records. In a separate JVM,
  deregistering GIF writers from `IIORegistry` preserved the destination and
  removed staging on encoder startup failure.
- [x] **Offline cost.** In a fresh JVM with `-Xmx1g`, time project open through
  export return with a monotonic clock and measure process peak RSS with
  `/usr/bin/time -l`. One clean run took 12.27 s for 120 frames, including
  encoding and cache writes, with 366,411,776 bytes peak RSS, 442,373,803
  bytes of cache and a 12,608,977-byte GIF. The resumed export took 12.05 s
  including encoding from frame zero. These observations establish no speedup.
- [x] **Playback and its limits.** Apple ImageIO decoded 120 frames with
  loop count zero (infinite). Inspect frames 0, 60 and 119 for the move
  between the two cameras. Each cumulative delay through frame `i` matched
  `round((i + 1) × 100 / 24)` hundredths, totaling 5.00 s. Apple
  `CGAnimateImageAtURLWithBlock` delivered indices 0–119 twice in order and
  returned to zero. Successive frame-zero callbacks were 6.71 and 6.99 s
  apart. JDK `ImageIcon` took 6.65 and 6.24 s per 120 `FRAMEBITS` events,
  versus 5.55 s per loop at 160×90 with identical delays. The file meets the
  encoded timing contract. Neither player sustained real time at 720p.

### Julia parameter video from Explore Julia Parameters

The first, narrower video milestone. The Julia view, formula, palette and
iteration limit stay fixed; only the binary64 constant `c` moves along a path on
the Mandelbrot map, so it needs no deep-zoom coordinate interpolation and no
transitions between scene types. The encoder pipeline it introduces is reused
by [Journey video export](ACCEPTANCE.md#journey-video-export).

Owner decisions (2026-11-28):

- Path: keyframe points placed on the map, joined by a centripetal Catmull-Rom
  spline through the points; points can be moved and deleted.
- Timing: uniform speed by path length with eased start and end; slowing near
  the Mandelbrot boundary is an option.
- Initial formats: PNG image sequence on every platform; MP4 (H.264, HEVC)
  through AVFoundation on macOS only. No bundled ffmpeg or other encoder.
  Owner decision (2026-12-04): an animated GIF file through the JDK GIF writer
  replaces the PNG image sequence on every platform; resume is dropped with it.
- Fast GPU quality is a labeled draft: its frames need not match PNG export,
  and it is unavailable (not silently replaced by CPU) without GPU support.
- Histogram coloring is not available for video; the dialog explains why.
- Fast GPU draft (2026-11-29): the bright-point filter is a dialog option,
  recorded in the job manifest.

Original implementation order: path and timeline model -> CPU rendering and
PNG sequence -> path editor and preview -> MP4 -> Fast GPU. The first end-to-end result checks the
path, framing, frame quality and cancellation before codecs and the GPU add
their own acceptance.

#### Implemented video components

- [x] **Path and timeline model:** an immutable animation description holding
  the base Julia scene, keyframe points, interpolation, timing mode, duration,
  frame rate, output size, render quality and format. One deterministic
  timeline shared by preview and export:
  - frame count is `round(duration × fps)` (half up, at least 2); frame `i`
    has timestamp `i / fps`, so 5 s at 30 fps gives 150 frames, frame 0 shows
    the first point. In One way, frame 149 shows the last point exactly and stays on screen
    until the end of the fifth second;
  - the actual duration is `N / fps` for the rounded frame count `N` (1.05 s at
    30 fps gives 32 frames, about 1.067 s); the dialog shows it, and preview,
    MP4 timestamps and tests use it; a PNG sequence's duration follows from the
    frame rate in its manifest;
  - two points give a straight segment; consecutive coincident points are
    merged (a path that collapses to one point is rejected); the curve may leave
    the visible map area, and `c` outside the map is allowed as long as it is
    finite;
  - boundary slowdown uses a boundary field computed for the export at a fixed
    resolution and iteration count recorded in the job, never the explorer's
    asynchronously loaded thumbnail field, so repeated exports give identical
    `c` values; the offline timeline is built only after that field is ready.

  Validate before any rendering: at least two distinct points, size limits,
  even dimensions for MP4, frame rate and duration bounds, estimated frame count
  and disk space. Test the frame index -> `c` mapping without rendering. An
  editable animation project file stays optional.
  Implemented (2026-11-28): `JuliaVideo`, `JuliaVideoPath`, `JuliaVideoTimeline`
  and `JuliaVideoBoundaryField`; see
  [Julia video job](../architecture/JULIA_VIDEO_JOB.md). The disk-space check
  covers PNG sequences; MP4 storage is estimated with the MP4 encoder settings.
- [x] **Render job manifest:** a versioned JSON manifest written with every job:
  scene snapshot, path, timeline, output size, render quality and the AA
  algorithm version, format and encoder settings. Resume compares the manifest
  and skips only complete frames of a compatible job.
  Implemented (2026-11-28): `JuliaVideoJobManifest` schema version 1 with strict
  resume compatibility (identical manifest, PNG sequence only). Detecting complete
  frames belongs to the PNG sequence writer. MP4 encoder settings are recorded
  in schema version 2. Since the GIF replacement (2026-12-04) GIF uses schema
  version 3, version 1 is no longer read, and no format resumes.
- [x] **Offline CPU frame rendering:** render frames off the JavaFX thread with a
  bounded render -> encoder queue, frame N of M progress with remaining-time
  estimate, and cancellation that waits for workers to stop. Reuse the PNG
  export pipeline and its framing: changing the aspect ratio keeps the exact
  center and decimal vertical span of the Julia view, with square pixel spacing
  ([PNG export](../architecture/PNG_EXPORT.md#contract)). The iteration limit
  is fixed for the whole video. Base is the export base pass without AA.
  Antialiased uses the same fixed adaptive algorithm as PNG export (regular
  2×2–8×8 samples, `AdaptivePngExportService`), not the interactive display
  modes in `AntialiasSettings`; the manifest records the algorithm's version
  identifier, and it works when interactive AA is off.
- [x] **PNG sequence writer:** a new job requires a destination folder empty
  apart from recognized OS metadata. This prevents frames of an earlier
  sequence from remaining after a shorter export. A folder with export files is
  accepted only to resume the job of a compatible manifest found there. Each
  frame is written through a temporary file and moved into place when complete.
  After cancellation or failure the completed frames stay for resume; partial
  frames are removed.
  The offline renderer and sequence writer are documented in
  [Julia video job](../architecture/JULIA_VIDEO_JOB.md).
  Replaced (2026-12-04) by the GIF writer below.
- [x] **GIF writer:** one looping animated GIF per job through the JDK GIF writer
  on every platform, with a local palette of at most 256 colors per frame,
  frame delays in hundredths of a second without accumulated rounding (frame
  rate at most 50) and the job manifest as a comment. The file is staged beside
  the destination and published whole; cancellation or failure leaves an
  existing destination untouched, and every export starts from the first frame.
  See [GIF files](../architecture/JULIA_VIDEO_JOB.md#offline-cpu-export-and-gif-files).
- [x] **Path editor in Explore Julia Parameters:** add, move and delete points on
  the map, draw the spline, and preview motion along the shared timeline with
  the live renderer. See [the map workflow](../platform/MACOS_UI.md#julia-parameter-video-path).
- [x] **Export dialog and progress:** size presets (720p, 1080p, 1440p, 4K) and a
  custom size, duration, frame rate, render quality, format and destination.
  The native macOS sheet and JavaFX fallback offer Base and Antialiased GIF
  (PNG sequences until 2026-12-04). The dialog shows the frame count, rounded duration and storage
  estimate. The progress window supports cancellation, and export errors reopen
  the entered settings.
  See [the export workflow](../platform/MACOS_UI.md#export-a-julia-parameter-video).
- [x] **macOS MP4 encoder:** H.264 and HEVC through AVFoundation in the
  `src/main/macos` bridge. Add a separate MP4 compression group (codec and
  quality/bitrate) to the export dialog. Before rendering, check that each
  codec accepts the chosen size and compression settings for the MP4 container (for example
  `AVAssetWriter canApplyOutputSettings:forMediaType:`). Report a missing or
  failing native bridge (MP4 disabled with a reason, GIF still available,
  startup on other platforms unaffected) separately from a failure of one job.
  The file is written to a temporary file and published whole only after
  successful completion; cancellation or failure leaves an existing destination
  untouched, and MP4 export restarts from the beginning. See
  [macOS MP4 encoding](../architecture/JULIA_VIDEO_JOB.md#macos-mp4-encoding)
  for the implementation and codec tests.
- [x] **Fast GPU draft rendering:** requires an explicit change of the current
  GPU contract, which forbids exporting the approximate Julia preview
  ([Julia GPU paths](../platform/GPU_RUNTIME.md#julia-gpu-paths)); the file
  and dialog must label the output as an approximate draft. Check suitability
  for the whole sequence before rendering: output grid, palette and every `c`
  of the timeline, not only the keyframes. Decide whether the bright-point
  filter applies. Define behavior when the device is lost mid-job (stop with a
  stated error, no CPU substitution). Compare with
  the CPU reference to measure spatial differences and temporal flicker on
  motion rather than a single per-pixel tolerance, since boundary pixels may
  differ by the full color range.
  Implemented (2026-11-29): `JuliaVideoGpuDraft` with manifest schema version 4
  (kernel, filter and device), PNG and MP4 (GIF and MP4 since 2026-12-04), a **Bright points** dialog option,
  and a whole-timeline check that includes the GPU memory budget; see
  [Fast GPU draft](../architecture/JULIA_VIDEO_JOB.md#fast-gpu-draft). The
  CPU comparison on Apple M3 Pro is in
  [GPU Julia results](../../benchmarks/GPU_JULIA_RESULTS.md#fast-gpu-draft-video-2026-11-29);
  other GPUs and 1080p/4K sequences belong to acceptance.

#### Julia video acceptance

Development Mac, 2026-12-13 (M3 Pro, production revision `4a72cfd`).
Reproduce the model, CPU, GIF, manifest and native MP4 checks with
`caffeinate -di ./mvnw -Dfractal.mp4.tests=true '-Dtest=JuliaVideo*,!JuliaVideoGpuDraftNativeTest,!JuliaVideoExportFxTest' test`
(119 passed) and `caffeinate -di ./mvnw -Pgpu-smoke test` (13 passed).
The latter includes the 48-frame 640×360 draft comparison against CPU Base
with the bright-point filter both off and on.

- [x] **Timeline and rendering.** `JuliaVideoTest`, `JuliaVideoPathTest`,
  `JuliaVideoTimelineTest`, `JuliaVideoBoundaryFieldTest` and
  `JuliaVideoPlaybackClockTest` cover rounded counts and durations, timestamps,
  endpoints, coincident and two-point paths, cyclic playback and repeatable
  boundary slowdown. Before encoding, `JuliaVideoGifExportTest` compares
  every Base fixture frame in order against the CPU base pass and Antialiased
  frames against standalone PNG, including a deep zoom. Both writers use
  `JuliaVideoFramePipeline`.
- [x] **Encoding.** `JuliaVideoGifExportTest` decodes all three playback modes
  with ImageIO and checks dimensions, count, per-index colors, delays and
  looping. Mean absolute channel error is at most 8 for quantized frames.
  `JuliaVideoMp4ExportTest` uses AVFoundation for H.264 (all modes) and HEVC
  (One way), checking dimensions, count, timestamps, total duration and
  ordering against the corresponding pre-encode frames (mean absolute RGB
  channel error below 12 and closer than any other fixture frame). Both
  suites read embedded manifests. `JuliaVideoJobManifestTest` covers schema
  selection, round trips and rejection of inconsistent jobs against the
  [job contract](../architecture/JULIA_VIDEO_JOB.md).
- [x] **Failure handling.** The same suites cover invalid inputs, cancellation
  during render-ahead, GIF encoding and MP4 finalization, injected stream
  failures during GIF frame and trailer writes, a failing MP4 progress
  callback, loss of the draft GPU, staging cleanup and preservation of
  existing destinations. Write errors are simulated. No physical disk was
  filled and no AVFoundation hardware failure was forced.
- [x] **Export measurements.** [Results and runnable probes](../../benchmarks/JULIA_VIDEO_EXPORT_RESULTS.md)
  cover time and final storage for 1080p and 4K at
  300 and 1000 iterations, Base, Antialiased and Fast GPU draft, GIF,
  H.264 and HEVC. Short jobs under sleep inhibition, separate from 9.9.
  Recorded single-run peak process RSS did not reproduce reliably: in an
  independent rerun 30 of 36 cases agreed within about 20%, and the other
  six, four of them GIF, were 1.4–5.7x higher. Decreases were at most
  about 18%. The cause was not established. It is not
  comparable across cases and is not a memory budget.
- [x] **Playback and UI on the development Mac.** All 36 retained clips
  played through ImageIO (two GIF cycles) or AVPlayer (MP4 to end).
  `scripts/ci/run-fx-tests 'JuliaVideoExportFxTest,MacModalWindowsFxTest#videoSheet*+juliaVideoSheet*'`
  passed 16 tests, including focus after invalid input in JavaFX and
  AppKit, native light/dark validation, Enter, progress and retry.
  `scripts/ci/run-fx-tests --fallback JuliaVideoExportFxTest` passed six,
  with three MP4-dependent tests skipped without the bridge (passed above).
  For visual inspection of both appearances, Escape, Enter, save-dialog
  Cancel and the [export workflow](../platform/MACOS_UI.md#export-a-julia-parameter-video),
  see the earlier UX-6–UX-9 acceptance below on `e3c6f49`. No new manual
  walkthrough. Since that candidate through `4a72cfd`, the only production
  source change was the main canvas focus-gain repaint in `FractalSurface`.
  To support it, the same commits export `javafx.graphics/com.sun.prism`
  to the application in the Surefire `argLine` and `javafx:run` options of
  `pom.xml`, the IntelliJ macOS run configuration, the packaged macOS image
  and two benchmark launch scripts. The rest are tests and documentation.

See [other environments](ACCEPTANCE.md#julia-video-acceptance) for remaining checks.

### Explore Julia and animation export UX

Accepted editor work in original priority order. See
[execution order](../../ROADMAP.md#execution-order) for follow-ups.

- **Critical** (UX-1–UX-2) — keep the map visible and protect the draft.
- **High** (UX-3–UX-7) — improve editing, preview and export.
- **Normal** (UX-8–UX-9) — add playback and framing tools.

These changes define the [current map and export workflow](../platform/MACOS_UI.md#julia-parameter-video-path).
Keep the existing video acceptance checks above. Check each visible change
in light and dark appearance, with keyboard and pointer input, on native
macOS and the JavaFX fallback.

Accepted (2026-12-12, M3 Pro, macOS, candidate `e3c6f49`): `./mvnw clean test`
(1236 tests, 340 opt-in skips), `scripts/ci/run-fx-tests` (362 tests, 7
skips), `scripts/ci/run-fx-tests --fallback` with the default routing classes
plus `JuliaGpuModeFxTest` and `JuliaVideoExportFxTest` (233 tests, 7 skips) and
`JuliaGpuModeFxTest#mapRemainsVisibleAboveFullScreenOwner` with
`-Dfractal.fx.fullscreen=true` passed. The running app was checked by hand in
dark and light appearance, natively and as the JavaFX fallback
(`-P!macos-native-menu`); exported GIF and MP4 files were decoded with
ImageIO/AVFoundation. GPU failure injection, Shift-drag, signed zeros,
adjacent doubles, overlapping points and CPU/GPU keyframe cancellation rely on
the FX and unit tests. Windows and Linux were not checked.

- [x] **UX-1. Diagnose and fix map disappearance.** Trace clicks on the
  Mandelbrot map and main canvas separately. Distinguish window closure,
  loss of stacking order and render failure before choosing a fix. Keep one
  non-modal utility panel above its owner, including in full screen. Allow
  main-window interaction, follow app switching without global always-on-top,
  and bring the same panel forward when reopened. Test focus changes, resize,
  repeated clicks and injected GPU failures. On GPU disablement or failure,
  continue interactive exploration on CPU when supported. Otherwise pause
  with a reason and a way to resume. Preserve the last visible point and
  draft. Fast GPU draft export still fails explicitly on GPU loss.
  Accepted: the map stayed above its owner during main-window clicks, repeated
  clicks in full screen, resize and export; it went behind another app and
  returned with FractalLens.
- [x] **UX-2. Keep the draft for the session.** Store ordered points,
  selection, duration, motion options and last export settings independently
  of the panel. Restore them after closing and reopening, switching away
  from Julia and back, or recovering from a render failure. Confirm **Clear
  Path** for a nonempty path. Cancelling must preserve all edits. Clearing
  the draft must leave a running export's snapshot intact.
  Implemented (2026-12-11): `JuliaVideoPathDraft`, owned by each main
  window's `FractalView`, holds keyframes, selection and boundary slowdown;
  duration and other export settings stay in the window's
  `JuliaVideoExportWindow`. **Clear Path** uses a JavaFX confirmation owned by
  the map, which is itself JavaFX until UX-3. See
  [Julia parameter video path](../platform/MACOS_UI.md#julia-parameter-video-path).
  Accepted: points, selection, playback mode, duration and frame rate
  survived closing the map and switching to Mandelbrot and back; **Clear Path**
  asked first, Escape kept the draft, and clearing during a fallback export
  left the export rendering.
- [x] **UX-3. Separate Explore and Path.** Open **Explore Julia…** with an
  **Explore / Path** segmented control and a stable window width. Try a
  360 × 247 logical-point map. Use native macOS controls, spacing, accent
  and accessible system symbols where available. Keep rendering and path
  logic shared with JavaFX. Explore shows live Re/Im and **Move speed**,
  retaining click, drag and Shift-drag behavior. Path replaces these with
  selected-point controls, duration, **Slow near boundary**, secondary
  **Preview** and primary **Export…**. Show contextual guidance until two
  distinct points exist. Verify switching modes keeps the draft and that
  map scaling preserves coordinate mapping and movement speed.
  Accepted deviation (owner decision, 2026-12-11): the map stays one JavaFX
  window, so its controls, including the **Explore / Path** segmented
  control, are JavaFX controls styled after macOS (system accent, spacing)
  on every platform, with no AppKit control or SF Symbol. Acceptance checks
  this styled control instead of a native one. A native `NSSegmentedControl`
  over the JavaFX window, with its Tab-focus hand-off and JavaFX fallback, is
  deferred. Accepted with this deviation in both appearances; the menu item
  keeps the name **Explore Julia Parameters…** used by the documentation.
- [x] **UX-4. Edit precise keyframe coordinates.** Show **Point i of n**,
  previous/next, add from current Julia and remove controls. Keep click to
  append or select, drag to move and Shift-drag at one-tenth sensitivity.
  Update Re/Im and the spline during dragging. Use shared Julia validation
  and round-trip binary64 text for editable Re/Im. Support paste, negative
  values, exponents and off-map points. Enter applies both fields, Escape
  reverts the edit, and Delete removes a point only outside text editing.
  Keep invalid drafts with inline errors. Test overlapping points, signed
  zero, adjacent doubles and edits that leave fewer than two distinct points.
  Accepted: click, drag, arrows, Delete, pasted and typed negative and
  exponent values, Enter, Escape and the inline error behaved as specified.
- [x] **UX-5. Show the selected Julia frame.** Temporarily render the
  selected or edited keyframe in the main view without changing scene
  history. Reject stale frames on rapid selection, drag or preview start.
  Restore the committed view on exit unless a newer main-window action
  supersedes it. Test CPU and GPU paths and cancellation during rendering.
  Implemented (2026-12-12): `JuliaVideoPathEditor` shows the keyframe through
  the map's transient point render on each selection, drag or applied edit; a
  new selection renders at once and cancels the frame in flight, a drag lets
  it finish, and Preview replaces a keyframe frame in flight with its first
  frame. Leaving Path, closing the map or
  deselecting the last point restores the committed view; a main-window
  render, including one still waiting after a resize or navigation,
  supersedes the display. FX tests cover CPU and GPU, cancellation
  during rendering and history. See
  [Julia parameter video path](../platform/MACOS_UI.md#julia-parameter-video-path).
  Accepted: selecting, dragging and applying edits showed the keyframe;
  Explore, closing the map and a resize restored or superseded it.
- [x] **UX-6. Share timing between Preview and Export.** Use one duration
  (initially 5 seconds), target fps, boundary slowdown and timeline. Keep
  **Move speed** exclusive to Explore. Reflect export edits back in Path.
  Preview may skip intermediate frames under load while preserving endpoints
  and playback timing. Compare timestamps and actual duration against MP4
  and encoded GIF delays, including fractional durations and changed fps.
  Implemented (2026-12-12): the path draft holds the shared duration and
  frame rate; the export settings open with them and write accepted values
  back to Path, which shows the frame rate beside **Duration**. Preview plays
  the job timeline on `JuliaVideoPlaybackClock`, whose frame starts and end
  match MP4 timestamps and encoded GIF delays to the nearest hundredth in unit
  tests. FX tests cover the round trip and a changed frame rate. See
  [Julia parameter video path](../platform/MACOS_UI.md#julia-parameter-video-path).
  Accepted: Preview played and restored the view; Path took 20 fps back from
  GIF settings; decoded MP4 (2.5 s, 30 fps) had 75 frames at `i / 30` and a
  2.500 s duration; decoded GIFs had 100 frames of 0.05 s.
- [x] **UX-7. Simplify Export Julia Animation.** Put format first. Default
  to MP4 when available on macOS, otherwise GIF. Remember the last available
  format and separate resolution, fps and quality choices per format.
  - MP4 defaults to 1080p at 30 fps. Keep 720p through 4K and Custom.
    Collapse H.264/HEVC and average bitrate under **Advanced** (initially
    H.264 at 20 Mbps). Explain MP4 unavailability while keeping GIF usable.
  - GIF defaults to 640 × 360 at 20 fps. Offer 480 × 270, 640 × 360,
    800 × 450, 960 × 540, 1280 × 720 and Custom. Explain continuous looping,
    256 colors per frame and the 50 fps limit. Hide MP4 controls.
  - Offer fps presets and Custom. Show dimensions only for custom sizes.
    Label Base, Antialiased and Fast GPU draft as **Standard**, **High** and
    **Draft (GPU)**. Only the draft shows **Reduce isolated bright points**
    and the approximation warning. Keep manifest semantics and GPU checks.
  - Show frame count, actual duration and estimated size (upper bound for
    GIF) before **Continue…** opens the save dialog. Check format switching,
    hidden-field validation, cancellation, background progress and retry
    with the submitted values in both dialogs.
  Implemented (2026-12-12): both dialogs use shared format-specific settings,
  conditional fields and estimates. Continue updates Path and remembers the
  submitted format in this window. See [Export a Julia parameter video](../platform/MACOS_UI.md#export-a-julia-parameter-video).
  Accepted: defaults, per-format settings, **Advanced**, quality labels,
  draft-only fields, estimates, invalid custom size, Escape, Enter, save-dialog
  Cancel, background progress and export cancellation (no file left) in the
  native sheet and the JavaFX dialog.
- [x] **UX-8. Add playback modes.** Keep **One way** as the existing path.
  Add **Ping-pong** and **Closed path** to the shared timeline and versioned
  job description. Define duration per cycle, endpoint sampling and the
  closed spline's seam. Verify direction changes, continuity across the loop,
  short paths and boundary slowdown in Preview and decoded GIF/MP4 playback.
  Keep older manifests reproducible.
  Implemented (2026-12-12): Path selects one cycle for Preview and Export.
  Ping-pong samples the turn once. Closed path wraps the spline, or retraces
  a two-point line. See [Timeline](../architecture/JULIA_VIDEO_JOB.md#timeline).
  Accepted: decoded Closed path (three points), two-point Closed path with
  boundary slowdown and Ping-pong MP4 frames turned once and ended next to
  their first frame.
- [x] **UX-9. Scrub and preview framing.** Add a time slider to Path and
  show the export crop in the dialog or as a main-view overlay. Preserve
  center and vertical span. Compare scrubbed positions and framing with
  exported frames at matching and differing aspect ratios, including custom
  sizes. Check rapid seeking, resize, cancellation and restoration of the view.
  Implemented (2026-12-12): Path seeks by export frame and both settings
  dialogs show a main-view framing guide. Accepted: frame 30 of a decoded
  640 × 360 GIF matched the view scrubbed to 1.500 s; a 300 × 300 custom size
  shaded the sides, and an invalid size hid the guide.

### Julia keyframe order on macOS

**UX-12.** Graphical checks on 2026-12-19 with application sources
`ef9d182` and the tests in this change, macOS 27.2.1 arm64, JDK 26.0.1,
JavaFX 26.0.2. [UX-11](#julia-path-history-on-macos) passed previously.

- [x] AppKit build, GIF and native H.264 MP4 (18 FX cases).
- [x] JavaFX fallback, GIF (14 FX cases). MP4 was disabled with the
  encoder's explanation visible in the settings dialog.

Reproduce with the following [FX wrapper](../../scripts/README.md)
selectors in an active desktop session.

```sh
scripts/ci/run-fx-tests 'JuliaGpuModeFxTest#keyframe*+videoPathEditorDrawsAndPlays*+clearingThePathKeeps*+keyboardRedoStill*,JuliaVideoExportFxTest#fallbackKeeps*+progressFinishes*+reordered*+mp4Progress*'
scripts/ci/run-fx-tests --fallback 'JuliaGpuModeFxTest#keyframe*+videoPathEditorDrawsAndPlays*+clearingThePathKeeps*+keyboardRedoStill*,JuliaVideoExportFxTest#fallbackKeeps*+progressFinishes*+reorderedGif*'
caffeinate -di ./mvnw -Dfractal.mp4.tests=true -Dtest=JuliaVideoMp4ExportTest,JuliaVideoGifExportTest,JuliaVideoPathDraftTest,JuliaVideoProjectTest test
```

1. `JuliaGpuModeFxTest` drove the [Keyframes](../platform/MACOS_UI.md#julia-keyframes)
   commands in a shown editor. Duplicate and insert in the middle, move
   earlier and later, reverse and Start Here each passed an undo/redo
   cycle with ordered points, selected index, gold overlay pixel and
   displayed main-view parameter checked. Editing the second copy kept
   the first intact. Saving and reading the reordered project and replacing
   a changed draft restored the snapshot. Also covered coincident hits,
   the 1,024-point limit, keyboard redo and drag, pending input and preview
   locks.
2. After reversal, published preview parameters followed the export
   timeline in One way, Closed path and Ping-pong, allowing skipped frames.
   `JuliaVideoExportFxTest` used the same three points with uniform timing,
   160×120 at 24 fps for 0.5 s. With the first render blocked, reversing
   the draft left all 12 FP32 requests in their original order per mode
   and format. The test uses a fake GPU and actual file encoders.
3. The 51 model and codec cases include separate CPU reference comparisons
   for decoded GIF and H.264 frames in all three modes. Native encoding failed
   in the sandbox (`Cannot Encode`), so run the MP4 checks outside it.

These checks exercised controls programmatically, with project file I/O
below the file chooser. They do not measure player speed or validate GPU
hardware. [Windows and Linux](ACCEPTANCE.md#julia-keyframe-order) remain open.

### Julia path history on macOS

**UX-11.** [PR #138](https://github.com/romanshangin/FractalLens/pull/138)
records macOS acceptance for the [history controls](../platform/MACOS_UI.md#julia-path-history).
Live checks on `60c86fe` covered focus routing for Edit and shortcuts,
drag insertion as one step and pending input. The report carries forward
`900eeaf` checks for moving, adding, editing, removing and clearing points,
preview locking, reopening the map, loading projects and layout, including
a shorter fallback check. The draft tests cover no-op drag and redo.
[Windows and Linux](ACCEPTANCE.md#julia-path-history) remain open.

### Julia projects on macOS

- [x] **UX-10. Save and reopen animation projects (M1, 2026-12-15).**
  Checked [editable projects v1](../architecture/JULIA_VIDEO_JOB.md#editable-projects)
  on macOS 27.2.1 arm64 with Oracle JDK 26.0.1 at `82d7c6f`. Used an isolated
  user profile (`user.home`) for both application launches.

1. In Julia → Render → Explore Julia Parameters → Path, add two distinct
   points. Leave the second selected, choose One way, 7.25 seconds at 30 fps
   and enable Slow near boundary. Cancel Save Project As, then save with
   the default name. The path survived cancellation. The native panel wrote
   `Julia.fljp` with one suffix.
2. Save again as `Orbit.FLJP`. The editor rejected the name and offered
   `Orbit.fljp` in the same folder. Confirming produced a byte-identical copy.
3. Change duration to 9.5 seconds without saving. Cancel Open Project,
   open a file containing only `invalid` and a newline, then select the valid
   file and cancel replacement. The damaged file triggered an error. All
   three operations kept both points, selection, slowdown and 9.5 seconds.
4. Close the map, quit and relaunch. Recover Last Session restored 9.5 seconds.
   Open Project restored 7.25 seconds with point 2 selected and slowdown on.
   Saving again under a new name reproduced the original bytes. Restore
   Previous Project returned to 9.5 seconds.

Seven [project tests](../../src/test/java/com/shangin/fractal/ui/JuliaVideoProjectTest.java)
passed, including non-default GIF and MP4 settings and incomplete edits.
The [two-JVM restart test](../../src/test/java/com/shangin/fractal/ui/JuliaProjectRestartFxTest.java)
and [projectRecoveryAcrossWindowsAndRestorePreviousDuringPreview](../../src/test/java/com/shangin/fractal/ui/JuliaGpuModeFxTest.java)
also passed. [Other platforms](ACCEPTANCE.md#julia-projects) remain open.

### Julia export frame preview on macOS

- [x] **UX-15. Preview one export frame (M2, 2026-12-16).** Checked the
  [frame preview](../platform/MACOS_UI.md#julia-export-frame-preview) on
  macOS 27.2.1, Apple M3 Pro, one 2x Retina display, Oracle JDK 26.0.1. The
  candidate was uncommitted work on `2720c6c` with content ID
  `sha256:f3deb4c81fab4526f119b72b172a0b47176497ff3a1c93e78712bc69473e4571`.
  The owner accepted it without Windows, Linux and a second display.

1. In the running application with an isolated profile, scrub a two-point path
   and choose **Frame…**. Frame 76 of 150 at 1920 × 1080 Standard covered
   960 × 540 points. A 3840 × 2160 High frame scrolled and panned. A 640 × 360
   GIF frame rendered as Draft (GPU) on the real device.
2. Request frame 1 and then frame 150 during the 4K render. The window then showed
   frame 150. Escape right after another 4K request closed the window, and path and
   slider position stayed unchanged.
3. In a temporary harness, start a GIF export while a 1920 × 1920 High frame
   rendered. The preview was cancelled, no frame appeared and the GIF was saved.
4. The dark window was inspected in the application. Light was inspected only
   in scene snapshots from the harness, without the native window frame.

The [pixel tests](../../src/test/java/com/shangin/fractal/export/JuliaVideoFramePreviewTest.java)
compare every frame with the one passed to the encoder in all three qualities,
over a Ping-pong path with boundary slowdown. They use a fake GPU.
The portable suite (1306 tests, 364 skipped) and the JavaFX suite (394, 8
skipped) passed. The JavaFX fallback passed automated tests only (263, 8
skipped, including three MP4 tests). At 640 × 360 the Draft (GPU) caption
wraps and adds a short vertical scroll, which does not block acceptance.
[Other environments](ACCEPTANCE.md#julia-export-frame-preview) remain open.

## Newton

- [x] **NEWTON (M1, development Mac, 2026-12-15).** Checked the
  [versioned CPU preset for z³ − 1](../architecture/SESSION_FORMAT.md)
  against the [shared 2D criteria](BACKLOG.md#61-additional-2d-fractals).
  [NewtonRenderTest](../../src/test/java/com/shangin/fractal/render/NewtonRenderTest.java)
  passed the 9×9 basin fixture, cancellation check and per-basin trap checks
  at 1280×800 with ICE and 300 iterations. Visual checks ran on macOS 27.2.1 on Apple
  Silicon with a 1280×800-point JavaFX window and a 2560×1600 render buffer.

With ICE and 300 iterations at home, visual inspection of the running view’s
surface snapshots showed three distinct basins with traps off. Point highlighted
the branch junctions. Cross retained curved bands across the real basin and
Unit circle produced concentric arcs with fine branching throughout the frame.
With Unit circle active, zoom and drag changed the framing as expected.
Reset View restored every home pixel. Fire replaced the blue gradient with
orange. Base only showed jagged fine edges. Base, then antialiasing converged
to the exact Antialiased display pixels.

Both decoded PNGs matched the visible framing, detail and palette after the
ICE pan and after Fire refinement at home. Each had mean absolute RGB error
below one level on a 0–255 scale against the full render buffer. This check
allows local differences from [adaptive sampling and dithering](../architecture/PNG_EXPORT.md).
It exercises the scene export service directly, without the save panel.

Reproduce with [FractalResizeFxTest](../../src/test/java/com/shangin/fractal/ui/FractalResizeFxTest.java)
and inspect the resulting local `target/newton-*.png` files before cleaning.

```shell
scripts/ci/run-fx-tests 'FractalResizeFxTest#*Newton*+newton*' -Dfractal.fx.newton=true
```

## Burning Ship Julia on macOS

- [x] **FRACTALS-2D, Burning Ship Julia (M4, development Mac, 2026-12-25).** Checked
  the [direct CPU preset](../architecture/FRACTAL_DESTINATIONS.md#burning-ship-julia)
  against its acceptance steps and the
  [shared 2D criteria](BACKLOG.md#61-additional-2d-fractals).

In the running app the home view, Central Cross, Upper Wreath, Diamond Window,
pan and Reset View rendered completely, with no mixed frames in the screenshots.
Zoom stopped at the precision limit with a message, at a lower magnification
near z = 0, and zooming out from there reached the home view. The constant
editor handled invalid input, Reset to Defaults, Escape, Cancel, Apply and Undo.
A bookmark and an application restart restored the scene. Histogram coloring,
the Fire palette, Point, Cross and Unit circle traps and all three antialiasing
modes worked. Explore Julia Parameters and Julia GPU stayed disabled. The owner
checked the PNG exported from the application.

An independent double-precision loop matched the formula at 4800 points. The
portable suite passed 1511 tests (462 skipped), the JavaFX suite 543 (8 skipped),
the JavaFX fallback suite 126 (4 skipped) and `FractalResizeFxTest` with full
screen 66 (1 skipped), all without failures.

The app checks, the fallback suite and the full-screen run used commit `149aeab`.
Commit `a7b5d9e` then moved the zoom-out step into its loop body. Review found
the behavior unchanged, and the portable and JavaFX suites passed again.
The app checks were not repeated.

The Journey precision error was not displayed in the running app. Its check is
covered by [JourneyExportTest](../../src/test/java/com/shangin/fractal/export/JourneyExportTest.java).
Returning to the home view after a resize is covered by camera tests only.
[Windows and Linux](ACCEPTANCE.md#burning-ship-julia) remain open.

## Nova on macOS

Checks of the [direct CPU preset](../architecture/FRACTAL_DESTINATIONS.md#nova)
on the development Mac, 2026-12-25, at commit `6ccbc0f`, macOS 27.2.1 arm64,
JDK 26.0.1, JavaFX 26.0.2. [Windows and Linux](ACCEPTANCE.md#nova) remain open.

- [x] **Navigation.** In a 1296 × 869 point window the home view, Central Disc,
  Upper Chain, Western Antenna, pan and Reset View rendered completely. Detail
  stayed sharp up to the precision limit, about 2.4e11 times the home view, where
  Zoom In stopped. Go to Coordinates refused a zoom of 1e20 with a message.
- [x] **Relaxation.** The editor kept invalid drafts (3.5 and text) with an
  error. Reset to Defaults changed only the draft. Escape and Cancel kept R = 1,
  Apply and Return set R = 1.5, and Undo restored R = 1.
- [x] **Scene.** A bookmark and an application restart restored R, view and palette.
- [x] **Coloring.** The Fire palette, histogram coloring, and Point, Cross and
  Unit circle traps rendered symmetric images. Base only showed grainy fine
  edges. The two antialiased modes looked the same and smooth.
- [x] **Comparison.** Linked with Mandelbrot, zoom and pan moved both views, with
  pans started from either one.
- [x] **Julia commands.** Edit Julia Parameters, Explore Julia Parameters and
  Julia GPU stayed disabled on a completed frame.
- [x] **PNG output.** The owner saved a PNG from the application and confirmed that
  it matches the view. The export service, called directly, also wrote the
  bookmarked scene at 2592 × 1674 with the same framing, detail and palette.

An independent 60-digit calculation matched convergence and step counts at 4800
points for R = 0.5, 1, 1.5 and 2.5, with smooth values within 2e-7.

The portable suite passed 1567 tests (464 skipped), the JavaFX fallback suite 128
(4 skipped) and `FractalResizeFxTest` with full screen 66 (1 skipped), all without
failures. The JavaFX suite ran 545 tests (8 skipped) with four failures outside
Nova: three in `MacContextMenuFxTest`, one of which reported missing desktop
focus, and one in `MacModalWindowsFxTest`. Both classes passed when rerun alone
(28 tests, 1 skipped). The complete suite was not repeated.

The checks found a defect shared with the Julia constant: while a new value
renders, finished tiles appear over the previous image until the frame
completes. The completed frames were correct. The defect was
[fixed later](#parameter-change-frames-on-macos).

## Parameter change frames on macOS

The loading screen now covers the canvas while the CPU renders another Nova
relaxation or Julia constant. Checked on the development Mac, 2026-12-26, at
commit `feba199`, macOS 27.2.1 arm64, JDK 26.0.1, JavaFX 26.0.2.
[Windows and Linux](ACCEPTANCE.md#mixed-frames-after-parameter-edits) remain open.

- [x] **No mixed parameter values.** `ParameterChangeFramesFxTest` inspects
  intermediate pixels for Apply, Undo, Redo and scene replacement, and passed all
  14 cases. Before the fix 12 of them failed, as recorded with the change.
- [x] **Running application.** In windows from 1296 × 869 to 1167 × 776 points,
  Apply for Nova (R = 1 to 1.5) and Julia (−0.8 to −0.4), Undo and restoring a
  bookmark within Nova showed only the loading screen in every capture until the
  new frame was complete. The renders took about 0.4 to 1.3 s. Captures were
  periodic, so the pixel test is the evidence for the frames between them.
- [x] **Previews.** Zoom and window resize kept the previous image while
  rendering, and a palette change recolored the completed frame. Pan was checked
  only by the test, because background input did not move the canvas.

The complete JavaFX suite ran 559 tests (8 skipped) without failures. An earlier
run of the same change had one error, "No native session" in
`MacContextMenuFxTest`, which did not recur. The native menu ends its session at
once when its window is not the key window, so lost focus would explain the error.
That cause was not reproduced.

## Magnet Type I on macOS

Checks of the [CPU parameter plane](../architecture/FRACTAL_DESTINATIONS.md#magnet-type-i)
on the development Mac, 2026-12-26, at commit `9a998f8`, macOS 27.2.1 arm64,
Apple M3 Pro, JDK 26.0.1, JavaFX 26.0.2.
[Windows and Linux](ACCEPTANCE.md#magnet-type-i) remain open.

- [x] **Navigation.** In a 1296 × 869 point window the fitted home, Upper Crown,
  Eastern Islands, Western Rim, pan and Reset View rendered completely. Detail
  stayed sharp at about 3e11 times the home view, where a further Zoom In left
  the frame unchanged.
- [x] **Gallery.** All three thumbnails rendered. Eastern Islands opened with its
  Copper palette, and Undo returned to the previous scene.
- [x] **Linked navigation.** Linked with Mandelbrot, zoom and pan moved both views,
  with pans started from either one. A pan stopped where the dragged fractal
  reached its own pan range, which is the implemented camera limit.
- [x] **Julia and Nova commands.** Edit Julia Parameters, Edit Nova Parameters,
  Explore Julia Parameters and Julia GPU stayed disabled on a completed frame.
- [x] **Switching.** Changing to Nova during a Magnet render and undoing at once
  showed only the loading screen, then the complete Magnet frame. Captures were
  periodic. `ParameterChangeFramesFxTest` inspects intermediate pixels when
  Mandelbrot changes to Magnet in all three AA modes.
- [x] **Scene.** A bookmark and an application restart restored view and palette.
- [x] **Coloring.** The Fire and Copper palettes, histogram coloring, and Point,
  Cross and Unit circle traps rendered as expected, symmetric at home. Base only
  showed grainy fine edges. The two antialiased modes looked the same and smooth.
- [x] **PNG output.** Decoded 2592 × 1674 exports of scenes read back from JSON
  equaled exports of separately rendered whole frames in every pixel. This
  covered home and Upper Crown with Ice, Fire, histogram and the three traps,
  and the other two destinations with Ice. The export service was called
  directly, so the save panel was not exercised.
- [x] **JavaFX fallback.** Without the AppKit bridge the application restored the
  session at Upper Crown. Reset View, Western Rim, the three gallery thumbnails
  and zooming views linked with Mandelbrot displayed correctly. The Cross trap
  started rendering, and Explore Julia Parameters stayed disabled.

The other scenarios were not checked by hand without the bridge: Eastern Islands,
opening a gallery place, pan, the precision limit, bookmarks, histogram, the Point
and Unit circle traps, the completed Cross image, changing AA modes, switching
presets with Undo, and the other Julia and Nova commands. The tests below cover
menus, dialogs and destinations there, and intermediate pixels when switching
to Magnet.

An independent 60-digit calculation matched outcome and step count at 4797 of
4800 random points in the home view and the destinations, with smooth values
within 2e-4. The other three points lie in chaotic boundary regions with 70 to
250 steps, where moving c by one ULP also changes the result.

The render service was timed at 2592 × 1674 pixels without antialiasing, on AC
power, with ten measured runs per view after three warmups. Each view used the
iteration limit that the application applies at its zoom. First progress is the
first published batch, not a frame on screen.

| View | Iteration limit | First progress, median (max) | Complete, median (max) |
| --- | --- | --- | --- |
| Home | 300 | 1.7 ms (5.0) | 145 ms (146) |
| Upper Crown | 439 | 6.7 ms (11.7) | 1525 ms (1532) |
| Eastern Islands | 445 | 2.2 ms (10.9) | 275 ms (276) |
| Western Rim | 474 | 1.5 ms (5.8) | 1397 ms (1406) |

In 20 cancellations after first progress, a following 64 × 64 frame completed
within 2.6 ms (median 1.6) and no cancelled render published anything. One
completed frame retained about 62 MB of heap, which was released with it.

The portable suite passed 1596 tests (471 skipped), the JavaFX suite 562
(8 skipped) and the JavaFX fallback suite 128 (4 skipped), all without failures.
`ParameterChangeFramesFxTest` and `FractalDestinationsFxTest` also passed without
the bridge (18 tests).

## L-system on macOS

Checks of the [CPU turtle path](../architecture/FRACTAL_DESTINATIONS.md#l-system)
on the development Mac, 2027-01-01, before the first commit, on a working tree
based on `67869dc`, macOS 27.2.1 arm64, Apple M3 Pro, JDK 26.0.1, JavaFX 26.0.2.
The timing table, switching systems, the Fire palette and an edit after Apply
with the bridge were checked at commit `00430a7`. Cancel and turning off an
active orbit trap in both modes, and single input errors, Last Curls, Single
Lines, Reset View and the switch to Mandelbrot without the bridge were checked
at `60a6823`. Both commits have the same code.
[Windows and Linux](ACCEPTANCE.md#l-system) remain open.

With the AppKit bridge, in a window of about 1296 × 869 points:

- [x] **Navigation.** The home view, Last Curls, Inlets, Single Lines, pan, zoom
  and Reset View rendered completely. Go to Coordinates refused a zoom of 1e12
  with a message. Scrolling stopped at 78,125,000 with a straight, clean line.
- [x] **Gallery.** All three thumbnails rendered, and Fractal Plant opened.
- [x] **Parameters.** Invalid symbols, an unpaired bracket, an empty, too long or
  crowded path and angles outside their ranges selected the field and showed the
  whole error. Long rules could be read and edited. Reset to Defaults, Escape,
  Undo and Redo worked. Cancel discarded changed drafts. Escape or an edit right
  after Apply left the scene unchanged.
- [x] **Scene.** A bookmark and an application restart restored the system.
- [x] **Coloring.** The Fire palette, histogram coloring and all three
  antialiasing modes worked.
- [x] **Commands.** The badge tooltip showed the lines. Switching from Mandelbrot
  with the Cross trap turned the trap off. Orbit traps, the other parameter
  commands and Julia GPU stayed disabled. Linking with Mandelbrot was
  refused with a message.
- [x] **Performance.** The home view first completed in 604 ms, the 12-generation
  tree in 1.8 to 2.3 s and the 0.0001° arc in 581 ms without stalling the
  interface. One of the densest accepted systems (`F+`, `F=-F-F+`, 14
  generations, 90°) reached about 4% in 9 s, so a full frame takes minutes.
  Switching to Mandelbrot canceled it, and that frame completed in 381 ms.
- [x] **Switching systems.** The badge showed `Rendering 0%` about 1 s after the
  dense system was applied and 1% about 3 s later. Undo during that render
  showed the loading screen and then the complete previous system. Undo right
  after applying the dragon curve returned to the previous system as well.
- [x] **PNG and light appearance.** The owner compared an exported PNG with the
  view and checked the sheet and its error in the light appearance.

Without the bridge:

- [x] **Navigation.** The home view, Last Curls, Inlets, Single Lines, the
  gallery, pan, the zoom limit and Reset View passed.
- [x] **Parameters.** Every invalid input listed above selected the field and
  showed the whole error. Long rules, Reset to Defaults, Cancel and Undo behaved
  the same. Escape or an edit right after Apply left the scene unchanged.
- [x] **Scene, coloring and commands.** A bookmark, a restart, the Plasma
  palette, histogram coloring, the three antialiasing modes, the badge tooltip,
  the disabled commands and the refused link passed. An active Cross trap turned
  off as with the bridge.
- [x] **Rendering.** The tree took 1.9 s and the arc 0.3 s. During the dense
  render, switching to Mandelbrot, opening the dragon curve from the gallery and
  undoing to the snowflake all gave complete frames.

A separate program without the UI called the render service with 2592 × 1674
home frames, five times each after one warm-up round, on battery power. Times
start before the scene is built. Canceled renders were stopped at their first
progress, and no callback arrived in the next 150 ms.

| System | First progress | Complete | Workers stopped after cancel |
| --- | ---: | ---: | ---: |
| Default dragon curve | 16 to 35 ms | 101 to 115 ms | 0.2 to 3.9 ms |
| Tree, 12 generations | 3 to 11 ms | 339 to 351 ms | 0.2 to 1.7 ms |
| Dense system | 235 to 258 ms | not run | 1.4 to 2.2 ms |

The application adds antialiasing and covers the view until the frame is
complete, so there the badge is the first visible progress.

The parameter commands in the Render menu are disabled while any fractal
renders. During a dense system its parameters therefore cannot be edited. Undo,
another fractal or a gallery place leaves it at once. The owner kept this behavior.

Without the bridge the loading screen showed no badge on this Mac, so a dense
render had no visible progress. The native loading material covers the JavaFX
badge there. This change does not touch that code.

Not checked by hand: PNG export and the light appearance without the bridge.
Captures were periodic. `ParameterChangeFramesFxTest` inspects intermediate
pixels when a completed L-system frame is replaced, not when a system changes
during a render.

The portable suite passed 1719 tests (481 skipped), the JavaFX suite 587 (8
skipped) and the JavaFX fallback suite 134 (4 skipped), all without failures.
The first JavaFX run had one error in `MacContextMenuFxTest`, where the native
menu closed early. The cause was not proven. The class passed alone and in the
complete repeat without a code change.

## Lyapunov and Barnsley Fern on macOS

Manual checks of the [Lyapunov](../architecture/FRACTAL_DESTINATIONS.md#lyapunov)
and [Barnsley Fern](../architecture/FRACTAL_DESTINATIONS.md#barnsley-fern) CPU
presets on the development Mac, 2027-01-01, at commit `c4c7f2f`, macOS 27.2.1
arm64, Apple M3 Pro, JDK 26.0.1, JavaFX 26.0.2, on battery power and in the dark
appearance. No defect was found. Windows and Linux remain open for
[Lyapunov](ACCEPTANCE.md#lyapunov) and [Barnsley Fern](ACCEPTANCE.md#barnsley-fern).

With the AppKit bridge, in a window of about 1296 × 869 points:

- [x] **Navigation.** The home views, all six destinations, pan, zoom and Reset
  View rendered completely. Go to Coordinates refused a zoom of 1e12 with a
  message. Scrolling stopped at 156,250,000,000 for Lyapunov and
  187,500,000,000 for the fern, the last steps before the limits of the
  precision check.
- [x] **Gallery.** All six thumbnails rendered. Zircon City and Right Frond opened.
- [x] **Lyapunov parameters.** `AAAA`, `ABC`, 33 letters, warm-up counts of 0 and
  10001 and a measured count of 12.5 selected the field and showed the whole
  error. Lowercase letters were accepted.
- [x] **Fern parameters.** Point counts of 0, 1e16 and 1.5 and seeds of -1 and
  2147483648 selected the field and showed the whole error.
- [x] **Editing.** Reset to Defaults, Escape, Cancel with a changed draft, Undo
  and Redo worked for both.
- [x] **Scene.** Bookmarks restored both scenes. A restart restored a changed
  Lyapunov sequence. The fern session saved here was restored without the bridge.
- [x] **Coloring.** The Fire and Plasma palettes, histogram coloring and all three
  antialiasing modes worked.
- [x] **Commands.** The badge tooltip showed the points of the fern and the
  iterations of Lyapunov. Switching from Mandelbrot with the Cross trap turned the
  trap off. Traps stayed disabled and returned for Mandelbrot. The other parameter
  commands, the Julia explorer and Julia GPU stayed disabled. Linking with
  Mandelbrot was refused with a message.
- [x] **Switching during a render.** Undo during a render with a new sequence, a
  new seed or a jump at 10^15 points showed the complete previous frame. Redo of
  the sequence completed. Switching to Mandelbrot canceled Lyapunov at
  10000 + 10000 and the fern at 10^15 points, and Mandelbrot completed in 415 and
  348 ms.
- [x] **PNG.** The owner compared an exported PNG of each fractal with the view,
  and both matched. The owner does not require this comparison without the bridge.

Without the bridge:

- [x] **Navigation and gallery.** The home views, all six destinations, pan, the
  refused zoom, the same zoom limits, Reset View and the thumbnails passed. Zircon
  City and Nested Fronds opened.
- [x] **Parameters.** Every invalid input listed above selected the field and
  showed the whole error. Reset to Defaults, Escape, Cancel and Undo behaved the
  same.
- [x] **Scene, coloring and commands.** Bookmarks, a restart with a changed
  Lyapunov sequence, the two palettes, histogram coloring, the three antialiasing
  modes, the badge tooltips, the disabled commands, the traps and the refused
  links passed.
- [x] **Switching during a render.** Undo of a new sequence and a new seed and
  switching to Mandelbrot from Lyapunov at 10000 + 10000 and from the fern gave
  complete frames.

A separate program without the UI called the render service with 2592 × 1674
home frames. Completion was measured five times after one warm-up run, except
that the largest Lyapunov counts ran once without a warm-up. Five more renders of
each were canceled at their first progress. No callback arrived in the 150 ms
after the workers stopped.

| Scene | First progress | Complete | Workers stopped after cancel |
| --- | ---: | ---: | ---: |
| Lyapunov, 200 + 400 | 7 to 15 ms | 907 to 914 ms | 1.6 to 2.6 ms |
| Lyapunov, 10000 + 10000 | 89 to 200 ms | 30.4 s | 2.1 to 4.7 ms |
| Fern, 10^12 points | 5 to 15 ms | 443 to 457 ms | 1.5 to 3.0 ms |
| Fern, 10^15 points | 5 to 12 ms | 447 to 456 ms | 0.9 to 2.5 ms |

The application takes longer because it adds antialiasing and covers the view
until the frame is complete, so there the badge is the first visible progress.
With Antialiased display, Zircon City at 10000 + 10000 showed 1% about 1 s after
Apply and completed in 218 s. The fern destinations took 17 to 33 s at 10^12
points. With Base only, 10^15 points at the zoom limit took 58 s.

As for the [L-system](#l-system-on-macos), parameter commands are disabled while
a fractal renders, and without the bridge the loading screen shows no badge.

Not checked by hand: PNG export without the bridge and the light appearance in
either mode. Captures were periodic, so they do not prove that no intermediate
frame was mixed. The automated suites were not run for this record, which
changes documentation only.

## Review workflow on macOS

**TEST-WORKFLOW (M5).** Accepted by the owner on 2026-12-27. Focused checks
run on every revision and full suites once after CLEAN. The
[results](#results-on-the-development-mac-2026-12-27) cover the development
Mac. [Other hosts](ACCEPTANCE.md#test-workflow) stay open.

[Validation sequence](../development/TASK_ORCHESTRATOR.md#post-clean-validation)
and [selection table](../../AGENTS.md#targeted-tests). Scope covers manual
sessions, Codex and Claude Code. Keep CI on the reviewed commit unchanged.

- [x] Define selection for source, tests, build, scripts and documentation.
  Compile affected code and run focused regression and subsystem checks in
  IMPLEMENT and IMPLEMENT_FIXES. Require explicit affected JavaFX class
  selectors in both modes. Report commands, rationale, results and outstanding
  checks. Block known task failures. Exempt docs from unrelated application runs.
- [x] Confirm post-CLEAN checks before delivery even under explicit VERIFY
  skip. Check normal macOS FX and isolated fallback opt-ins, Windows-only
  packaging coverage and rejection of unexpected skips. Check that missing GPU
  hardware pauses for external results without consuming repairs, while a
  failed native suite on a working GPU triggers repair. Preserve independent
  VERIFY by default, desktop execution outside sandboxes, manual acceptance
  and separate fresh/reused reporting.
- [x] Check [transition tests](../../scripts/orchestration/test_task_orchestrator.ts)
  and [evidence tests](../../scripts/orchestration/test_validation_evidence.ts)
  independently. Confirm resume, candidate changes, missing or skipped required
  portable, JavaFX, fallback, GPU and script checks block delivery. Inject a
  regression outside focused coverage, repair within the shared budget, then
  require new review and full validation of the repaired candidate.
- [x] On an unlocked development Mac exercise a UI change requiring all three
  suites with empty evidence. Use independent review of every revision, two
  FINDINGS rounds with focused checks after each repair, then CLEAN. Include
  equivalent direct commands. Require zero executions each of portable-suite,
  fx-suite and fx-fallback-suite before CLEAN and one each from CLEAN through
  the delivery gate. Count selected tests and cache hits separately.
- [x] Compare elapsed validation time with the original workflow for zero and
  two repair rounds. Use matching revisions, selectors, host, power and
  [sleep protection](../development/LONG_RUNS.md). Include focused runs,
  validation overhead and reuse. Record fresh and cached checks separately.
  Keep manual acceptance and any unavailable desktop coverage explicit.
  Record the decision before releasing TEST-CACHE.

### Results on the development Mac, 2026-12-27

Workflow revision `f8585a8` plus the test-only fix described under **Limits**
below, macOS 27.2.1, Apple M3 Pro, 12 cores, 18 GB, Java 26.0.1, Node.js
24.21.0. The whole run used `caffeinate -di`. All 229 samples of the session
state, taken every 10 s, showed an unlocked screen and battery power. Low
Power Mode was on whenever it was checked, but the samples did not record it.
Raw logs stay private.

**Transition and evidence tests.** All 110 tests passed without skips. Fifteen
deliberate faults were injected into isolated copies of the gate and evidence
code. These runs left out 11 load-sensitive timeout and process tests. The CLI
dry-run test also failed in the unmodified control copy, which was not a Git
repository, so it does not count as a catch. The tests caught fourteen.
Removing the skip check from the gate went unnoticed, although the gate itself
was correct. A new test runs a passing command with an unexpected skip under
both VERIFY policies and catches that fault. The suite now has 111 passing
tests. Real packaging output on macOS was accepted with only the named Windows
skip. GPU pause and repair routes were checked with stand-in commands, not on
a machine without a GPU.

**Live cycle.** A throwaway badge change used real suites and an independent
Claude Code reviewer for each revision, with VERIFY explicitly skipped.
Revisions 1 and 2 carried one seeded defect each. Both were reported, then
revision 3 was CLEAN. A driver applied the prepared revisions and stopped at
the delivery gate without publishing. Reviewer logs contain no suite commands.

| Phase | Focused | portable-suite | fx-suite | fx-fallback-suite |
| --- | --- | --- | --- | --- |
| Before CLEAN | 9 runs, 451 tests | 0 | 0 | 0 |
| CLEAN through the delivery gate | 0 | 1 run, 1,598 tests, 471 skipped | 1 run, 562 tests, 8 skipped | 1 run, 128 tests, 4 skipped |
| Repeated gate on the same candidate | 0 | 1 cache hit | 1 cache hit | 1 cache hit |

**Elapsed validation time**, one sample each, reviews (87 s in total) excluded.
The control ran the full suites on revisions 1 and 2 with the same harness.

| Repair rounds | Full suites on every revision | Current workflow |
| --- | --- | --- |
| 0 | 664.5 s | 750.1 s (85.6 s focused, 664.5 s full) |
| 2 | 2,000.3 s | 921.9 s (257.3 s focused, 664.5 s full) |

Two repairs took 1,078.4 s less (54%). Without repairs the focused checks add
85.6 s. The control excludes focused checks, which the original rules also
required during development. The original orchestrator already postponed both
JavaFX suites until CLEAN and repeated only the portable suite. Against that
route the estimate for two repairs is 783.2 s, so the current workflow takes
about 139 s longer and adds focused JavaFX checks before each review.

**Limits.** The first live attempt stopped at the gate when
`FractalDialogsFxTest.settingsValidationKeepsWrappedHintsFullyVisible` failed.
The unchanged base failed 39 of 200 repetitions. The accepted run includes a
separate test fix (`6b9980c`), after which 200 of 200 passed. It was merged
afterwards together with a stricter wait after Reset (`4385799`), which was
not part of the run. The control on revision 1 failed in
`MacModalWindowsFxTest.videoSheetShrinksAfterHidingCompression`, which also
failed on the unchanged base (2 of 60). That test race was fixed and merged
afterwards in `c306f3c`. The JavaFX suite of that control ran to the end, and
the missing fallback run (53.6 s) was timed separately. The badge was not
inspected visually. Low Power Mode makes these times unsuitable for comparison
with the historical estimates below.

**Decision.** Keep the workflow. It bounds every accepted candidate to one full
run. It saves time over manual work that repeats the full suites on every
revision once a review requires repairs. It does not save time over the
original orchestrator. There the benefit is JavaFX feedback before each review,
at an estimated cost of 139 s for two repairs. TEST-CACHE now waits only for
TEST-PERFORMANCE.

### Synthetic fixture and earlier estimates

The synthetic macOS command-counter fixture uses SceneTest, MainMenuBarFxTest
and the same FX selector under fallback. For zero/two repairs it expects 3/9
focused invocations, three full executions and three cache hits on resume.
It exercises the controller with stand-in commands and scripted reviewers.

Planning comparison only. Historical estimates from the original roadmap
were 45 s portable, 504 s FX (494–522 s), 50 s fallback (usually 49–63 s).
Assuming the old workflow ran all three on every revision and reused the last
PASS, the full-suite component for zero repairs stays at 599 s. For two repairs
it goes from 1,797 s to 599 s. This excludes focused checks and overhead.
These estimates do not establish measured elapsed savings or faster suites.

## Test suite runtime on macOS

**TEST-PERFORMANCE.** Accepted on the development Mac on 2026-12-29. The
[report](../../benchmarks/TEST_SUITE_RUNTIME.md) holds the method, commands,
measurements and exclusions. See the [remaining platforms](ACCEPTANCE.md#test-performance).

Goal: reduce the elapsed time of a required full run with reuse disabled.

- [x] Record the revision, environment, commands, selectors and power state.
  Time portable, JavaFX with AppKit, fallback and GPU smoke individually
  during one full baseline in workflow order. Record total elapsed time
  and distinguish clean builds from warm repeats.
- [x] Break down wall time by compilation, native build, isolated copy,
  JVM and toolkit startup, test execution and teardown. Rank costly classes
  using Surefire reports alongside elapsed times. Record passes, failures
  and skips per suite. Exclude skipped tests from coverage claims.
- [x] Select the largest measured cost. Define the affected classes or
  smallest representative subset and the timing metric before testing.
  Try one change at a time, such as reducing repeated
  fixture setup or scheduling independent CPU tests concurrently. Preserve
  JavaFX lifecycle isolation and avoid concurrent desktop or GPU contention.
- [x] Run at least five pairs on that subset, alternating which version runs
  first. For each pair subtract candidate time from control time. Require
  the median paired saving to exceed the range (maximum minus minimum) of
  the subset's control times from those same pairs. Report selectors, paired
  savings, median, range, peak memory and failures. Check for order dependence
  and flaky tests.
- [x] For the finalist, time one full validation after CLEAN under baseline
  conditions. Use the required validation run for this comparison. Compare
  total and per-suite times, test identities, assertions, reference frames,
  skips and platform coverage. Investigate apparent slowdowns before retaining
  a change. A confirmed regression blocks retention. A measurable full-suite
  speedup is optional for an individual change.
- [x] Record a retain, reject or inconclusive decision with sanitized results
  in the [benchmark index](../../benchmarks/README.md) and linked report. Retain
  only reproducible improvements meeting the subset threshold without
  coverage loss, new instability or resource budget violations.
- [x] Assess retained changes together using measured full runs. For each
  suite and the total workflow separately, compare median times before and
  after the combined changes using at least three comparable runs per version.
  Required runs from other tasks may contribute timing data if workload,
  environment and build state match and unrelated changes do not affect
  timing. Record the revisions and exclusions. Mark the aggregate speedup
  unconfirmed if data are insufficient or the saving does not exceed the
  larger of the two observed ranges. Never add up isolated class savings
  to claim a full-run improvement.

**Result.** Three full runs per version, `cf7aec9` before and `90c8efb` after
the change to four test methods in `JuliaGpuModeFxTest`:

| Suite | Median before | Median after | Saving | Larger range | Speedup |
| --- | ---: | ---: | ---: | ---: | --- |
| Portable | 44.9 s | 44.7 s | 0.1 s | 1.7 s | Unconfirmed |
| JavaFX with AppKit | 500.8 s | 476.6 s | 24.2 s | 5.1 s | Confirmed |
| JavaFX fallback | 47.9 s | 47.5 s | 0.4 s | 2.4 s | Unconfirmed |
| GPU smoke | 11.8 s | 11.4 s | 0.4 s | 0.6 s | Unconfirmed |
| Total | 606.6 s | 580.1 s | 26.5 s | 4.5 s | Confirmed |

Savings come from unrounded times. All runs passed with the same test and skip
counts.

**Decision.** Keep the change. It shortens a full run by about 4%. The JavaFX
suite still takes most of the time. [Parallel classes](#shared-check-results-and-parallel-javafx-suite)
address it separately.

## Shared check results and parallel JavaFX suite

**TEST-CACHE and TEST-PERFORMANCE, second step (M5).** Implemented on 2026-12-29.
[Open checks](ACCEPTANCE.md#test-cache) remain before acceptance.

The [deferral](#evidence-reuse-decision) measured no savings because separate
sessions could not reach the evidence store. It also counted checks that were
waived by hand as time not lost, although the project rules do not allow waivers.

- **Failed review.** Repairs select focused checks from the files changed since
  the reviewed revision and repeat the checks that failed. Before, each round
  repeated the selection for the whole change. Repairs limited to Markdown reuse
  Maven and JavaFX results.
- **Repeats between stages.** All sessions in one checkout share recorded
  results. `check.ts --status` lists what is current and what is missing.
  Maven tests and the JavaFX wrapper accept a PASS while every file except
  Markdown outside `src/` and `.mvn/` is unchanged. `BuildInputsTest` guards this
  rule. Review, verification and delivery still need the exact candidate.
- **Full run.** The JavaFX suite takes a median
  [272.6 s instead of 476.6 s](../../benchmarks/TEST_SUITE_RUNTIME.md#parallel-javafx-classes)
  on the development Mac. Stopping wrong-frame comparisons early in
  `JuliaEditorIntegrationFxTest` saves a median
  [5.04 s in five alternating pairs](../../benchmarks/TEST_SUITE_RUNTIME.md#wrong-frame-comparison).

## Evidence reuse decision

**TEST-CACHE (M5).** Deferred on 2026-12-29 and reopened by the owner on the same
day. [Shared check results](#shared-check-results-and-parallel-javafx-suite)
replace this decision. The record below stays as written then.

- [x] Use the revised workflow and [timing results](../../benchmarks/TEST_SUITE_RUNTIME.md)
  to quantify remaining repeated runs with unchanged inputs. Record expected savings and the cost
  of maintaining dependency rules. If the benefit is insufficient, document
  the decision and keep exact candidate matching. The remaining checks apply
  only if cross-revision reuse proceeds.

**Sample.** All five pull requests merged after the
[revised workflow](#review-workflow-on-macos) (`f8585a8`), up to `3bf5216`. Suite
starts and the edits between them come from private local session logs. Runs
started outside those sessions would not appear.

| Pull request | Full suite runs on the branch | Repeats after edits that left the suite inputs unchanged |
| --- | --- | --- |
| 182, JavaFX test fix | One set of portable, JavaFX and fallback | None |
| 183, JavaFX test fix | One set of portable, JavaFX and fallback | None |
| 184, orchestrator test and docs | Orchestrator tests five times, up to about 90 s each | One, about 90 s, in a second independent review after edits to documentation. Two other repeats followed a base change, which must still invalidate evidence. One tested an identical candidate in another review session. |
| 185, JavaFX test change and report | One baseline and two validation sets | None executed. The second set replaced timings from a locked session and needed fresh runs. A set was due after the last report edits and was waived by hand. Focused checks were waived the same way after three repairs that changed only the report. |
| 186, measurements and docs | Timing runs of two fixed revisions | None, reuse was disabled on purpose |

The [live cycle](#results-on-the-development-mac-2026-12-27) with two repairs
would not have gained either, because each repair changed source code.

**Expected savings.** Reuse helps only when an edit leaves the inputs of a
finished check unchanged, in practice an edit to documentation.

- After the full suites, such an edit costs about 569 s for portable, JavaFX
  and fallback (sum of the suite medians after TEST-PERFORMANCE). This happened
  once in five pull requests, in 185. The set was waived, so no time was lost.
- After a review, a repair limited to documentation would save the focused
  checks. They averaged about 86 s per revision in the live cycle. In 185 the
  changed class alone took about 125 s. That pull request had three such
  repairs, so repeating the class would have cost about 6 minutes. The checks
  were waived each time and no time was lost.
- The repeat in 184 is the only one that was executed. It cost about 90 s.
- Git history gives a rough lower bound for a longer period. Of 133 pull
  requests merged from 2026-11-03 to 2026-12-29, 102 changed `src/` or the build.
  One of them has commits limited to documentation after its last source commit.
  Squashed and amended edits are not visible there.

The evidence store covers one orchestrated run. According to the session logs,
none of the five pull requests went through the orchestrator. Since the workflow
changed, only the live cycle on a throwaway change used its code and the store.
None of the 43 run directories left on the development Mac contains any files.
Manual sessions start the suites directly, without the store. New cache rules
would therefore have saved nothing in this sample, including the repeat in 184.

**Cost.** Each of the 18 built-in checks needs a versioned input definition. Some
inputs are not obvious from the command:

- `BaselineBenchmarkTest` in the portable suite reads `benchmarks/BASELINE_FIXTURES.csv`.
- MP4 tests compile Objective-C sources from `src/test/macos/`.
- Packaging tests read `pom.xml` and `LICENSE`.
- Publication tests run the wrappers in `scripts/ci/`.

A definition that misses such a file turns a stale PASS into delivery evidence.
Every new test that reads a repository file would need a check against these
definitions. A narrower rule that ignores only Markdown for the Maven suites
would be easier to maintain, since a text search found no Java code or
`pom.xml` entry that reads Markdown. It would still change the validation gate, delivery audit,
resume, both executors' prompts and the stage skills. The previous change to
that gate touched 13 files and added 1,125 lines, including tests.

**Decision.** Defer. The largest saving per case is about 9.5 minutes of
unattended machine time. That case came up once. It and the three shorter
cases in 185 were waived, so the only time lost was about 90 s. This does not
justify the risk of accepting stale results. Finishing documentation
before the full suites avoids most such cases without new rules.

## Codebase maintenance

- [x] Share input rules between AppKit and JavaFX. Start with Julia parameter
  parsing and validation, then check PNG export dimensions for equivalent rules.
  Verify valid and invalid input in both presentations, including focus, draft
  retention, reset and cancel.
- [x] Compile graphical benchmark drivers only in opt-in builds. Preserve the
  benchmark entry points, runner scripts and historical measurement identities.
  Verify that the default application artifact omits those drivers and that the
  documented benchmark commands still run.
- [x] Consolidate repeated Vulkan host-visible buffer management. Preserve each
  kernel's allocation budget, synchronization and CPU fallback. Validate cleanup
  after partial allocation failures, GPU output against the CPU reference and
  affected frame latency on supported hardware.

### Julia segment timing on macOS

**UX-13.** Graphical checks on 2026-12-19 with application sources
`8b23ddc` and the tests in this change, macOS 27.2.1 arm64, JDK 26.0.1,
JavaFX 26.0.2. See the [remaining platforms](ACCEPTANCE.md#julia-segment-timing).

- [x] AppKit build, GIF and native H.264 MP4 (22 FX cases).
- [x] JavaFX fallback, GIF (16 FX cases). The format menu disabled MP4
  and the dialog showed the encoder's explanation.

Reproduce in an active desktop session.

```sh
scripts/ci/run-fx-tests 'JuliaGpuModeFxTest#mixedSegments*+segmentMenu*+scrubUses*+videoPathEditorDraws*,JuliaVideoExportFxTest#mixedSegment*+reordered*+fallbackKeeps*'
scripts/ci/run-fx-tests --fallback 'JuliaGpuModeFxTest#mixedSegments*+segmentMenu*+scrubUses*+videoPathEditorDraws*,JuliaVideoExportFxTest#mixedSegmentGif*+reorderedGif*+fallbackKeeps*'
caffeinate -di ./mvnw -Dtest=JuliaVideoTimelineTest,JuliaVideoProjectTest,JuliaVideoPathDraftTest,JuliaVideoPlaybackClockTest test
```

1. `JuliaSegmentFixture` reverses four points, including a coincident
   pair. The effective path starts with a linear constant-speed segment
   with a 50% hold, then an eased curve. Closed path adds an eased return
   with a 25% hold. Slow near boundary is on. The menu test separately
   checks editing and undo/redo. The portable tests cover outgoing motion,
   boundary weighting, the clock and default motion in version-one projects.
2. `mixedSegmentsMatchExportAfterRestart` saves and reads a project into
   a fresh window in the same JVM. It checks the restored motion, samples
   the canvas stroke and compares displayed parameters and time labels
   with the [timeline](../architecture/JULIA_VIDEO_JOB.md#timeline) in
   One way, Ping-pong and Closed path. Preview samples the outgoing frame
   at each slider change, including reset. Playback may skip frames.
   Scrubbing checks all 32 frames per mode in reverse order (2 s at 16 fps).
3. `mixedSegmentGif` and `mixedSegmentMp4` check all 32 ordered render
   requests per mode during export despite a subsequent path edit. Each
   request matches the timeline at index / fps after FP32 conversion.
   The draft GPU is a test double and the encoders are real. These checks
   concern pre-encoding motion, not hardware accuracy or player timing.

### Julia drag recording on macOS

**UX-14.** Graphical tests on 2026-12-19 with application sources
`9a4da0e` and the tests in this change, macOS 27.2.1 arm64, JDK 26.0.1,
JavaFX 26.0.2. [Windows and Linux](ACCEPTANCE.md#julia-drag-recording)
remain open.

- [x] macOS with AppKit, GIF and native H.264 MP4 (29 FX cases).
- [x] macOS with JavaFX fallback, GIF (21 FX cases). MP4 was disabled
  with the encoder's explanation.

Reproduce in an active desktop session. Counts include the shared playback
and export regression cases for reordered paths and mixed segments.

```sh
scripts/ci/run-fx-tests 'JuliaGpuModeFxTest#recordedStroke*+optionDrag*+mixedSegments*,JuliaVideoExportFxTest#recordedStroke*+mixedSegment*+reordered*'
scripts/ci/run-fx-tests --fallback 'JuliaGpuModeFxTest#recordedStroke*+optionDrag*+mixedSegments*,JuliaVideoExportFxTest#recordedStrokeGif*+mixedSegmentGif*+reorderedGif*+fallbackKeeps*'
caffeinate -di ./mvnw -Dtest=JuliaDragRecordingTest,JuliaVideoPathDraftTest test
```

1. `recordedStrokeMatchesExportAfterRestart` fires JavaFX pointer events
   with Option at press and 300 steps per leg. It checks exact vertices,
   linear motion, endpoint selection, a corner edit, undo, redo and project
   round trip. After undoing the edit it reopens the original route in a
   fresh window in the same JVM. `JuliaStrokeFixture` covers two reversals
   (10 → 210 → 30 → 310 at y = 80), a sharp turn and return to the start,
   and a stroke appended to an existing point. Portable tests check the
   64-point bound, two remaining slots and refusal with one slot left.
2. `recordedStrokeCancellationPreservesHistory` interrupts a stroke with
   Escape, pause, mode change or close. The late release leaves the draft,
   redo, undo and subsequent ordinary drag working. The tests inject events
   at the map and do not exercise physical keyboard or trackpad delivery.
3. One way, 2 s at 16 fps. The canvas snapshot covers all 32 timeline
   positions. Scrubbing checks every frame, Preview checks the displayed
   parameter and time at slider transitions through reset (frames can
   be skipped). `recordedStrokeGif` and `recordedStrokeMp4` use the same
   simplified paths and compare all ordered FP32 requests with that
   timeline before encoding. The draft GPU is a test double. The encoders
   are real. Hardware accuracy and player timing are outside this check.

### Julia export estimates on macOS

**UX-16.** Graphical tests on 2026-12-19 with application sources
`dd9c22d` and the tests in this change, macOS 27.2.1 arm64, JDK 26.0.1,
JavaFX 26.0.2. [Windows and Linux](ACCEPTANCE.md#julia-export-estimates)
remain open.

- [x] macOS with AppKit · GIF
- [x] macOS with AppKit · MP4. Exports in step 2 use native H.264,
  steps 3 and 4 use HEVC.
- [x] macOS with JavaFX fallback · GIF. The six MP4 and native sheet
  cases are skipped there.

Reproduce in an active desktop session. The space checks mount a temporary
32 MiB disk image with `hdiutil` and fill it with a ballast file.

```sh
scripts/ci/run-fx-tests JuliaExportEstimateFxTest
scripts/ci/run-fx-tests --fallback JuliaExportEstimateFxTest
caffeinate -di ./mvnw -Dfractal.mp4.tests=true -Dtest=JuliaVideoGifExportTest,JuliaVideoMp4ExportTest test
```

1. `javaFxEstimateFollowsEverySetting` and `nativeEstimateFollowsEverySetting`
   change duration, frame rate, resolution and MP4 bitrate and compare the
   displayed text with the documented bounds computed in the test.
   Resolution leaves the MP4 estimate unchanged.
2. `progressMatchesElapsedTimeThroughSuccess` exports 300 Standard CPU
   frames, 640×360 for GIF and 1280×720 for MP4 at 8 Mbps. At every update
   the elapsed time implied by frames and average speed follows the wall
   clock, and the remaining time follows from the same speed. The window
   showed 3 s with 3.78 s left at GIF frame 155 and 4 s with 3.16 s left
   at MP4 frame 152. Files took 9,416,002 of 106,491,152 and 6,887,055 of 12,097,152
   estimated bytes. The MP4 status passed through finalization, which can
   be too short to see. `cancellingALongerExport*` clears the estimate and
   keeps the existing file. These timings are one run, not a benchmark.
   `speedExcludesPreparationAndFinalization` delays preparation by 2 s and
   measures the shown speed from the first render request. The MP4 average
   must not change between the finalization status and success.
3. `aFullVolumeIsRefusedBeforeRendering` requests no frame.
4. `spaceLostDuringExport*` fills the volume after 3 of 10 frames. The
   settings reopen with the error and every submitted choice and value.
   The existing file is intact, staging is removed and a retry with the
   settings read from that form starts from frame zero.
   `gifFinishesWithRoomOnlyForTheRemainingFrames` completes with less free
   space than the initial estimate minus the bytes written.

Steps 3 and 4 and the preparation check use a test double for the draft GPU
and real encoders. Steps 3 and 4 use real free space. The tests dismiss the
reopened form and pass its settings to the export window directly, without
**Continue…** and the system save panel.

### Julia editor integration on macOS

**JULIA-INTEGRATION.** Graphical tests on 2026-12-21 with application sources
`f5db407` and the tests in this change, macOS 27.2.1 arm64, Apple M3 Pro,
JDK 26.0.1, JavaFX 26.0.2. [Windows and Linux](ACCEPTANCE.md#julia-editor-integration)
remain open.

- [x] macOS with AppKit · GIF
- [x] macOS with AppKit · MP4 (H.264)
- [x] macOS with JavaFX fallback · GIF. The MP4 case is skipped there.

Reproduce in an active desktop session.

```sh
scripts/ci/run-fx-tests JuliaEditorIntegrationFxTest,JuliaProjectRestartFxTest
scripts/ci/run-fx-tests --fallback JuliaEditorIntegrationFxTest,JuliaProjectRestartFxTest
```

`JuliaEditorIntegrationFxTest` runs the application in two JVMs with an
isolated profile. The first edits and saves the project. The second starts
with a different scene, reopens the project and exports it at 480×270 and
24 fps in Standard quality with boundary slowdown and Ping-pong.

1. A recorded stroke reverses twice on a line and ends with a leg away from
   it. Duplicate, Move Later, Hold at Start 25% and Curved each pass Undo and
   Redo. Points, selection, motion, sampled timeline, overlay pixels and the
   displayed main-view parameter match the states around each edit. Undoing
   Curved leaves Linear with the 25% hold.
2. After the restart the scene, draft, export settings and overlay pixels
   equal the saved ones. Path Undo and Redo are disabled.
3. Scrubbing shows the timeline parameter at the hold, around the reversal
   and at both ends. **Frame…** at the hold and the reversal equals a direct
   CPU render pixel for pixel. **Stop** restores the scene and its history.
4. The form reopens with the saved settings and the estimate for 144 frames.
   Moving a point and shortening the draft to 4 s during the export leaves
   its progress at 144 frames. Cancelling a second job keeps the published
   bytes, no staging file and an editable draft. The retry has 96 frames.

The test process decodes every frame of both files. Each embedded job equals
the one built from the saved project, and each frame is closer to its own CPU
reference than to any differing frame of the job. The largest mean RGB error
was 0.30 for GIF and 2.49 for MP4 (of 255).

Pointer events and controls are driven programmatically. The system file
panels are not opened. Saving writes the project directly, reopening uses
**Recover Last Session** on a copy of that file, and the export starts with
the settings read from the form instead of **Continue…**. The GPU runtime is
disabled, so the main view uses the CPU preview. Its pixels are approximate
and were not compared. Player timing is outside this check.
