# Deep scalar loop profile (9.4)

## Question

The [sampler profile](PRECISE_SAMPLER_PROFILE.md#decision) left the AA time of
deep-glitch-aa inside `perturbScalar`. Each iteration there computes the
recurrence and, while the bound is informative, an absolute error bound.
How much AA time does each part take, and is either worth an optimization task?

This is a headless diagnosis. It changes no production code and accepts no
optimization.

## Protocol

Declared before the first measured process.

**Fixtures.** Matrix [9.1-v4](BASELINE_BENCHMARK.md). Target: deep-glitch-aa at
480×270 (2488 iterations). Controls: deep-glitch for the base pass and deep-bla,
whose primary reference has a BLA table. The baseline and the counters repeat
deep-glitch-aa at 1512×982 to check whether the small frame is representative.

**Builds.** A is unmodified main. C and N are private copies of A with one
diagnostic edit each, frozen by the same script.

- C counts calls, iterations, tracked iterations, rebases, near-radius
  decisions, cancellation polls and outcomes in `perturbScalar`. Base and AA
  workers, and primary and recovery references, are counted separately.
  C supplies no timings.
- N replaces `errorBounded = true` with `errorBounded = requireErrorBound`.
  Primary calls then skip the error bound and the near-radius test. Recovery
  calls keep both. N can guess an escape that A refuses to decide, so it is
  an ablation and never a candidate.

**Steps.**

1. Baseline: three fresh A processes with two warmups and six samples at
   480×270, one process with one warmup and three samples at 1512×982.
2. Counters: two C processes at 480×270, one at 1512×982. Counts must repeat.
3. Attribution: three A processes with JFR and `-XX:+DebugNonSafepoints`.
   Execution samples with `PreciseSampler.sample` on the stack are AA. Each is
   assigned by its source line inside `perturbScalar`.
4. Ablation: 30 alternating A/N process pairs under the
   [policy](policies/9-4-tracking-ablation.json). The policy format requires
   `purpose: candidate`. Its verdict does not authorize a change.

**Validity.** AC power and nominal thermal pressure before and after every
process, system and display sleep assertions held, matching sample and ARGB
fingerprints. The deep-bla interval must lie inside 0.95–1.05, otherwise the
ablation is inconclusive.

**Decision rule.** N/A is the 95% interval of paired AA time.

| Result | Decision on error tracking |
| --- | --- |
| Upper bound at most 0.90 and median saving at least 16 ms | Select a tracking redesign as the next 9.4 experiment |
| Lower bound above 0.95 | Close tracking as a target on this fixture |
| Anything else | Inconclusive |

The limits are twice those of a [local optimization](BASELINE_PAIRS_BENCHMARK.md#optimization-acceptance-criteria)
because a real design must still settle every decision near the radius. The
recurrence has no ablation. It is the next target only if tracking is not
selected and recurrence lines hold at least half of the AA samples in all
three recordings. JFR shares alone never select tracking, since out-of-order
execution can overlap its arithmetic with the recurrence.

## Environment and reproduction

Apple M3 Pro, 12 logical CPUs, macOS 27.2.1 arm64, Microsoft OpenJDK 25.0.4
(patch 1, build 1, LTS), JavaFX 26.0.2 and LWJGL 3.4.2 dependencies. CPU only,
11 workers per pool, 4 GiB heap. Main
`a623cc587ac9f74485e0cfdcd3cb86cf6eb5f6b4`. Frozen identities:

- A `caf6318f6a473b206e54fec532db7f4153e1298f9f040c146a60704aab655568`
- C `f3c52a1e190fa11e4b9e007a4c3a91188c3d1469094d5b00665a789edf27e344`
- N `8f9b8bf409e01c9526ce21db324de0243605a6b4258e4e1f1254718460aaaa3f`

Use a fresh private D and that JDK. Build C and N from clones of the revision
with the edit applied, by running each clone's script with `--working-tree`.
The C patch, raw samples, logs and JFR stay private.

```sh
swiftc scripts/benchmarks/baseline_thermal.swift -o "$D/thermal"
python3 scripts/benchmarks/prepare_baseline_build.py a623cc587ac9 "$D/A" --java "$JAVA_HOME/bin/java" --maven "$PWD/mvnw"
(cd "$D/srcN" && python3 scripts/benchmarks/prepare_baseline_build.py a623cc587ac9 "$D/N" --working-tree --java "$JAVA_HOME/bin/java" --maven "$PWD/mvnw")
caffeinate -di python3 scripts/benchmarks/run_baseline_pairs.py benchmarks/policies/9-4-tracking-ablation.json "$D/pairs" --a "$D/A" --b "$D/N" --java "$JAVA_HOME/bin/java" --thermal "$D/thermal"
caffeinate -di python3 scripts/benchmarks/summarize_baseline_pairs.py "$D/pairs"
```

Steps 1–3 start `BaselineBenchmark` as in the
[sampler profile](PRECISE_SAMPLER_PROFILE.md#reproduction), with the sizes,
warmups and samples above. Step 1 ran all three fixtures in each 480×270 process.
Recordings add:

```sh
-XX:+UnlockDiagnosticVMOptions -XX:+DebugNonSafepoints
-XX:StartFlightRecording=settings=profile,filename=FILE,jdk.ExecutionSample#period=2ms
```

All 142 process boundaries, 22 in steps 1–3 and 120 in the campaign, showed AC
power and nominal thermal pressure. The command-scoped sleep assertions were
held during the runs and gone afterwards.

## Baseline

Median ms of the measured samples. Cold AA is the first sequence of the
fixture in its process.

| Run | Cold AA | AA | First AA tile | Base ARGB | Operation | GC |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| 480×270, process 1 | 582.73 | 411.17 | 12.14 | 149.07 | 560.14 | 5 |
| 480×270, process 2 | 632.31 | 420.25 | 12.51 | 149.82 | 570.63 | 5 |
| 480×270, process 3 | 609.70 | 415.84 | 12.44 | 148.71 | 564.12 | 5 |
| 1512×982 | 3738.96 | 3451.86 | 4.07 | 1665.20 | 5127.71 | 40 |

Across the three processes deep-glitch returned its base frame in 149.63–150.51 ms
and deep-bla in 12.08–12.51 ms. Every frame was complete, with one sample hash
and one ARGB hash per fixture and size.

## Work counters

Counts per sequence. Both 480×270 processes gave identical totals.

| Scope | Calls | Iterations | Mean per call | Tracked iterations |
| --- | ---: | ---: | ---: | ---: |
| AA 480×270 | 301,556 | 545,972,445 | 1,811 | 54,283,882 (9.9%) |
| Base 480×270 | 129,600 | 231,142,518 | 1,784 | 23,272,837 (10.1%) |
| AA 1512×982 | 2,627,464 | 4,803,415,981 | 1,828 | 475,340,920 (9.9%) |
| Base 1512×982 | 1,484,784 | 2,652,058,513 | 1,786 | 268,115,857 (10.1%) |

The bound stops being informative after about 180 iterations and is not
computed for the remaining 90%. No tracked iteration came near enough to the
escape radius to need it. There were no recovery calls and no unreliable
results. One C process beyond the protocol ran deep-bla. It never entered
`perturbScalar`, which confirms the fixture as a negative control.

## Attribution

Share of AA execution samples per recording, including startup, cold and warmup
sequences. The protocol did not list the source lines of each group. They were
fixed in the parser before its first run.

| Group (source lines) | 1 | 2 | 3 |
| --- | ---: | ---: | ---: |
| Recurrence and new state (618–619, 628–640) | 43.2% | 44.1% | 41.5% |
| Finite, escape, rebase and glitch tests (610, 615, 641–644, 664, 672–681 except 677) | 27.5% | 28.5% | 32.1% |
| Error tracking and near-radius test (620–626, 645–663, 677) | 14.3% | 11.0% | 11.5% |
| Cancellation (611–614, 665, 684) | 6.1% | 7.0% | 6.4% |
| Other `perturbScalar` lines | 0.1% | 0.1% | 0.1% |
| Sampler outside `perturbScalar` | 8.7% | 9.3% | 8.5% |
| AA samples | 5,625 | 5,613 | 5,522 |

With `DebugNonSafepoints` the samples spread across the loop instead of
collapsing onto the cancellation callback. Line shares remain approximate. Line
635, an integer increment, holds 17.6–19.4% of AA samples, so the
cost of neighboring floating-point work lands on it.

## Ablation

Thirty process pairs, five matched samples each, all fingerprints equal.

| Fixture | Metric | A ms | N ms | Saved ms | N/A | 95% interval |
| --- | --- | ---: | ---: | ---: | ---: | ---: |
| deep-glitch-aa | aa_ms | 418.43 | 406.01 | 12.60 | 0.9701 | 0.9667–0.9731 |
| deep-glitch-aa | operation_ms | 567.70 | 550.75 | 17.12 | 0.9698 | 0.9676–0.9729 |
| deep-glitch-aa | first_aa_tile_ms | 12.59 | 12.38 | 0.26 | 0.9792 | 0.9621–0.9955 |
| deep-glitch | returned_argb_ms | 150.37 | 146.20 | 4.17 | 0.9723 | 0.9672–0.9751 |
| deep-bla | returned_argb_ms | 12.16 | 12.13 | 0.00 | 0.9999 | 0.9748–1.0207 |

The deep-bla interval meets the validity limit. The analyzer reports `fail`
for the 0.90 target. Equal fingerprints show only that N changed no decision
on these frames.

## Decision

**Close error tracking as a target on this fixture.** Removing it from primary
calls saves 3.0% of AA time, and the whole interval is above 0.95. Any design
that keeps the near-radius decisions also has to pay for them, so it is not
expected to reach even the 5% local target. The ablation is an estimate, not
a strict bound, because the two builds compile to different machine code.

**Do not select the recurrence under this rule.** Its lines hold 41.5–44.1% of
AA samples, below the required half in all three recordings. Given the line
skew, this does not show that the recurrence is cheap.

Keep the current implementation. About 90% of AA samples are inside
`perturbScalar`, spread over recurrence, tests and polling, so no single part
measured here justifies an isolated change. The remaining idea is to
raise throughput of the whole loop. Section 9.3 already lists interleaved
independent scalar orbits. Screen that next with deep-glitch-aa included, a
fresh baseline and its own gate. Its benefit here is unmeasured.

The timing and JFR results cover 480×270 on one machine. Work per sample at
1512×982 is nearly identical, but the ablation was not repeated there. JavaFX
publication, sustained memory and other platforms were not measured.
