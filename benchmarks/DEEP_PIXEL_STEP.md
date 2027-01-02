# Mandelbrot pixel-step conversion (9.4)

## Hypothesis and gate

The [navigation JFR profile](DEEP_AA_COORDINATES.md#navigation-allocation-profile)
attributed 5.867 of 50.966 GB of sampled weight on A to
`CoordinateDeltas.losesPixelResolution`. The grid steps are constant while
the deltas change. Can converting the steps once speed up deep antialiasing?

The [predeclared headless policy](policies/9-4-pixel-step.json) uses
[local v2 criteria](BASELINE_PAIRS_BENCHMARK.md#optimization-acceptance-criteria).
B replaces two decimal references with two doubles in each of the existing
sampler and reference pool objects. It adds no cache, retained dataset,
dependency, shared state or numerical path.

- Require an upper 95% paired B/A bound at most 0.95 and a median paired
  saving of at least 8 ms for deep-glitch-aa AA.
- Protect first AA tile, total operation, base first new region, returned
  ARGB and deep cancellation tail. All can execute the modified backend.
  Each upper bound must be at most max(1.05, 1 + 1 ms / median A).
  Regular Julia AA uses the direct backend and bypasses this code.
  Only a confirmed regression there blocks acceptance.
- Require matching completed sample and ARGB fingerprints. Advance only
  a headless pass to the [1512×982 JavaFX gate](policies/9-4-deep-aa-v2-fx.json).

## Builds and reproduction

A is main at `58d47c94a79f80a062bf3cb0e61f0815f7c2d728`.
B has worktree suffix `43fa2bc323b0b5b8`. Frozen build identities:

- A `0af3f6c98c236984257683a29b97fb6999efa7ea7fded9d8d0b3d74190c7a6ef`
- B `97cee66a0953095f094b2d4880dca0e8d67a6a9d6cd0a535299e091496d02cc5`

Only `MandelbrotPerturbationRenderBackend` differs in the frozen sources.
For base rendering B converts each grid step with `doubleValue()` before
creating coordinate deltas and passes both values to the reference pool.
For precise sampling it reuses the two conversions from the BLA bounds.
Primary and recovery checks take those doubles directly. Exact coordinate
subtraction, zero and underflow handling, the strict 16 ULP comparison and
decimal recovery lattice are unchanged. The focused suite passed 79 tests
on B, including high-precision frame and subpixel comparisons, scalar BLA
controls, recovery order, cancellation and AA.

The fresh A screen at 480×270 recorded 428.84, 428.26 and 422.42 ms for
warm deep-glitch-aa AA. These three observations are excluded from the pairs.
The paired run uses Apple M3 Pro, 12 logical CPUs, macOS 27.2.1, Microsoft
OpenJDK 25.0.4 (patch 1, build 1), JavaFX 26.0.2 and LWJGL 3.4.2 dependencies, CPU only,
11 workers per pool and a 4 GiB heap. No JFR or NMT in timing processes.

Use fresh directories under D and the same JDK throughout. Prepare B with
the experimental source applied. Exact binary replay needs the private
snapshots. The patch, process logs and raw samples remain private.

```sh
swiftc scripts/benchmarks/baseline_thermal.swift -o "$D/thermal"
python3 scripts/benchmarks/prepare_baseline_build.py 58d47c9 "$D/A" --java "$JAVA_HOME/bin/java" --maven "$PWD/mvnw"
python3 scripts/benchmarks/prepare_baseline_build.py 58d47c9 "$D/B" --working-tree --java "$JAVA_HOME/bin/java" --maven "$PWD/mvnw"
caffeinate -di python3 scripts/benchmarks/run_baseline_pairs.py benchmarks/policies/9-4-pixel-step.json "$D/pairs" --a "$D/A" --b "$D/B" --java "$JAVA_HOME/bin/java" --thermal "$D/thermal"
caffeinate -di python3 scripts/benchmarks/summarize_baseline_pairs.py "$D/pairs"
```

## Decision

**Reject.** The median paired AA saving of 8.88 ms clears 8 ms. The
relative saving was 2.11% (95% interval 1.49–3.32%), entirely below 5%.
All six controls passed. Full operation saved 7.92 ms on paired medians.
The experimental change was removed. No JavaFX confirmation, sustained
memory trial or GPU measurement followed this failed headless gate.

Thirty alternating AB/BA process pairs each contributed five matched
samples after one fixture-cold sequence and three warmups per JVM.
Strict coverage and completed sample/ARGB fingerprint checks passed.
A and B are separate medians in ms. Savings and ratios use the 150 paired
observations per metric. Intervals use 5,000 hierarchical bootstrap draws
over process pairs and then matched samples.

| Fixture | Metric | A | B | Saved ms | B/A | 95% interval | Limit | Verdict |
| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: | --- |
| cancel-deep | cancel_tail_ms | 0.0951 | 0.0906 | 0.0054 | 0.9487 | 0.8804–1.0291 | 11.5147 | pass |
| deep-glitch | first_new_region_ms | 1.5263 | 1.4153 | 0.0919 | 0.9389 | 0.9260–0.9502 | 1.6552 | pass |
| deep-glitch | returned_argb_ms | 154.4096 | 153.9243 | 0.0654 | 0.9996 | 0.9877–1.0119 | 1.0500 | pass |
| deep-glitch-aa | aa_ms | 428.8246 | 417.6019 | 8.8755 | 0.9789 | 0.9668–0.9851 | 0.9500 | fail |
| deep-glitch-aa | first_aa_tile_ms | 13.0376 | 12.6876 | 0.1295 | 0.9893 | 0.9399–1.0321 | 1.0767 | pass |
| deep-glitch-aa | operation_ms | 581.0778 | 571.8126 | 7.9234 | 0.9862 | 0.9749–0.9949 | 1.0500 | pass |
| julia-aa-regular | operation_ms | 21.8110 | 21.9766 | -0.0777 | 1.0034 | 0.9790–1.0348 | 1.0500 | pass |

Fixture-cold AA medians were 530.12 and 509.72 ms. Peak process RSS was
456 and 377 MB. GC time summed across all recorded rows was 1,681 and
1,523 ms. These observations cannot establish sustained memory savings.
All 120 endpoint probes recorded AC power and nominal thermal pressure.
The campaign and analysis ran under command-scoped `caffeinate -di`.
Both assertions were observed during execution and gone after exit.
