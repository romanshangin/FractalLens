# Interleaved deep antialiasing candidate (9.3)

## Question

The [orbit screen](DEEP_INTERLEAVED_ORBIT_SCREEN.md#decision) justified a
production candidate that advances 4 independent perturbation orbits in one loop.
Does it make the complete deep AA pass at least 10% faster without delaying
the first tile, the base pass or cancellation?

**Result: inconclusive, removed.** Deep AA took 0.73–0.74 of the control, but the
cold first tile at 480×270 missed its declared limit. See the
[decision](#decision).

## Protocol

Declared after the 9.1 refresh and before the first timing of the candidate,
including smoke runs.

### Scope

The candidate samples the deep AA pass only, behind
`-Dfractal.aa.interleaved=true`, which is off by default. The base pass and direct
double are unchanged. BLA tables, scaled deltas and recovery stay on the scalar
path. The change is `complex`: it adds a second loop over the same numerical rules.

### Builds

A is unmodified main. B is the candidate source. The pair runner passes the
property to B only and the validator rejects any other difference in the launch
options. The same B without the property is compared with A in a separate
campaign, because the scalar loop now shares its rules with the lanes.

### Steps

1. Refresh [9.1](BASELINE_BENCHMARK.md) with A: three processes at 480×270 (three
   warmups, five samples) and one at 1512×982 (one warmup, three samples).
2. Prove sample, pixel, cache, cancellation and publication equality with tests.
3. [Main gate](policies/9-3-interleaved-aa.json): 30 process pairs at 480×270,
   three warmups, five samples. deep-glitch-aa is the first fixture of every
   process, so its first sequence is cold.
4. [Large gate](policies/9-3-interleaved-aa-large.json): 30 process pairs at
   1512×982, one warmup, one sample.
5. [Disabled gate](policies/9-3-interleaved-aa-off.json): 30 process pairs of A and B
   without the property.

Smoke runs may change the candidate, are listed below, and cannot relax a policy or
a limit.

### Limits

All intervals are 95% hierarchical bootstrap intervals of the paired B/A ratio.

| Check | Limit for the upper bound |
| --- | --- |
| Target: full deep-glitch-aa `aa_ms`, both sizes | 0.90 |
| Warm controls: operation, first AA tile, base ARGB, first base region, deep-bla base, deep cancellation tail | max(1.05, 1 + 1 ms / control median) |
| Cold complete AA pass, cold base ARGB | 1.05 |
| Cold first AA tile | 1 + 25 ms / control median |
| Disabled property: AA, AA operation, deep-glitch base, regular Julia AA | 1.05 |

**Cold first tile.** The screen delayed it by about 56 ms, so it needs its own limit.
25 ms is three 120 Hz frames and about 11% of the refreshed cold baseline of 222 ms.
An allowance above 5% is acceptable here for three reasons. It happens once per
process, it delays a refinement of a base frame that is already visible, and the
cold complete pass has to stay within 5%. It is less than half of the delay in the
screen, so it does not accept the known regression. Each process gives one cold
observation, hence 30 pairs per size.

**Decision.** The headless gate passes only if the tests pass, all fingerprints
match and steps 3–5 report `pass`. In step 5 an inconclusive regular Julia AA does
not block, because its sampling code is unchanged. Any `fail` or other
`inconclusive` removes the production code and the property. A pass keeps the
property off until the JavaFX confirmation.

**Validity.** AC power and nominal thermal pressure around every process, sleep
assertions held for the whole campaign, no concurrent builds or tests.

**Changes after the declaration.** The cold base ARGB control was added after smoke
runs and before the campaigns, because smoke exposed a regression that the policy
did not cover. It only tightens the gate. The first version allowed three smoke
processes per variant. Cold starts needed four to eight, so that bound was not kept.

## Candidate

- One resumable scalar loop replaced `perturbScalar`. It ran the tracked start of every
  orbit, the orbits left at the end of a tile, recovery and the base pass.
- The lane loop called the same recurrence helpers and settled ended orbits with one
  shared decision routine. The scalar loop spelled out its three comparisons, so
  only those existed twice.
- The AA pass collected the candidates of a tile, sampled them with one call and then
  filled the cache batch in raster order. Commit and publication were unchanged.
- One worker used the lanes until they had run 4,194,304 steps. The others stayed
  on the scalar path until then.

### Smoke runs

All at 480×270. Cold values are medians of 6–8 cold-only processes, except the first row
with 3.

| Version | Cold base, ms (control) | Cold first AA tile, ms (control) | Finding |
| --- | ---: | ---: | --- |
| Separate tracked and untracked loops | 467 (384) | 300 (239) | Base pass slower even with the property off |
| One loop with a hand-over flag | 428 (386) | 309 (223) | Starting AA discarded the compiled scalar loop |
| Hand-over through a limit | 433 (393) | 323 (245) | Helpers for comparisons slow the JIT warm-up |
| Comparisons spelled out | 390 (393) | 345 (245) | Base pass level, lanes still late |
| One worker warms the lanes up, magnitude helper kept | 394 (389) | 254 (239) | Close to the final version |

The measured version combined the last two rows.

## Environment and reproduction

Measured 2027-01-02 on Apple M3 Pro, 12 logical CPUs, macOS 27.2.1 arm64, Microsoft
OpenJDK 25.0.4 (patch 1, build 1, LTS), CPU only, 11 workers, 4 GiB heap. Frozen identities:

- A, main at `e214f06a22403778dd675f50f6da707421f2bae3`:
  `7d5769bb7441708773cd773bf544f274626b9e8770fd8632483bea2479045708`
- B, source suffix `10d4e3e26f7ee5a2`:
  `9a9fcc21de8848d4a845329d7bb1d1953057a5c25bafac47056dad838eb635a7`

The patch, raw samples and logs stay private, so an exact replay needs the private
snapshots. With both builds in a fresh private D:

```sh
swiftc scripts/benchmarks/baseline_thermal.swift -o "$D/thermal"
python3 scripts/benchmarks/prepare_baseline_build.py e214f06 "$D/A" --java "$JAVA_HOME/bin/java" --maven "$PWD/mvnw"
caffeinate -di python3 scripts/benchmarks/run_baseline_pairs.py benchmarks/policies/9-3-interleaved-aa.json "$D/pairs" --a "$D/A" --b "$D/B" --java "$JAVA_HOME/bin/java" --thermal "$D/thermal"
caffeinate -di python3 scripts/benchmarks/summarize_baseline_pairs.py "$D/pairs"
```

Repeat the last two commands with the large policy. All 240 process boundaries
showed AC power and nominal thermal pressure, and the sleep assertions of the
campaign were gone afterwards. No build or test ran during the campaigns. Ordinary
desktop applications stayed open.

## Baseline

Median ms of the measured samples of A. Cold columns are the first sequence.

| Run | Cold base ARGB | Cold first AA tile | Cold AA | Base ARGB | First AA tile | AA | Operation |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 480×270, process 1 | 380.00 | 221.72 | 678.51 | 148.85 | 12.29 | 414.08 | 564.26 |
| 480×270, process 2 | 380.89 | 208.17 | 629.50 | 150.95 | 12.40 | 413.10 | 564.07 |
| 480×270, process 3 | 386.94 | 228.67 | 671.85 | 149.79 | 13.03 | 417.31 | 567.21 |
| 1512×982 | 1916.61 | 205.14 | 3830.91 | 1705.57 | 4.51 | 3502.06 | 5210.63 |

deep-bla returned its base frame in 11.90–12.53 ms. The deep cancellation tail was
0.10–0.12 ms.

## Correctness

The focused suites passed 181 tests on B. They compared orbits by reliability,
iterations, rebases, escape flag and the raw bits of `z`, for caps from 1 to 2488,
uncertain escapes, glitches and a shortened reference. Tile samples matched
point-by-point sampling with recovery references, a BLA table and scaled deltas.
Service tests found equal published tiles, cached samples and work counts with the
property on and off, reuse of cached pixels after a cancelled pass, and no
publication after a cancellation. A cancelled kernel made no further poll. All
campaign fingerprints matched. These tests were removed with the candidate.

## Results

Thirty process pairs per size. Medians in ms, ratio B/A with its 95% interval.

| Size | Metric | A | B | B/A | 95% interval | Limit | Verdict |
| --- | --- | ---: | ---: | ---: | ---: | ---: | --- |
| 480×270 | `aa_ms`, target | 416.48 | 304.51 | **0.731** | 0.727–0.735 | 0.900 | pass |
| 480×270 | AA operation | 566.19 | 455.37 | 0.804 | 0.801–0.807 | 1.050 | pass |
| 480×270 | First AA tile | 12.76 | 10.17 | 0.800 | 0.782–0.817 | 1.078 | pass |
| 480×270 | Base ARGB | 149.67 | 150.44 | 1.006 | 1.001–1.011 | 1.050 | pass |
| 480×270 | First base region | 1.40 | 1.38 | 0.984 | 0.979–0.992 | 1.714 | pass |
| 480×270 | Cold first AA tile | 234.83 | 239.91 | 1.036 | 0.963–1.205 | 1.106 | **inconclusive** |
| 480×270 | Cold AA | 681.89 | 688.42 | 1.013 | 0.981–1.050 | 1.050 | pass |
| 480×270 | Cold base ARGB | 386.82 | 390.64 | 1.008 | 1.001–1.023 | 1.050 | pass |
| 480×270 | deep-bla base ARGB | 11.65 | 11.35 | 0.970 | 0.950–0.990 | 1.086 | pass |
| 480×270 | Deep cancellation tail | 0.12 | 0.12 | 1.018 | 0.952–1.059 | 9.625 | pass |
| 1512×982 | `aa_ms`, target | 3449.16 | 2541.68 | **0.737** | 0.734–0.740 | 0.900 | pass |
| 1512×982 | AA operation | 5127.36 | 4223.53 | 0.825 | 0.822–0.827 | 1.050 | pass |
| 1512×982 | First AA tile | 4.61 | 4.22 | 0.879 | 0.780–0.964 | 1.217 | pass |
| 1512×982 | Base ARGB | 1674.86 | 1680.33 | 1.006 | 1.002–1.008 | 1.050 | pass |
| 1512×982 | First base region | 3.26 | 3.20 | 0.973 | 0.876–1.000 | 1.306 | pass |
| 1512×982 | Cold first AA tile | 125.27 | 131.52 | 1.059 | 0.978–1.103 | 1.200 | pass |
| 1512×982 | Cold AA | 3698.69 | 2916.37 | 0.787 | 0.784–0.795 | 1.050 | pass |
| 1512×982 | Cold base ARGB | 1925.02 | 1951.54 | 1.011 | 1.008–1.018 | 1.050 | pass |

Ungated observations:

- **The cold first tile is noisy.** At 480×270 it ranged over 160–301 ms in A and
  194–317 ms in B. Thirty single observations cannot separate a 10% limit from that.
- **The small cold pass has a slow tail.** Cold AA took 776–1068 ms in 8 of 30 B
  processes. The slowest A process took 728 ms. The median hides this.
- **Memory grew.** Peak process RSS was 873 MB against 462 MB at 480×270 and 988 MB
  against 832 MB at 1512×982. Summed GC time was 2,442 ms against 1,552 ms and 5,894 ms
  against 3,579 ms. The candidate kept all coordinates and samples of a tile at once.

## Decision

**Inconclusive. The production code and the property were removed.** The AA gain is
confirmed at both sizes, but the gate required both sizes to pass, and the cold
first tile at 480×270 did not. No pairs were added and no limit was changed.

Step 5 was stopped during its first process, because its build no longer ships. There is
no paired evidence about the disabled property. JavaFX confirmation did not start.

A new attempt needs a new policy, fresh pairs and these changes:

- Calibrate the cold first tile with identical builds at 480×270 first, and take the
  number of pairs from that spread.
- Explain and remove the slow tail of the small cold AA pass, and gate that tail.
- Bound the coordinates and samples held per tile, and declare a memory limit.

Not measured: JavaFX publication, the AA cancellation tail, sustained memory and
thermal load, other machines and JVMs.
