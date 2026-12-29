# Test suite runtime on the development Mac

**TEST-PERFORMANCE, 2026-12-28 (UTC−6).** One full baseline took 606.6 s. The
JavaFX suite accounted for 500.8 s of it. The first change shortens marker
glides that only prepare a test. It saved a median 24.86 s on 13 test cases.
One full validation with the change took 579.3 s.

Decision: retain. The subset passed its threshold and the full validation found
no regression. The full-run speedup stays unconfirmed because there is only one
run per version.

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

## Outstanding

- Collect at least three comparable full runs per version before stating any
  combined speedup. The baseline and the accepted full validation are the first
  run of each version. The earlier full validation does not count. Keep one sleep
  inhibitor active for each whole run, including the pauses.
- Other hosts are not measured.

The next measured candidate is `JuliaEditorIntegrationFxTest`. Comparing each
decoded frame with every other reference frame took about 12 s of its 41 s in
a separate profiling run. It needs its own paired comparison.
