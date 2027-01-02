# Precise sampler delta profile (9.4)

## Question and scope

How much of the [navigation signal](DEEP_AA_COORDINATES.md#navigation-allocation-profile)
could be decimal subtraction versus conversion? That run grouped sampled
allocations by nearest application frame. This diagnostic isolates the
deep-glitch-aa fixture using the [9.1 headless driver](BASELINE_BENCHMARK.md)
and splits stacks by caller line. It does not partition the historical
9.436 GB or reproduce JavaFX navigation.

Control only, main `f72e438f470fc9e1379964887d04ab4c9633ee35`, frozen identity
`6733ace0d509676975d1b13d72d1773dfe537364d2bf55ddbb0e8199c5aacba3`.
Apple M3 Pro, macOS 27.2.1 arm64, Microsoft OpenJDK 25.0.4 (patch 1, build 1, LTS),
JavaFX 26.0.2 and LWJGL 3.4.2 dependencies, CPU perturbation, 11 workers
per pool, 4 GiB heap. Matrix 9.1-v4, 480×270, 2488 iterations, no reuse.
AC and nominal thermal pressure before and after each process. Both
command-scoped sleep assertions checked at those boundaries and gone on exit.

## Reproduction

Use a fresh private D and the JDK above on PATH. Run the loop in a
foreground script under `caffeinate -di` with the
[sleep checks](../docs/development/LONG_RUNS.md). Keep logs and JFR private.

```sh
caffeinate -di python3 scripts/benchmarks/prepare_baseline_build.py f72e438 "$D/A" --java "$JAVA_HOME/bin/java" --maven "$PWD/mvnw"
cd "$D"
cp=$(python3 -c 'import json; print("A/test-classes:A/classes:"+":".join("A/"+p for p in json.load(open("A/build.json"))["dependencies"]))')
for run in base p1 p2 p3; do
  set --
  if test "$run" != base; then
    set -- "-XX:StartFlightRecording=settings=profile,filename=$D/$run.jfr,jdk.ExecutionSample#period=2ms,jdk.ObjectAllocationSample#throttle=1000/s"
  fi
  java -Xmx4g "$@" -Dfractal.gpu.enabled=false -Dbaseline.output="$D/$run" \
    -Dbaseline.label=A -Dbaseline.revision=f72e438 -Dbaseline.sizes=480x270 \
    -Dbaseline.fixtures=deep-glitch-aa -Dbaseline.warmups=2 -Dbaseline.runs=6 \
    -cp "$cp" com.shangin.fractal.render.BaselineBenchmark
done
```

## Baseline

Only base supplies timings. Fixture-cold AA took 755.12 ms. Excluding
cold and two warmups, AA took 420.72, 428.84, 434.08, 432.00, 424.84 and
437.88 ms (median 430.42 ms). Median first AA tile was 15.93 ms, base
returned ARGB 155.16 ms, operation 585.55 ms and GC 5 ms. All 36 rows
completed with sample hash `7395084984336360281` and ARGB hash `759714596`.
These are consistency checks on one build.

## Attribution

Read each entire recording (including startup, cold and warmup) with
`jdk.jfr.consumer.RecordingFile`. For each allocation sample sum
`jdk.ObjectAllocationSample.weight` in bytes. Count each
`jdk.ExecutionSample` once. Walk from the leaf to the first
`MandelbrotPerturbationRenderBackend$PreciseSampler.sample` frame and
classify by its source line including callees. Keep absent frames outside.
For the two delta rows the sampler was also the nearest application frame.
Values per JVM are decimal GB / execution event count, rounded after summing.

| Line and operation | P1 | P2 | P3 |
| --- | ---: | ---: | ---: |
| 1555–56 subtract | 1.413 / 33 | 0.934 / 44 | 1.131 / 43 |
| 1557–58 doubleValue | 2.028 / 112 | 2.326 / 119 | 2.119 / 140 |
| 1559–60 resolution checks | 2.603 / 121 | 2.624 / 143 | 2.368 / 126 |
| 1570–71 reference conversion and addition | 2.391 / 135 | 2.989 / 156 | 2.704 / 141 |
| 1576 perturb | 0.496 / 3777 | 0.367 / 4332 | 0.300 / 4215 |
| Other sampler lines | 0 / 1 | 0 / 1 | 0 / 1 |
| Outside sampler | 9.556 / 2345 | 8.935 / 2581 | 9.586 / 2513 |

Across 17,852 allocation events, subtraction accounted for 3.478 GB
(1,024 events) and conversion 6.473 GB (1,884 events) of 54.871 GB.
Together they account for 18.1% of weight and 491 of 21,079 execution
samples (2.3%). Allocation weights can include earlier allocations.
Execution samples are sensitive to JVM sampling bias and do not measure
elapsed time or bound the possible speedup.

## Decision

**Inconclusive for optimization.** Conversion outweighs subtraction in
all three profiles. Neither alone has established a timing opportunity.
Keep the current implementation. No candidate, paired decision, sustained
memory claim or UI acceptance. Any future change needs fresh
[paired gates](BASELINE_PAIRS_BENCHMARK.md#optimization-acceptance-criteria).

The [earlier BLA benchmark](FORMULA_BENCHMARK_RESULTS.md#conservative-bla-blocks)
found no skips at the glitch boundary (`1.6e-13`). During review, inspection
of the frozen A sampler at 480×270 and 1512×982 found `primaryBla == null`
for deep-glitch-aa and a table for deep-bla. On deep-glitch-aa every
primary call from line 1576 therefore takes the scalar branch at lines
542–543. The null check short-circuits `supportsDelta` and no BLA block
can skip iterations on that path.

Of 12,324 execution stacks at line 1576, JFR attributes 12,117 leaves to
`BaselineBenchmark.lambda$measure$0` (line 142) under `perturbScalar`.
This is an attribution artifact. That callback belongs to the base render.
For AA, `InteractiveAntialiasService` passes `() -> shouldCancel(refinementId)`
at line 498 through `sampleDeepGrid` to the sampler at line 962. These
stacks cannot establish the cost of polling.

Next, profile recurrence and error tracking inside `perturbScalar` on
deep-glitch-aa with cancellation frequency and numerical checks intact.
Reserve BLA coverage measurements for scenes with a table.
