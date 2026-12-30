# Test suite runtime on the development Mac

**TEST-PERFORMANCE, 2026-12-28 (UTC−6).** One full baseline took 606.6 s. The
JavaFX suite accounted for 500.8 s of it. The first change shortens marker
glides that only prepare a test. It saved a median 24.86 s on 13 test cases.
One full validation with the change took 579.3 s.

Two more full runs per version followed on 2026-12-29. The median full run fell
from 606.6 s to 580.1 s.

Decision: retain. The subset passed its threshold and the full validation found
no regression. The [combined assessment](#combined-assessment) confirms a
speedup of the JavaFX suite and of the total. The other suites show none.

## Environment and method

- Revision `cf7aec9` for the baseline. The candidate changes only
  `JuliaGpuModeFxTest`.
- Apple M3 Pro, 12 cores, 18 GB, macOS 27.2.1 arm64, Oracle JDK 26.0.1,
  JavaFX 26.0.2, Maven Wrapper 3.9.16.
- External power, Low Power Mode off, no thermal warning and an unlocked
  desktop in every 10 s sample taken while a command ran.
- `caffeinate -di` covered every command. In the accepted pairs and the accepted
  full validation one more inhibitor covered the whole campaign, including the
  pauses, as the
  [long-run protocol](../docs/development/LONG_RUNS.md#sleep-inhibition-for-long-runs)
  requires. No sample of that campaign shows a locked session.
- The baseline's pauses of at most 23 s had no inhibitor. The display stayed on
  and the session stayed unlocked throughout the baseline.
- The battery charged from 44% to 62% during the baseline. In the accepted
  campaign it fell from 99% to 85% although external power stayed connected.
- A temporary script outside the repository recorded process lifetimes,
  timestamped Maven output and resident memory about every 0.2 s. It ran for
  both versions. Phase times are therefore accurate to a few tenths of a
  second. Raw logs are private.
- The baseline ran on the unmodified base, so it validates no candidate.
  Results from another power mode, such as the
  [workflow timings](../docs/roadmap/COMPLETED.md#review-workflow-on-macos),
  are not comparable.

## Baseline

One run of each suite in workflow order, without evidence reuse. The total
adds the four commands and leaves out the pauses between them.

| Suite | Command | Build state | Elapsed | Tests | Skipped |
| --- | --- | --- | ---: | ---: | ---: |
| Portable | `./mvnw --batch-mode --no-transfer-progress clean test` | Clean | 46.0 s | 1,596 | 471 |
| JavaFX with AppKit | `scripts/ci/run-fx-tests` | Warm | 500.8 s | 562 | 8 |
| JavaFX fallback | `scripts/ci/run-fx-tests --fallback` | Clean isolated copy | 47.9 s | 128 | 4 |
| GPU smoke | `./mvnw --batch-mode --no-transfer-progress -Pgpu-smoke test` | Warm | 11.9 s | 13 | 0 |
| Total | | | 606.6 s | | |

There were no failures. Most portable skips are opt-in JavaFX, GPU and
benchmark tests. They count as coverage only in the suites that run them.

| Phase | Portable | JavaFX | Fallback | GPU smoke |
| --- | ---: | ---: | ---: | ---: |
| Isolated copy and wrapper setup | – | 0.2 s | 0.4 s | – |
| Maven startup | 1.1 s | 0.9 s | 1.1 s | 0.8 s |
| Java compilation, main and test | 4.0 s | 0.2 s | 4.0 s | 0.2 s |
| AppKit bridge build | 4.7 s | 4.1 s | – | 4.4 s |
| Test JVMs | 1 | 38 | 4 | 1 |
| JVM start to first class | 0.6 s | 12.5 s | 1.4 s | 0.2 s |
| Test classes | 34.8 s | 470.7 s | 39.0 s | 6.0 s |
| Last result to JVM exit | 0.0 s | 11.9 s | 1.3 s | 0.0 s |
| Peak memory of the process tree | 2,183 MiB | 2,516 MiB | 3,317 MiB | 892 MiB |

Time inside JavaFX test classes but outside individual test cases was 6.9 s
over all 38 classes. It includes toolkit startup where a class starts JavaFX
before its tests. Some classes start it inside a test instead. Together with
JVM start and exit, the measured overhead outside test cases was about 31 s.

This does not bound what sharing JVMs could save. Warm-up inside the first
tests of each JVM was not measured separately. Sharing was not tried because
the task requires JavaFX lifecycle isolation.

All classes above 10 s in the portable and JavaFX runs, by Surefire time. The
fallback run repeats `FractalResizeFxTest` (20.9 s) and `MainMenuBarFxTest`
(13.8 s). No GPU smoke class took longer than 3 s.

| Class | Suite | Time | Tests |
| --- | --- | ---: | ---: |
| `JuliaGpuModeFxTest` | JavaFX | 148.6 s | 163 |
| `ComparisonViewsFxTest` | JavaFX | 59.3 s | 53 |
| `JuliaEditorIntegrationFxTest` | JavaFX | 40.7 s | 2 |
| `JuliaExportEstimateFxTest` | JavaFX | 39.8 s | 13 |
| `FractalResizeFxTest` | JavaFX | 23.9 s | 65 |
| `MainMenuBarFxTest` | JavaFX | 23.9 s | 45 |
| `PaletteChangeDuringRenderFxTest` | JavaFX | 20.4 s | 21 |
| `MacModalWindowsFxTest` | JavaFX | 19.7 s | 24 |
| `JuliaDeepZoomRenderBackendTest` | Portable | 11.6 s | 12 |

## Selected cost

Stack samples of `JuliaGpuModeFxTest` showed the test thread waiting for a
clicked map marker to reach its target. The marker slows down near the
Mandelbrot set's boundary, and several tests cross it only to obtain a settled
point. The candidate selects the existing **Very fast** move speed in these
methods:

- `settledGpuGestureKeepsItsPreviewUntilTheExactFrameReplacesIt`
- `mainViewRenderPreservesTheFilteredMapFrame`
- `mapKeepsDraftAndContinuesOnCpu`
- `ownedMapSurvivesFocusClicksAndPause`

Their assertions do not concern the marker's speed. The default pacing stays covered by
`parameterMapFollowsGpuFramesAndCommitsOneUndoableSceneOnTheExactFrame` and
all five presets by `clickSettlesWithinSnapDistanceAndDragKeepsItsFirstStep`.
Production code is unchanged.

## Paired comparison

Selectors, metric and threshold were fixed before the pairs. The metric is the
Surefire time of the 13 selected cases. Both versions used the same compiled
classes with a temporary property that enabled the change. The property was
removed afterwards. One unmeasured run of each version came first.

```shell
scripts/ci/run-fx-tests JuliaGpuModeFxTest#settledGpuGestureKeepsItsPreviewUntilTheExactFrameReplacesIt+mainViewRenderPreservesTheFilteredMapFrame+mapKeepsDraftAndContinuesOnCpu+ownedMapSurvivesFocusClicksAndPause
```

| Pair | First | Control | Candidate | Saving | Control peak memory | Candidate peak memory |
| ---: | --- | ---: | ---: | ---: | ---: | ---: |
| 1 | Control | 44.76 s | 20.34 s | 24.42 s | 891 MiB | 779 MiB |
| 2 | Candidate | 45.51 s | 20.16 s | 25.35 s | 832 MiB | 835 MiB |
| 3 | Control | 45.49 s | 20.53 s | 24.96 s | 933 MiB | 685 MiB |
| 4 | Candidate | 45.77 s | 20.91 s | 24.86 s | 898 MiB | 685 MiB |
| 5 | Control | 44.92 s | 20.49 s | 24.43 s | 764 MiB | 641 MiB |

The median saving of 24.86 s exceeds the 1.01 s range of the control times.
Savings ranged from 24.42 to 25.35 s. Median peak memory was 891 MiB for the
control and 685 MiB for the candidate. All 13 cases passed in every completed
run.

The campaign was stopped twice by hand. One stop interrupted the control run of
pair 2 before it gave a result, and only that run was repeated. A pause of 61
minutes separates the two runs of pair 3. The session stayed unlocked and
protected from sleep during it. No completed result was dropped.

### Superseded pairs

An earlier campaign of five pairs saved a median 24.55 s with a control range of
1.07 s. The session locked in an unprotected 27 minute pause before its fifth
pair. That leaves four valid pairs, so the campaign was repeated in full and is
not used for the decision.

## Checks on the final change

- The whole class passed in its default order: 163 tests, one skip, 127.3 s.
  Test names and the skipped test match the baseline.
- It also passed in one random method order (seed 20261228) in 123.5 s.
- The 13 cases passed without the AppKit bridge.

These whole-class times are single runs, not a measured class speedup.

## Full validation

One run on the final test code, which is identical to the independently reviewed
version. It used the baseline's commands, order and build states. Nothing was
reused. Afterwards only this report, the benchmark index and the roadmap
changed.

| Suite | Baseline | With the change | Difference | Tests | Skipped | Peak memory, baseline | Peak memory, with the change |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| Portable | 46.0 s | 44.4 s | -1.6 s | 1,596 | 471 | 2,183 MiB | 2,192 MiB |
| JavaFX with AppKit | 500.8 s | 473.5 s | -27.3 s | 562 | 8 | 2,516 MiB | 2,272 MiB |
| JavaFX fallback | 47.9 s | 49.8 s | +1.9 s | 128 | 4 | 3,317 MiB | 3,338 MiB |
| GPU smoke | 11.9 s | 11.6 s | -0.3 s | 13 | 0 | 892 MiB | 855 MiB |
| Total | 606.6 s | 579.3 s | -27.3 s | | | | |

There were no failures. Test and skip counts match the baseline in every suite.
Test names and the skipped tests also match in the portable and JavaFX suites.
For the fallback and GPU smoke suites only the counts were compared. The change
touches no assertion, reference frame, production code or platform condition.

`JuliaGpuModeFxTest` took 123.1 s instead of 148.6 s. Every other JavaFX class
changed by less than 1 s, in both directions. The fallback test classes took
40.5 s instead of 39.0 s. They do not include the changed class, so the
difference is not attributed to the change.

An earlier full validation took 586.4 s and also passed. The session locked in
an unprotected 83 minute pause between its JavaFX and fallback suites, so it is
not accepted as timing evidence.

## Combined assessment

This is the only retained change so far, so it is also the combined change.
Version, order, validity rules and threshold were fixed before the new runs.
A speedup counts as confirmed only if the difference between the medians
exceeds the larger of the two ranges.

- Before: `cf7aec9`. After: `90c8efb`. Under `src/` they differ only in
  `JuliaGpuModeFxTest`, which is identical to the version in the accepted full
  validation.
- Run 1 of each version is the baseline or the accepted full validation from
  2026-12-28. Runs 2 and 3 are new and ran in the order before, after, after,
  before. The earlier 586.4 s validation stays excluded because the session
  locked.
- The new runs used separate detached worktrees. Run 1 used the main checkout.
- Commands, suite order and build states match the baseline. Nothing was
  reused.
- Environment and measuring script are the same as before. All 246 samples of
  the new runs show external power, Low Power Mode off, no thermal warning and
  an unlocked session. One `caffeinate -di` covered the whole campaign
  including pauses and none of its inhibitors remained afterwards. The battery
  charged from 80% to 99%.
- No new run was excluded or repeated.

| Suite | Before, runs 1 / 2 / 3 | After, runs 1 / 2 / 3 | Median before | Median after | Saving | Range before | Range after | Speedup |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | --- |
| Portable | 46.0 / 44.3 / 44.9 s | 44.4 / 44.7 / 45.1 s | 44.9 s | 44.7 s | 0.1 s | 1.7 s | 0.7 s | Unconfirmed |
| JavaFX with AppKit | 500.8 / 498.6 / 503.5 s | 473.5 / 476.6 / 478.7 s | 500.8 s | 476.6 s | 24.2 s | 4.9 s | 5.1 s | Confirmed |
| JavaFX fallback | 47.9 / 48.0 / 47.4 s | 49.8 / 47.4 / 47.5 s | 47.9 s | 47.5 s | 0.4 s | 0.6 s | 2.4 s | Unconfirmed |
| GPU smoke | 11.9 / 11.8 / 11.3 s | 11.6 / 11.3 / 11.4 s | 11.8 s | 11.4 s | 0.4 s | 0.6 s | 0.3 s | Unconfirmed |
| Total | 606.6 / 602.6 / 607.1 s | 579.3 / 580.1 / 582.7 s | 606.6 s | 580.1 s | 26.5 s | 4.5 s | 3.4 s | Confirmed |

Savings and ranges come from unrounded times. The total row uses the total of
each run, not the sum of the suite medians.

`JuliaGpuModeFxTest` fell from a median 148.6 s to 124.8 s. The median of every
other JavaFX class changed by less than 0.6 s.

All 24 suite runs passed with the baseline's test and skip counts. Test names
and skipped tests are identical across all six portable and all six JavaFX
runs, and across the four new GPU smoke runs. For the fallback suite only the
counts were compared.

Peak memory of the process tree, runs 1 / 2 / 3:

| Suite | Before | After |
| --- | ---: | ---: |
| Portable | 2,183 / 2,100 / 2,479 MiB | 2,192 / 2,698 / 2,682 MiB |
| JavaFX with AppKit | 2,516 / 2,442 / 2,214 MiB | 2,272 / 2,757 / 2,622 MiB |
| JavaFX fallback | 3,317 / 2,663 / 2,602 MiB | 3,338 / 2,712 / 2,545 MiB |
| GPU smoke | 892 / 678 / 683 MiB | 855 / 687 / 691 MiB |

The ranges overlap in every suite. The higher portable values after the change
cannot come from it, because that suite skips the changed class. These runs
neither show nor exclude a small difference in JavaFX peak memory. In the
paired runs the candidate used less.

## Parallel JavaFX classes

Measured on 2026-12-29 on the same Mac with the same tools, external power, Low
Power Mode off and no recorded thermal warning. The base is `1a432f2`. Its test
code equals the "after" version above, whose median is the comparison value.

The complete JavaFX suite now has two phases. Every class keeps its own JVM.
Classes that need a focused window, native menus or the clipboard run one at a
time. The 22 classes tagged `parallel-desktop` then run in three JVMs. Methods
tagged `exclusive-desktop` stay in the first phase.

The candidate also stops comparing a decoded video frame with a wrong reference
once their difference is settled. The assertion in `JuliaEditorIntegrationFxTest`
is equivalent. [Paired runs](#wrong-frame-comparison) measure its effect.

```shell
scripts/ci/run-fx-tests --fresh
```

| Run | First phase, Maven | Second phase, Maven | Command, elapsed | Tests | Skipped |
| ---: | ---: | ---: | ---: | ---: | ---: |
| 1 | 107 s | 171 s | 281.0 s | 562 | 8 |
| 2 | 104 s | 164 s | 271.2 s | 562 | 8 |
| 3 | 103 s | 166 s | 272.6 s | 562 | 8 |

The median fell from 476.6 s to 272.6 s, by 204.0 s or 43%. The ranges are 5.1 s
and 9.8 s. All three runs passed, and test and skip counts per class are the
same in each. The total matches the earlier runs. Individual test names were not
compared. `JuliaGpuModeFxTest` alone takes 130 s, so more JVMs would gain little.

Limits of this comparison: the earlier runs were not repeated in alternation with
the new ones. Power and thermal state were checked by hand between runs, not
sampled. Peak memory was not measured. The machine was in normal desktop use.

### Failures before the final version

- With every class in three JVMs, seven tests failed because windows competed for
  focus and the clipboard. This led to the first phase.
- The first complete run with recorded evidence failed one MP4 case of
  `JuliaEditorIntegrationFxTest`. The test waited to see five completed frames.
  A probe showed that the whole export takes about 0.4 s and gives the window
  about two progress updates. A short delay on the JavaFX thread is enough to
  miss them. The failure itself was not reproduced with the probe. The test now
  starts the export and edits or cancels in one JavaFX action, as soon as the
  output is being written. It also passed with 24 busy processes on 12 cores.
- The next run failed three `MacContextMenuFxTest` cases with "Native menu test
  window must have desktop focus". The class runs first and alone, so no other
  test held the focus. It passed when repeated. It needs a desktop where no
  other application takes the focus, as before.

### Wrong-frame comparison

`JuliaEditorIntegrationFxTest` compares every decoded frame with every other
reference frame to detect swapped or repeated ones. The control computes the full
mean error each time. The candidate stops once the error exceeds that of the
correct frame. Both decide the same. A temporary system property selected the
version within one build and was removed afterwards.

Measured on 2026-12-29 under the conditions above, with the
[paired method](#paired-comparison): one unmeasured run per version, then five
pairs in alternating order. The value is the Surefire class time in seconds.

```shell
scripts/ci/run-fx-tests --fresh JuliaEditorIntegrationFxTest -Dfractal.measure.control=<true|false>
```

| Pair | First | Control | Candidate | Saved |
| ---: | --- | ---: | ---: | ---: |
| 1 | Control | 35.19 | 30.15 | 5.04 |
| 2 | Candidate | 35.30 | 30.38 | 4.92 |
| 3 | Control | 35.64 | 30.24 | 5.40 |
| 4 | Candidate | 35.42 | 30.40 | 5.02 |
| 5 | Control | 35.29 | 30.25 | 5.04 |

The median saving is 5.04 s, 14% of the control median of 35.30 s. The control
range is 0.45 s and the candidate range 0.25 s. Every pair favors the candidate.
**Decision:** retain.

Pair 2 replaces an invalid one, whose control run failed after 89.53 s. The
candidate value of that pair was 30.45 s. The replacement ran after the other
pairs, following a rebuild and another unmeasured control run.

The failure is in the application process, which both versions share. After
a cancelled GIF export the main view did not settle on the selected keyframe
within 60 s. The cause is unknown. Another 107 runs of the export scenario, four
to six at a time, did not repeat it. The test now reports the view state when
this wait fails. In one of 61 runs of the preceding editing scenario the process
did not exit in time, after JavaFX failed in `Screen.notifySettingsChanged`
during shutdown. Both are [open](../docs/roadmap/ACCEPTANCE.md#test-cache).

## Outstanding

- [Other hosts](../docs/roadmap/ACCEPTANCE.md#test-performance) are not measured.
- The portable, fallback and GPU smoke suites are unchanged and were not timed
  again.
