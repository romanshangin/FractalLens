# Future features

[Execution order](../../ROADMAP.md#execution-order) · [Newton acceptance](COMPLETED.md#newton)

## 6. New fractal families

Additional families beyond Newton follow the execution order linked above and
remain outside the current Mandelbrot/Julia milestone.
Define each family's formula, parameters and numerical/rendering contract before
implementation; do not assume existing escape-time, deep-zoom or cache rules apply.

### 6.1. Additional 2D fractals

- **Burning Ship Julia** is implemented for the CPU and
  [accepted on the development Mac](COMPLETED.md#burning-ship-julia-on-macos).
  [Windows and Linux checks](ACCEPTANCE.md#burning-ship-julia) remain open.
- **Nova** is implemented for the CPU as a parameter plane with editable
  relaxation and [accepted on the development Mac](COMPLETED.md#nova-on-macos).
  [Windows and Linux checks](ACCEPTANCE.md#nova) remain open.
- **Magnet:** the [Type I parameter plane](../architecture/FRACTAL_DESTINATIONS.md#magnet-type-i)
  is implemented for the CPU with fixed start, convergence, escape and pole
  rules and [accepted on the development Mac](COMPLETED.md#magnet-type-i-on-macos).
  [Windows and Linux checks](ACCEPTANCE.md#magnet-type-i) remain open.
- [ ] **Magnet Type II:** deferred. Define its parameters, convergence, escape
  and singularity rules separately before implementation.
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

### 6.2. 3D fractals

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

## Deferred video features

- [ ] **Deferred:** MP4 on Windows through Media Foundation; an optional
  user-installed `ffmpeg` for Linux and WebM; APNG; Histogram coloring with normalization frozen across the
  video.

## Test suite runtime

- [ ] **Deferred:** avoid comparing each decoded frame with every other
  reference frame in `JuliaEditorIntegrationFxTest`. One profiling run
  attributed about 12 s of its 41 s to this step. Keep the check that
  detects swapped or repeated frames. Measure at least five alternating pairs
  under the [recorded method](../../benchmarks/TEST_SUITE_RUNTIME.md#paired-comparison).

## Cross-revision evidence reuse

**TEST-CACHE, deferred.** The [decision](COMPLETED.md#evidence-reuse-decision)
found too little repeated work to justify new cache rules. Reopen it when both
conditions hold for the same ten consecutive pull requests that need the
portable or JavaFX suites:

- In at least five, the full suites are recorded in the evidence store, either
  by an orchestrated run or because direct runs are recorded there.
- In at least three, a set of full suites is repeated or waived by hand although
  only files that the suites do not read have changed.

Focused checks do not count towards these limits because they cost much less.

Goal: reuse a successful automated check across revisions only when its effective
inputs are demonstrably unchanged. Keep full candidate identity for review,
verification, resume guards and delivery. Scope reuse to the existing evidence
store and preserve the original execution record.

- [ ] Update [AGENTS.md](../../AGENTS.md), [TASK_ORCHESTRATOR.md](../development/TASK_ORCHESTRATOR.md),
  all affected stage skills and executor prompts together with the evidence
  implementation. Test that both executors accept the same eligible results
  and still reject stale handoffs.
- [ ] Inventory inputs for portable, JavaFX, fallback, GPU and script checks.
  Include transitive source and test dependencies, resources, native code,
  fixtures, files read at runtime, build configuration and wrapper scripts.
  Default to full candidate matching for unknown dependencies or custom checks.
- [ ] Version each input definition. Include file paths, contents, additions,
  deletions, renames and relevant modes. Preserve base, command, environment,
  toolchain, device and log integrity checks. Explain each hit or miss and
  link a hit to the original candidate, check and execution time.
- [ ] Prove a hit after an unrelated roadmap typo and a miss for a check
  that reads the edited document. Test changes to one test class, CSS, a
  shared renderer and the Maven build. Invalidate every affected suite,
  including consumers of shared inputs.
- [ ] Reject reuse for incomplete input discovery, changed definitions,
  tampered logs, a later matching failure, missing required coverage or
  disabled reuse. Test changes during execution and stale records on resume.
- [ ] Compare reuse decisions with fresh runs on the same revisions. Record
  executions avoided and time saved. Verify that a changed candidate still
  requires fresh review and cannot inherit a previous verification verdict.
