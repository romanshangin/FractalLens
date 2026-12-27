# FractalLens development roadmap

Start with the [execution order](#execution-order). Checkboxes record acceptance
within the stated scope. Follow each link for the requirements, dependencies
and evidence before starting work.

## Roadmap documents

| Document | Contents |
| --- | --- |
| [Acceptance](docs/roadmap/ACCEPTANCE.md) | Outstanding checks for implemented features, owner decisions and platform limits |
| [Completed work](docs/roadmap/COMPLETED.md) | Implementation history, accepted checks and supporting measurements |
| [Performance](docs/roadmap/PERFORMANCE.md) | GPU platform gates and CPU/GPU research protocols (8–9) |
| [Backlog](docs/roadmap/BACKLOG.md) | Future fractal families and deferred video formats |

## Target milestone

- [ ] Deliver a stable interactive Mandelbrot/Julia explorer with smooth pan/zoom,
  measured frame reuse, PNG export, documentation, CI, and a packaged runtime.

### Milestone exit criteria

Use these proposed checks to assess readiness. Record the tested build and
link evidence for each result. A local milestone leaves other environments
open. Release CI and packaging apply to the reviewed release candidate.

- [x] **M1 on the development Mac.** All [exploration checks](docs/roadmap/ACCEPTANCE.md#development-mac-checks)
  and [owner decisions](docs/roadmap/ACCEPTANCE.md#owner-decisions) resolved,
  the required [exact frame after GPU motion](docs/roadmap/COMPLETED.md#exact-frame-after-gpu-motion)
  accepted and [local P1.7 checks](docs/roadmap/COMPLETED.md#metal-spaces-acceptance) accepted.
  Live Julia publication latency and interval p95 met the
  [approved limits](docs/roadmap/COMPLETED.md#explore-owner-decisions) at both sizes on
  [CPU and GPU](docs/roadmap/COMPLETED.md#explore-mac-evidence-review).
  [Input-to-captured-frame latency](docs/roadmap/COMPLETED.md#explore-mac-capture)
  is reported separately for each engine and size. Closed on 2026-12-24 from
  this evidence, which spans several builds. No check was repeated.
- [x] **M2 on the development Mac.** All Mac checks for
  [UX-12](docs/roadmap/COMPLETED.md#julia-keyframe-order-on-macos),
  [UX-13](docs/roadmap/COMPLETED.md#julia-segment-timing-on-macos),
  [UX-14](docs/roadmap/COMPLETED.md#julia-drag-recording-on-macos),
  [UX-16](docs/roadmap/COMPLETED.md#julia-export-estimates-on-macos)
  and [editor integration](docs/roadmap/COMPLETED.md#julia-editor-integration-on-macos)
  passed. No mismatched reference frames or overwritten files on cancellation.
- [x] **M3 on the development Mac.** All [comparison stages](#comparison-mode)
  passed within the [recorded limits](benchmarks/COMPARISON_CHECK_RESULTS.md)
  on one display. Closed on 2026-12-24. Latency and memory runs preceded the
  resize fix in `af51144` and were not repeated.
- [ ] **M4.** Record a decision for each [2D family](docs/roadmap/BACKLOG.md#61-additional-2d-fractals).
  Every included family passes its sample, frame, persistence and UI checks.
  Keep deferred families open.
- [ ] **M5.** For each selected [experiment](docs/roadmap/PERFORMANCE.md#9-pursue-cpugpu-optimization-from-the-measured-bottlenecks)
  link the control, candidate, correctness results, measurements and decision.
  Count only retained improvements that pass the linked promotion gates.
  M5 also requires a documented decision with evidence for each
  [test turnaround task](#test-turnaround) (TEST-WORKFLOW, TEST-PERFORMANCE
  and TEST-CACHE). Record acceptance or explain rejection or deferral.
  An unresolved task keeps M5 open.
- [ ] **M6.** Pass the [3D foundation checks](docs/roadmap/BACKLOG.md#62-3d-fractals)
  with CPU reference scenes, camera round trips, cancellation, latency and
  memory results. Track each family and optional backend separately.
- [ ] **Release candidate.** Link pan/zoom and frame reuse measurements,
  a decoded PNG comparison against the reference render, current usage docs,
  passing required CI on all three OSes and packaged launch and initial
  render results per release target. List untested configurations separately.

## Remaining work by function

### Execution order

Direct user tasks take precedence. Otherwise take the first actionable step
in table order. Record blocked checks and pending owner decisions separately,
leave their boxes open and continue with independent work. Reuse automated results only under the
[project evidence rules](docs/development/TASK_ORCHESTRATOR.md).

Milestones group outcomes. Table order sets priority across milestones.
M1 stabilizes existing features on the development Mac. M2 covers the Julia
animation editor, M3 comparison, M4 additional 2D families, M5 measured
performance improvements and M6 the 3D foundation. Hardware checks run in
parallel when equipment becomes available.

| ID | Milestone | Priority | Status | Depends on | Next action |
| --- | --- | --- | --- | --- | --- |
| TEST-WORKFLOW | M5 | High | Planned | - | [Review cycle](#test-workflow) — run focused checks before review and require full validation after CLEAN. |
| TEST-PERFORMANCE | M5 | High | Planned | - | [Suite runtime](#test-performance) — measure end-to-end costs and test one optimization at a time. |
| TEST-CACHE | M5 | High | Planned | TEST-WORKFLOW, TEST-PERFORMANCE | [Evidence reuse](#test-cache) — assess remaining duplicate runs before changing cache rules. |
| MAGNET-I-MAC | M4 | Later | Implemented | - | [Magnet Type I](docs/roadmap/ACCEPTANCE.md#magnet-type-i) — check the CPU preset on the development Mac. |
| FRACTALS-2D | M4 | Later | In progress | - | [2D families](docs/roadmap/BACKLOG.md#61-additional-2d-fractals) — evaluate Lyapunov, IFS and L-systems separately. |
| PERF | M5 | Later | Planned | - | [Performance](docs/roadmap/PERFORMANCE.md#9-pursue-cpugpu-optimization-from-the-measured-bottlenecks) — identify a bottleneck and refresh the baseline. |
| FRACTALS-3D | M6 | Later | Planned | - | [3D families](docs/roadmap/BACKLOG.md#62-3d-fractals) — define the camera and rendering contract before Mandelbulb or Mandelbox. |

**Reading the queue.** Planned work is ready to start once its prerequisites
are met. In progress means development has started. Implemented means the
feature still needs acceptance. Skip Blocked work until its linked blocker
clears. Deferred proposals belong in the backlog and Completed work in the
history. A dash means no outstanding queue dependency. Follow the linked
criteria for technical gates and platform exceptions.

**Selecting acceptance work.** Queue rows schedule development Mac checks.
Skip individual checks that need unavailable equipment or owner input.
Continue with the next runnable check, even within the same row.
Record owner decisions separately from measurements. When a Mac row passes,
retire it and remove its queue dependency in the same change. Keep the [platform checks](docs/roadmap/ACCEPTANCE.md)
for other hosts open and apply their prerequisites locally, including
UX-11 before UX-12 and UX-10 through UX-16 before integration.

**Hardware and release checks.** Run when the required environment or candidate
is available. Track P1.7 installation, minimum OS, displays and other hosts,
[P2.7 Windows/Linux persistence](docs/roadmap/ACCEPTANCE.md#render-persistence) (accepted on macOS), cross-platform UI checks
and [GPU hardware checks (8.7–8.8)](docs/roadmap/PERFORMANCE.md#8-gpu-residency-and-platform-acceptance) independently. For
[Julia video acceptance](docs/roadmap/ACCEPTANCE.md#julia-video-acceptance), verify GIF-only export on
Windows and Linux and compare Fast GPU draft output on additional devices.
Track [comparison on mixed-scale displays and other hosts](docs/roadmap/ACCEPTANCE.md#comparison-view-pausing)
separately from single-display acceptance on the development Mac.
Repeat [editor integration](docs/roadmap/ACCEPTANCE.md#julia-editor-integration) last, after
[UX-16 estimate checks](docs/roadmap/ACCEPTANCE.md#julia-export-estimates),
[UX-14 recording checks](docs/roadmap/ACCEPTANCE.md#julia-drag-recording),
[UX-13 segment timing checks](docs/roadmap/ACCEPTANCE.md#julia-segment-timing),
[UX-12 keyframe checks](docs/roadmap/ACCEPTANCE.md#julia-keyframe-order),
[UX-11 history checks](docs/roadmap/ACCEPTANCE.md#julia-path-history),
[UX-10 project checks](docs/roadmap/ACCEPTANCE.md#julia-projects),
[UX-15 frame preview checks](docs/roadmap/ACCEPTANCE.md#julia-export-frame-preview) and
[JOURNEY acceptance](docs/roadmap/ACCEPTANCE.md#journey-video-export)
on Windows and Linux. Check UX-15 between displays with different scales too.
The Mac results include player timing limitations.
Keep final CI tied to the reviewed commit. Local results apply only to the
tested configuration.

**Performance research.** After higher-priority acceptance gates, use a measured
bottleneck to select one CPU experiment at a time (9.2–9.5). Refresh the 9.1
baseline for each experiment. P0.3 needs no repeat. Keep GPU research in order
9.6 → 9.7 → 9.9, with 9.8 hardware and API alternatives last.

### Test turnaround

These proposals target time spent waiting for local validation across review
rounds. Current [project rules](AGENTS.md) and [orchestration rules](docs/development/TASK_ORCHESTRATOR.md)
apply until the corresponding changes land. Keep required CI on the reviewed
commit. Measure fewer executions separately from faster individual runs.

#### TEST-WORKFLOW

Give reviewers a tested change quickly. Move the full regression run to the
first clean review of each candidate. Cover manual sessions and both orchestrator
executors. Update project rules, stage instructions, prompts, transitions and
the documented handoff together.

For planning, previous macOS runs took about 45 seconds for `portable-suite`,
8.4 minutes for `fx-suite` (494–522 seconds) and about 50 seconds for
`fx-fallback-suite` (`scripts/ci/run-fx-tests --fallback`, usually 49–63 seconds).

- [ ] Define a selection table for source, test, build, script and documentation
  edits. IMPLEMENT and IMPLEMENT_FIXES compile affected code, run focused
  regression and subsystem checks, and report commands, results, selection
  rationale and outstanding checks. For JavaFX, select only affected
  `*FxTest` classes with explicit selectors, including in fallback mode.
  Known task failures block handoff. Keep documentation-only changes exempt
  from unrelated application runs.
- [ ] Exercise two rounds of FINDINGS followed by CLEAN on a macOS UI change
  requiring all three suites, starting without cached results. Show focused
  checks after each fix and independent review of each revision. Count full
  executions separately for `portable-suite`, `fx-suite` and `fx-fallback-suite`.
  Require zero for each before CLEAN across all rounds and exactly one each
  after CLEAN through delivery. Include equivalent direct commands in the
  counts. Report selected tests and cache hits separately.
- [ ] Require applicable portable, JavaFX, fallback, GPU and script results
  before delivery, including the explicit skip-verification route. Preserve
  desktop execution outside agent sandboxes, manual acceptance requirements
  and independent VERIFY by default. Show reused and fresh results separately.
- [ ] Inject a regression missed by focused tests. Demonstrate blocked delivery,
  repair within the existing budget, fresh review and full validation of the
  repaired candidate. Missing or skipped required checks must block delivery.
- [ ] Test transition, resume and candidate-change cases in the orchestrator.
  Document the equivalent manual sequence and compare elapsed validation time
  for zero and two repair rounds against the original workflow.

#### TEST-PERFORMANCE

Reduce the elapsed time of a required full run with reuse disabled. Start on
the development Mac. Keep platform conclusions separate and follow the
[long-run protocol](docs/development/LONG_RUNS.md). Store raw logs privately.

- [ ] Record the revision, environment, commands, selectors and power state.
  Time portable, JavaFX with AppKit, fallback and GPU smoke individually
  during one full baseline in workflow order. Record total elapsed time
  and distinguish clean builds from warm repeats.
- [ ] Break down wall time by compilation, native build, isolated copy,
  JVM and toolkit startup, test execution and teardown. Rank costly classes
  using Surefire reports alongside elapsed times. Record passes, failures
  and skips per suite. Exclude skipped tests from coverage claims.
- [ ] Select the largest measured cost. Define the affected classes or
  smallest representative subset and the timing metric before testing.
  Try one change at a time, such as reducing repeated
  fixture setup or scheduling independent CPU tests concurrently. Preserve
  JavaFX lifecycle isolation and avoid concurrent desktop or GPU contention.
- [ ] Run at least five pairs on that subset, alternating which version runs
  first. For each pair subtract candidate time from control time. Require
  the median paired saving to exceed the range (maximum minus minimum) of
  the subset's control times from those same pairs. Report selectors, paired
  savings, median, range, peak memory and failures. Check for order dependence
  and flaky tests.
- [ ] For the finalist, time one full validation after CLEAN under baseline
  conditions. Use the required validation run for this comparison. Compare
  total and per-suite times, test identities, assertions, reference frames,
  skips and platform coverage. Investigate apparent slowdowns before retaining
  a change. A confirmed regression blocks retention. A measurable full-suite
  speedup is optional for an individual change.
- [ ] Record a retain, reject or inconclusive decision with sanitized results
  in the [benchmark index](benchmarks/README.md) and linked report. Retain
  only reproducible improvements meeting the subset threshold without
  coverage loss, new instability or resource budget violations.
- [ ] Assess retained changes together using measured full runs. For each
  suite and the total workflow separately, compare median times before and
  after the combined changes using at least three comparable runs per version.
  Required runs from other tasks may contribute timing data if workload,
  environment and build state match and unrelated changes do not affect
  timing. Record the revisions and exclusions. Mark the aggregate speedup
  unconfirmed if data are insufficient or the saving does not exceed the
  larger of the two observed ranges. Never add up isolated class savings
  to claim a full-run improvement.

#### TEST-CACHE

Reuse a successful automated check across revisions only when its effective
inputs are demonstrably unchanged. Keep full candidate identity for review,
verification, resume guards and delivery. Scope reuse to the existing evidence
store and preserve the original execution record.

- [ ] Use the revised workflow and timing results to quantify remaining
  repeated runs with unchanged inputs. Record expected savings and the cost
  of maintaining dependency rules. If the benefit is insufficient, document
  the decision and keep exact candidate matching. The remaining checks apply
  only if cross-revision reuse proceeds.
- [ ] Update [AGENTS.md](AGENTS.md), [TASK_ORCHESTRATOR.md](docs/development/TASK_ORCHESTRATOR.md),
  all affected stage skills and executor prompts together with the evidence
  implementation. Test that both executors accept the same eligible results
  and still reject stale handoffs.
- [ ] Inventory inputs for portable, JavaFX, fallback, GPU and script checks.
  Include transitive source and test dependencies, resources, native code,
  fixtures, files read at runtime, build configuration and wrapper scripts.
  Default to full candidate matching for unknown dependencies or custom checks.
- [ ] Version each input definition. Include file paths, contents, additions,
  deletions, renames and relevant modes. Preserve base, command, environment,
  toolchain, device and log integrity checks. Explain each hit or miss and
  link a hit to the original candidate, check and execution time.
- [ ] Prove a hit after an unrelated roadmap typo and a miss for a check
  that reads the edited document. Test changes to one test class, CSS, a
  shared renderer and the Maven build. Invalidate every affected suite,
  including consumers of shared inputs.
- [ ] Reject reuse for incomplete input discovery, changed definitions,
  tampered logs, a later matching failure, missing required coverage or
  disabled reuse. Test changes during execution and stale records on resume.
- [ ] Compare reuse decisions with fresh runs on the same revisions. Record
  executions avoided and time saved. Verify that a changed candidate still
  requires fresh review and cannot inherit a previous verification verdict.

### Comparison mode

Accepted on the development Mac with one display. See the completed
[budget](docs/roadmap/COMPLETED.md#comparison-budget-on-macos),
[independent views](docs/roadmap/COMPLETED.md#independent-views-on-macos),
[linked navigation](docs/roadmap/COMPLETED.md#linked-navigation-on-macos) and
[acceptance under load](docs/roadmap/COMPLETED.md#comparison-acceptance-on-macos).
Mixed-scale displays, Windows and Linux
[stay open](docs/roadmap/ACCEPTANCE.md#comparison-view-pausing).
