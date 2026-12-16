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

| Priority | Scope | Next action |
| --- | --- | --- |
| High | [Newton](docs/roadmap/ACCEPTANCE.md#newton) | Check basin and orbit-trap colors on the development Mac, then navigation, AA and PNG. |
| High | [Journey video](docs/roadmap/ACCEPTANCE.md#journey-video-export) | Check the standalone macOS file panels, then play and resume a two-view Mandelbrot export. |
| High | [Julia projects (UX-10)](docs/roadmap/ACCEPTANCE.md#julia-projects) | Check native save, cancel, reopen and draft recovery. |
| High | [Exploration acceptance](docs/roadmap/ACCEPTANCE.md#exploration-acceptance) | Resolve Live Julia timing and CPU fallback decisions, then review gallery and histogram evidence. Map click speed passed on the development Mac. |
| High | [Metal (P1.7)](docs/roadmap/ACCEPTANCE.md#p17-evaluate-metal-as-the-default-macos-prism-pipeline) | Run controlled Spaces checks (return, Mission Control thumbnail, partial swipe), inspect intermediate AA on enlargement and reconcile the local checklist. |
| High | [Julia path editing (UX-11–12)](#proposed-julia-editor-work) | Add path undo and redo first, then make keyframe ordering operations undoable. |
| Normal | [Julia timing and export (UX-13–16)](#proposed-julia-editor-work) | Add segment timing, drag recording, full-quality frame preview and export estimates in order. |
| Normal | [Comparison mode](#comparison-mode) | Establish two independent views with shared resource limits before linking cameras. |
| Later | [Additional 2D fractals](docs/roadmap/BACKLOG.md#61-additional-2d-fractals) | Start with Burning Ship Julia, then Nova and Magnet. Evaluate Lyapunov, IFS and L-systems separately. |
| Later | [Performance research](docs/roadmap/PERFORMANCE.md#9-pursue-cpugpu-optimization-from-the-measured-bottlenecks) | Select a measured bottleneck and refresh the baseline before the first experiment. |
| Later | [3D fractals](docs/roadmap/BACKLOG.md#62-3d-fractals) | Define the 3D camera and rendering contract before Mandelbulb or Mandelbox. |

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
