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
| NEWTON | M1 | High | Implemented | - | [Newton](docs/roadmap/ACCEPTANCE.md#newton) — inspect trap detail, navigation, AA and PNG at window size. |
| JOURNEY | M1 | High | Implemented | - | [Journey](docs/roadmap/ACCEPTANCE.md#journey-video-export) — verify native panels, playback and recovery on disk. |
| UX-10 | M1 | High | Implemented | - | [Julia projects](docs/roadmap/ACCEPTANCE.md#julia-projects) — save, cancel, reopen and recover the draft. |
| EXPLORE | M1 | High | Implemented | - | [Exploration](docs/roadmap/ACCEPTANCE.md#exploration-acceptance) — resolve Live Julia timing and CPU fallback, then review gallery and histogram evidence. |
| P1.7 | M1 | High | Implemented | - | [Metal](docs/roadmap/ACCEPTANCE.md#p17-evaluate-metal-as-the-default-macos-prism-pipeline) — check Spaces return, thumbnail, partial swipe and intermediate AA on enlargement. |
| UX-11 | M2 | High | Planned | - | [Path history](#proposed-julia-editor-work) — undo a drag as one edit and restore selection. |
| UX-12 | M2 | High | Planned | UX-11 | [Keyframes](#proposed-julia-editor-work) — make reordering undoable. |
| UX-13 | M2 | Normal | Planned | - | [Timing](#proposed-julia-editor-work) — align preview and export by segment. |
| UX-14 | M2 | Normal | Planned | - | [Recording](#proposed-julia-editor-work) — turn a drag into editable points. |
| UX-15 | M2 | Normal | Planned | - | [Frame preview](#proposed-julia-editor-work) — compare at export quality. |
| UX-16 | M2 | Normal | Planned | - | [Estimates](#proposed-julia-editor-work) — show time and storage needs. |
| COMPARE | M3 | Normal | Planned | - | [Comparison](#comparison-mode) — bound resources for two independent views before linking cameras. |
| FRACTALS-2D | M4 | Later | Planned | - | [2D families](docs/roadmap/BACKLOG.md#61-additional-2d-fractals) — start with Burning Ship Julia, then Nova and Magnet. Evaluate Lyapunov, IFS and L-systems separately. |
| PERF | M5 | Later | Planned | - | [Performance](docs/roadmap/PERFORMANCE.md#9-pursue-cpugpu-optimization-from-the-measured-bottlenecks) — identify a bottleneck and refresh the baseline. |
| FRACTALS-3D | M6 | Later | Planned | - | [3D families](docs/roadmap/BACKLOG.md#62-3d-fractals) — define the camera and rendering contract before Mandelbulb or Mandelbox. |

**Reading the queue.** Planned work is ready to start once its prerequisites
are met. In progress means development has started. Implemented means the
feature still needs acceptance. Skip Blocked work until its linked blocker
clears. Deferred proposals belong in the backlog and Completed work in the
history. A dash means no outstanding queue dependency. Follow the linked
criteria for technical gates and platform exceptions.

**Hardware and release checks.** Run when the required environment or candidate
is available. Track P1.7 installation, minimum OS, displays and other hosts,
[P2.7 Windows/Linux persistence](docs/roadmap/ACCEPTANCE.md#render-persistence) (accepted on macOS), cross-platform UI checks
and [GPU hardware checks (8.7–8.8)](docs/roadmap/PERFORMANCE.md#8-gpu-residency-and-platform-acceptance) independently. For
[Julia video acceptance](docs/roadmap/ACCEPTANCE.md#julia-video-acceptance), verify GIF-only export on
Windows and Linux and compare Fast GPU draft output on additional devices.
Keep final CI tied to the reviewed commit. Local results apply only to the
tested configuration.

**Performance research.** After higher-priority acceptance gates, use a measured
bottleneck to select one CPU experiment at a time (9.2–9.5). Refresh the 9.1
baseline for each experiment. P0.3 needs no repeat. Keep GPU research in order
9.6 → 9.7 → 9.9, with 9.8 hardware and API alternatives last.

### Proposed Julia editor work

[UX-2](docs/roadmap/COMPLETED.md#explore-julia-and-animation-export-ux) still defines the current window-scoped draft. Saving a project restores
editable work and does not resume an interrupted GIF or MP4 export.
Preserve the [video checks](docs/roadmap/COMPLETED.md#julia-video-acceptance)
and [editor UI checks](docs/roadmap/COMPLETED.md#explore-julia-and-animation-export-ux)
for each change.

**High priority**

- [ ] **UX-11. Undo and redo path edits.** Group a drag into one edit. Restore
  selection after point edits and Clear Path. Keep scene and text undo independent.
- [ ] **UX-12. Reorder keyframes.** Insert, duplicate, move and reverse points.
  Allow a new starting point on closed paths. Check selection and playback order.

**Normal priority**

- [ ] **UX-13. Control segment timing.** Define holds, easing, constant speed
  and linear or curved segments. Keep preview and export timestamps aligned.
- [ ] **UX-14. Record a drag.** Simplify the recorded route into a bounded set
  of editable points. Check endpoint preservation and playback fidelity.
- [ ] **UX-15. Preview one export frame.** Render the scrubbed frame at output
  size and quality. Compare at 100% with the corresponding pre-encoding frame.
- [ ] **UX-16. Estimate export time and storage.** Show render rate, progress
  and remaining time. Check free space and handle low disk space during export.

### Comparison mode

- [ ] **Independent views.** Show two views side by side with separate formulas,
  Julia parameters, palettes and display quality. Scope focus, history,
  cancellation and frame publication to each view. Bound total worker count
  and memory across both views.
- [ ] **Linked navigation.** Define coordinate and camera mapping for compatible
  views. Make linking explicit, reject incompatible pairs and check that
  unlinking restores independent navigation.
- [ ] **Acceptance.** Exercise independent and linked navigation, resizing,
  switching and closing during rendering. Check both canvases for stale pixels
  and measure interaction latency while both views render.
