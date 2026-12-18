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
  both Live Julia p95 metrics per engine and size against approved limits.
- [ ] **M2 on the development Mac.** All Mac boxes for UX-12, UX-13, UX-14,
  UX-16 and [editor integration](docs/roadmap/ACCEPTANCE.md#julia-editor-integration)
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
| EXPLORE | M1 | High | Implemented | - | [Exploration](docs/roadmap/ACCEPTANCE.md#development-mac-checks) — measure physical latency and review Live Julia, gallery and histogram evidence. |
| EXPLORE-OWNER | M1 | High | Blocked | EXPLORE | [Owner decisions](docs/roadmap/ACCEPTANCE.md#owner-decisions) — only gallery acceptance awaits the EXPLORE gallery review. The owner can decide timing limits, fallback and GPU settling now. |
| P1.7 | M1 | High | Implemented | - | [Metal](docs/roadmap/ACCEPTANCE.md#p17-evaluate-metal-as-the-default-macos-prism-pipeline) — check Spaces return, thumbnail, partial swipe and intermediate AA on enlargement. |
| UX-12 | M2 | High | Implemented | - | [Keyframes](docs/roadmap/ACCEPTANCE.md#julia-keyframe-order) — check selection, undo and playback after reordering. |
| UX-13 | M2 | Normal | Implemented | - | [Timing](docs/roadmap/ACCEPTANCE.md#julia-segment-timing) — compare segment motion in preview and export. |
| UX-14 | M2 | Normal | Implemented | - | [Recording](docs/roadmap/ACCEPTANCE.md#julia-drag-recording) — check editing, endpoints and playback of recorded strokes. |
| UX-16 | M2 | Normal | Implemented | - | [Estimates](docs/roadmap/ACCEPTANCE.md#julia-export-estimates) — check throughput, remaining time and low-space recovery. |
| JULIA-INTEGRATION | M2 | Normal | Implemented | UX-12, UX-13, UX-14, UX-16 | [Editor integration](docs/roadmap/ACCEPTANCE.md#julia-editor-integration) — follow one recorded path through restart, frame preview, export and retry. |
| COMPARE | M3 | Normal | Planned | - | [Resource limits](#comparison-budget) — establish the two-view budget and single-view control. |
| COMPARE-VIEWS | M3 | Normal | Planned | COMPARE | [Independent views](#independent-views) — isolate state, input and rendering. |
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

**Selecting acceptance work.** M1 and M2 rows schedule development Mac
checks. Skip individual checks that need unavailable equipment or owner
input. Continue with the next runnable check, even within the same row.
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
Repeat [UX-11 history checks](docs/roadmap/ACCEPTANCE.md#julia-path-history),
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

- [ ] Fix a reproducible workload with two realistic canvas sizes, display
  scale, formulas, iteration limits, quality and a pan/zoom sequence.
  Measure each view alone on CPU. Record gesture-to-first-visible-change
  p95, peak workers and peak memory with the same measurement method.
- [ ] Set numeric limits for combined workers, memory and per-view latency
  before implementation. Account for both surfaces, preview and AA buffers,
  cancelled work still draining and resize peaks. Define how to refuse a
  second view safely when the budget cannot accommodate it.

#### Independent views

- [ ] Show two side-by-side views. Change formula, Julia parameter, palette
  and display quality in either view without changing the other.
- [ ] Route focus, keyboard actions and undo/redo to the active view.
  Switching focus must preserve both histories and unfinished renders.
- [ ] Bound shared workers and memory. Cancel or close either view during
  rendering. Only its own current generation may publish to each canvas.
  Check that refusal leaves the original view usable and unchanged.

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
