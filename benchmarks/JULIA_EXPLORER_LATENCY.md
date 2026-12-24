# Explore Julia Parameters latency diagnostic

`JuliaExplorerLatencyBenchmark` opens **Render > Explore Julia Parameters…** in a
visible window and drives the production map handlers: opening the map, clicks
and drags. It separates the GPU work, the CPU image path and JavaFX publication
of every animation frame. The normal application leaves recording disabled.
Results are in [the measurement report](JULIA_EXPLORER_LATENCY_RESULTS.md).

## Workload

- The main window shows the Julia preset with the ICE palette at its initial
  view. The lower 16 logical points of the window hold the diagnostic strip.
- Logical canvas sizes `1200x760` and `1680x1000` (default
  `fractal.juliaLatency.sizes`); on a 2x Retina display these are 2400x1520
  and 3360x2000 physical pixels. The map window opens over the upper-left
  part of the main window, as in the application.
- Iteration limits 300 and 1000 (`fractal.juliaLatency.iterations`), with the
  default 50 iterations per zoom level, which adds nothing at the initial view.
- Trial endpoints alternate between map points (135, 83) and (190, 36) of the
  original 280 × 192 map, about 72 of its points apart: c ≈ −0.8065+0.1571i
  (dendrite) and c ≈ −0.1154+0.7476i (near the rabbit). Since the map grew
  to 360 × 247 points (UX-3), the driver presses at the same constants on the
  larger map; click pacing keeps its parameter-plane speed, but pointer events
  of a drag cover about 1.29 times as many map points. Results recorded before
  that change used the smaller map.
- On the larger map these endpoints have fractional map coordinates, which
  JavaFX rounds to `float` when it delivers the events, so a gesture reaches a
  constant that differs from the nominal one in the last digits. Each CSV
  `# config` line saves the nominal constants (`nominalFirst`,
  `nominalSecond`; recordings before UX-3 named them `first` and `second`
  and reached them exactly), and a `# target=<size>,<limit>,<gesture>,<kind>,<iteration>,<constant>`
  line before each trial's rows saves the exact constant that trial reached
  and was checked against. Opening without a drag keeps the nominal start
  constant.
- `click`: press at the target, release 80 ms later.
- `drag`: press at the current point, 48 drag events every 16 ms (the first
  5 map points along the path, beyond the 4-point click threshold, then evenly
  to the target), a 250 ms hold without events, release at the target.
- Each size and limit first closes the map, applies the limit and the start
  constant, waits for the main view to settle and records the opening of a new
  map (`open`). The first opening in a JVM is recorded as `cold`. With
  `fractal.juliaLatency.cold=drag` the first opening instead starts the drag in
  the same FX event as the opening (`open-drag`). Since the kernel warm-up
  (2026-11-27), the settled main view has already warmed the kernel before the
  cold opening. Earlier code states created it at the opening, so their `cold`
  numbers include kernel creation.
- Per size and limit: `fractal.juliaLatency.warmup` (2) and `samples` (10)
  rounds of the gestures in `fractal.juliaLatency.gestures` (`click,drag`).
- A trial ends when the map has committed the target constant, the view is idle
  and shows that constant. A gesture ends on the exact CPU frame on both engines
  (GPU recordings before EXPLORE-SETTLE ended on the last GPU frame); opening a
  GPU map ends on its GPU frame. The driver then checks that the committed scene holds
  exactly the target constant; a missing commit or another constant fails the run.

Input is synthetic JavaFX event dispatch on the map's root node: mouse hardware
and OS input delivery are excluded. Real pointer motion is not uniform either,
so per-input numbers describe this fixed input pattern only.

## Measurement boundaries

Each frame carries the input count at its render start and a render id. The
response to input k is the first frame whose render started at or after input
k, so an earlier frame is never attributed to a later input.

- `input_map_press`, `input_map_drag`, `input_map_release`: entry into the map's
  JavaFX handlers. `map_committed`: the map commits the constant to the scene.
- `render_start`: the map's animation timer submits a frame to the controller.
- `gpu_worker_start`: the single Julia GPU worker takes the request.
- `gpu_call`: the whole runtime call, including session or kernel creation on
  first use. Within it, `gpu_setup` (buffer allocation), `gpu_upload` (axes and
  palette), `gpu_dispatch` (encoding, submission and fence wait, kernel included)
  and `gpu_readback` (copy of the ARGB output from shared memory into the
  `int[]`) are host wall-clock times reported by the kernel.
  `gpu_call − gpu_kernel_total` is runtime overhead outside the kernel.
- `bright_filter`: the CPU bright-point filter on the worker. Recorded only by
  the code state of PR #87; since the filter became a GPU pass, `gpu_dispatch`
  includes it and this stage no longer exists.
- `gpu_ready` → `gpu_callback`: the result waits in the FX queue.
- `approximate_copy`: the `int[]` copy into the visible `PixelBuffer` and its
  `updateBuffer` call on the FX thread.
- `approximate_publish`: the frame has become the displayed image.
- `approximate_publish_post_layout`: the main scene's post-layout pulse listener
  sees the published frame. Only the last frame before a pulse is attributed to
  it; a superseded frame has no pulse. **A JavaFX pulse is not a display
  timestamp**: Prism paints and presents after it.
- `approximate_publish_screen_observed` (screen runs only): JavaFX Robot capture
  decodes the frame's 12-bit code from the strip. This is a compositor-capture
  proxy, not panel scanout. Capture runs on the FX thread, takes tens of
  milliseconds on this display and slows the animation: screen runs are
  perturbed proxies, never a replacement for the control run.

Frame intervals are differences between consecutive frames of one trial at the
publication, pulse and screen boundaries. Release metrics use the last frame
published before the commit as the final frame.

### M1 captured response

Use the 1000-iteration drag workload from the [publication runs](JULIA_EXPLORER_LATENCY_RESULTS.md#exploration-acceptance-at-1000-iterations)
on CPU and GPU at both 2× Retina sizes. Pair each capture run with an
otherwise identical no-screen run. Keep warmups separate.

1. Use the same input source and pacing in both arms. Match each event
   to its map handler and record the mapping to a common monotonic clock.
   M1 accepts either source below. Label them separately and never pool them.
   - For OS input, start at the drag event timestamp obtained from the
     system (for example, via CGEventTap).
   - For synthetic AppKit input, start at the timestamp assigned when
     creating the NSEvent before posting it to the application's own queue.
     This excludes device latency and WindowServer input delivery. If the
     driver waits for FX delivery before posting another drag, it also
     excludes backlog from independently arriving drag events.
2. Capture the main Julia canvas asynchronously (for example, with
   ScreenCaptureKit). Use the first captured frame timestamp whose decoded
   marker identifies a render started at or after the matched input.
   Exclude stale frames, cursor motion and changes to the map alone.
   Record missing events, dropped frames and undecodable markers separately.
3. Report the build, environment, refresh and capture rates, matched and
   unmatched counts, p50, p95, p99 and maximum latency per configuration.
   Compare publication latency and intervals with the no-screen control
   to quantify capture overhead. Flag incomplete traces and repeat them
   if input attribution or timing cannot be established.

This measures software response through capture. The publication and
continuity limits apply only to their original metrics. M1 requires the
capture measurements without imposing a new latency threshold.

### Prism painting

Prism texture upload, drawing and presentation run on the render thread after the
pulse and are not visible to the recorder. A separate diagnostic run sets
`-Djavafx.pulseLogger=true -Djavafx.pulseLogger.threshold=0`; the summary script
takes the *Painting* and *Presenting* phases of pulses whose dirty region is the
whole main window. The logger reports whole milliseconds and writes every pulse
to standard output, so its runs are not used for latency numbers.

## Running

Run on an active, unlocked desktop session, on AC power, without other tests or
benchmarks, under `caffeinate -di` (macOS) around the whole campaign:

```sh
./mvnw -q -DskipTests compile

JAVA_TOOL_OPTIONS='-Xmx2g -Djavafx.cachedir=${TEMP_DIR}/fractallens-fx-julia-latency -Dfractal.juliaLatency.noScreen=true -Dfractal.juliaLatency.output=<private>/control.csv' \
  caffeinate -di ./mvnw -q -Pjulia-explorer-latency javafx:run

python3 scripts/benchmarks/summarize_julia_explorer_latency.py <private>/control.csv --output <private>/control-summary.csv
python3 scripts/benchmarks/summarize_julia_explorer_latency.py <private>/cold-open-*.csv --output <private>/cold-open-summary.csv
python3 scripts/benchmarks/summarize_julia_explorer_latency.py --pulse-log <private>/pulse.log --output <private>/pulse-summary.csv
```

Cold starts use one JVM per trial, for example
`-Dfractal.juliaLatency.sizes=1680x1000 -Dfractal.juliaLatency.iterations=300 -Dfractal.juliaLatency.samples=0 -Dfractal.juliaLatency.warmup=0 -Dfractal.juliaLatency.cold=open`
(or `cold=drag`). The summary pools several inputs only when they share the
screen-probe setting, excludes warmups unless `--include-warmup` is given,
reports nearest-rank p95 and rejects failed or uncommitted recordings. A screen
run omits `noScreen` and needs screen-recording permission; the driver refuses to
start when it cannot read the strip's calibration sentinel.

With the GPU runtime enabled (the default on macOS) the map renders on the GPU.
With `-Dfractal.gpu.enabled=false` in `JAVA_TOOL_OPTIONS`, or where the kernel
cannot render the view, it renders on the CPU; the CSV header records
`gpuEnabled` and each configuration a `# mapEngine=gpu|cpu` line. The summary
refuses to pool recordings of different engines (a recording without the line
predates the CPU map and counts as GPU) and records the engine in its header.

### CPU map stages

A CPU map frame replaces the GPU stages with `cpu_preview_worker_start` (the
worker takes the request), `cpu_preview_x<scale>` (the whole CPU preview, whose
name carries the frame's scale `s`: one sample per `s` by `s` canvas pixels),
`cpu_preview_samples` (calculation, coloring and bright-point filter before
enlargement), and `cpu_preview_ready` → `cpu_preview_callback` (the FX queue).
`approximate_copy` and `approximate_publish` are as above.
A GPU map frame that asks for the bright-point filter when neither the filter's
output nor its escape bits fit the GPU memory budget is recorded with these CPU
stages too: the kernel decides before any upload or dispatch, and the worker
renders that frame once on the CPU. `cpu_preview_worker_start` then keeps the time
the worker took the request, so the short refused GPU call counts as worker time
(within `cpu_preview_ready − cpu_preview_worker_start`), not as waiting for the
worker.

On both engines the main render's `complete` mark after `map_committed` gives
`commit_to_exact_complete_ms` and `release_to_exact_complete_ms`, the time to
the whole exact frame at the selected display quality. The driver alternates
between two endpoints, so the completed-frame cache can serve the exact frame of
a repeated endpoint; those values do not measure a fresh exact render.

Opening a CPU map renders nothing, so its `open` trials have no frame metrics;
any other trial without a published frame, including opening a GPU map, fails
the summary.
