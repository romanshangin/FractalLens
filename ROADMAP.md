# FractalLens development roadmap

See [execution order](#remaining-work-by-function) for the next task.
Completed work is summarized first; all unchecked tasks are grouped by function
below. Checkboxes represent acceptance, not implementation alone. Historical
results retain their original code, platform and validation scope; this edit is
not a rerun. Evidence selection and archive limits:
[publication provenance](docs/development/PUBLICATION.md).

## Completed work

### Build, delivery and reliability (P0, P1.1–P1.6; sections 1–3)

- [x] **P0.1/P0.5:** portable macOS/Windows CPU CI and opt-in native lanes;
  Apple Silicon GPU and Windows CPU-fallback reports retained privately.
  Windows/Intel-Mac GPU acceptance remains open. [CI](docs/development/CI.md).
- [x] **P0.2:** versioned runtime artifacts and Windows clean-machine launch.
  Owner accepted the VirtualBuddy/Sonoma exception: default Metal launch crashes,
  explicit software launch works. Physical-Mac clean-machine acceptance remains
  open; signing/release is separate. [Packaging](docs/packaging/RUNTIME_PACKAGING.md).
- [x] **P0.3:** bounded-validity-mask candidate rejected/removed: exactness and
  retained-frame gains passed, aggregate controls remained inconclusive.
  [Decision](benchmarks/VALIDITY_MASK_OPTIMIZATION.md).
- [x] **P1.1:** application errors, keyboard navigation and whole-frame progress.
  **P1.2/P1.3:** retained-snapshot on-demand coloring and queued-callback
  coalescing rejected/removed at their timing gates.
  [Snapshot](benchmarks/RETAINED_SNAPSHOT_PREPARATION.md),
  [publication](benchmarks/FX_PUBLICATION_P1_3.md).
- [x] **P1.4/P1.5:** deep-allocation profile completed; CPU AA promotion passed
  exactness, timing, startup and applicable portable/macOS FX/native/sustained
  checks. Owner accepted the existing retained-Julia first-tile cost (~5 ms);
  attempted first-tile improvements were removed. Optimization remains open.
  [Allocation](benchmarks/ALLOCATION_PROFILE_9_4.md),
  [promotion](benchmarks/P1_5_PROMOTION_VALIDATION.md).
- [x] **P1.6:** full-project IDEA inspection triaged and export discrepancies
  reconciled; no confirmed Critical/Major remains. CSS/SVG errors were dialect/
  schema findings, not demonstrated product errors. Noncritical findings remain;
  no narrower inspection profile was validated.
- [x] Stable portable build, cancellation/reuse regressions and separate profiling;
  measured 1080p/HiDPI pan reuse, immediate ready-row publication and missing-span
  calculation. CPU retains exact cardioid/period-2 rejection, conjugate symmetry,
  32-pixel tiles and `CPU - 1` workers. Periodicity, manual square caching,
  two-lane Vector API and specialized Julia rewrites were rejected.
  [CPU results](benchmarks/FORMULA_BENCHMARK_RESULTS.md).

### User workflows and rendering (P0.4, P2.1–P2.6; sections 4–6)

- [x] **P0.4/P2.2:** immutable scene/independent render target, versioned JSON
  with atomic recovery, last-session parameters, Undo/Redo, bookmarks and shared
  presets. These do not persist calculated frames. Owner accepted workflows
  2026-10-14. [Scene format](docs/architecture/SESSION_FORMAT.md).
- [x] **P2.1:** atomic iteration/Julia editors, exact drafts, validation and session
  restore; portable/macOS desktop checks passed.
  [Acceptance](docs/platform/MACOS_UI.md#p21-acceptance).
- [x] **P2.3:** cancellable tiled CPU PNG export with independent resolution,
  precise deep coordinates, AA/histogram/traps, bounded memory and destination
  preservation on failure/cancel. Owner accepted 2026-10-27; no separate
  independent review/verification. [Contract](docs/architecture/PNG_EXPORT.md).
- [x] **P2.4:** native macOS menus/forms/alerts, nonmodal palette/Help, gestures,
  focus/validation and JavaFX fallback. Owner accepted 2026-10-27, including
  light/dark, accessibility and mixed-DPI negative-origin display checks.
  Accepted limitation: a bottom-corner context menu can leave its display beside
  a taller display. No separate independent review/verification.
  [Acceptance](docs/platform/MACOS_UI.md#p24-acceptance).
- [x] **P2.5:** Julia scaled subnormal deltas: 640x400 at `1e-310` improved from
  113 s exact to ~1.5 s; selected PNGs byte-identical. Independent review and
  Apple Silicon verification passed.
  [Results](docs/development/JULIA_DEEP_ZOOM_PERFORMANCE.md#subnormal-deltas-p25).
- [x] **P2.6:** separate standard/deep Base only, FAST and REFINED settings;
  compatible completed-frame mode switches reuse base/AA. Owner accepted
  2026-10-27; independent Apple Silicon verification passed. Accepted limitation:
  Histogram/Orbit Trap loses finished AA after a Base-only pan.
  [Settings/acceptance](docs/platform/MACOS_UI.md#p26-acceptance).
- [x] Five presets, smooth OKLab coloring, editable palettes/traps, histogram,
  palette animation and adaptive AA; optional jitter removed after comparison.
  Exact LRU reverse reuse, compatible pan/resize base/AA reuse and approximate
  zoom-out reprojection implemented. Analytic distance/image-edge detection is
  combined; Burning Ship/Tricorn retain their nonanalytic detector.
- Platform boundary: workflow acceptance above is primarily macOS; P2.3–P2.6
  Windows/Linux/Intel Mac have portable CI only, not equivalent visible acceptance.

### Deep zoom (7.1–7.7)

- [x] Backend-neutral jobs/storage, exact decimal navigation/grids and
  capability-based CPU selection; restoration/navigation no longer accumulates
  guard digits and render grids retain their required precision.
- [x] Mandelbrot reference perturbation, bounded orbit caching, multi-reference
  recovery and BigDecimal fallback; scaled-exponent deltas preserve deep range.
  Sample/frame correctness and performance gates completed before GPU work.

#### 7.6. [x] Evaluate secondary deep-zoom optimizations

- [x] Standard-double Mandelbrot rebasing/BLA in base and precise AA;
  scalar tails/fallbacks retained. Cubic-series skips rejected (small gain or
  smooth-tolerance failure); scaled rebasing/BLA remains research in 9.4.
  Wheel debounce 30 ms, pinch completion flush and immediate first batch reduce
  interaction delay. [Results](benchmarks/FORMULA_BENCHMARK_RESULTS.md).
- [x] Julia uses pixel `z0`, fixed binary-double `c`, its own shared-reference
  perturbation/scaled deltas and BigDecimal recovery in base/AA/export;
  critical-point contraction is covered. No Mandelbrot cardioid/rebasing/BLA
  assumptions apply. [Julia](docs/development/JULIA_DEEP_ZOOM_PERFORMANCE.md).

### GPU groundwork and decisions (8.1–8.7)

- [x] Optional LWJGL/Vulkan/MoltenVK runtime, bounded ownership/cancellation,
  device-loss handling and portable CPU fallback; initial Apple M3 Pro checks.
  Windows x64 runtime/packaging implemented; Windows 11 lifecycle/injected-loss/
  fallback checks and five GTX 1650 Max-Q smoke tests passed. This is not full
  Windows GPU acceptance. [Runtime/platform scope](docs/platform/GPU_RUNTIME.md).
- [x] GPU palette animation validated; repeated Retina pairs favor GPU only for
  large AA. CPU stays default. [Results](benchmarks/PALETTE_BENCHMARK_RESULTS.md).
- [x] Opt-in certified FP32 Mandelbrot with exact CPU recovery and progressive
  readback: exact iterations/escape, smooth error <= 0.01 in measured native gates.
  Whole-frame unchecked FP32 is rejected; histogram/traps/deep remain on CPU.
  [Precision](benchmarks/GPU_FP32_PRECISION.md), [native](benchmarks/GPU_FP32_NATIVE.md).
- [x] **8.4/8.5:** correctness passed, all ten workload/size cases slower on GPU
  after host/kernel optimization. **8.6:** resident spike failed the 15% cross-scene
  gate; base/color-only, pre-JavaFX gains do not establish AA/sample conformance.
  Candidate detection alone cannot close the deficit. Centered-error FP32 and
  double-single recovery rejected/removed; CPU default and residency gates stand.
  [8.4](benchmarks/GPU_RENDER_BENCHMARK_RESULTS.md),
  [8.5](benchmarks/GPU_RENDER_BENCHMARK_8_5_RESULTS.md),
  [residency](benchmarks/GPU_RESIDENCY_8_6_DECISION.md),
  [spike](benchmarks/GPU_RESIDENT_SPIKE_RESULTS.md).

### Measurement, CPU AA and wide preview (9.1–9.2, 9.9)

- [x] Exact fixture matrix, separate headless/ARGB/FX/input scopes, scheduling/
  cancellation tracing, paired runner and A/A calibration. Sustained allocation/
  memory diagnostics and detached-surface listener fix validated. Physical
  scanout, energy/temperature and all-platform/full-matrix soaks remain unmeasured.
  [Matrix](benchmarks/BASELINE_BENCHMARK.md),
  [FX](benchmarks/BASELINE_FX_VALIDATION.md),
  [input](benchmarks/BASELINE_INPUT_VALIDATION.md),
  [scheduling](benchmarks/BASELINE_SCHEDULING_VALIDATION.md),
  [memory](benchmarks/BASELINE_MEMORY_VALIDATION.md),
  [pairs](benchmarks/BASELINE_PAIRS_VALIDATION.md).
- [x] CPU AA immutable snapshots, worker-local batches and generation-checked
  admission removed measured map contention; exact compared pixels, 2.05–6.46x
  AA-only gains in recorded direct workloads. No meaningful deep-AA gain.
  [Results](benchmarks/CPU_AA_OPTIMIZATION_RESULTS.md).
- [x] AA cache accounting corrected; 512 MiB budget retains every measured
  3024x1964 AA frame. Primitive/distance-only AA experiments remain out of
  production after RSS rejection or inconclusive follow-up.
  [Memory evidence](benchmarks/AA_MEMORY_VALIDATION.md).
- [x] Off-FX spare frame preparation retained under timing gate v2 with fixed
  pair counts (without A/A calibration) and memory gate v2; this is not a new
  Prism-pipeline verdict. [Results](benchmarks/SPARE_FRAME_STORAGE_RESULTS.md).
- [x] CPU low-resolution wide preview enabled by default after TG2-4: all 56
  timing groups, memory v2 G1/G2, availability/thermal and exact controls passed;
  overall ratio 0.973 (0.946–0.997). Settings override persists; reserve uses the
  visible iteration limit. Earlier rejected/inconclusive/aborted campaigns stand.
  QB2 subsequently retained the 256 MiB/continued-work policy at default settings
  on the measured Apple Silicon matrix, with active-desktop and inhibitor-cleanup
  checks. Other preview settings/platforms/sessions remain open in 9.9.
  [QB2 decision](benchmarks/WIDE_PREVIEW_VALIDATION.md#byte-budget-comparison-qb2-with-sleep-inhibition-2026-11-0910).
  [Decision/history](benchmarks/WIDE_PREVIEW_VALIDATION.md#follow-up-campaigns-tg2-3-aborted-and-tg2-4-retain),
  [timing gate](benchmarks/TIMING_GATE_V2.md), [memory gate](benchmarks/MEMORY_GATE_V2.md).

### Metal acceptance already recorded (P1.7, partial)

- [x] Owner selected Metal for Spaces reliability on 2026-10-29 and accepted the
  latency trade-off; historical performance `fail`/`inconclusive` results stand.
  ES2 stale-frame reproduction versus Metal's successful trials is bounded
  one-host evidence, not proof. Owner manual activation checks passed on M3 Pro;
  no new controlled ES2 comparison. [Results](benchmarks/PRISM_PIPELINE_RESULTS.md),
  [Spaces scope](benchmarks/SPACE_SWITCH_VALIDATION.md).
- [x] Local fallback initialization (missing Metal -> ES2; missing both -> SW),
  Metal/Vulkan coexistence, graphical profiles/cold-startup functional smokes,
  seven exact exported-PNG pairs and four previously skipped fullscreen cases
  passed. Packaged temporary-location smoke passed without a development JDK;
  it is not clean-machine/standard-location acceptance. Generated deployment
  metadata corrected to observed binary floor 11.0; minimum-OS runtime support
  remains unverified. [Checklist/evidence](docs/platform/METAL_MIGRATION_CHECKLIST.md),
  [metadata](docs/packaging/RUNTIME_PACKAGING.md#deployment-metadata-correction-2026-10-29).

## Remaining work by function

### Execution order

Direct user tasks take precedence. Otherwise take the first actionable step
in table order. Record blocked checks and pending owner decisions separately,
leave their boxes open and continue with independent work. Reuse automated results only under the
[project evidence rules](docs/development/TASK_ORCHESTRATOR.md).

| Priority | Scope | Next action |
| --- | --- | --- |
| High | [Newton](#61-additional-2d-fractals) | Check basin and orbit-trap colors on the development Mac, then navigation, AA and PNG. |
| High | [Journey video](#journey-video-export) | Check the standalone macOS file panels, then play and resume a two-view Mandelbrot export. |
| High | [Julia projects (UX-10)](#proposed-julia-editor-work) | Check native save, cancel, reopen and draft recovery. |
| High | [Exploration acceptance](#exploration-acceptance) | Resolve Live Julia timing and CPU fallback decisions, then review gallery and histogram evidence. Map click speed passed on the development Mac. |
| High | [Metal (P1.7)](#p17-evaluate-metal-as-the-default-macos-prism-pipeline) | Run controlled Spaces checks (return, Mission Control thumbnail, partial swipe), inspect intermediate AA on enlargement and reconcile the local checklist. |
| High | [Julia path editing (UX-11–12)](#proposed-julia-editor-work) | Add path undo and redo first, then make keyframe ordering operations undoable. |
| Normal | [Julia timing and export (UX-13–16)](#proposed-julia-editor-work) | Add segment timing, drag recording, full-quality frame preview and export estimates in order. |
| Normal | [Comparison mode](#comparison-mode) | Establish two independent views with shared resource limits before linking cameras. |
| Later | [Additional 2D fractals](#61-additional-2d-fractals) | Start with Burning Ship Julia, then Nova and Magnet. Evaluate Lyapunov, IFS and L-systems separately. |
| Later | [Performance research](#9-pursue-cpugpu-optimization-from-the-measured-bottlenecks) | Select a measured bottleneck and refresh the baseline before the first experiment. |
| Later | [3D fractals](#62-3d-fractals) | Define the 3D camera and rendering contract before Mandelbulb or Mandelbox. |

**Hardware and release checks.** Run when the required environment or candidate
is available. Track P1.7 installation, minimum OS, displays and other hosts,
P2.7 Windows/Linux persistence (accepted on macOS), cross-platform UI checks
and GPU hardware checks (8.7–8.8) independently. For
[Julia video acceptance](#julia-video-acceptance), verify GIF-only export on
Windows and Linux and compare Fast GPU draft output on additional devices.
Keep final CI tied to the reviewed commit. Local results apply only to the
tested configuration.

**Performance research.** After higher-priority acceptance gates, use a measured
bottleneck to select one CPU experiment at a time (9.2–9.5). Refresh the 9.1
baseline for each experiment. P0.3 needs no repeat. Keep GPU research in order
9.6 → 9.7 → 9.9, with 9.8 hardware and API alternatives last.

### macOS desktop and Metal

#### P1.7. Evaluate Metal as the default macOS Prism pipeline

**Implemented.** Shared `FractalLauncher` selects `mtl,es2,sw` on macOS before
JavaFX and preserves user overrides and Maven/jpackage entry points.

**Open on the development Mac**

- [ ] Reconcile local evidence with the
  [migration checklist](docs/platform/METAL_MIGRATION_CHECKLIST.md).
  Final-candidate correctness/lifecycle/packaging/platform acceptance remains
  open. Owner's performance waiver requires no new timing campaign and closes
  no other gate; screen-latency and long-session RSS/GPU comparisons remain
  unperformed. Bounded worker preparation was rejected and remains benchmark-only.
- [ ] Inspect intermediate AA presentation during Window > Zoom and drag resize.
  The owner also reported base-before-AA on window enlargement in Antialiased
  display. PR #56 corrected the resize mode selection. On the installed Metal
  build, fullscreen enlargement showed coarse edges with Wide preview enabled
  and retained the sharp center with blank pending edges when disabled. Ordinary
  Window > Zoom completed visually; its intermediate presentation remains open.

**Accepted on the development Mac**

- [x] Owner compared ES2 and SW with Metal, switching Spaces during rendering
  and waiting for completion before returning. Metal and SW showed the
  completed frame. The October controlled trials, before the restored focus
  repaint, documented an ES2 stale-frame defect. See the
  [evidence and scope](docs/platform/METAL_MIGRATION_CHECKLIST.md#spaces-and-focus).
- [x] Owner manual check (2026-12-13) of the restored macOS ES2 focus
  repaint on the current candidate sources: after off-Space completion, both
  default Metal and log-confirmed ES2 showed the full completed frame on
  return. Attempt counts, focus return and the installed DMG on ES2 were not
  recorded. These are owner observations, not controlled trials; the
  checklist's window-return, thumbnail and partial-swipe items remain open
  ([evidence and scope](docs/platform/METAL_MIGRATION_CHECKLIST.md#spaces-and-focus)).
- [x] Keyboard exit on Metal: Escape and Control-Command-F restored windowed
  mode in the development probe. Native Settings focus, validation and
  dismissal checked in the [December follow-up](docs/platform/METAL_MIGRATION_CHECKLIST.md#development-mac-follow-up-2026-12-13).

- [x] Install the DMG app in `/Applications` on the development Mac and verify
  that the installed bundle launches on Metal and presents a completed frame.
  [Installed-build evidence](docs/platform/METAL_MIGRATION_CHECKLIST.md#development-mac-installed-dmg-check-2026-11-11).
- [x] Owner checked Finder launch, the visible `FractalLens` Dock tooltip and
  Spaces switching on the development Mac (2026-11-13).

**Additional environments and final delivery**

- [ ] Clean-machine installation and additional platform configurations are
  deferred per owner (2026-11-13). Gatekeeper rejected the local ad hoc signed
  bundle. Recheck VirtualBuddy separately: historical Metal crash/SW workaround
  persists; no guest was available in the previous guest check.
- [ ] Establish the supported minimum macOS for JDK/JavaFX/AppKit/launcher/bundle
  together and execute there. Binary floor/plist 11.0 is not runtime acceptance.
- [ ] Check external-display hotplug, mixed Retina scales/refresh rates and frames
  above 4096 physical pixels, including seams and memory. Record Windows/Linux
  and additional Mac configurations; M3 Pro results do not validate other Macs.
  Packaging/initial-render Windows follow-up fixes do not close physical-dialog,
  mixed-DPI or clean-machine gaps.
- [ ] Complete final CI and record the exact committed candidate after review/
  delivery authorization. Local acceptance alone authorizes no commit, push or
  workflow dispatch. Platform gaps stay open until executed or explicitly accepted.

### 4. Exploration and comparison workflows

- [x] **Mandelbrot -> Julia at a selected point:** Mandelbrot canvas menu
  Open Julia Set Here (Julia's initial view) and Open Julia Set Here at Same Zoom
  (centered on `z = c` at the source scale). Selection stays exact decimal on the
  render grid and is rounded once to the binary64 constant; the supported
  precision and the Same Zoom boundary (pixel spacing well above one ULP of `c`)
  are documented in [Mandelbrot to Julia](docs/platform/MACOS_UI.md#mandelbrot-to-julia).
  One history step, cancellation without stale pixels, stale selections ignored;
  covered by center/edge/Retina/pan/zoom, deep-coordinate, history, loading and
  JavaFX fallback menu tests. Owner accepted delivery with remaining gaps: native
  menu in light appearance, a real keyboard-invoked menu and real Windows/Linux
  runs. Live Julia preview has separate acceptance below.

#### Exploration acceptance

The four features below are implemented. Their remaining checks and product
decisions are listed separately from the implementation history.

Development Mac checks on 2026-12-14 UTC used production code at `46e5a25`.
The keyboard checks used macOS input automation in the running application.

- [ ] **Live Julia preview.** Both engines met the provisional
  [publication latency and continuity limits at 1000 iterations](benchmarks/JULIA_EXPLORER_LATENCY_RESULTS.md#exploration-acceptance-at-1000-iterations)
  at both Retina sizes. Keep the iteration limit and full GPU resolution.
  CPU preview used median scales 3 and 4 and settled on the exact CPU render.
  Physical input to panel timing, owner approval of the limits and CPU
  fallback, and independent review remain open. Proposed production policy:
  settle GPU exploration on the exact CPU frame after motion stops. The
  current Julia GPU mode still keeps approximate pixels. Track other
  devices and Windows/Linux CPU runs separately.
- [x] **Map click speed on the development Mac.** Selected Very slow in
  system Dark, quit and relaunched with the same isolated profile in system
  Light. The control remained legible and restored Very slow. For all five
  speeds the FX test checks the published point before the final snap
  (within 0.01 pacing points), exact arrival and the first drag step
  (2 of 40 map points). Time-based drag pacing is covered by `JuliaExplorerTest`.
- [ ] **Interesting Places.** In system Light, ⌘⇧G opened the native gallery
  with visible previews and selection. Right, Down, Up selected Seahorse.
  Return opened it (zoom 150, 661 iterations), Undo restored Julia (zoom 1,
  300 iterations), and Escape dismissed the reopened gallery. Review and
  owner acceptance remain open. Track Windows/Linux separately.
- [ ] **Histogram colors.** A separate [640×480 progressive buffer probe](benchmarks/HISTOGRAM_AA_REUSE_RESULTS.md#progressive-pan-captures)
  compared `f778166` with `46e5a25`. On the latter, all 76,800 revealed
  pixels matched the previous histogram and all 230,400 overlap pixels
  kept their colors. The visible seam removal and unchanged first preview
  (~34 ms) come from the historical
  screen comparison below. Its original screenshots were not rechecked.
  `PersistentAntialiasingFxTest` covers bit-exact restored histogram AA
  after a Base only restart. The owner accepted the remaining AA completion
  cost on 2026-11-18. Review of the combined evidence remains open.

#### Implemented exploration features and evidence

- **Live Julia preview from a Mandelbrot point.** Click or drag on the map in
  Explore Julia to steer Julia's `c`. GPU movement and the settled frame use the
  full-size renderer and the same bright-point filter. See
  [GPU Julia results](benchmarks/GPU_JULIA_RESULTS.md) and the follow-up for
  [direct GPU presentation](#98-keep-hardware-and-api-alternatives-conditional).
  Measured on the M3 Pro Retina display (2026-11-23,
  [results](benchmarks/JULIA_EXPLORER_LATENCY_RESULTS.md)), before the local
  thresholds above were proposed: warm drag input reaches a published frame in 12–21 ms median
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
  [map pacing](benchmarks/JULIA_EXPLORER_LATENCY_RESULTS.md#follow-up-map-pacing)).
  Since 2026-11-26 a drag instead advances 5% of the remaining distance per frame
  (per 8.33 ms since 2026-11-28, see below), also after release, and arrives on
  the same path about 1.05 s after release
  ([drag motion](benchmarks/JULIA_EXPLORER_LATENCY_RESULTS.md#follow-up-separate-drag-and-click-motion)).
  The map is drawn in the main scene's palette and is colored again when the
  palette changes.
  The bright-point filter then moved to a second GPU pass (retained,
  bit-exact against the CPU reference): at 3360x2000 the software frame fell from
  about 12.4 to 6.6 ms and now fits one 120 Hz pulse, drag input → pulse improved
  up to 46%, and settling took 8–32% less time; the first frame after opening the
  map became slower (cold about 160 → 260 ms, n = 3). The kernel is now warmed
  once a GPU-supported Julia view finishes rendering (retained, 2026-11-27,
  [warm-up](benchmarks/JULIA_EXPLORER_LATENCY_RESULTS.md#follow-up-kernel-warm-up-after-the-julia-view-renders)):
  at 3360x2000 and 300 iterations the first frame after opening the map fell from
  208 to 52 ms median, and a drag started at once from 132 to 25 ms p95 input →
  published frame. A map opened during the view's first render or its warm-up
  still waits for the kernel. CPU fallback implemented (2026-11-28), awaiting
  review and owner acceptance: where the GPU kernel cannot render the view, the
  map renders on the CPU at a coarser grid (scale 1–8, chosen to keep each frame
  within 25 ms) with the same filter, and the settled point renders exactly
  through the normal CPU pipeline; see
  [CPU parameter map](docs/platform/MACOS_UI.md#cpu-parameter-map). With the GPU
  disabled on the M3 Pro it shows 40–57 frames per second at 2400x1520 and
  3360x2000 (scale 2–4) and 29–37 ms median drag input → published frame
  ([CPU map](benchmarks/JULIA_EXPLORER_LATENCY_RESULTS.md#follow-up-cpu-parameter-map-without-the-gpu)).
  Per the owner's decision (2026-11-28) a drag now closes 5% of the remaining
  distance per 8.33 ms instead of per frame, so it settles 0.95–1.00 s after
  release on both engines (GPU previously 0.98–1.53 s depending on frame rate,
  CPU 3.1–3.7 s;
  [time-based drag](benchmarks/JULIA_EXPLORER_LATENCY_RESULTS.md#follow-up-time-based-drag-pacing)).
  The CPU map was not run on Windows or Linux. Still open: acceptance thresholds,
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
  Implemented (2026-11-17), awaiting review and owner acceptance: Go to →
  Interesting Places…, 19 places in a versioned bundled catalog with
  background-rendered previews, shown in a native AppKit panel on macOS with a
  JavaFX fallback window; see
  [Interesting Places gallery](docs/architecture/SCENE_GALLERY.md). Every
  place is tested with interactive antialiasing and PNG export. The initial
  light snapshot forced the window's color scheme. See Exploration acceptance above for the later system check.
- **Histogram-consistent colors during interaction.** Previously, progressive
  tiles and wide preview used the plain palette. Reused AA pixels could also
  retain the previous histogram after completion and on disk. Acceptance covers
  palette, offset and orbit-trap changes, smooth-iteration range shifts, stale
  generations, atomic publication and AA reuse. Compare progressive tiles,
  wide preview, pan overlap and revisits at pixel level. Require before/after
  screenshots and gesture-to-visible latency within the control budget.
  Implemented (2026-11-18), awaiting review and owner acceptance: progressive
  tiles, pan-reused pixels and the wide-preview reserve use the last completed
  frame's histogram of the same fractal; values outside its range continue the
  palette position linearly (one sweep per range width) instead of clamping. The
  completed frame drops AA pixels shifted from another frame and antialiases them
  again under its own histogram, and a crop on window shrink is colored from its
  own histogram instead of completing synchronously; `ANTIALIAS_VERSION` 5
  discards stored AA that could mix mappings. See [Histogram Coloring](docs/platform/MACOS_UI.md).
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
  [Histogram AA sample reuse](benchmarks/HISTOGRAM_AA_REUSE_RESULTS.md). Review fixes: a reserve of the
  older histogram is hidden until colored again, AA of an unchanged displayed grid
  is kept, and a single-value histogram keeps its color during interaction.

#### Comparison mode

- [ ] **Independent views.** Show two views side by side with separate formulas,
  Julia parameters, palettes and display quality. Scope focus, history,
  cancellation and frame publication to each view. Bound total worker count
  and memory across both views.
- [ ] **Linked navigation.** Define coordinate and camera mapping for compatible
  views. Make linking explicit, reject incompatible pairs and check that
  unlinking restores independent navigation.
- [ ] **Acceptance.** Exercise independent and linked navigation, resizing,
  switching and closing during rendering. Check both canvases for stale pixels
  and measure interaction latency while both views render.

### 5. History and render persistence

#### 5.1. Completed-render retention and persistence (P2.7)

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
[retained](benchmarks/RETAINED_RETURN_SCAN_RESULTS.md) for those scans only
(isolated scans).
Follow-up on the merged candidate (2026-11-13, Apple Silicon, Metal): at
1696x1188, the median switch to the post-layout observation was 40 ms on a
compatible retained Mandelbrot view and 264 ms after clearing the frame cache.
At 3024x1964, the 192 MiB cache retained one frame in the tested switch sequence
and recalculated on return. A test-only 320 MiB cap kept two frames with AA colors
and restored the target without recalculation. See the
[Stage A validation](benchmarks/STAGE_A_RETENTION_VALIDATION.md) for correctness,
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
  [Stored completed frames](docs/architecture/SESSION_FORMAT.md#stored-completed-frames-p27-stage-b).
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
  [Stage B validation](benchmarks/STAGE_B_PERSISTENCE_VALIDATION.md).
  Independent verification (2026-11-16) found it incomplete; see the open
  items under correctness acceptance: a display scale (DPI) change between
  launches and Windows and Linux validation.
  Accepted on macOS (2026-11-17, owner decision): with the DPI item done, the
  correctness and performance acceptance below pass on macOS. As for Stage A,
  Windows and Linux validation is outside this macOS acceptance and stays open
  as its own item below.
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
  [Stored completed frames](docs/architecture/SESSION_FORMAT.md#stored-completed-frames-p27-stage-b).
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
  [Stage B validation](benchmarks/STAGE_B_PERSISTENCE_VALIDATION.md#disk-sizes-compression-and-read-latency).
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
  [results](benchmarks/DEEP_BASE_DETERMINISM_RESULTS.md).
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
  [results](benchmarks/UNCERTAIN_DEEP_ESCAPES_RESULTS.md).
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
  now tracked as a separate item after performance acceptance.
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
  [Stage B validation](benchmarks/STAGE_B_PERSISTENCE_VALIDATION.md).
  Warm memory hits on the same scenarios (2026-11-16, returns within one
  launch): every predeclared limit passed. Memory hits are exact and do no
  base or AA work, with a store cost of −7.0% to +0.7%. Disk hits take
  10.3–28.0% of the cold miss, and memory hits 47.6–124.6% of the disk hit
  (deep differences are within one display refresh). Windows and Linux
  measurements are separate.
- [ ] **Windows and Linux validation.** Rerun the portable and JavaFX
  persistence tests and the manual switch/restart scenario on Windows and
  Linux desktops, and repeat the Stage A and Stage B timing and memory checks
  there. Until then Stages A and B are validated on macOS only; CI runs the
  portable suite on Ubuntu, macOS and Windows but no JavaFX or manual checks.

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

### 6. New fractal families

Additional families beyond Newton follow the execution order above and
remain outside the current Mandelbrot/Julia milestone.
Define each family's formula, parameters and numerical/rendering contract before
implementation; do not assume existing escape-time, deep-zoom or cache rules apply.

#### 6.1. Additional 2D fractals

- [ ] **Burning Ship Julia:** fixed-parameter Julia variant of the Burning Ship
  map; specify the recurrence, pixel initial value, parameter controls and
  supported precision separately from Mandelbrot/Julia perturbation.
- [ ] **Newton:** CPU basins for z³ − 1 are implemented with a fixed
  [versioned definition and coloring rules](docs/architecture/SESSION_FORMAT.md).
  At a realistic window size, check all three basins with traps off. Compare
  Point, Cross and Unit circle at the home view with ICE and 300 iterations.
  Check for lost detail in the real basin with Cross and a flat frame with
  Unit circle. Verify navigation, Reset View, palette changes, AA and PNG
  against the displayed scene.
- [ ] **Nova:** define the initial variant, recurrence, starting values and
  parameter controls; implement its convergence and coloring rules explicitly.
- [ ] **Magnet:** select and document the initial variant(s), parameters,
  convergence/escape rules and treatment of singularities.
- [ ] **Lyapunov:** parameter-plane rendering with configurable symbol sequence,
  transient/measurement iterations and stable numerical classification.
- [ ] **Barnsley Fern / IFS:** weighted affine transforms, reproducible seeded
  point generation and progressive density/point rendering with bounded storage.
- [ ] **L-system:** configurable axiom, production rules, generation limit,
  turn angle and 2D turtle geometry; bound expansion size and rendering work.
- [ ] **Acceptance:** expose family-specific controls and Reset View; version
  scene/bookmark/session serialization and cache identity for the new parameters.
  Verify known sample/image fixtures, deterministic output where applicable,
  invalid inputs, bounded cancellation/memory and isolation from old generations.
  Validate navigation, palette/AA/export behavior supported by each family and
  clearly expose unsupported modes. Keep existing presets unchanged; run portable,
  relevant JavaFX and manual checks at realistic window sizes. Deep zoom and GPU
  acceleration require separate family-specific correctness/performance gates.

#### 6.2. 3D fractals

- [ ] **Mandelbulb:** define the initial power/parameters, iteration and bailout
  policy, surface/distance evaluation and numerical limits.
- [ ] **Mandelbox:** define folding/scaling parameters, iteration and bailout
  policy, surface/distance evaluation and numerical limits.
- [ ] **3D foundation:** design a dedicated scene/camera and rendering contract
  for orbit/pan/dolly navigation, clipping, surface evaluation, lighting/materials
  and background. Integrate parameter editing, Reset View, history/bookmarks,
  session persistence and image export without overloading 2D complex viewports.
- [ ] **Acceptance:** choose/document the initial rendering method and supported
  CPU path before implementation; any optional GPU backend needs a CPU reference
  and fallback. Verify reference scenes, camera/parameter round trips, numerical
  failure handling, progressive cancellation and no stale scene publication.
  Measure first-visible/full-frame latency and memory at realistic window sizes;
  validate lighting/AA/export and platform coverage separately. This stage does
  not imply mesh export, arbitrary-precision 3D zoom or GPU-by-default promotion.

### Animation and video export

#### Julia parameter video from Explore Julia Parameters

The first, narrower video milestone. The Julia view, formula, palette and
iteration limit stay fixed; only the binary64 constant `c` moves along a path on
the Mandelbrot map, so it needs no deep-zoom coordinate interpolation and no
transitions between scene types. The encoder pipeline it introduces is reused
by journey video export below.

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

##### Implemented video components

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
  [Julia video job](docs/architecture/JULIA_VIDEO_JOB.md). The disk-space check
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
  ([PNG export](docs/architecture/PNG_EXPORT.md#contract)). The iteration limit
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
  [Julia video job](docs/architecture/JULIA_VIDEO_JOB.md).
  Replaced (2026-12-04) by the GIF writer below.
- [x] **GIF writer:** one looping animated GIF per job through the JDK GIF writer
  on every platform, with a local palette of at most 256 colors per frame,
  frame delays in hundredths of a second without accumulated rounding (frame
  rate at most 50) and the job manifest as a comment. The file is staged beside
  the destination and published whole; cancellation or failure leaves an
  existing destination untouched, and every export starts from the first frame.
  See [GIF files](docs/architecture/JULIA_VIDEO_JOB.md#offline-cpu-export-and-gif-files).
- [x] **Path editor in Explore Julia Parameters:** add, move and delete points on
  the map, draw the spline, and preview motion along the shared timeline with
  the live renderer. See [the map workflow](docs/platform/MACOS_UI.md#julia-parameter-video-path).
- [x] **Export dialog and progress:** size presets (720p, 1080p, 1440p, 4K) and a
  custom size, duration, frame rate, render quality, format and destination.
  The native macOS sheet and JavaFX fallback offer Base and Antialiased GIF
  (PNG sequences until 2026-12-04). The dialog shows the frame count, rounded duration and storage
  estimate. The progress window supports cancellation, and export errors reopen
  the entered settings.
  See [the export workflow](docs/platform/MACOS_UI.md#export-a-julia-parameter-video).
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
  [macOS MP4 encoding](docs/architecture/JULIA_VIDEO_JOB.md#macos-mp4-encoding)
  for the implementation and codec tests.
- [x] **Fast GPU draft rendering:** requires an explicit change of the current
  GPU contract, which forbids exporting the approximate Julia preview
  ([Julia GPU paths](docs/platform/GPU_RUNTIME.md#julia-gpu-paths)); the file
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
  [Fast GPU draft](docs/architecture/JULIA_VIDEO_JOB.md#fast-gpu-draft). The
  CPU comparison on Apple M3 Pro is in
  [GPU Julia results](benchmarks/GPU_JULIA_RESULTS.md#fast-gpu-draft-video-2026-11-29);
  other GPUs and 1080p/4K sequences belong to acceptance.

##### Julia video acceptance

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
  [job contract](docs/architecture/JULIA_VIDEO_JOB.md).
- [x] **Failure handling.** The same suites cover invalid inputs, cancellation
  during render-ahead, GIF encoding and MP4 finalization, injected stream
  failures during GIF frame and trailer writes, a failing MP4 progress
  callback, loss of the draft GPU, staging cleanup and preservation of
  existing destinations. Write errors are simulated. No physical disk was
  filled and no AVFoundation hardware failure was forced.
- [x] **Export measurements.** [Results and runnable probes](benchmarks/JULIA_VIDEO_EXPORT_RESULTS.md)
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
  Cancel and the [export workflow](docs/platform/MACOS_UI.md#export-a-julia-parameter-video),
  see the earlier UX-6–UX-9 acceptance below on `e3c6f49`. No new manual
  walkthrough. Since that candidate through `4a72cfd`, the only production
  source change was the main canvas focus-gain repaint in `FractalSurface`.
  To support it, the same commits export `javafx.graphics/com.sun.prism`
  to the application in the Surefire `argLine` and `javafx:run` options of
  `pom.xml`, the IntelliJ macOS run configuration, the packaged macOS image
  and two benchmark launch scripts. The rest are tests and documentation.
- [ ] **Other environments.** Verify GIF-only export on Windows and Linux and
  compare GPU draft output on additional devices.

##### Deferred video features

- [ ] **Deferred:** MP4 on Windows through Media Foundation; an optional
  user-installed `ffmpeg` for Linux and WebM; APNG; Histogram coloring with normalization frozen across the
  video.

#### Explore Julia and animation export UX

Accepted editor work in original priority order. See
[execution order](#remaining-work-by-function) for follow-ups.

- **Critical** (UX-1–UX-2) — keep the map visible and protect the draft.
- **High** (UX-3–UX-7) — improve editing, preview and export.
- **Normal** (UX-8–UX-9) — add playback and framing tools.

These changes define the [current map and export workflow](docs/platform/MACOS_UI.md#julia-parameter-video-path).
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
  [Julia parameter video path](docs/platform/MACOS_UI.md#julia-parameter-video-path).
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
  [Julia parameter video path](docs/platform/MACOS_UI.md#julia-parameter-video-path).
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
  [Julia parameter video path](docs/platform/MACOS_UI.md#julia-parameter-video-path).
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
  submitted format in this window. See [Export a Julia parameter video](docs/platform/MACOS_UI.md#export-a-julia-parameter-video).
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
  a two-point line. See [Timeline](docs/architecture/JULIA_VIDEO_JOB.md#timeline).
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

#### Proposed Julia editor work

UX-2 still defines the current window-scoped draft. Saving a project restores
editable work and does not resume an interrupted GIF or MP4 export.

**High priority**

- [ ] **UX-10. Save and reopen animation projects.** Version the scene, ordered
  points, playback, timing and export settings. Test reopening after restart,
  recovery of unsaved work and invalid files without losing the current draft.
  Implemented, pending acceptance. The Path **Project** menu saves and opens
  [editable projects](docs/architecture/JULIA_VIDEO_JOB.md#editable-projects),
  restores the previous draft and recovers work from normal window close.
  The restart test closes the last window and reads the recovery file in a
  fresh application JVM. In the native panels, confirm a single `.fljp`
  suffix on the default save and correct an invalid suffix. Cancel both
  dialogs and try an invalid project without losing the draft. Reopen a
  saved project after restart and compare the path and settings.
- [ ] **UX-11. Undo and redo path edits.** Group a drag into one edit. Restore
  selection after point edits and Clear Path. Keep scene and text undo independent.
- [ ] **UX-12. Reorder keyframes.** Insert, duplicate, move and reverse points.
  Allow a new starting point on closed paths. Check selection and playback order.

**Normal priority**

- [ ] **UX-13. Control segment timing.** Define holds, easing, constant speed
  and linear or curved segments. Keep preview and export timestamps aligned.
- [ ] **UX-14. Record a drag.** Simplify the recorded route into a bounded set
  of editable points. Check endpoint preservation and playback fidelity.
- [ ] **UX-15. Preview one export frame.** Render the scrubbed frame at output
  size and quality. Compare at 100% with the corresponding pre-encoding frame.
- [ ] **UX-16. Estimate export time and storage.** Show render rate, progress
  and remaining time. Check free space and handle low disk space during export.

#### Journey video export

**Implemented.** [Journey v1](docs/architecture/JOURNEY_VIDEO.md) saves
versioned `.flj` projects and renders CPU frames in the background for a
looping GIF using JDK ImageIO. A compatible cache lets rendering resume.
GIF encoding always starts at frame zero.

- [ ] **Editor and file panels.** In light and dark appearance, capture two
  Mandelbrot views with a fixed palette. Check that Open, Save As and Export
  GIF open as standalone macOS panels with all buttons visible and that
  cancelling preserves the draft. Save and reopen the project. Compare
  camera positions, duration, frame rate, dimensions and quality.
- [ ] **Playback and recovery.** Play the exported GIF and check the first
  and last views, timing and loop. Interrupt a longer export, reopen the
  same project and export to the same folder. Check that only compatible,
  intact frames are reused and compare the result with a fresh export.
  Exercise disk failure on a real filesystem and verify the original
  destination survives.
- [ ] **Acceptance:** deterministic keyframe/interpolation fixtures, correct
  frame count/order/duration and selected decoded-frame comparisons against
  standalone scene exports. Include deep-zoom interpolation, Julia and
  palette changes and cuts between formulas. Cover invalid parameters,
  encoder/disk failures and destination preservation on cancellation/failure.
  Measure realistic sequence time/storage/memory; verify exported playback and
  applicable macOS/Windows/Linux paths. Apply the batch-rendering gates in 9.9;
  interactive preview timings do not establish offline export performance.

### 8. GPU residency and platform acceptance

CPU remains the mandatory default/fallback. Failed 8.4–8.6 performance gates
keep production residency expansion conditional; diagnostic 9.6/9.7 work does
not reopen it. Initial validation is Apple Silicon; Windows and Intel/AMD Mac
need separate hardware acceptance.

#### 8.6. Expand GPU residency incrementally only when justified

- [ ] Move adaptive edge/distance candidate detection onto the GPU only after a
  repeated gate shows an end-to-end win including dispatch, synchronization,
  storage and exact fallback costs.
- [ ] Move subpixel sampling and palette-independent AA sample storage onto the GPU.
- [ ] Add GPU feature parity for orbit traps and histogram reduction.
- [ ] Add GPU-resident frame caching, pan reuse, and exact CPU fallback transfers.
- [ ] Evaluate GPU off-screen export only after the interactive pipeline is stable.

The next algorithm and selection experiments are specified in 9.6 and 9.7.
Their diagnostic scope does not reopen production residency expansion or mark
this section's failed gates as passed.

#### 8.7. Implement and validate the Windows GPU runtime

- [ ] Validate startup, simultaneous runtimes, shutdown/reopen, device loss,
  missing natives, and direct/deep CPU fallback on Windows 10/11.
  - [ ] Windows 10 execution and real driver-reset/device-loss acceptance.
- [ ] Validate palette recoloring, AA/frame/palette invalidation, and fallback;
  record paired CPU/GPU timings including transfer and JavaFX publication costs.
- [ ] Run calculation conformance and performance gates for implemented GPU
  modes on Windows hardware before enabling them there.
  - [ ] Full paired performance campaign and remaining platform/visible gates.
  Exploratory timings are historical pre-transfer observations, not promotion
  evidence. CPU stays default. See `docs/platform/GPU_RUNTIME.md` for provenance.
  The pre-existing deep Julia deadline has a separate UI-test correction and
  open latency follow-up in `docs/development/WINDOWS_DEEP_JULIA_FX_FOLLOWUP.md`.

#### 8.8. Validate the Intel/AMD Mac GPU path

- [ ] Validate the packaged macOS x64 LWJGL/MoltenVK path on Intel/AMD Mac
  hardware, including device selection and numeric capability reporting.
- [ ] Validate startup, simultaneous runtimes, shutdown/reopen, device loss,
  missing natives, and direct/deep CPU fallback.
- [ ] Validate palette recoloring, AA/frame/palette invalidation, and fallback;
  record paired Retina CPU/GPU timings and discrete-memory transfer costs where
  applicable.
- [ ] Run calculation conformance and performance gates for implemented GPU
  modes on the selected device; do not infer FP64 correctness from capability
  reporting alone.

### 9. Pursue CPU/GPU optimization from the measured bottlenecks

Use [the analysis](benchmarks/CPU_GPU_OPTIMIZATION_ANALYSIS.md) for the evidence, current
code entry points, alternative approaches and rejected experiments. Follow the
execution order above; establish the current 9.1 gate before each selected
9.2–9.5 CPU follow-up. Section 9.6 is the preferred
new GPU algorithm experiment; 9.7 and 9.8 are conditional alternatives.
Production GPU expansion remains gated by 8.6 and the final checks in 9.9.
Windows and Intel/AMD Mac work stays in 8.7/8.8.

#### 9.1. Establish comparable baselines and close profiling gaps

- [ ] Before each spike, refresh a scope-matched baseline and predeclare targets,
  controls and correctness/performance gates using the existing fixture matrix.
  Separate backend, returned ARGB, JavaFX publication and input scopes; handler/
  post-layout timestamps do not establish physical scanout latency. Include cold/
  warm behavior, cancellation, allocation, memory/GC and sustained thermal checks.
  Use uninstrumented alternating process pairs for decisions, separate JFR/native
  profiles for attribution, at least 30 measured pairs and multiple process starts
  unless an explicitly accepted protocol supersedes that budget. Do not run
  competing timing suites or overwrite historical CSVs.
  [Paired protocol](benchmarks/BASELINE_PAIRS_BENCHMARK.md).

#### 9.2. Reduce CPU antialiasing synchronization and repeated work

- [ ] Reduce the retained-snapshot color preparation barrier without restoring
  shared-cache contention.
  The existing retained-Julia path trades ~5 ms first-tile latency for faster
  completion, accepted only for the existing cache. On-demand coloring was
  rejected/removed; compare a compact immutable lookup or another new design
  against both first/full publication, palette reuse and memory.
  [Prior experiment](benchmarks/RETAINED_SNAPSHOT_PREPARATION.md).
- [ ] Compare an AA-enabled distance/candidate sidecar in the base pass with the
  current second derivative-orbit calculation for non-edge pixels. Include
  base-pass/first-publication cost and keep image-space edge detection for
  interior-centered boundaries; retain the current path for non-analytic maps.
- [ ] Separately evaluate nested/adaptive subpixel sampling only if sampling
  still dominates. Current direct 4x4 and deep 2x2/4x4 positions are not
  automatically reusable nested grids. Treat changed positions/sample counts
  as a quality-policy change with dense-reference image comparisons,
  palette-independent caches and exact export semantics.

- [ ] **Exit criterion:** unchanged-quality work passes sample/color and retention tests,
  with a confirmed full-AA improvement under the 9.1 gate and no material first
  publication regression. Sampling-quality experiments have a separate decision.

#### 9.3. Improve CPU batching, scheduling and publication

- [ ] Bound reusable `ValidityMask.missingRowSpans` scans to their row/region,
  avoid repeated complete-frame scans, and check cancellation during task
  preparation. The [9.1 scheduling probe](benchmarks/BASELINE_SCHEDULING_VALIDATION.md)
  attributes roughly 5 seconds at 3024x1964 to planning with zero worker tasks,
  including a similar cancellation tail. Add exact-mask/reuse and deterministic
  cancellation regressions, then apply the 30-pair/multiple-process gate before
  claiming an interaction or throughput gain.
  Prior bounded-mask candidate was rejected/removed despite exactness and
  target gains; a new implementation/tests must pass the full control gate.
  [Decision](benchmarks/VALIDITY_MASK_OPTIMIZATION.md).
- [ ] Benchmark interleaved independent scalar orbits and modest unrolling on
  Mandelbrot, Julia and AA samples. Inspect JIT/allocation profiles; preserve
  arithmetic order and bounded cancellation. Do not repeat rejected manual
  square caching or generic-to-specialized Julia rewrites without new evidence.
- [ ] Compare SIMD lane refill/compaction and workload-specific dispatch,
  including wider x86 FP64 species where available. Keep the current scalar
  fallback; the rejected M3 Pro two-lane masked loop is not the proposed change.
- [ ] Compare small first tiles followed by larger low-cost tiles and measured
  cost-based scheduling. Coordinate base, AA and recovery worker budgets to
  prevent oversubscription; retain UI headroom and the existing default until
  both throughput and latency pass. Do not assume more threads always help.
- [ ] Measure dirty-rectangle PixelBuffer updates, post-first-region callback
  coalescing, reusable output/staging and avoided redundant recoloring/copies.
  Preserve refined pixels, exact reused spans and resize behavior. Validate
  through JavaFX; a faster kernel or direct buffer alone is insufficient.
  The [P1.3 publication experiment](benchmarks/FX_PUBLICATION_P1_3.md)
  characterized the local costs and rejected queued-callback coalescing at
  the 30-pair end-to-end gate. A retained improvement remains open.

- [ ] **Exit criterion:** each retained change improves its declared workloads and keeps
  overview, deep scenes, interaction and cancellation within the control budget.

#### 9.4. Extend the successful CPU perturbation/BLA path

- [ ] Profile BLA preparation/lookup, block objects, coordinate setup and sample
  publication once skipping dominates. Compare primitive block arrays and
  tile-local delta bounds while retaining the existing strict accuracy controls.
  The [9.1 allocation profile](benchmarks/BASELINE_MEMORY_VALIDATION.md) identifies repeated
  precise AA coordinate construction and `ReferenceOrbit.cRealAsDouble` /
  `cImaginaryAsDouble` conversions as concrete allocation candidates. The
  [P1.4 profile](benchmarks/ALLOCATION_PROFILE_9_4.md) confirms their current
  scope and fixture concentration. First evaluate caching immutable reference
  conversions and reusing exact coordinate components; preserve BigDecimal
  operation order and the same sample controls.
- [ ] Evaluate reference and sampler/BLA sharing across base/AA and compatible
  navigation, plus bounded additional-reference reuse. Make ownership,
  precision, iteration capacity, coverage and eviction explicit; recompute
  generation-specific radii and never cache cancelled construction.
- [ ] Extend modified rebasing and BLA to the scaled-exponent path and, where
  profitable, additional-reference retries. Preserve the separate exponent,
  scalar escape tail, glitch detection and arbitrary-precision fallback.
- [ ] Evaluate higher-order series/polynomial blocks or tighter accumulated
  error bounds first as offline correctness/skip-coverage experiments. Include
  the shallow boundary where current BLA skips nothing; reject tolerance
  relaxation and do not repeat the failed cubic/loose-radius trials unchanged.

- [ ] **Exit criterion:** BigDecimal controls and full scalar comparisons retain exact
  escape/iteration behavior and existing deep smooth tolerance; gains include
  reference/table setup and AA, with no stale-bound or navigation regression.

#### 9.5. Investigate conditional CPU numerical and spatial algorithms

- [ ] If reference construction or precise fallback dominates, compare optimized
  BigDecimal setup with batched binary fixed-point, double-double transition
  arithmetic or MPFR/GMP via FFM. Include call/conversion costs, rounding,
  precision growth, native packaging and a portable BigDecimal fallback.
- [ ] For increasing iteration caps at unchanged precise coordinates, evaluate
  explicit continuation state for unfinished pixels, including derivative/trap
  state where required. Account for memory and invalidation; existing capped
  samples are not completed higher-cap results. Keep current cache compatibility
  and zoom-budget rules until this separate contract is proven.
- [ ] Evaluate certified attracting-cycle/interior tests or interval-proven
  region skipping only on workloads that can amortize their cost. Exact
  checkpoint periodicity already lost. Matching corner/border colors,
  approximate bulb circles or a small derivative alone cannot authorize exact
  tile filling; quadtree scheduling can still be evaluated independently.
- [ ] Extend optimized sampling to Julia/Multibrot first where applicable;
  give Julia, Burning Ship and Tricorn perturbation separate numerical designs
  and controls. Do not reuse Mandelbrot-specific symmetry/interior predicates
  or analytic derivatives without formula-specific justification.
- [ ] Consider batched native CPU kernels or an alternate JVM only for a
  demonstrated hot loop. Include portability, build/runtime costs and full
  pipeline checks; a language or UI rewrite is not an established speedup.

- [ ] **Exit criterion:** a bounded spike demonstrates a worthwhile gain over the current
  optimized CPU path before adding a second production numerical engine.

#### 9.6. Test GPU perturbation/BLA as a different algorithm

- [ ] Build a diagnostic Mandelbrot path using a high-precision CPU reference
  and GPU delta iteration/BLA, with compact rejected-sample recovery from
  original coordinates. Compare with the current CPU rebasing/BLA backend,
  not a naive arbitrary-precision-per-pixel baseline.
- [ ] Establish native error bounds for reference/coefficient conversion, delta
  recurrence, BLA truncation, escape and smooth values. Do not transplant CPU
  radius constants or assume FP32 rescaling supplies extra mantissa precision.
  Add exponent-preserving rescaling only with explicit range checks and tests.
- [ ] Measure BLA-friendly, glitch-heavy and scaled-exponent scenes at both
  target sizes, including CPU reference/table setup, uploads, divergence,
  failures/recovery, first region and complete frame. Reject the spike if the
  CPU's already short skipped workload leaves no end-to-end opportunity.
- [ ] Tune queried workgroup/subgroup behavior, register pressure, compact work
  lists and bounded iteration batches only after a viable numerical kernel
  exists. Preserve generation cancellation, device-loss fallback and memory
  ceilings; never substitute a sampled pilot for per-result validation.

- [ ] **Exit criterion:** pass native sample conformance and a predeclared paired
  performance gate, then production-service/JavaFX/AA validation in 9.9. This is
  unmeasured research and does not enable GPU calculation by default.

#### 9.7. Evaluate selective residency and CPU/GPU scheduling

- [ ] In a separate diagnostic selector experiment, model total cost using
  dimensions, iteration distribution, reuse, AA, native warm state and rejection
  density. Compare cheap spatial pilot tiles and recent compatible-frame
  statistics; include pilot and wrong-prediction costs and use hysteresis.
- [ ] Select CPU early for predicted expensive recovery. Check abrupt scene,
  zoom, resize and palette changes; require CPU fallback for unknown/unsupported
  cases. Running the full FP32 frame before falling back cannot produce the
  missing seahorse win and must be accounted for as wasted work.
- [ ] Compare independent CPU/GPU tile assignment with separate recovery only
  when profiling supports it. Avoid duplicated work, excess host workers and
  shared-memory/power contention; keep publication ordering and exact caches.
- [ ] Evaluate warmed large-AA GPU palette animation as an independent narrow
  policy, including initialization, invalidation, small buffers and CPU fallback.

- [ ] **Exit criterion:** predeclare eligible classes and require at least 15% confirmed
  gain on selected cases, no more than 5% regression on controls and bounded first
  publication/cancellation. Passing this new selector experiment does not rewrite
  the failed six-case resident GPU gate or automatically authorize 8.6 expansion.

#### 9.8. Keep hardware and API alternatives conditional

- [ ] Through 8.7, test native Vulkan FP64 on actual Windows hardware: query and
  enable support, measure FP64 throughput, validate rounding/FMA/escape/smooth
  semantics and compare direct vs perturbation workloads. Keep the M3 Pro CPU
  path; device capability alone does not establish correctness or performance.
- [ ] Through 8.8, validate Intel/AMD Mac behavior and discrete-memory transfer
  costs separately. Do not assume Metal/MoltenVK exposes native FP64 there.
- [ ] Consider native Metal or external-texture presentation only if profiling
  demonstrates dispatch/translation or readback/presentation dominance. Compare
  an equivalent kernel first and retain a Windows Vulkan path; JavaFX
  PixelBuffer has no public external GPU texture import API.
- [ ] **Present the Julia GPU frame directly on the canvas:** start with
  Explore Julia Parameters and measure the current GPU-to-CPU readback and
  JavaFX image update. If presentation is a material cost, prototype displaying
  a GPU-resident texture in the visible canvas without per-frame CPU readback
  or staging. Use the same shader and image processing during pointer movement
  and after release, retaining the last presented frame when the animation
  settles. Validate frame ordering and resource lifetime across resize, HiDPI
  changes and device loss. Compare median and p95 input-to-visible latency and
  frame times against the current path on supported hardware. Keep the existing
  image path where direct presentation is unavailable and keep PNG export
  independent of presentation.
  Measured 2026-11-23 (M3 Pro, [results](benchmarks/JULIA_EXPLORER_LATENCY_RESULTS.md)):
  at 3360x2000 readback, `PixelBuffer` copy and Prism painting cost about 4 ms of
  a 12.5 ms frame (about 2 ms at 2400x1520), GPU dispatch about 6.5 ms and the
  CPU bright-point filter about 3.5 ms. The GPU-side bright-point filter was then
  measured and retained: the frame is about 6.5 ms and fits one 120 Hz pulse,
  with readback and copy about 1.7 ms and Prism painting about 2 ms. Direct
  presentation stays inconclusive and not prototyped: it could save at most a
  few milliseconds.
- [ ] Keep CUDA, OpenCL/SYCL, Java-to-GPU compilers, WebGPU/OpenGL and multiword
  GPU arithmetic as explicitly unmeasured alternatives in the analysis. Reopen
  one only with a supported hardware matrix and a materially different measured
  opportunity. The failed all-rejection double-single route stays closed;
  additional float limbs or API replacement are not presumed remedies.

- [ ] **Exit criterion:** retain an alternative only when its benefit exceeds added
  runtime/packaging complexity and passes the same numerical and application gates.

#### 9.9. Promote only validated improvements; separate preview and export

- [ ] For retained optimizations, run portable regressions and applicable native
  and FX gates: sample accuracy, deep BigDecimal controls, palette/AA, feature
  fallback, cache/reuse, resize, cancellation and device loss. Strengthen the
  resident spike's color-only tests to sample-level checks before integration.
- [ ] Re-run paired production-service/JavaFX base and AA benchmarks, cold
  startup, sustained navigation, memory/GC and thermal behavior. Keep CPU
  default until the appropriate production decision gate passes on that device.
- [ ] Only then revisit 8.6 GPU AA sampling/storage, histogram/traps and resident
  reuse/cache. Measure candidate detection and subpixel work separately; moving
  detection alone has already failed as the next hybrid optimization.
- [ ] Evaluate low-resolution/low-iteration or uncertified GPU previews only as
  an explicit approximate display policy. Keep exact sample caches/export
  isolated and converge to the requested precision and iteration budget;
  never preserve a stale cap across a zoom-containing interaction batch.
  CPU low-resolution wide preview is already retained (see completed work).
  The default byte-budget policy passed QB2 on the measured Apple Silicon matrix
  (see completed work). Remaining scope: non-default preview extent/quality,
  sustained/deep-zoom behavior under the 256 MiB/continued-work policy,
  low-iteration/GPU preview policies and untested platforms/sessions. New policies
  need separate declared correctness, timing and memory decisions; prior campaign
  results do not transfer automatically.
- [ ] Give tiled high-resolution export, the journey-video animation batches
  above and optional multi-device/distributed rendering their own amortization and correctness
  gates after the stable interactive path. Include tile seams, storage/encoding,
  transfers and cancellation; do not report batch gains as interaction gains.

- [ ] **Exit criterion:** publish reproducible before/after results and an explicit
  retain/reject decision for each completed experiment; only demonstrated,
  compatible improvements enter production.

### Codebase maintenance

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

### Target milestone

- [ ] Deliver a stable interactive Mandelbrot/Julia explorer with smooth pan/zoom,
  measured frame reuse, PNG export, documentation, CI, and a packaged runtime.
