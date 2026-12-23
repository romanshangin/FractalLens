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

- [ ] **M1 on the development Mac.** All [exploration checks](docs/roadmap/ACCEPTANCE.md#development-mac-checks)
  and [owner decisions](docs/roadmap/ACCEPTANCE.md#owner-decisions) resolved,
  required corrections accepted and both local P1.7 checks passed. Report
  Live Julia publication latency and interval p95 against approved limits.
  Report input-to-captured-frame latency separately for each engine and size.
- [x] **M2 on the development Mac.** All Mac checks for
  [UX-12](docs/roadmap/COMPLETED.md#julia-keyframe-order-on-macos),
  [UX-13](docs/roadmap/COMPLETED.md#julia-segment-timing-on-macos),
  [UX-14](docs/roadmap/COMPLETED.md#julia-drag-recording-on-macos),
  [UX-16](docs/roadmap/COMPLETED.md#julia-export-estimates-on-macos)
  and [editor integration](docs/roadmap/COMPLETED.md#julia-editor-integration-on-macos)
  passed. No mismatched reference frames or overwritten files on cancellation.
- [ ] **M3.** All [comparison stages](#comparison-mode) passed within the
  recorded resource and latency limits.
- [ ] **M4.** Record a decision for each [2D family](docs/roadmap/BACKLOG.md#61-additional-2d-fractals).
  Every included family passes its sample, frame, persistence and UI checks.
  Keep deferred families open.
- [ ] **M5.** For each selected [experiment](docs/roadmap/PERFORMANCE.md#9-pursue-cpugpu-optimization-from-the-measured-bottlenecks)
  link the control, candidate, correctness results, measurements and decision.
  Count only retained improvements that pass the linked promotion gates.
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
| EXPLORE-OWNER | M1 | High | Blocked | - | [Owner decisions](docs/roadmap/ACCEPTANCE.md#owner-decisions) — decide timing limits, CPU fallback, GPU settling and gallery acceptance. |
| P1.7 | M1 | High | Implemented | - | [Metal](docs/roadmap/ACCEPTANCE.md#p17-evaluate-metal-as-the-default-macos-prism-pipeline) — check Spaces return, Mission Control thumbnail and partial swipe. |
| COMPARE-VIEWS | M3 | Normal | In progress | - | [Independent views](#independent-views) — accept the second view on the development Mac. |
| COMPARE-LINK | M3 | Normal | Planned | COMPARE-VIEWS | [Navigation](#linked-navigation) — define compatible cameras and test linking and unlinking. |
| COMPARE-CHECK | M3 | Normal | Planned | COMPARE-LINK | [Comparison acceptance](#comparison-acceptance) — verify both canvases under concurrent load. |
| FRACTALS-2D | M4 | Later | Planned | - | [2D families](docs/roadmap/BACKLOG.md#61-additional-2d-fractals) — start with Burning Ship Julia, then Nova and Magnet. Evaluate Lyapunov, IFS and L-systems separately. |
| PERF | M5 | Later | Planned | - | [Performance](docs/roadmap/PERFORMANCE.md#9-pursue-cpugpu-optimization-from-the-measured-bottlenecks) — identify a bottleneck and refresh the baseline. |
| FRACTALS-3D | M6 | Later | Planned | - | [3D families](docs/roadmap/BACKLOG.md#62-3d-fractals) — define the camera and rendering contract before Mandelbulb or Mandelbox. |

**Reading the queue.** Planned work is ready to start once its prerequisites
are met. In progress means development has started. Implemented means the
feature still needs acceptance. Skip Blocked work until its linked blocker
clears. Deferred proposals belong in the backlog and Completed work in the
history. A dash means no outstanding queue dependency. Follow the linked
criteria for technical gates and platform exceptions.

**Selecting acceptance work.** M1 rows schedule development Mac checks.
Skip individual checks that need unavailable equipment or owner input.
Continue with the next runnable check, even within the same row.
Only the owner can resolve EXPLORE-OWNER. Record decisions separately from
measurements. When a Mac row passes, retire it and remove its queue dependency
in the same change. Keep the [platform checks](docs/roadmap/ACCEPTANCE.md)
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

### Comparison mode

#### Comparison budget

The [workload, control and limits](benchmarks/COMPARISON_BUDGET.md) are set for the
development Mac. The stages below must meet its [limits](benchmarks/COMPARISON_BUDGET.md#limits)
and [admission and refusal rules](benchmarks/COMPARISON_BUDGET.md#admission).
See the [completed checks](docs/roadmap/COMPLETED.md#comparison-budget-on-macos).

#### Independent views

- [ ] Show two side-by-side views. Change formula, Julia parameter, palette
  and display quality in either view without changing the other.
- [ ] Route focus, keyboard actions and undo/redo to the active view.
  Switching focus must preserve both histories and unfinished renders.
- [ ] Bound shared workers and memory. Cancel or close either view during
  rendering. Only its own current generation may publish to each canvas.
  Check that refusal leaves the original view usable and unchanged.
  [Opening, refusal, pausing and closing](docs/platform/MACOS_UI.md#second-view) are
  implemented. Verify pause, switching and resume on resize on the development Mac.
  See [pause results and pending hardware checks](docs/roadmap/ACCEPTANCE.md#comparison-view-pausing).

#### Linked navigation

- [ ] Document supported pairs and map center and pixel spacing across
  unequal sizes and scales. Test decimal coordinates at deep zoom.
  Reject incompatible pairs without changing either camera or history.
- [ ] Make linking explicit. Pan and zoom from either side without feedback
  loops. Check mapped coordinates and define undo/redo for linked moves.
  Unlink and verify that subsequent navigation affects one view only.

#### Comparison acceptance

- [ ] In independent and linked modes, resize, switch active views and
  close either side mid-render. Inspect both canvases for stale or mixed
  pixels and compare completed CPU frames with standalone renders.
- [ ] Repeat the control workload with both sides rendering. Report p95
  gesture-to-visible latency per view and combined peak workers and memory.
  Require all recorded limits to hold and workers to drain after close.
  Resize while both render and check the memory allowance per pixel.
