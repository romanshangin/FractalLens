# Performance research and platform gates

[Execution order](../../ROADMAP.md#execution-order) · [Completed experiments](COMPLETED.md)

## Optional Live Julia panel timing

- [ ] If high-speed video equipment is available, record the pointer device
  and display together. Measure motion onset to the first changed Julia pixels
  on the panel for CPU and GPU at 2400×1520 and 3360×2000. Report camera rate,
  display refresh rate, sample counts and distributions per configuration.
  Keep these results separate from synthetic input and compositor capture.
  This research is outside the [M1 acceptance checks](ACCEPTANCE.md#development-mac-checks).

## 8. GPU residency and platform acceptance

CPU remains the mandatory default/fallback. Failed 8.4–8.6 performance gates
keep production residency expansion conditional; diagnostic 9.6/9.7 work does
not reopen it. Initial validation is Apple Silicon; Windows and Intel/AMD Mac
need separate hardware acceptance.

### 8.6. Expand GPU residency incrementally only when justified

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

### 8.7. Implement and validate the Windows GPU runtime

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

### 8.8. Validate the Intel/AMD Mac GPU path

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

## 9. Pursue CPU/GPU optimization from the measured bottlenecks

Use [the analysis](../../benchmarks/CPU_GPU_OPTIMIZATION_ANALYSIS.md) for the evidence, current
code entry points, alternative approaches and rejected experiments. Follow the
[execution order](../../ROADMAP.md#execution-order); establish the current 9.1 gate before each selected
9.2–9.5 CPU follow-up. Section 9.6 is the preferred
new GPU algorithm experiment; 9.7 and 9.8 are conditional alternatives.
Production GPU expansion remains gated by 8.6 and the final checks in 9.9.
Windows and Intel/AMD Mac work stays in 8.7/8.8.

### 9.1. Establish comparable baselines and close profiling gaps

- [ ] Before each spike, refresh a scope-matched baseline and predeclare targets,
  controls and correctness/performance gates using the existing fixture matrix.
  Separate backend, returned ARGB, JavaFX publication and input scopes; handler/
  post-layout timestamps do not establish physical scanout latency. Include cold/
  warm behavior, cancellation, allocation, memory/GC and sustained thermal checks.
  Use uninstrumented alternating process pairs for decisions, separate JFR/native
  profiles for attribution, at least 30 measured pairs and multiple process starts
  unless an explicitly accepted protocol supersedes that budget. Do not run
  competing timing suites or overwrite historical CSVs.
  [Paired protocol](../../benchmarks/BASELINE_PAIRS_BENCHMARK.md). New CPU candidates
  declare the `local` or `complex`
  [acceptance criteria](../../benchmarks/BASELINE_PAIRS_BENCHMARK.md#optimization-acceptance-criteria)
  and run at least 30 fresh process pairs.

### 9.2. Reduce CPU antialiasing synchronization and repeated work

- [ ] Reduce the retained-snapshot color preparation barrier without restoring
  shared-cache contention.
  The existing retained-Julia path trades ~5 ms first-tile latency for faster
  completion, accepted only for the existing cache. On-demand coloring was
  rejected/removed; compare a compact immutable lookup or another new design
  against both first/full publication, palette reuse and memory.
  [Prior experiment](../../benchmarks/RETAINED_SNAPSHOT_PREPARATION.md).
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

### 9.3. Improve CPU batching, scheduling and publication

- [ ] Bound reusable `ValidityMask.missingRowSpans` scans to their row/region,
  avoid repeated complete-frame scans, and check cancellation during task
  preparation. The [9.1 scheduling probe](../../benchmarks/BASELINE_SCHEDULING_VALIDATION.md)
  attributes roughly 5 seconds at 3024x1964 to planning with zero worker tasks,
  including a similar cancellation tail. Add exact-mask/reuse and deterministic
  cancellation regressions, then apply the 30-pair/multiple-process gate before
  claiming an interaction or throughput gain.
  Prior bounded-mask candidate was rejected/removed despite exactness and
  target gains; a new implementation/tests must pass the full control gate.
  [Decision](../../benchmarks/VALIDITY_MASK_OPTIMIZATION.md).
- [ ] Benchmark interleaved independent scalar orbits and modest unrolling on
  Mandelbrot, Julia and AA samples. Inspect JIT/allocation profiles; preserve
  arithmetic order and bounded cancellation. Do not repeat rejected manual
  square caching or generic-to-specialized Julia rewrites without new evidence.
  The [deep orbit screen](../../benchmarks/DEEP_INTERLEAVED_ORBIT_SCREEN.md#decision)
  covered the perturbation loop of deep-glitch-aa with a test-only kernel. Four
  lanes were bit-identical and took 0.66–0.67 of the scalar sampling pass,
  which justifies a production candidate. The direct-double spikes keep their
  own decision. Mandelbrot and Julia AA samples in direct double stay open.
- [ ] Build the 4-lane deep AA candidate. Require the `complex` criteria on the
  full deep-glitch-aa `aa_ms`, a predeclared limit for the cold first AA tile
  (125 ms to 181 ms in the screen) and JavaFX confirmation. Preserve sample
  bits, atomic tiles, cancellation and the scalar path for BLA tables, scaled
  deltas and recovery. Include the base pass only after a first-region check.
  The [first candidate](../../benchmarks/DEEP_INTERLEAVED_AA.md#decision) was
  bit-identical and took 0.73–0.74 of the control `aa_ms` at both sizes. It was
  inconclusive on the cold first tile at 480×270 and was removed. Before another
  attempt, calibrate that metric with identical builds, remove the slow tail of
  the small cold AA pass and bound the memory held per tile. Then declare a new
  policy with limits for all three and run fresh pairs.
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
  The [P1.3 publication experiment](../../benchmarks/FX_PUBLICATION_P1_3.md)
  characterized the local costs and rejected queued-callback coalescing at
  the 30-pair end-to-end gate. A retained improvement remains open.

- [ ] **Exit criterion:** each retained change improves its declared workloads and keeps
  overview, deep scenes, interaction and cancellation within the control budget.

### 9.4. Extend the successful CPU perturbation/BLA path

- [ ] Profile BLA preparation/lookup, block objects, coordinate setup and sample
  publication once skipping dominates. Compare primitive block arrays and
  tile-local delta bounds while retaining the existing strict accuracy controls.
  The [9.1 allocation profile](../../benchmarks/BASELINE_MEMORY_VALIDATION.md) identifies repeated
  precise AA coordinate construction and `ReferenceOrbit.cRealAsDouble` /
  `cImaginaryAsDouble` conversions as concrete allocation candidates. The
  [P1.4 profile](../../benchmarks/ALLOCATION_PROFILE_9_4.md) confirms their current
  scope and fixture concentration. [Cached reference conversions](../../benchmarks/REFERENCE_CONVERSIONS.md#paired-decision)
  and [deep-AA coordinate reuse](../../benchmarks/DEEP_AA_COORDINATES.md#paired-result)
  missed their v1 targets. [Coordinate reuse under v2](../../benchmarks/DEEP_AA_V2.md#decision)
  passed headless but remained inconclusive at 1512×982 in JavaFX.
  The [navigation JFR profile](../../benchmarks/DEEP_AA_COORDINATES.md#navigation-allocation-profile)
  attributed 5.867 GB of 50.966 GB on the control to
  `CoordinateDeltas.losesPixelResolution`. [Converting the pixel step once
  per axis](../../benchmarks/DEEP_PIXEL_STEP.md#decision) saved 2.11% on AA
  and missed the 5% target. The same navigation profile attributed 9.436 GB
  to `PreciseSampler.sample`. The [headless sampler profile](../../benchmarks/PRECISE_SAMPLER_PROFILE.md#decision)
  separated subtraction and conversion. Together they accounted for 18.1%
  of allocation weight but only 2.3% of execution samples. At the
  [shallow glitch boundary](../../benchmarks/FORMULA_BENCHMARK_RESULTS.md#conservative-bla-blocks)
  the sampler has no primary BLA table at either checked size. The
  [scalar loop profile](../../benchmarks/DEEP_SCALAR_LOOP_PROFILE.md#decision)
  refreshed 9.1 and closed error tracking as a target on deep-glitch-aa.
  The bound is active for 9.9% of AA iterations, and removing it from primary
  calls saved 3.0% of AA time. Recurrence lines held 41.5–44.1% of AA samples,
  below the predeclared half, so neither part was selected. The
  [interleaved orbit screen](../../benchmarks/DEEP_INTERLEAVED_ORBIT_SCREEN.md#decision)
  then passed with 4 lanes, but its [production candidate](../../benchmarks/DEEP_INTERLEAVED_AA.md#decision)
  was inconclusive on the cold first tile and was removed. Settle the follow-up
  in 9.3 before another change to this loop. Measure skip coverage only where a
  table exists. Preserve the
  16 ULP decision, underflow and recovery behavior, BigDecimal operation
  order and sample controls.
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

### 9.5. Investigate conditional CPU numerical and spatial algorithms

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

### 9.6. Test GPU perturbation/BLA as a different algorithm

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

### 9.7. Evaluate selective residency and CPU/GPU scheduling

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

### 9.8. Keep hardware and API alternatives conditional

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
  Measured 2026-11-23 (M3 Pro, [results](../../benchmarks/JULIA_EXPLORER_LATENCY_RESULTS.md)):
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

### 9.9. Promote only validated improvements; separate preview and export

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
  CPU low-resolution wide preview is already retained (see [completed work](COMPLETED.md)).
  The default byte-budget policy passed QB2 on the measured Apple Silicon matrix
  (see [completed work](COMPLETED.md)). Remaining scope: non-default preview extent/quality,
  sustained/deep-zoom behavior under the 256 MiB/continued-work policy,
  low-iteration/GPU preview policies and untested platforms/sessions. New policies
  need separate declared correctness, timing and memory decisions; prior campaign
  results do not transfer automatically.
- [ ] Give tiled high-resolution export, the [journey-video animation batches](ACCEPTANCE.md#journey-video-export)
  and optional multi-device/distributed rendering their own amortization and correctness
  gates after the stable interactive path. Include tile seams, storage/encoding,
  transfers and cancellation; do not report batch gains as interaction gains.

- [ ] **Exit criterion:** publish reproducible before/after results and an explicit
  retain/reject decision for each completed experiment; only demonstrated,
  compatible improvements enter production.
