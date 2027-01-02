# 9.4 Exact coordinate reuse in deep antialiasing

## Scope and controls

A is main at `a253d267da10001e6a790f8c504de8dd1d859bd1`. Both builds retain
the original reference conversions. This isolates the cost of constructing
subpixel coordinates in `InteractiveAntialiasService`. No changes to
`PreciseSampler.sample`, `CoordinateDeltas.losesPixelResolution`, the sample
positions, iteration caps, dispatch, color or publication policy.

B used two lazy tile-local caches, one per 2×2 or 4×4 lattice. For a grid of
size n, the first requested column x filled n real components starting at
`(x - tile.x()) * n`. The first requested row y filled n imaginary components
at `(y - tile.y()) * n`. Each used the original grid center, multiplied
the step by `BigDecimal.valueOf((i + 0.5) / n - 0.5)` and added for real or
subtracted for imaginary with the original MathContext at both operations.
Rows remained outermost, with cancellation checked before each sampler call.
A 32×32 tile stored at most 384 components across both sizes. No worker or
generation shared these arrays.

The [policy](policies/9-4-deep-aa-coordinates.json) targets the deep-glitch-aa
AA pass at 480×270. The upper 95% bound must be ≤0.90 for AA and ≤1.05
for each control. Require all groups to pass before testing larger JavaFX
publication workloads. The cancellation fixture measures base cancellation.
The focused test separately cancels AA between subpixels.

## Reproduction

Apple M3 Pro, 12 logical CPUs, 18 GiB RAM, macOS 27.2.1, AC power, Microsoft
OpenJDK 25.0.4 (patch 1, build 1), JavaFX 26.0.2, LWJGL 3.4.2, CPU, 4 GiB heap.
Use the [paired protocol](BASELINE_PAIRS_BENCHMARK.md) and the
[memory driver](BASELINE_MEMORY_BENCHMARK.md). Use a fresh private directory D
with the compiled thermal probe, the pinned Maven wrapper, an unlocked display
and [system and display protection](../docs/development/LONG_RUNS.md).
Freeze A and profile it before applying B. Repeat the profile for B before
timing. Copy the policy into the base checkout if needed.

```sh
python3 scripts/benchmarks/prepare_baseline_build.py HEAD "$D/a" --java "$JAVA_HOME/bin/java" --maven "$PWD/mvnw"
# For each build set label to profileA or profileB
./mvnw -o -q -Dfractal.graphicalBenchmarks=true test-compile dependency:build-classpath -Dmdep.includeScope=test -Dmdep.outputFile=target/baseline-classpath.txt
python3 scripts/benchmarks/run_baseline_memory.py "$D/$label" --java "$JAVA_HOME/bin/java" --seconds 60 --cycles 2 --sizes 480x270 --fixtures seahorse-fixed,deep-glitch-aa,cancel-deep --modes FAST --thermal "$D/thermal" --jfr
python3 scripts/benchmarks/summarize_baseline_memory.py "$D/$label" --jfr "$JAVA_HOME/bin/jfr"
# With B applied
python3 scripts/benchmarks/prepare_baseline_build.py HEAD "$D/b" --working-tree --java "$JAVA_HOME/bin/java" --maven "$PWD/mvnw"
python3 scripts/benchmarks/run_baseline_pairs.py benchmarks/policies/9-4-deep-aa-coordinates.json "$D/pairs" --a "$D/a" --b "$D/b" --java "$JAVA_HOME/bin/java" --thermal "$D/thermal"
python3 scripts/benchmarks/summarize_baseline_pairs.py "$D/pairs"
```

B used worktree suffix `0f8a2c4b9914f447`. Frozen identities are:

- A `5085ac463e6298008c561b02805bdbbb2cd70b2796197f6aa3dd99c22e1455b6`
- B `19cae57829c6c5f5982e5b37949620d7766bf31ad7d62b4b73f9ef29f76b7f41`

Raw recordings, logs, the experimental patch and binaries are private.
The description permits reimplementation. Replaying the exact B binary
requires the private snapshot.

## Correctness

B passed 92 tests with zero skips. The targeted classes were
`InteractiveAntialiasServiceTest`, `MandelbrotPerturbationRenderBackendTest`,
`MandelbrotPerturbationInteriorTest`, `MandelbrotBlaTableTest` and
`JuliaDeepZoomRenderBackendTest`. They include precise frame, scalar/BLA,
AA publication and cancellation controls for the affected paths.
The added test compared every coordinate against the original expressions
on a shifted grid with unequal steps, conjugate rows, repeated columns and
rows, both lattices and a partial tile. It checked sample order and stopped
after the first sample on cancellation.

## Navigation allocation profile

Each JavaFX ES2 run at 2× completed six rounds and 72 trials with exact
seed and navigation sample/ARGB checks, NMT and nominal thermal probes.
Both logged the existing MacMp4Writer native-access warning. JFR estimates
below sum navigation weights by nearest application frame, in decimal GB.

| Frame or group | A | B |
| --- | ---: | ---: |
| Deep AA coordinates | 14.635 | 0.387 |
| PreciseRenderGrid.realAt and rawImaginaryAt | 3.436 | 0.298 |
| PreciseSampler.sample | 9.436 | 9.070 |
| CoordinateDeltas.losesPixelResolution | 5.867 | 6.042 |
| ReferenceOrbit center conversions | 12.221 | 10.899 |
| All navigation | 50.966 | 31.422 |

The first row counts `sampleDeepGrid` in A and both `sampleDeepGrid`
and `offset` in B's `DeepCoordinates`. Total sampled weight fell 38.3%. Sampling can
attribute earlier allocations to a later stack frame. Changes in unchanged
methods cannot be assigned to the patch from one profile per build.
The pixel resolution check still accounts for 19.2% of B. It compares
decimal and double deltas in the base and precise sampling paths. Any
follow-up must preserve the decision to use scaled arithmetic, including
underflow and recovery references.

| Observation | A | B |
| --- | ---: | ---: |
| Duration, seconds | 67.68 | 65.45 |
| Navigation GC, ms | 211 | 225 |
| Sampled peak RSS, MB | 696 | 596 |
| Detached heap after GC, MB | 21.93–22.12 | 22.01–22.15 |

These are instrumented observations. They establish neither a timing
decision nor a sustained reduction in retained memory.

## Paired result

**Reject.** AA improved 6.44% on paired medians. The 95% interval for
the improvement was 5.04–8.21%, entirely below the required 10%. The
median process ratios were 0.9320 for AB and 0.9403 for BA. Full operation
improved 4.76%. First AA tile and cancellation could not exclude more
than 5% regression. The candidate and its test were removed. No larger
JavaFX campaign, long soak or GPU test followed.

Six alternating fresh process pairs, one cold sequence, three warmups and
five measured sequences per JVM yielded 30 pairs per metric. Strict
validation passed, including matching complete sample and ARGB fingerprints.
A and B are median milliseconds. B/A is the median matched ratio, with a
hierarchical bootstrap interval from 5,000 resamples.

| Fixture | Timer | A | B | B/A | 95% interval | Verdict |
| --- | --- | ---: | ---: | ---: | ---: | --- |
| cancel-deep | cancel_tail_ms | 0.0928 | 0.0969 | 1.0686 | 0.8611–1.1637 | inconclusive |
| deep-glitch | returned_argb_ms | 154.8929 | 154.5902 | 1.0037 | 0.9854–1.0259 | pass |
| deep-glitch-aa | aa_ms | 431.0848 | 402.8700 | 0.9356 | 0.9179–0.9496 | fail |
| deep-glitch-aa | first_aa_tile_ms | 13.1018 | 12.9375 | 1.0030 | 0.9435–1.0767 | inconclusive |
| deep-glitch-aa | operation_ms | 583.6352 | 556.8212 | 0.9524 | 0.9342–0.9679 | pass |
| julia-aa-regular | operation_ms | 22.1136 | 21.8854 | 1.0043 | 0.9347–1.0464 | pass |

Fixture-cold AA medians were 524.49 and 494.54 ms, with earlier fixtures
in the same JVM. Summed GC time over all rows was 341 and 245 ms. Peak
process RSS was 373 and 314 MB. Before/after thermal probes were nominal.
These results apply only to this screen on the tested Mac.
