# Re-evaluating exact deep AA coordinate reuse under 9.1-pairs-v2

## Question and decision rule

Would computing each subpixel component once per tile speed up deep AA
without delaying first output? This is a new campaign with fresh processes.
The [original AA experiment](DEEP_AA_COORDINATES.md#paired-result) saved
6.44% over six process pairs, below its 10% target. The separate
[reference conversion experiment](REFERENCE_CONVERSIONS.md#paired-decision)
saved 3.1% on deep-glitch and was also rejected. Both decisions stand.
None of those timings enter the new analysis.

The [headless policy](policies/9-4-deep-aa-v2.json) uses the criteria from
`chore/optimization-acceptance-criteria` as they stood before timing.
The analyzer was frozen separately from the render builds. Its
`summarize_baseline_pairs.py` SHA-256 was
`fc5480bb13c3ff5b59ba6e7c33592fc798f739570955fef1fecb32c7a768cc33`.
The analyzer and launcher match the files in merged PR #193 at
`2470c7936b1292fea53331f1ceacc395fc211e40`. That revision added the
[v2 criteria](BASELINE_PAIRS_BENCHMARK.md#optimization-acceptance-criteria)
without changing the renderer, Java drivers or build.

- Local change. One tile invocation owns two lazy sets of scratch arrays,
  one for each lattice. They hold at most 384 decimal references on a 32×32
  tile and expire with the call. No dependency, persistent memory, shared
  state or new numerical path. No reference conversion caching.
- Target the deep-glitch-aa AA pass. Require a 95% upper paired B/A bound
  at most 0.95 and a median paired saving of at least 8 ms.
- First AA tile and full operation are affected. Regular Julia AA shares
  the modified tile loop and is also treated as affected. For each require
  the upper bound at most max(1.05, 1 + 1 ms / median A).
- Base-only deep-glitch and cancel-deep stop before AA. Confirmed regression
  blocks, inconclusive timing on these two controls alone does not.
  The latter measures base cancellation only. AA interruption is covered
  by the focused test.
- Advance to 1512×982 JavaFX publication only on a headless pass. Keep
  sample and ARGB correctness mandatory throughout. Allocation data alone
  cannot promote the change.

## Inputs and verification

A is main at `a253d267da10001e6a790f8c504de8dd1d859bd1`. B is that commit
with worktree suffix `0f8a2c4b9914f447`. Both original snapshots were
verified with the frozen build checker. Every B source hash matched the
restored checkout before timing. SHA-256 build identities:

- A `5085ac463e6298008c561b02805bdbbb2cd70b2796197f6aa3dd99c22e1455b6`
- B `19cae57829c6c5f5982e5b37949620d7766bf31ad7d62b4b73f9ef29f76b7f41`

In B, `InteractiveAntialiasService` computes the n real components
when a candidate first uses a column and the n imaginary components when
it first uses a row. Separate arrays for n = 2 and 4 use tile-relative
indices. The center comes from the original precise grid. Each axis step is
multiplied by `BigDecimal.valueOf((i + 0.5) / n - 0.5)` before adding to
the real center or subtracting from the imaginary center, with the same
MathContext at each operation. Sampling stays row-major. Workers check
cancellation before each sample.

The restored candidate passed 92 tests with no skips. The new regression
compared exact decimal values and sample order for both lattices on a shifted
partial tile with unequal steps and conjugate rows, including cancellation
after the first sample. The other checks cover deep Mandelbrot and Julia,
BLA, AA publication and lifecycle.

## Run conditions

Apple M3 Pro, 12 logical CPUs, 18 GiB memory, macOS 27.2.1, AC,
Microsoft OpenJDK 25.0.4 (patch 1, build 1), JavaFX 26.0.2, LWJGL 3.4.2,
4 GiB heap, CPU only. The [paired protocol](BASELINE_PAIRS_BENCHMARK.md)
ran without JFR, NMT or concurrent tests. Each of 30 alternating AB/BA
process pairs supplied five matched measurements after one fixture-cold
sequence and three warmups. The 150 measurements per metric are clustered
in 30 process pairs. The interval uses 5,000 hierarchical bootstrap draws.

For replay use the two verified snapshots, the v2 scripts directory S,
a fresh output directory and the thermal helper from the paired protocol.
Run sequentially under [sleep protection](../docs/development/LONG_RUNS.md).
Exact binary replay requires the private snapshots. The patch and raw logs
also stay private. Both policies and numerical summaries are included here.

```sh
node scripts/orchestration/check.ts -- ./mvnw --batch-mode --no-transfer-progress -Dtest=MandelbrotPerturbationRenderBackendTest,MandelbrotBlaTableTest,MandelbrotPerturbationInteriorTest,JuliaDeepZoomRenderBackendTest,InteractiveAntialiasServiceTest test
python3 "$S/run_baseline_pairs.py" benchmarks/policies/9-4-deep-aa-v2.json "$OUT" --a "$A" --b "$B" --java "$JAVA_HOME/bin/java" --thermal "$THERMAL"
python3 "$S/summarize_baseline_pairs.py" "$OUT"
```

## Headless result

**Pass, 480×270.** All six groups passed without waivers. Median paired
AA time fell by 6.39% (95% interval 5.74–7.47%) and 27.75 ms. Median
process ratios were 0.9343 in AB order and 0.9354 in BA order.
Fixture-cold AA medians were 523.61 and 487.60 ms. The deep cancellation
tail rose by a paired median 0.0042 ms, inside the 1 ms floor. All complete
sample and ARGB fingerprints matched under strict validation.

In both tables A and B are individual medians in ms. Savings and ratios
are medians of paired differences and ratios. Limits include the v2
absolute control floor.

| Fixture | Metric | A | B | Saved ms | B/A | 95% interval | Limit | Verdict |
| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: | --- |
| cancel-deep | cancel_tail_ms | 0.0922 | 0.0949 | -0.0042 | 1.0508 | 0.9791–1.1555 | 11.8450 | pass |
| deep-glitch | returned_argb_ms | 156.2194 | 155.0119 | 0.4797 | 0.9969 | 0.9858–1.0075 | 1.0500 | pass |
| deep-glitch-aa | aa_ms | 430.1015 | 403.3286 | 27.7545 | 0.9361 | 0.9253–0.9426 | 0.9500 | pass |
| deep-glitch-aa | first_aa_tile_ms | 13.2029 | 12.0201 | 0.6298 | 0.9510 | 0.9060–0.9854 | 1.0757 | pass |
| deep-glitch-aa | operation_ms | 585.3015 | 558.1177 | 31.0155 | 0.9474 | 0.9386–0.9611 | 1.0500 | pass |
| julia-aa-regular | operation_ms | 22.1161 | 22.1526 | 0.1508 | 0.9934 | 0.9689–1.0124 | 1.0500 | pass |

Peak process RSS was 917 MB for A and 387 MB for B. Summed GC time
across all headless rows was 1,758 and 1,250 ms. These are observations,
not a sustained memory comparison. All 120 thermal probes were nominal.

## JavaFX confirmation

The [JavaFX policy](policies/9-4-deep-aa-v2-fx.json) uses the same target
and both thresholds at 1512×982. Only deep-glitch-aa runs, with FAST
presentation as used for deep work. Each of 30 fresh process pairs runs
one cold sequence, one warmup and one measured sequence per side.
The full-size workload includes exact per-pixel verification outside
the timed intervals. All four controls are affected, including first
visible publication and full publication. These are software publication
times, not physical scanout. Repeat the paired commands with this second
policy and a different fresh output directory.

**Inconclusive, 1512×982.** The median paired AA saving of 197.93 ms
clears 8 ms. The median relative saving was 5.40%, with a 95% interval
of 4.22–6.45%. The lower saving bound missed 5%. The first tile after
AA starts also missed a conclusive pass. Its median paired cost rose by
0.59 ms. The upper ratio bound of 1.2552 exceeds the effective 1.2245
limit, while the lower bound stays below it. Neither metric is a confirmed
failure. First AA publication measured from the original request passed.
Full publication came 200.77 ms earlier on paired medians (3.73%).
Median AA ratios were 0.9445 for AB and 0.9474 for BA.

| Fixture | Metric | A | B | Saved ms | B/A | 95% interval | Limit | Verdict |
| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: | --- |
| deep-glitch-aa | aa_ms | 3705.8892 | 3505.6461 | 197.9281 | 0.9460 | 0.9355–0.9578 | 0.9500 | inconclusive |
| deep-glitch-aa | first_aa_publish_ms | 1738.1880 | 1739.0342 | 7.6810 | 0.9956 | 0.9870–1.0022 | 1.0500 | pass |
| deep-glitch-aa | first_aa_tile_ms | 4.4535 | 5.6388 | -0.5873 | 1.1346 | 1.0682–1.2552 | 1.2245 | inconclusive |
| deep-glitch-aa | first_visible_publish_ms | 7.6237 | 6.9310 | 0.5596 | 0.9197 | 0.7630–1.1159 | 1.1312 | pass |
| deep-glitch-aa | full_publish_ms | 5452.4102 | 5239.2688 | 200.7685 | 0.9627 | 0.9505–0.9670 | 1.0500 | pass |

Every JVM used ES2 at 2×. All 60 JavaFX runs passed exact per-pixel CPU
checks and all completed fingerprints matched. Fixture-cold AA medians
were 4,026.05 and 3,776.04 ms. Peak process RSS was 1,152 and 976 MB.
GC across all JavaFX rows totaled 4,292 and 4,975 ms. All 120 endpoint
thermal readings were nominal. Both campaigns ran under `caffeinate -di`
with periodic checks of power, sleep assertions and unlocked console.
The temporary assertions ended with the runs. The private guard script
was set to check these conditions about every three seconds and stop the
process group if a check failed. It did not log each check, so the individual
observations cannot be independently reconstructed.

## Decision

**Inconclusive overall.** The headless pass does not override the two
affected JavaFX uncertainties. The experimental source and its test were
removed. No additional attempts, new JFR profile, sustained soak, GPU
promotion or other-platform measurements were made. The earlier
[navigation allocation profile](DEEP_AA_COORDINATES.md#navigation-allocation-profile)
on these snapshots remains historical. A future
design could measure how much first-tile time is spent allocating and
filling per-axis arrays before the first sample.
