# 9.4 Mandelbrot reference conversions on Apple M3 Pro

## Experiment

The [prior profile](ALLOCATION_PROFILE_9_4.md) attributed substantial allocation
to repeated decimal conversions. In the base span loop and precise AA sampler,
the primary reference's center is invariant. B stored the same two
`doubleValue()` results in the immutable orbit at creation. It kept both decimal
components, the cache key, operation order, scaled path, recovery and precision
gates unchanged. Cache accounting and its two capacity tests included 16 extra
bytes per orbit. No subpixel coordinate reuse was combined with this change.

A was main at `a253d267da10001e6a790f8c504de8dd1d859bd1`. B was the same
revision with worktree source suffix `6238e01e9102de89`. Frozen build identities:

- A `07f4d3face8089562c368e89790eebb8afe19a2205f0ab5b067b89816e43c1de`
- B `d2d6328ded8a8aab2b4ce1a58b04324435f96b17e9887982eb64dbbe3fbe51ae`

macOS 27.2.1, Apple M3 Pro, 12 logical CPUs, 18 GiB RAM, AC power,
Microsoft OpenJDK 25.0.4 (patch 1, build 1), JavaFX 26.0.2, LWJGL 3.4.2, 4 GiB heap,
CPU rendering. The [headless screen](policies/9-4-reference-conversions.json)
used the same 480×270 size as the profile. It required the upper 95% paired
ratio bound to be at most 0.90 for deep-glitch backend and 1.05 for every
control. All must pass before spending a second campaign on realistic-window
JavaFX publication. This screen cannot establish interaction latency.

## Reproduction

Use fresh private output directories, the pinned wrapper and the
[sleep protection procedure](../docs/development/LONG_RUNS.md).
With the base checked out, freeze A and run its diagnostic before applying B.
Run the same diagnostic for B. Build the thermal probe per the
[paired protocol](BASELINE_PAIRS_BENCHMARK.md). Set JAVA_HOME to the selected
JDK and D to the output root. Each command below assumes an active, unlocked
desktop and system/display protection throughout.

```sh
python3 scripts/benchmarks/prepare_baseline_build.py HEAD "$D/a" --java "$JAVA_HOME/bin/java" --maven "$PWD/mvnw"
# For each source state, set label to profileA or profileB.
./mvnw -o -q -Dfractal.graphicalBenchmarks=true test-compile dependency:build-classpath -Dmdep.includeScope=test -Dmdep.outputFile=target/baseline-classpath.txt
python3 scripts/benchmarks/run_baseline_memory.py "$D/$label" --java "$JAVA_HOME/bin/java" --seconds 60 --cycles 2 --sizes 480x270 --fixtures seahorse-fixed,deep-glitch-aa,cancel-deep --modes FAST --thermal "$D/thermal" --jfr
python3 scripts/benchmarks/summarize_baseline_memory.py "$D/$label" --jfr "$JAVA_HOME/bin/jfr"
# With B applied, use the policy from this report's revision.
python3 scripts/benchmarks/prepare_baseline_build.py HEAD "$D/b" --working-tree --java "$JAVA_HOME/bin/java" --maven "$PWD/mvnw"
python3 scripts/benchmarks/run_baseline_pairs.py benchmarks/policies/9-4-reference-conversions.json "$D/pairs" --a "$D/a" --b "$D/b" --java "$JAVA_HOME/bin/java" --thermal "$D/thermal"
python3 scripts/benchmarks/summarize_baseline_pairs.py "$D/pairs"
```

## Correctness and allocation

B passed 79 tests with zero skips across `MandelbrotPerturbationRenderBackendTest`,
`MandelbrotBlaTableTest`, `MandelbrotPerturbationInteriorTest` and
`InteractiveAntialiasServiceTest`. These cover BigDecimal controls, full frames,
scalar/BLA agreement, precise AA, cache limits and cancellation.

Each separate [memory run](BASELINE_MEMORY_BENCHMARK.md) passed strict
validation with six rounds and 72 trials, including exact seed and navigation
sample/ARGB checks. JavaFX used ES2 at 2×. Both runs logged the existing JDK
native-access warning for MacMp4Writer. Thermal pressure stayed nominal.

| Diagnostic | A | B |
| --- | ---: | ---: |
| Elapsed seconds | 65.21 | 63.65 |
| Navigation allocation weight, GB | 50.230 | 41.827 |
| Of which the two conversion accessors, GB | 12.672 | 0 |
| Allocation samples attributed to those accessors | 1,354 | 0 |
| Navigation GC, ms | 200 | 197 |
| Peak sampled RSS, MB | 711 | 730 |
| Post-detach heap range, MB | 22.20–22.33 | 21.93–22.10 |

JFR weights sum navigation groups by nearest application frame (decimal
units). The two accessors account for 25.2% of A. B still converts at orbit
creation. A single instrumented run per build cannot quantify exact bytes
saved, establish a latency win or demonstrate a reduction in retained memory.

## Paired decision

**Reject.** The primary backend target improved by 3.1% on matched pairs,
short of 10%. The entire interval misses the target. Median process ratios
for AB and BA were 0.974 and 0.970. The larger deep-bla improvement was a
control result. Neither first-region, first-AA-tile nor cancellation timing
established non-inferiority. B was removed, including its test adjustments.
No paired JavaFX publication, larger sizes, long soak or GPU runs followed.

Six fresh AB/BA process pairs, one fixture-cold sequence, three warmups and
five measured sequences per JVM gave 30 matched pairs per metric. Strict
validation passed including matching complete sample and ARGB fingerprints.
Columns A and B are medians in ms. The ratio is the median of matched B/A
values with the protocol's 5,000-resample hierarchical bootstrap interval.

| Fixture | Timer | A | B | Ratio | 95% interval | Verdict |
| --- | --- | ---: | ---: | ---: | --- | --- |
| cancel-deep | cancel_tail_ms | 0.1037 | 0.0934 | 0.9226 | 0.7622–1.0644 | inconclusive |
| deep-bla | backend_ms | 12.3073 | 10.1449 | 0.8119 | 0.7789–0.8570 | pass |
| deep-glitch | backend_ms | 152.3093 | 147.8007 | 0.9688 | 0.9448–0.9784 | fail |
| deep-glitch | first_new_region_ms | 1.5188 | 1.6316 | 1.0774 | 0.9924–1.1512 | inconclusive |
| deep-glitch | returned_argb_ms | 152.8591 | 148.3969 | 0.9691 | 0.9449–0.9787 | pass |
| deep-glitch-aa | first_aa_tile_ms | 13.1047 | 13.1254 | 0.9849 | 0.8934–1.0815 | inconclusive |
| deep-glitch-aa | operation_ms | 578.4198 | 562.2734 | 0.9772 | 0.9624–0.9952 | pass |
| seahorse-fixed | returned_argb_ms | 3.3127 | 3.2424 | 0.9834 | 0.9647–1.0126 | pass |

Deep-glitch fixture-cold backend medians were 266.70 and 250.07 ms.
These runs share a JVM with earlier fixtures. Peak process RSS was 452 and
382 MB. Summed row GC time across all phases was 341 and 249 ms.
Before/after thermal probes were nominal throughout. Raw recordings, JVM logs
and CSVs stay private. These observations do not establish a startup or
memory improvement.

## Reconstructing B

In `MandelbrotPerturbationRenderBackend.ReferenceOrbit`, insert record components
`double cRealAsDouble` and `double cImaginaryAsDouble` after `BigDecimal cImaginary`.
In the sole constructor call insert `cReal.doubleValue(), cImaginary.doubleValue(),`
after the decimal pair and move `real, imaginary,` to the next line. Remove
the two explicit conversion methods so existing callers use record accessors.
In `retainedBytes()` replace `(long) real.length` with `2L + real.length`.
In both `MandelbrotPerturbationRenderBackendTest` orbit budget expressions
replace `5L * n * Double.BYTES` with `(2L + 5L * n) * Double.BYTES` for the
existing iteration array length n. No other source edits are needed.
