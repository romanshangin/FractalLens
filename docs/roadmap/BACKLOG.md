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
