# Alternating build comparisons for roadmap 9.1

> Publication: use a new output directory for fresh runs. Keep raw logs/diagnostics private; publish only reviewed summaries and necessary sanitized evidence. See [evidence provenance](../docs/development/PUBLICATION.md).

The paired runner compares frozen builds through the existing
[headless](BASELINE_BENCHMARK.md) or [JavaFX publication](BASELINE_FX_BENCHMARK.md)
driver. It records individual matching samples, including their process pair and
launch order. Allocation/JFR and [sustained memory diagnostics](BASELINE_MEMORY_BENCHMARK.md)
remain separate runs. See [the A/A calibration](BASELINE_PAIRS_VALIDATION.md).

## Optimization acceptance criteria

Set by the owner on 2027-01-01 for CPU optimization candidates. Declare them in
a `9.1-pairs-v2` policy with `purpose: candidate` before the first process.

| Criterion | `local` optimization | `complex` optimization |
| --- | --- | --- |
| Target speedup | Upper 95% B/A bound <= 0.95 and median paired saving >= 8 ms | Upper 95% B/A bound <= 0.90 |
| Control regression | Upper 95% B/A bound <= max(1.05, 1 + 1 ms / control median) | Same |
| Control outside the changed code path | Only a confirmed `fail` blocks | `fail` and `inconclusive` block |
| Fresh process pairs | At least 30 | At least 30 |
| Sample and ARGB accuracy | Required | Required |

- **Class.** A change is `local` only if it adds no dependency, shared state,
  retained memory or numerical path. Everything else is `complex`. Set
  `optimization_class` before timing and justify it in the report.
- **Affected controls.** Every control declares `affected`. Use `false` only if
  the changed code cannot run in that measurement, and name the code path in
  the report. First-publication and completion controls of the target workload
  are affected.
- **Absolute limits.** 8 ms is about one 120 Hz frame. The 1 ms control floor is
  the one in [timing gate v2](TIMING_GATE_V2.md). Above a 20 ms control median
  the 5% limit applies.
- **Allocation.** Fewer allocated bytes alone do not accept a candidate. Sampled
  JFR weights are attribution, not a measurement of the reduction.

```json
{
  "version": "9.1-pairs-v2",
  "purpose": "candidate",
  "optimization_class": "local",
  "runner": "headless",
  "sizes": "480x270",
  "fixtures": "deep-glitch-aa,cancel-deep",
  "process_pairs": 30,
  "samples": 5,
  "warmups": 3,
  "timeout_seconds": 1800,
  "metrics": [
    {"fixture": "deep-glitch-aa", "step": "render", "metric": "aa_ms", "role": "target", "max_ratio": 0.95},
    {"fixture": "deep-glitch-aa", "step": "render", "metric": "first_aa_tile_ms", "role": "control", "max_ratio": 1.05, "affected": true},
    {"fixture": "cancel-deep", "step": "cancel", "metric": "cancel_tail_ms", "role": "control", "max_ratio": 1.05, "affected": false}
  ]
}
```

### Switched candidates and cold controls

Two optional fields serve a candidate that ships disabled. The criteria above still
apply, with one exception: the allowance for the cold first AA tile.

- `jvm_options` enables the candidate's own switch on B. The only accepted value is
  `{"A": [], "B": ["-Dfractal.aa.interleaved=true"]}`. The validator rejects any
  launch that differs from the declaration. The [9.3 candidate](DEEP_INTERLEAVED_AA.md)
  that used it was removed. It stays accepted so its policies can be validated. A new
  candidate has to add its own switch to `CANDIDATE_OPTION`.
- `"phase": "cold_fixture"` makes a control compare the one cold sequence of each
  process instead of the measured samples. List the fixture first in matrix
  order if the process itself must be cold. `pairs.csv` and `analysis.json` then
  name the phase. The control criterion applies unchanged.
- **Exception:** a cold `first_aa_tile_ms` control may replace the 1 ms floor with an
  `allowance_ms` of at most 25 ms, so its limit becomes
  max(1.05, 1 + allowance / control median). Justify the allowance before timing. The
  validator rejects `allowance_ms` on every other metric and on measured samples.

The earlier rule required the whole interval below 0.90 and every control
within 5%, usually from six process pairs. Resampling one such headless campaign
on the M3 Pro estimated that identical builds met the 5% limit in only 12% of
draws for a 0.09 ms cancellation tail and 15% for a 13 ms first AA tile. A true
10% gain met the target in about 2% of draws. These are planning estimates from
six pairs, not a calibration.

The criteria apply to new campaigns only. Recorded decisions stand, and a
rejected candidate needs fresh pairs under a new policy. `9.1-pairs-v1` keeps
its limits for replaying recorded campaigns and for `calibration`,
`configuration` and `non_inferiority`. Do not declare a new optimization
candidate under it. GPU, input-latency and memory gates keep their own limits.

## Freeze inputs before measurement

Build two explicit, locally available Git revisions with the same JDK. The
preparation script archives committed source without changing the checkout,
builds offline, and copies compiled classes and ordered dependencies into new
self-contained directories. Uncommitted changes are excluded.

```shell
python3 scripts/benchmarks/prepare_baseline_build.py BASE_COMMIT /tmp/fractallens-build-a \
  --java /opt/homebrew/opt/openjdk/bin/java
python3 scripts/benchmarks/prepare_baseline_build.py CANDIDATE_COMMIT /tmp/fractallens-build-b \
  --java /opt/homebrew/opt/openjdk/bin/java
```

`build.json` records the resolved revision, source/compiled/dependency hashes,
JDK executable hash and version, and build command. Dependencies preserve their
classpath order. The launcher verifies compiled files before and after the
campaign and rejects changes to the fixture/benchmark driver or dependencies
between builds. The snapshots must remain available to repeat the exact binary
run; result directories contain their manifests, not copies of the binaries.

Copy a policy from `benchmarks/policies/` to a new file and review it **before**
launching. Set `purpose` to `candidate` for different builds or `calibration` for
the same compiled build on both sides. `configuration` runs one compiled build
under two declared JavaFX settings; see the [Prism pipeline comparison](PRISM_PIPELINE_BENCHMARK.md).
Declare selected fixtures, render sizes,
modes, warmups, samples, process pairs, timeout and every target/control metric.
New optimization candidates follow the
[acceptance criteria](#optimization-acceptance-criteria). In a `9.1-pairs-v1` policy
targets require at least a 10% improvement (B/A <= 0.90); controls allow at most
5% regression (B/A <= 1.05), following the proposed CPU criteria in
[the optimization analysis](CPU_GPU_OPTIMIZATION_ANALYSIS.md). `non_inferiority` compares
two different builds on control metrics only, for a correctness change that
claims no speedup; it may not declare targets, and its controls keep the same
limit. Stricter limits
are allowed. A result is scoped to
these declared cases; it cannot establish a whole-matrix or whole-app benefit.

## Execute without competing work

```shell
swiftc scripts/benchmarks/baseline_thermal.swift -o /tmp/fractallens-baseline-thermal
PYTHONDONTWRITEBYTECODE=1 python3 scripts/benchmarks/run_baseline_pairs.py POLICY.json NEW_OUTPUT \
  --a /tmp/fractallens-build-a --b /tmp/fractallens-build-b \
  --java /opt/homebrew/opt/openjdk/bin/java \
  --thermal /tmp/fractallens-baseline-thermal
PYTHONDONTWRITEBYTECODE=1 python3 scripts/benchmarks/summarize_baseline_pairs.py NEW_OUTPUT
```

The calibration policies use three fresh process pairs and ten measured
sequences per build per process. The original bounded-mask candidate policies
use six process pairs and five measured sequences; the final P0.3 policies use
30 process pairs and one measured sequence. All use three warmups and one
additional cold sequence. Launch order starts AB, BA, AB and continues
alternating. Sample 0 of A pairs with sample 0 of B within the same process
pair, fixture, step, dimensions and mode.
These are blocks of JVM runs, not a new JVM for each sample. With an odd number
of process pairs the two launch orders are not equally represented; the report
preserves order and per-process statistics to expose drift.

The launcher strips injected Java/Maven option variables, fixes the heap at
4 GiB, disables AA/scheduling instrumentation, GPU dispatch and native-memory
tracking, and launches Java directly after building. Selected-JDK and fixture
preflights run before timing. JavaFX requires graphical-session access; its log
records the selected Prism pipeline. Each JavaFX JVM uses a fresh native cache
inside its output directory. The cache files are ignored by that directory's
`.gitignore`; the launch record preserves the path.

A parent POSIX record lock holds the default Java benchmark lock for the entire
campaign. Children use a private temporary directory for their own lock. Other
baseline drivers using the same default temporary directory cannot interleave;
external tools or a deliberately different temporary directory bypass this
coordination. Avoid concurrent builds, tests, profilers and timing suites.

Raw heap/GC observations remain in each driver's CSV. Per-child resource usage
records peak RSS and CPU time. macOS power-source and thermal-pressure readings
are taken only before/after each JVM, so they do not establish the thermal state
throughout the run. A missing thermal helper is reported as unavailable. Physical
temperature, energy and scanout are unmeasured.

## Validation and interpretation

All cold, warmup and measured rows must be present exactly once. The validator
checks the frozen policy hash, AB/BA launch order, successful JVM exits, matching
runtime/heap/workload/dispatch, valid timings and stable non-cancelled sample/ARGB
fingerprints. JavaFX additionally requires its existing exact-control validator
and `SUCCESS` marker. Partial cancelled-frame fingerprints are intentionally
excluded; cancellation trigger/tail measurements must exist.

`CAMPAIGN_COMPLETE` means structural validation succeeded. `pairs.csv` preserves
all declared pairs; `analysis.json` records medians, descriptive p95 values,
median matched B/A ratios, per-process ratios and a seeded hierarchical bootstrap
interval (5,000 resamples, process pairs first and then samples within them).
Uncertainty resolution depends on the number of process clusters; 30 samples
do not establish a stable p95 guarantee. Inspect process/order effects and use
a new, larger predeclared campaign when necessary, preserving earlier results.

For candidates a timing metric passes only when the upper interval bound is
within its limit, fails when the lower bound exceeds it, and is otherwise
inconclusive. Every declared group must pass for an aggregate timing pass. A
`9.1-pairs-v2` local target also fails when its median paired saving is below
8 ms, and its inconclusive unaffected controls do not block. They are listed in
`non_blocking_inconclusive`. `effective_max_ratio` records the limit applied.
Calibration always reports `calibration_only`, even if random differences look
like an improvement. Neither verdict automatically promotes production code.

Fingerprints supplement, but do not replace, exact sample-by-sample numerical
and lifecycle regression tests. Headless `returned_argb_ms` ends at returned
pixels; JavaFX publication ends at PixelBuffer publication. Neither measures a
physical gesture reaching the display. Headless cancellation is triggered after
a completed backend region, so planning cancellation needs its separate probe.
The process/lock launcher currently requires POSIX; this calibration is macOS
evidence and does not replace Windows validation of production changes.
An actual ValidityMask change must retain those correctness checks and obtain
scope-matched input/publication and memory/thermal evidence before acceptance.

Outputs and summaries refuse existing destinations. Keep raw failures; start a
fresh campaign rather than deleting an unfavorable sample or modifying policy
after measurement.
