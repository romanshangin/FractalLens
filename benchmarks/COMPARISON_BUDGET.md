# Comparison mode workload and budget

Protocol, single-view control and numeric limits for the
[comparison mode](../ROADMAP.md#comparison-mode). The main window can show a
[second independent view](../docs/platform/MACOS_UI.md#second-view) on the
[shared worker and cache budget](#shared-budget). The [concurrent workload results](COMPARISON_CHECK_RESULTS.md) cover the development
Mac. Checks on [other displays and hosts](../docs/roadmap/ACCEPTANCE.md#comparison-view-pausing) remain open.

## Workload

[`ComparisonBudgetBenchmark`](../src/main/java/com/shangin/fractal/ui/ComparisonBudgetBenchmark.java)
opens production `FractalView` instances in one visible window and sends the same
synthetic JavaFX gestures to every view in the same FX task. One view measures the
control. Two views side by side share one budget. The [first results](#results-on-the-development-mac)
measured two unmodified views without it, before the budget existed. Rendering uses the CPU with a 4 GiB maximum heap.

| View | Scene | Iterations | Display quality |
| --- | --- | --- | --- |
| `mandelbrot` | center `-0.743643887037151 + 0.13182590420533i`, scale `0.024` | 1000 fixed | Antialiased display |
| `julia` | `c = -0.8 + 0.156i`, center `0.2 + 0.1i`, scale `0.6` | 1000 fixed | Base, then antialiasing |
| `deep` | `deep-glitch` coordinates of the [baseline matrix](BASELINE_FIXTURES.csv), scale `1.6e-13` | 300 + 50 per zoom level (about 2500) | Deep zoom default, base only |

Each canvas is 600×760 or 860×960 logical pixels. At display scale 2 that is
1200×1520 or 1720×1920 physical pixels. Two of the larger canvases fill a
maximized window on a 1728×1117 desktop.

Every trial opens the scene at a start shifted by a further 1.37% of its height, so
it never returns to a cached frame, and then runs three steps. Each step waits for
the previous one to complete:

1. `pinch-in`: six pinch updates of 1.03.
2. `drag`: six updates of (16, 10) logical pixels and a release.
3. `zoom-then-drag`: three wheel events of 40, a 150 ms pause so the zoom render
   starts, then six updates of (-16, -10). The drag supersedes the running render,
   so cancelled work drains while the next render starts.

Updates are 16 ms apart.

## Measurements

- **First visible change:** first gesture input to the post-layout pulse of the first
  publication, usually the transformed previous image.
- **Target pixels:** last gesture input to the post-layout pulse of the first pixels
  of the final render. Includes debounce.
- **Complete:** last gesture input to the post-layout pulse of the finished frame
  with its antialiasing.
- **Workers:** most threads in the `RUNNABLE` state in one sample, over every base,
  deep zoom, antialiasing and navigation preview pool, the render, antialiasing and
  recoloring coordinators and the common pool of the JVM, which colors frames before
  antialiasing. Sampled with a 2 ms pause, about every 3 ms in practice, in separate
  processes that contribute no timings. A sample is not atomic, so a count can be off by
  a thread that changes state while it is read, and shorter peaks can be missed.
- **Memory:** peak resident memory of the process, from the kernel, over all
  processes of a configuration. Peak heap includes uncollected garbage. Live heap is
  measured after a forced collection with the views still open.

Hardware input, compositing and panel scanout are excluded, as in the
[interaction latency protocol](INTERACTION_LATENCY.md). p95 is nearest rank.

Each configuration runs in three timing processes of one warmup and seven measured
trials (21 observations per step, 63 per view) and one resource process. The order of
configurations reverses between rounds. A resource process runs one warmup and two
measured trials.

## Reproduction

Run on external power with Low Power Mode off, without other load, in an unlocked
desktop session. The runner refuses to start in Low Power Mode. Follow the
[long run rules](../docs/development/LONG_RUNS.md).

```shell
python3 scripts/benchmarks/prepare_baseline_build.py HEAD <build> --java <jdk>/bin/java --maven "$PWD/mvnw"
caffeinate -di python3 scripts/benchmarks/run_comparison_budget.py <output> --build <build> --java <jdk>/bin/java --thermal <thermal>
```

Compile the thermal probe with `swiftc scripts/benchmarks/baseline_thermal.swift -o <thermal>`.
It is read before and after each process. `--processes 0` repeats only the resource runs.
`latency-summary.csv` and `resource-summary.csv` hold the results. For one
interactive run use `./mvnw -Pcomparison-budget compile javafx:run` with
`fractal.comparison.views`, `size`, `samples`, `warmup`, `resources` and `output`.

## Results on the development Mac

Measured on 2026-12-21 (UTC-6): Apple M3 Pro (6 performance and 6 efficiency
cores), 18 GiB memory, macOS 27.2.1, JDK 26.0.1, JavaFX 26.0.2, Metal Prism pipeline,
display scale 2. All 40 processes completed on external power. Their thermal state was
not recorded, so throttling during the timing runs cannot be ruled out. The ten resource
runs were repeated the same day with a complete thread count, on external power and with a
nominal thermal state before and after each process.
Both builds are `67edcb9` with this benchmark added. It changes no
rendering code. Raw
recordings are private.

After both campaigns the driver replaced its polling loops with JavaFX pulse, thread join
and scheduled waits. The gestures and recorded times are unchanged. A short check of
`mandelbrot` alone and with `julia` at 600×760 gave the same 13 and 23 threads and
latencies in the same range. The tables were not measured again.

Step p95 in milliseconds. "Together" is the slowest pairing measured for that view,
with its ratio to the control. First visible change stayed between 7.0 and 8.8 ms in
every configuration, alone and together.

| Canvas | View | Step | Target alone | Target together | Complete alone | Complete together |
| --- | --- | --- | ---: | ---: | ---: | ---: |
| 600×760 | `mandelbrot` | `pinch-in` | 236 | 396 (1.68×) | 1525 | 2622 (1.72×) |
| 600×760 | `mandelbrot` | `drag` | 150 | 228 (1.52×) | 176 | 292 (1.66×) |
| 600×760 | `mandelbrot` | `zoom-then-drag` | 121 | 202 (1.67×) | 1685 | 2953 (1.75×) |
| 600×760 | `julia` | `pinch-in` | 39 | 67 (1.70×) | 1260 | 2442 (1.94×) |
| 600×760 | `julia` | `drag` | 90 | 125 (1.38×) | 542 | 968 (1.79×) |
| 600×760 | `julia` | `zoom-then-drag` | 57 | 71 (1.24×) | 1714 | 3235 (1.89×) |
| 600×760 | `deep` | `pinch-in` | 56 | 78 (1.39×) | 2242 | 3392 (1.51×) |
| 600×760 | `deep` | `drag` | 49 | 107 (2.21×) | 567 | 1011 (1.78×) |
| 600×760 | `deep` | `zoom-then-drag` | 43 | 69 (1.58×) | 2092 | 3684 (1.76×) |
| 860×960 | `mandelbrot` | `pinch-in` | 300 | 664 (2.22×) | 2324 | 4455 (1.92×) |
| 860×960 | `mandelbrot` | `drag` | 194 | 383 (1.97×) | 292 | 500 (1.71×) |
| 860×960 | `mandelbrot` | `zoom-then-drag` | 238 | 675 (2.84×) | 3205 | 5718 (1.78×) |
| 860×960 | `julia` | `pinch-in` | 41 | 67 (1.63×) | 2273 | 4408 (1.94×) |
| 860×960 | `julia` | `drag` | 110 | 185 (1.68×) | 696 | 1215 (1.75×) |
| 860×960 | `julia` | `zoom-then-drag` | 90 | 91 (1.01×) | 2763 | 5326 (1.93×) |
| 860×960 | `deep` | `pinch-in` | 58 | 67 (1.16×) | 3994 | 5913 (1.48×) |
| 860×960 | `deep` | `drag` | 72 | 138 (1.92×) | 744 | 1260 (1.69×) |
| 860×960 | `deep` | `zoom-then-drag` | 53 | 91 (1.70×) | 3845 | 6443 (1.68×) |

| Views | Canvas | Peak runnable workers | Peak resident memory | Live heap |
| --- | --- | ---: | ---: | ---: |
| `mandelbrot` | 600×760 | 13 | 3680 MiB | 350 MiB |
| `julia` | 600×760 | 12 | 3638 MiB | 339 MiB |
| `deep` | 600×760 | 11 | 1571 MiB | 280 MiB |
| `mandelbrot` | 860×960 | 13 | 3969 MiB | 390 MiB |
| `julia` | 860×960 | 12 | 3872 MiB | 415 MiB |
| `deep` | 860×960 | 11 | 2589 MiB | 309 MiB |
| `mandelbrot` + `julia` | 600×760 | 23 | 3249 MiB | 686 MiB |
| `deep` + `julia` | 600×760 | 23 | 2900 MiB | 613 MiB |
| `mandelbrot` + `julia` | 860×960 | 24 | 4023 MiB | 806 MiB |
| `deep` + `julia` | 860×960 | 23 | 2987 MiB | 706 MiB |

Runnable workers and live heap come from the repeated resource runs, peak resident
memory from all processes of both campaigns.

What this shows:

- Each view owns pools of `processors - 1` threads, so two views run twice the
  intended number of calculation threads. Navigation previews and
  coordinators add one or two more.
- Live heap adds up: two views hold about the sum of both. Peak resident memory does
  not, because the collector lets garbage grow toward the 4 GiB maximum heap even for
  one view. Live heap is therefore the number that shows the cost of a second view.
- Unshared pools already keep most steps near 2×. The first target pixels of
  `mandelbrot` after an interrupted zoom are the exception.
- All calculation threads exited within 18 ms of closing the views.

## Shared budget

[`RenderBudget`](../src/main/java/com/shangin/fractal/render/RenderBudget.java) holds the
`P - 1` workers. Each view opens a share, which its `FractalRenderService` owns and closes.
A view that is not given a share creates a budget of its own, so the application with its
single view uses the same code.

- Base, deep zoom, antialiasing, coloring and CPU Julia preview work runs on the shared
  workers. A free worker takes the next task of the view with the fewest running tasks.
  Tasks are single tiles and are not preempted.
- Navigation previews of all views take turns on one thread outside the workers.
- `n` open views each use `1/n` of the frame, antialiasing, histogram and reference orbit
  cache limits. Opening a view evicts what no longer fits from the others, and closing one
  raises their limits again. Antialiasing and histogram samples above the new limit are
  discarded whole, because copying a part would block the FX thread. The antialiasing on
  screen stays, and the next palette change samples it again.
- The optional GPU Mandelbrot backend keeps its own host threads and is not covered.
- [`ViewAdmission`](../src/main/java/com/shangin/fractal/render/ViewAdmission.java) decides
  before the main window creates a second view and again after a resize or a change of display
  scale. While both views do not fit, the inactive view is paused. It keeps its share of the
  workers and cache limits, but releases its frames, display buffers and cached samples.
  Reference orbits stay, up to 16 MiB.

### Shared budget results

Measured on 2026-12-21 (UTC-6) on the same Mac and power setup, nominal thermal state
before and after each process, in one campaign with its own controls. The build is `c763a0e`
with the shared budget added, before review changed how caches shrink and how finished
coloring leaves the queue. This is a short check: only 860×960, one timing process of
seven trials per configuration, so p95 is the slowest trial. It does not replace the
[comparison acceptance](../docs/roadmap/COMPLETED.md#comparison-acceptance-on-macos).

| Pair | View | Step | Target alone | Target together | Complete alone | Complete together |
| --- | --- | --- | ---: | ---: | ---: | ---: |
| `mandelbrot` + `julia` | `mandelbrot` | `pinch-in` | 302 | 560 (1.85×) | 2334 | 4513 (1.93×) |
| `mandelbrot` + `julia` | `mandelbrot` | `drag` | 188 | 276 (1.47×) | 289 | 490 (1.69×) |
| `mandelbrot` + `julia` | `mandelbrot` | `zoom-then-drag` | 247 | 546 (2.21×) | 3169 | 5740 (1.81×) |
| `mandelbrot` + `julia` | `julia` | `pinch-in` | 45 | 44 (0.99×) | 2529 | 4512 (1.78×) |
| `mandelbrot` + `julia` | `julia` | `drag` | 121 | 188 (1.56×) | 1157 | 918 (0.79×) |
| `mandelbrot` + `julia` | `julia` | `zoom-then-drag` | 80 | 77 (0.97×) | 3083 | 5597 (1.82×) |
| `deep` + `julia` | `deep` | `pinch-in` | 50 | 58 (1.17×) | 3963 | 6173 (1.56×) |
| `deep` + `julia` | `deep` | `drag` | 51 | 135 (2.62×) | 709 | 1245 (1.76×) |
| `deep` + `julia` | `deep` | `zoom-then-drag` | 43 | 84 (1.96×) | 3758 | 6560 (1.75×) |
| `deep` + `julia` | `julia` | `pinch-in` | 45 | 41 (0.93×) | 2529 | 4674 (1.85×) |
| `deep` + `julia` | `julia` | `drag` | 121 | 135 (1.11×) | 1157 | 1262 (1.09×) |
| `deep` + `julia` | `julia` | `zoom-then-drag` | 80 | 84 (1.05×) | 3083 | 5768 (1.87×) |

Two views peaked at 13 runnable threads (limit 14), 690 MB of live heap (limit 1024 MiB)
and 3876 MB of resident memory (limit 4608 MiB). First visible change stayed below 8.1 ms.

One limit is missed: `deep` / `drag` next to `julia` reaches 2.62× its control for target
pixels, above 2.5×. The recorded timeline attributes it to the JavaFX thread, not to the
workers. Both releases arrive in one FX task. In a representative trial `deep` had
its pixels ready after 50 ms, then `julia` moved its cached antialiasing samples on the FX
thread for 70 ms, and both frames became visible in the pulse after that. `julia` alone
spends about 85 ms there too. The sample move predates the shared budget. The
[next change](#moving-samples-off-the-fx-thread) took it off the FX thread.

### Moving samples off the FX thread

Frame reuse now only records the shift of cached antialiasing samples. The next
antialiasing pass or palette change copies them on its own thread before reading them,
and a further shift abandons a copy in progress. Several shifts are applied in one copy.
Decision: retain.

Measured on 2026-12-21 (UTC-6) on the same Mac with external power, Low Power Mode off and
a nominal thermal state before and after each process.
"Before" is `779f7eb` and "after" adds this change. The builds ran in the
order before, after, after, before. Each run had one timing process of seven trials per
configuration, only at 860×960, so each value is the p95 (slowest) of 14 trials.

| View | Step | Target before: alone | Together | Target after: alone | Together |
| --- | --- | ---: | ---: | ---: | ---: |
| `deep` | `pinch-in` | 58 | 67 (1.16×) | 54 | 63 (1.17×) |
| `deep` | `drag` | 61 | 166 (2.70×) | 61 | 78 (1.27×) |
| `deep` | `zoom-then-drag` | 52 | 82 (1.58×) | 47 | 77 (1.64×) |
| `julia` | `pinch-in` | 43 | 84 (1.97×) | 52 | 49 (0.94×) |
| `julia` | `drag` | 128 | 166 (1.29×) | 49 | 78 (1.60×) |
| `julia` | `zoom-then-drag` | 83 | 82 (0.99×) | 93 | 77 (0.83×) |

- `deep` / `drag` next to `julia` now meets the 2.5× limit. One `julia` view alone also
  shows its target pixels after a drag sooner: the median fell from 110 to 38 ms.
- `julia` / `zoom-then-drag` alone was slower: median 76 ms against 66 ms. The two runs of
  the same build differ by 10 to 16 ms in that step, so this is inconclusive.
- "Complete" for the pair stayed within 2.09× of its control (limit 2.25×). For `julia`
  alone after a drag it did not change: median 685 ms against 682 ms.
- A separate run of the changed build measured `mandelbrot` next to `julia` with its own
  controls and seven trials. The highest ratios were 2.25× for target pixels
  (`mandelbrot` / `zoom-then-drag`) and 1.96× for complete.
- Peaks over both pairs: 13 runnable threads, 690 MB of live heap and 4124 MB of resident
  memory. First visible change stayed below 9.8 ms. Workers exited within 16 ms of close.

This is a short check and does not replace the
[comparison acceptance](../docs/roadmap/COMPLETED.md#comparison-acceptance-on-macos).

## Limits

These limits were set and accepted by the owner on 2026-12-21, before the implementation.
`P` is the number of available processors. They cover this Mac, workload and heap size.
Other machines need their own control. Both views count together, including cancelled renders that still drain,
antialiasing, deep zoom and navigation previews.

| Resource | Limit | On this Mac | Two unshared views |
| --- | --- | ---: | ---: |
| Runnable calculation threads | `P + 2`: one shared budget of `P - 1` workers, one preview thread and one coordinator per view | 14 | 24, fails |
| Live heap, both views open and idle | 1024 MiB | 1024 MiB | 806 MiB |
| Peak resident memory with a 4 GiB maximum heap | 4608 MiB | 4608 MiB | 4023 MiB |
| First visible change, p95 per view and step | 16.7 ms | 16.7 ms | 8.5 ms |
| Target pixels, p95 per view and step | 2.5 × its control | see table | 2.84×, fails |
| Complete, p95 per view and step | 2.25 × its control | see table | 1.94× |

The owner first accepted `P` threads, when the count left out coordinators and the common
pool. With them, one view alone reaches 13 on this Mac, so the owner replaced it with
`P + 2` the same day. Parallel coloring on the common pool belongs to the shared budget.

The memory limits are acceptance criteria for this workload only. Heavier scenes, such as
histogram coloring, may fill caches that this workload leaves empty: the admission rule
below allows up to 1120 MiB of caches alone. It protects the heap and does not
promise 1024 MiB.

Sharing the processor fairly between two rendering views costs 2×. The ratios leave
room above that for scheduling and measurement noise. Measure the control again in the
same campaign as the candidate and compare against that, not against the table above.

### Admission

Decide before creating anything for the second view:

```text
estimate = cache budgets of both views + 256 bytes × (render pixels of both views)
admit    = estimate <= 75% of the maximum heap, and P - 1 >= 2
```

- Both views together may keep no more cache than one view does today: 320 MiB for
  completed frames, 512 MiB for antialiasing samples, 256 MiB for histogram samples and
  32 MiB for reference orbits, 1120 MiB in total. Smaller budgets are allowed and lower
  the estimate.
- 256 bytes per render pixel is a planning allowance, not a measurement. It covers about
  four sample frames (22 bytes per pixel each) and eight ARGB buffers for display,
  preview and antialiasing, about 120 bytes, doubled because old and new buffers coexist
  during a resize or while cancelled work drains. The comparison acceptance must check it
  with a resize while both views render.
- With a 4 GiB heap this admits about 8.0 million render pixels. Two 1720×1920 views need
  6.6 million.
- `P - 1 >= 2` leaves each view at least one worker.

### Refusal

- Refuse before allocating buffers, threads or caches for the second view. Keep the
  original view, its scene, history and running render untouched.
- Say that there is not enough memory or processor capacity for a second view at this
  window size, and that a smaller window may help when memory is the reason.
- Repeat the check when a resize or a move to another display would enlarge the views.
  If it fails, pause the inactive view: cancel its render, release its buffers after its
  workers stop, keep its scene and history and explain why it is paused. Resume it when
  the estimate fits again. Never pause the active view. Choosing the paused view makes it
  active, so it resumes and the other one pauses.
- If creating the second view fails after admission, close everything created for it and
  return to the original view.
