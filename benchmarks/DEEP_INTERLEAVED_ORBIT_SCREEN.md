# Interleaved deep perturbation orbits: screen (9.3)

## Question

The [scalar loop profile](DEEP_SCALAR_LOOP_PROFILE.md#decision) left about 90%
of deep-glitch-aa AA samples inside `perturbScalar`, spread over the whole
loop. Does advancing 2 or 4 independent orbits in one loop, with per-lane
refill, raise its throughput enough to justify a production candidate?

This is a headless screen of a test-only kernel. It changes no production code
and accepts no optimization.

## Protocol

Declared before any timing of an interleaved deep kernel, including smoke runs.

### Prior evidence

Two direct-double spikes are kept on unmerged branches:
`benchmarks/INTERLEAVED_ORBIT_RESULTS.md` on `chore/interleaved-orbit-ilp-spike`
(`0b2fda2`) and `benchmarks/INTERLEAVED_ORBIT_REFILL_RESULTS.md` on
`chore/interleaved-orbit-refill-spike` (`c8dc6c4`). Their campaign is not
repeated and their adoption decision is not reopened. This screen reuses three
lessons:

- Refill code inlined at every lane site regressed short orbits. Lane state
  lives in locals only inside the hot loop, and one shared routine settles and
  refills lanes through small arrays.
- A scalar pre-loop keeps short orbits out of the lanes. It removed the
  overview regression.
- All workers, first-region time and cancellation must be measured. The gain
  with 11 workers was smaller than on one thread.

### Kernel

- The pre-loop is a copy of `perturbScalar` that runs while its error bound is
  informative. Once lost, the bound never returns, so this prefix contains all
  error tracking and near-radius decisions. In the profile it covered
  9.9% of AA iterations.
- A surviving orbit enters a lane with its delta, `z`, iteration, reference
  position and rebase count. Lanes run the untracked step with the operation
  order of `perturbScalar`, without FMA. They keep the finite, escape, rebase
  and glitch tests of every iteration.
- Lanes poll cancellation at least every 32 steps. The iteration cap and the
  reference end bound the steps between polls instead of being tested per step.
- When the tile has no more samples, the remaining orbits finish in a scalar
  copy of the same step. There are no idle lanes.
- A sample the primary reference leaves unreliable goes through the production
  recovery reference, `perturbFromRecovery` and exact iteration. Samples with a
  BLA table or a scaled delta use the production sampler unchanged.

### Workloads

A pass computes the samples of every tile with 11 workers, one task per tile in
the production tile order. It includes coordinates, delta conversion, the
interior test, recovery and storing samples. It excludes candidate detection,
coloring, caches and publication, which the kernel does not change. The scalar
control calls the production `PreciseSampler.sample` for every sample.

| Workload | Samples | Role |
| --- | --- | --- |
| `glitch-aa` | Production AA candidates and 2×2/4×4 grids of 9.1-v4 deep-glitch-aa | Target |
| `tip-base` | Pixel centers at c=-2, scale 1e-30, cap 2688, 481×271: one column needs recovery references or exact iteration | Affected control |
| `short-aa` | 2×2 grid on every pixel at c=0.26, scale 1e-13, cap 2488: short orbits that stay tracked | Affected control |
| `bla-base` | Pixel centers of 9.1-v4 deep-bla, which has a BLA table | Unaffected control |
| `glitch-base` | Pixel centers of 9.1-v4 deep-glitch | Scope only, never blocks |

The first draft used deep-antenna as the recovery control. The correctness run
showed no unreliable primary result there, because its even size leaves no pixel
column on the real part of c=-2. `tip-base` replaced it before any timing.

Variants are `scalar`, `repeat` (the scalar control again), `lanes2` and
`lanes4`. Each runs in its own JVM from one frozen build.

### Steps

1. Refresh [9.1](BASELINE_BENCHMARK.md): three fresh processes of deep-glitch-aa,
   deep-glitch and deep-bla at 480×270 (two warmups, six samples) and one at
   1512×982 (one warmup, three samples).
2. Check every sample against the scalar loop (below).
3. Run the [policy](policies/9-3-deep-interleave-screen.json): 32 process groups
   at 480×270 with three warmups and five samples, then 12 groups of `glitch-aa`
   at 1512×982 with one warmup and three samples. Groups follow a balanced
   four-order rotation.
4. In each 480×270 process, cancel `glitch-aa` ten times: five when the first
   tile completes and five when half of the tiles have completed.

Development smoke runs are limited to 480×270 and three samples. They may change
the kernel, are listed below, and cannot change workloads or limits.

### Correctness gate

`glitch-aa`, `tip-base`, `short-aa` and `glitch-base` must match at 480×270,
and `glitch-aa` also at 1512×982. Every primary call is compared with the
production `perturbScalar` by reliability, executed iterations, rebases, escape
flag and the raw bits of `z`. Every final sample after recovery is compared
with `PreciseSampler.sample`. Focused tests add both values of
`requireErrorBound`, points on the reference, uncertain escapes, small caps and
cancellation. Timed passes must share one fingerprint per workload and size.
Any mismatch rejects the kernel.

### Performance gate

Intervals are 95% hierarchical bootstrap intervals of the paired ratio to
`scalar`, from the [paired analyzer](BASELINE_PAIRS_BENCHMARK.md).

| Check | Limit for a lane count |
| --- | --- |
| `glitch-aa` pass time, both sizes | Upper bound at most 0.80 |
| `glitch-aa` first tile, both sizes | Upper bound at most max(1.05, 1 + 1 ms / control median) |
| `tip-base` and `short-aa` pass time | Same limit. `fail` and `inconclusive` block |
| `bla-base` pass time | Same limit. Only `fail` blocks |
| Cancellation tail, each trigger | Median at most control + 2 ms, maximum at most control + 5 ms |

A production candidate would add shared state and a second numerical path, so it
would be `complex` and need a full-AA upper bound of 0.90. The limit of 0.80 asks
for twice that saving, because the pass omits the bookkeeping of a real
integration.

**Validity.** AC power and nominal thermal pressure around every process, sleep
assertions held, `repeat` intervals for `glitch-aa` inside 0.95–1.05, and a scalar
`glitch-aa` pass between 0.80 and 1.05 of the refreshed median `aa_ms`. Otherwise
the screen is inconclusive.

**Decision.**

| Result | Decision |
| --- | --- |
| A lane count passes every gate | A production candidate is justified. Take the lower 480×270 `glitch-aa` ratio, or 2 lanes when the two are within 0.02 |
| Correctness fails, or for both lane counts the 480×270 target interval is above 0.80 or a blocking check fails | Not justified |
| Anything else | Inconclusive |

`glitch-base` only decides scope: a candidate may include the base pass if its
upper bound is at most 0.90. Base rows would also need their own
first-region check.

## Development smoke

One JVM per variant at 480×270, three warmups and three samples. The median
`glitch-aa` pass took 405.1 ms with `scalar`, 402.7 ms with `repeat`, 290.3 ms
with `lanes2` and 264.5 ms with `lanes4`. The kernel, workloads and limits were
not changed afterwards.

## Environment and reproduction

Measured 2027-01-01/02 on Apple M3 Pro, 12 logical CPUs, macOS 27.2.1 arm64,
Microsoft OpenJDK 25.0.4 (patch 1, build 1, LTS), CPU only, 11 workers, 4 GiB
heap. Base `b95fd88b7df03f921eabd2afd2cacc9754d3eae5` plus the test-only classes
`DeepInterleavedOrbitKernel`, `DeepInterleavedWorkloads`, `DeepOrbitAccess` and
`DeepInterleavedOrbitBenchmark`. One frozen build served every process, including
the 9.1 refresh: `380907f74db1ad12d32bb7cd8bb78562cfa839a70e21bff9f7fad4b0a074d41d`.

`DeepOrbitAccess` reaches the private production methods through constant method
handles, so the control is the production loop itself and `src/main` is unchanged.

Use a fresh private D and that JDK. With the classes committed, freeze their
revision R. Raw samples, logs and JFR stay private.

```sh
swiftc scripts/benchmarks/baseline_thermal.swift -o "$D/thermal"
python3 scripts/benchmarks/prepare_baseline_build.py R "$D/build" --java "$JAVA_HOME/bin/java" --maven "$PWD/mvnw"
java -Xmx4g -Dfractal.gpu.enabled=false -DdeepInterleave.mode=verify -DdeepInterleave.size=480x270 \
  -cp "$CP" com.shangin.fractal.render.DeepInterleavedOrbitBenchmark
caffeinate -di python3 scripts/benchmarks/run_deep_interleave_screen.py run benchmarks/policies/9-3-deep-interleave-screen.json "$D/run" --build "$D/build" --java "$JAVA_HOME/bin/java" --thermal "$D/thermal"
python3 scripts/benchmarks/run_deep_interleave_screen.py summarize "$D/run" --baseline "$D/base1" --baseline "$D/base2" --baseline "$D/base3" --baseline "$D/baseL"
```

`CP` is `build/test-classes`, `build/classes` and the dependencies in
`build.json`. For 1512×982 verification add
`-DdeepInterleave.workloads=glitch-aa`. Step 1 starts `BaselineBenchmark` as in the
[sampler profile](PRECISE_SAMPLER_PROFILE.md#reproduction).

All 180 process boundary pairs (4 baseline, 176 campaign) showed AC power,
nominal thermal pressure and both sleep assertions. The campaign's assertions
were gone afterwards. An idle session of an earlier repository task stayed open
during the campaign and used no measurable CPU time.

## Baseline

Median ms of the measured samples. Cold AA is the first sequence of the fixture.

| Run | Cold AA | AA | First AA tile | Base ARGB | Operation | GC |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| 480×270, process 1 | 632.29 | 420.19 | 14.94 | 149.14 | 569.34 | 5 |
| 480×270, process 2 | 651.17 | 415.65 | 12.37 | 149.84 | 565.49 | 5 |
| 480×270, process 3 | 604.63 | 416.23 | 12.53 | 148.38 | 564.76 | 5 |
| 1512×982 | 3757.07 | 3434.15 | 3.90 | 1669.11 | 5100.59 | 31 |

deep-glitch returned its base frame in 149.92–150.27 ms and deep-bla in
11.55–12.13 ms. Each fixture and size had one sample hash and one ARGB hash.

## Correctness

Every primary call and every final sample matched for both lane counts.

| Workload | Samples | Primary iterations | Rebases | Unreliable primary | Recovery references |
| --- | ---: | ---: | ---: | ---: | ---: |
| `glitch-aa` 480×270 | 301,556 | 545,972,445 | 1,805,358 | 0 | 0 |
| `glitch-aa` 1512×982 | 2,627,464 | 4,803,415,981 | 17,877,490 | 0 | 0 |
| `glitch-base` | 129,600 | 231,142,518 | 565,903 | 0 | 0 |
| `short-aa` | 518,400 | 15,552,000 | 0 | 0 | 0 |
| `tip-base` | 130,351 | 4,185,690 | 271,169 | 270 | 17 |

The `glitch-aa` and `glitch-base` counts equal the production counters in the
[scalar loop profile](DEEP_SCALAR_LOOP_PROFILE.md#work-counters), so the workload is the
production one. `bla-base` has a BLA table and made no scalar call.

`DeepInterleavedOrbitKernelTest` adds caps from 1 to 2488, both bound
requirements, on-reference points, uncertain escapes, batches of 0–9 orbits,
scaled deltas, interruption and cancellation at every seventh poll. A
cancelled run makes no further poll and reports only exact orbits.

The production glitch test cannot fire on these inputs: `|z|` below a thousandth
of `|Z|` forces `|delta|` above `|z|`, which rebases first. The test therefore raises
the thresholds and moves the reference end in a private copy of the reference.
Both outcomes then end orbits inside the lanes as in the scalar loop.

## Results

Ratios to `scalar` with 95% intervals. 160 matched samples per row at 480×270 and
36 at 1512×982.

| Size | Workload, metric | Scalar ms | `lanes2` | `lanes4` | Limit |
| --- | --- | ---: | ---: | ---: | ---: |
| 480×270 | `glitch-aa` pass | 404.76 | 0.723 (0.719–0.728) | **0.657 (0.654–0.661)** | 0.80 |
| 1512×982 | `glitch-aa` pass | 3443.71 | 0.722 (0.716–0.729) | **0.674 (0.671–0.678)** | 0.80 |
| 480×270 | `glitch-aa` first tile | 11.05 | 0.806 (0.799–0.812) | 0.751 (0.746–0.758) | 1.090 |
| 1512×982 | `glitch-aa` first tile | 4.40 | 1.006 (0.979–1.024) | 1.006 (0.983–1.027) | 1.227 |
| 480×270 | `tip-base` pass | 30.43 | 1.012 (0.998–1.025) | 1.023 (0.995–1.043) | 1.050 |
| 480×270 | `short-aa` pass | 112.87 | 1.035 (1.014–1.055) inconclusive | 1.017 (1.002–1.043) | 1.050 |
| 480×270 | `bla-base` pass | 32.87 | 1.006 (0.988–1.018) | 1.003 (0.990–1.032) | 1.050 |
| 480×270 | `glitch-base` pass, scope | 188.40 | 0.653 (0.646–0.661) | 0.610 (0.604–0.616) | 0.90 |

Cancellation tail in ms, median / maximum of 160 trials:

| Trigger | Scalar | `lanes2` | `lanes4` |
| --- | ---: | ---: | ---: |
| First tile | 0.126 / 1.578 | 0.100 / 0.353 | 0.107 / 0.416 |
| Half of the tiles | 0.124 / 0.230 | 0.069 / 0.137 | 0.069 / 0.143 |

**Validity holds.** The `repeat` intervals for `glitch-aa` are 0.998–1.004 and
0.994–1.009. The scalar pass takes 0.972 and 1.003 of the refreshed `aa_ms`. The
pass omits coloring but retains every sample, so its share is a check of
scale and not a breakdown of AA time.

Ungated observations:

- **Cold first tile is later.** In the first pass of a process at 480×270 the median
  first tile took 125.4 ms with `scalar`, 159.4 ms with `lanes2` and 181.2 ms with
  `lanes4`. Cold passes took 540.9, 504.6 and 544.0 ms. Building the
  workload had already compiled the scalar loop, which favors the control, but
  the base pass does the same in production.
- Median allocation per `glitch-aa` pass was 1.73 GB with `scalar` and 1.72 GB with
  either lane count, with 6 ms of GC in each.

A separate diagnostic after the decision ran `lanes4` once with JFR and once with
`-XX:+PrintCompilation`. The hot loop held 63.6% of the tile samples, settling with
coordinates and deltas 21.6%, the tracked prefix 14.7% and the scalar tail 0.1%.
C2 compiled `runFourLanes`, but uncommon traps discarded it several times and the
last version appeared about 0.5 s after the first call. This is consistent with
the late cold first tile.

## Decision

**A production candidate with 4 lanes is justified.** It passes every gate at both
sizes and is bit-identical. `lanes2` passes its target but is inconclusive on
`short-aa`. This screen promotes nothing: the kernel stays in test sources.

Subtracting the median saving of 138.7 ms from the refreshed AA time suggests about
0.67 of the current full AA time. That is an estimate. The gain is smaller than
the 2.2–3.0× of the single-thread direct-double spike. The causes were not
isolated.

The candidate is a separate task with these requirements:

- `complex` [acceptance criteria](BASELINE_PAIRS_BENCHMARK.md#optimization-acceptance-criteria)
  on the full deep-glitch-aa `aa_ms` with 30 fresh pairs, then JavaFX confirmation.
- A declared limit for the cold first AA tile, which regressed here.
- Tile-wide batching in the AA pass that keeps cached pixels, sample batches,
  cancellation and atomic tile publication, without a second copy of the numerical
  rules that could drift from `perturbScalar`.
- The scalar path for BLA tables, scaled deltas and recovery.

The base pass meets the 0.90 scope limit and may be included. It publishes rows, so
it first needs its own first-region check. The direct-double decision on the spike
branches is unchanged.

Not measured: JavaFX publication, sustained memory and thermal load, other
machines and JVMs, x86 and other formulas. The results apply to one M3 Pro.
