# Concurrent CPU rendering on the development Mac

**COMPARE-CHECK, 2026-12-24 (UTC−6).** All 24 paired view/gesture/size
combinations passed the [predefined limits](COMPARISON_BUDGET.md#limits).
Decision: retain the shared budget for this workload. The closest latency
result was Mandelbrot beside Julia after an interrupted zoom at 860×960:
543.43 ms to target pixels against 226.56 ms alone (2.399×, limit 2.5×).

## Measurement scope

Follow the [reproduction commands](COMPARISON_BUDGET.md#reproduction) at
`6564de1` with the default matrix and thermal probe. The frozen build was
unchanged throughout. The additional FX tests below ran separately.
Apple M3 Pro, 12 cores, 18 GiB, macOS 27.2.1 arm64, Oracle JDK 26.0.1,
JavaFX 26.0.2, Metal Prism, 2× output, LWJGL 3.4.2, CPU rendering, 4 GiB heap.
All 40 JVMs exited successfully. External power and nominal thermal state
were recorded at all 80 process boundaries. Low Power Mode was off.
A temporary monitor checked console activity, lock state, AC and both
`caffeinate -di` assertions every ten seconds. The assertions ended with the
run. Launch logs include a native access warning for MacMp4Writer.
Raw logs and recordings are private.

The driver sends simultaneous independent gestures to two FractalViews
sharing a RenderBudget. Neither pair supports linked navigation. The
linked tests below use compatible Julia scenes. Timings exclude hardware
input and scanout and do not measure linked gesture propagation.

## Gesture latency

Nearest-rank p95 in ms over three JVMs × seven trials, excluding one
warmup per JVM. The right view is always Julia. First change is measured
from first input, target and completion from last input. Ratios use
unrounded p95 values from matching single-view controls in the same run.
The limits are 16.7 ms, 2.5× and 2.25× respectively.

| Canvas | Left | Measured view | Gesture | First change, pair | Target alone | Target paired | Complete alone | Complete paired |
| --- | --- | --- | --- | ---: | ---: | ---: | ---: | ---: |
| 600×760 | deep | deep | drag | 7.92 | 46.53 | 55.58 (1.195×) | 546.41 | 951.99 (1.742×) |
| 600×760 | deep | deep | pinch-in | 8.85 | 52.61 | 51.52 (0.979×) | 2170.05 | 3393.37 (1.564×) |
| 600×760 | deep | deep | zoom-then-drag | 8.12 | 40.04 | 59.54 (1.487×) | 2059.44 | 3773.46 (1.832×) |
| 600×760 | deep | julia | drag | 7.80 | 38.78 | 55.48 (1.431×) | 523.92 | 980.52 (1.872×) |
| 600×760 | deep | julia | pinch-in | 8.63 | 38.49 | 41.19 (1.070×) | 1291.67 | 2568.07 (1.988×) |
| 600×760 | deep | julia | zoom-then-drag | 8.01 | 48.15 | 59.46 (1.235×) | 1703.64 | 3474.73 (2.040×) |
| 600×760 | mandelbrot | julia | drag | 7.83 | 38.78 | 42.99 (1.109×) | 523.92 | 599.86 (1.145×) |
| 600×760 | mandelbrot | julia | pinch-in | 8.02 | 38.49 | 43.49 (1.130×) | 1291.67 | 2500.21 (1.936×) |
| 600×760 | mandelbrot | julia | zoom-then-drag | 7.93 | 48.15 | 72.45 (1.505×) | 1703.64 | 3082.54 (1.809×) |
| 600×760 | mandelbrot | mandelbrot | drag | 7.95 | 123.61 | 203.16 (1.643×) | 172.45 | 267.69 (1.552×) |
| 600×760 | mandelbrot | mandelbrot | pinch-in | 8.20 | 193.25 | 358.81 (1.857×) | 1487.16 | 2679.68 (1.802×) |
| 600×760 | mandelbrot | mandelbrot | zoom-then-drag | 8.04 | 112.84 | 191.96 (1.701×) | 1617.94 | 3055.63 (1.889×) |
| 860×960 | deep | deep | drag | 7.91 | 67.70 | 74.80 (1.105×) | 727.80 | 1235.17 (1.697×) |
| 860×960 | deep | deep | pinch-in | 8.02 | 52.80 | 57.67 (1.092×) | 3887.14 | 6035.45 (1.553×) |
| 860×960 | deep | deep | zoom-then-drag | 8.11 | 60.60 | 74.98 (1.237×) | 3779.07 | 6603.01 (1.747×) |
| 860×960 | deep | julia | drag | 7.78 | 42.20 | 74.62 (1.768×) | 697.19 | 1288.11 (1.848×) |
| 860×960 | deep | julia | pinch-in | 7.80 | 39.63 | 46.70 (1.178×) | 2229.70 | 4636.79 (2.080×) |
| 860×960 | deep | julia | zoom-then-drag | 7.98 | 82.35 | 74.87 (0.909×) | 2744.96 | 5797.04 (2.112×) |
| 860×960 | mandelbrot | julia | drag | 7.81 | 42.20 | 65.87 (1.561×) | 697.19 | 849.55 (1.219×) |
| 860×960 | mandelbrot | julia | pinch-in | 7.81 | 39.63 | 43.37 (1.094×) | 2229.70 | 4448.78 (1.995×) |
| 860×960 | mandelbrot | julia | zoom-then-drag | 7.89 | 82.35 | 80.53 (0.978×) | 2744.96 | 5370.06 (1.956×) |
| 860×960 | mandelbrot | mandelbrot | drag | 7.92 | 200.43 | 269.04 (1.342×) | 314.12 | 416.90 (1.327×) |
| 860×960 | mandelbrot | mandelbrot | pinch-in | 8.02 | 294.41 | 509.17 (1.729×) | 2344.68 | 4458.70 (1.902×) |
| 860×960 | mandelbrot | mandelbrot | zoom-then-drag | 8.03 | 226.56 | 543.43 (2.399×) | 3133.48 | 5616.40 (1.792×) |

## Resources and shutdown

Each row covers the whole process. RSS and time to worker exit are maxima
over all four JVMs. Worker and heap samples come from the separate resource
JVM. The runnable count includes coordinators and previews. Up to 19 live
threads including waiting threads were observed. The limit applies to
runnable threads (14). The live heap limit is 1024 MiB and RSS limit is
4608 MiB. Every recording confirmed worker exit.

| Canvas | Views | Peak runnable | Live heap MiB | Peak heap MiB | Peak RSS MiB | Exit ms |
| --- | --- | ---: | ---: | ---: | ---: | ---: |
| 600×760 | deep | 12 | 279.5 | 619.1 | 1690.2 | 3.19 |
| 860×960 | deep | 12 | 308.6 | 974.3 | 1302.5 | 3.16 |
| 600×760 | deep+julia | 13 | 420.4 | 1951.2 | 3866.4 | 4.06 |
| 860×960 | deep+julia | 13 | 546.6 | 2090.5 | 3792.1 | 3.76 |
| 600×760 | julia | 12 | 355.7 | 955.3 | 3602.2 | 11.22 |
| 860×960 | julia | 12 | 414.8 | 1642.9 | 4198.6 | 11.32 |
| 600×760 | mandelbrot | 13 | 332.5 | 3202.1 | 2983.5 | 8.97 |
| 860×960 | mandelbrot | 12 | 390.1 | 1107.9 | 4067.7 | 12.12 |
| 600×760 | mandelbrot+julia | 13 | 456.6 | 2455.2 | 4097.7 | 13.43 |
| 860×960 | mandelbrot+julia | 13 | 657.5 | 2501.2 | 4294.8 | 12.79 |

## Resize under load

A temporary MainView probe in ComparisonViewsFxTest used the real
1120 MiB cache allowance and a 4 GiB admission limit. Surefire's actual
heap cap was 4.5 GiB. Starting at 319×360 per view, apply the test's
ENDLESS Julia scene on both sides before each resize. Wait for both
physical grids to change, then one FX pulse. Check both views remain
busy and unpaused, request GC and read total minus free JVM heap.
Between resizes, finish the protocol's Mandelbrot and Julia scenes.
The probe ran once at `6564de1`, separately from timings. It was not
repeated after the resize preview fix in `af51144`.

| Per canvas, in order | Combined physical pixels | Used heap bytes | Bytes per pixel |
| --- | ---: | ---: | ---: |
| 600×760 | 3,648,000 | 149,770,792 | 41.06 |
| 860×960 | 6,604,800 | 466,613,760 | 70.65 |
| 600×760 | 3,648,000 | 664,110,208 | 182.05 |
| 860×960 | 6,604,800 | 482,570,016 | 73.06 |

Even including caches and unrelated live objects, each sample stayed below
the [256 bytes per pixel allowance](COMPARISON_BUDGET.md#admission).
These snapshots cannot bound transient peaks between collections.

## Canvas checks

Run `scripts/ci/run-fx-tests ComparisonViewsFxTest` and repeat with
`--fallback` before the selector. The four cases of
`concurrentResizeAndCloseMatchStandaloneFrames` cover both navigation modes
and closing either side. They resize two busy views, switch focus, check
loading covers, replace both scenes and zoom the right view. Each finished
view and the survivor after another interruption are compared with a fresh
single-view window at the same size. Checks cover viewport, iteration limit,
escape flags, iteration counts, physical ARGB and JavaFX surface snapshots.
The survivor receives a finite scene after the interrupted render.

At `6564de1` all 51 tests passed with AppKit and all 51 passed without it. All 12
standalone comparisons per run matched exactly. The FX suite checks
loading covers and final images. With the same test changes at `af51144`, which
corrects home proportions during resize, all 52 tests passed in each
configuration. The latency campaign was not repeated there.

### Intermediate frames

At `af51144` a temporary FX test recorded the MainView window through
ScreenCaptureKit at up to 60 frames per second and a reduced size. Two
Mandelbrot views with Fire and Ice palettes and 60,000 iterations ran in
four cases: independent and linked, closing either side. Each case resized
the window four times, switched the active view, dragged and zoomed with
synthetic events, twice, then closed one view. Both views were rendering
at every resize, view switch and close request. In the linked case that closes the left
view, both renders finished before the survivor was resized.

Of 5,253 recorded frames, a labelled sample of every second to fourth frame
around the actions was inspected by eye. A script compared all frames with their neighbors for
short flashes and checked each pane for the other palette. It flagged
68 frames: 63 during drags, where the image moves, and 5 during resize where
only the status badge changed. The other palette appeared only after closing, when the
survivor fills the window. No stale, mixed or misplaced pixels were found.
Uncovered areas showed the palette's preview color or a coarse preview
until exact tiles arrived. Capture can miss frames shown for less than its
interval. The recordings are private. Results apply to this Mac only.
