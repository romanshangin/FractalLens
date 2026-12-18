# Acceptance for implemented features

[Execution order](../../ROADMAP.md#execution-order) · [Implementation history](COMPLETED.md)

Keep a check open until the required evidence covers its stated scope.
Hardware availability can limit a result to one platform.

## Journey video export

**JOURNEY.** [Mac results and reproduction steps](COMPLETED.md#journey-video-on-macos)
cover the [v1 contract](../architecture/JOURNEY_VIDEO.md) on one Apple Silicon Mac.
Encoded duration is exact for the tested sequence. Both tested players took
longer to play it. Do not assume real-time playback on another device.

- [ ] **Windows.** Repeat the Mac protocol with platform file choosers.
- [ ] **Linux.** Repeat the same checks in a graphical desktop session.

On each host check the editor in both themes, capture two fixed-palette
Mandelbrot views, cancel each panel and compare the reopened project with
the draft. Run the timeline, standalone PNG comparison and failure tests.
Check decoded endpoints, order, duration, loop and actual player timing.
Interrupt a longer export, reopen in the same folder, verify compatible
cache reuse and repair, compare against a fresh export and preserve the old
destination on real filesystem failure. Measure batch time, storage and
memory separately from interactive preview. Keep the
[9.9 batch gates](PERFORMANCE.md#99-promote-only-validated-improvements-separate-preview-and-export)
for future optimizations.

## Julia export estimates

**UX-16. Estimate export time and storage.** Check GIF on macOS, Windows and
Linux and MP4 on macOS. Keep untested platforms open.

[UX-2](COMPLETED.md#explore-julia-and-animation-export-ux) still defines the current window-scoped draft. Saving a project restores
editable work and does not resume an interrupted GIF or MP4 export.
Preserve the [video checks](COMPLETED.md#julia-video-acceptance)
and [editor UI checks](COMPLETED.md#explore-julia-and-animation-export-ux)
for each change.

- [ ] Change duration, frame rate, resolution and MP4 bitrate. Compare the
  displayed size with the [storage estimate](../architecture/JULIA_VIDEO_JOB.md).
- [ ] During a longer export check completed frames, average render and
  encode rate and remaining time. Check finalization, success and cancellation.
- [ ] Refuse insufficient free space before rendering.
- [ ] Reduce free space during export. Check the error, staging cleanup,
  unchanged destination and retry with the submitted settings.

## Julia export frame preview

**UX-15. Preview one export frame.** The development Mac passed the
[frame preview checks](COMPLETED.md#julia-export-frame-preview-on-macos).
The owner accepted it on 2026-12-16 without the environments below.
Repeat the [frame preview](../platform/MACOS_UI.md#julia-export-frame-preview)
checks there when available: Standard, High and Draft (GPU) where supported,
GIF and MP4 sizes, a frame larger than the screen, and comparison at 100% with
the pre-encoding frame, including the first, last and reversal frames and
boundary slowdown. Request another frame, close the window and start an export
during a slow render. Check that no superseded frame appears, that scrubbing,
the scene and its history are unchanged, and both appearances.

- [ ] **Windows.** Run the checks, including a fractional display scale.
- [ ] **Linux.** Run the checks in a graphical session, including a
  fractional display scale.
- [ ] **Second display.** Move the window between displays with different
  scales. Check that one image pixel still covers one screen pixel.

## Julia drag recording

**UX-14. Record a drag.** Check [recording](../platform/MACOS_UI.md#julia-drag-recording)
on macOS with AppKit and JavaFX fallback. Repeat with an active desktop on
Windows and Linux, including whether the window manager intercepts Alt.

- [ ] Simplify a long drag into a bounded set of editable points. Check
  exact press and release endpoints, corners, backtracking and remaining
  path capacity. Edit a point, undo and redo, then save and reopen.
- [ ] Cancel with Escape, pause, change modes or close mid-stroke. Check
  that the previous draft and history survive and ordinary drags still work.
- [ ] Check playback fidelity against the drawn route. Compare the outline,
  scrub, preview and pre-encoding export positions at matching times, including
  a sharp turn, a return to the start, two reversals on a straight line
  (x = 10 → 210 → 30 → 310 at y = 80) and a stroke appended to an existing path.

## Julia segment timing

**UX-13. Control segment timing.** Check [Keyframes](../platform/MACOS_UI.md#julia-keyframes)
and the [timeline](../architecture/JULIA_VIDEO_JOB.md#timeline) on macOS
with AppKit and JavaFX fallback. Repeat on Windows and Linux when available.

- [ ] Mix linear and curved segments, holds, easing and constant speed.
  Check the outline, coincident points, undo, reorder and project restart.
- [ ] Compare preview, scrub and export timestamps and parameters before
  encoding across all modes, including holds, turns, the closing segment
  and boundary slowdown. Check legacy projects retain their timing.

## Julia keyframe order

**UX-12. Reorder keyframes.** Depends on [UX-11 on macOS](COMPLETED.md#julia-path-history-on-macos).
Check [Keyframes](../platform/MACOS_UI.md#julia-keyframes) on macOS with AppKit and
the JavaFX fallback. Repeat on Windows and Linux with their UX-11 checks.

- [ ] Insert and duplicate after a middle point. Check selection, coordinate
  editing, coincident markers, the point limit and disabled commands during
  drag, pending input and preview.
- [ ] Move earlier and later, reverse the path and choose a new start on
  closed paths. Undo and redo each operation, checking order, selection,
  overlay and main frame. Save and reopen the reordered project.
- [ ] Compare preview and export playback order for all three modes. Check
  that editing during export leaves the running job unchanged.

## Julia path history

**UX-11. Undo and redo path edits.** Check the [Path controls](../platform/MACOS_UI.md#julia-path-history)
on Windows and Linux when graphical sessions are available. See the
[development Mac results](COMPLETED.md#julia-path-history-on-macos).

- [ ] Undo and redo a multi-event drag in one step, including insertion by drag.
  Check that a click or a drag back to the original point preserves redo.
- [ ] Restore points, selection, overlay and main frame after Add current,
  coordinate entry, Remove and confirmed Clear Path. Check a new edit drops redo.
- [ ] Check Edit and keyboard shortcuts with map, text and main window focus.
  Keep scene and text undo independent. Check locks during pending input and preview.
- [ ] Reopen the panel and retain history. Open a project and start fresh.

## Julia projects

**UX-10. Save and reopen animation projects.** The development Mac passed
the [project checks](COMPLETED.md#julia-projects-on-macos). Repeat them with
each platform's file choosers and session storage. Check a single `.fljp`
suffix, invalid name correction, cancellation and damaged files without
losing the draft. After restart compare the saved scene, ordered points,
selection, playback, timing and export settings with the original, then
check recovery of unsaved work separately.

- [ ] **Windows.** Run the project checks on Windows.
- [ ] **Linux.** Run the project checks in a graphical Linux session.

## Exploration acceptance

The four features below are implemented. Their remaining checks and product
decisions are listed separately from the implementation history.

Development Mac checks on 2026-12-14 UTC used production code at `46e5a25`.
The keyboard checks used macOS input automation in the running application.

- [ ] **Live Julia preview.** Both engines met the provisional
  [publication latency and continuity limits at 1000 iterations](../../benchmarks/JULIA_EXPLORER_LATENCY_RESULTS.md#exploration-acceptance-at-1000-iterations)
  at both Retina sizes. Keep the iteration limit and full GPU resolution.
  CPU preview used median scales 3 and 4 and settled on the exact CPU render.
  Physical input to panel timing, owner approval of the limits and CPU
  fallback, and independent review remain open. Proposed production policy:
  settle GPU exploration on the exact CPU frame after motion stops. The
  current Julia GPU mode still keeps approximate pixels. Track other
  devices and Windows/Linux CPU runs separately.
- [x] **Map click speed on the development Mac.** Selected Very slow in
  system Dark, quit and relaunched with the same isolated profile in system
  Light. The control remained legible and restored Very slow. For all five
  speeds the FX test checks the published point before the final snap
  (within 0.01 pacing points), exact arrival and the first drag step
  (2 of 40 map points). Time-based drag pacing is covered by `JuliaExplorerTest`.
- [ ] **Interesting Places.** In system Light, ⌘⇧G opened the native gallery
  with visible previews and selection. Right, Down, Up selected Seahorse.
  Return opened it (zoom 150, 661 iterations), Undo restored Julia (zoom 1,
  300 iterations), and Escape dismissed the reopened gallery. Review and
  owner acceptance remain open. Track Windows/Linux separately.
- [ ] **Histogram colors.** A separate [640×480 progressive buffer probe](../../benchmarks/HISTOGRAM_AA_REUSE_RESULTS.md#progressive-pan-captures)
  compared `f778166` with `46e5a25`. On the latter, all 76,800 revealed
  pixels matched the previous histogram and all 230,400 overlap pixels
  kept their colors. The visible seam removal and unchanged first preview
  (~34 ms) come from the historical
  [screen comparison](COMPLETED.md#implemented-exploration-features-and-evidence). Its original screenshots were not rechecked.
  `PersistentAntialiasingFxTest` covers bit-exact restored histogram AA
  after a Base only restart. The owner accepted the remaining AA completion
  cost on 2026-11-18. Review of the combined evidence remains open.

## macOS desktop and Metal

### P1.7. Evaluate Metal as the default macOS Prism pipeline

**Implemented.** Shared `FractalLauncher` selects `mtl,es2,sw` on macOS before
JavaFX and preserves user overrides and Maven/jpackage entry points.

**Open on the development Mac**

- [ ] Reconcile local evidence with the
  [migration checklist](../platform/METAL_MIGRATION_CHECKLIST.md).
  Run the controlled [Spaces trials](../platform/METAL_MIGRATION_CHECKLIST.md#spaces-and-focus)
  for window return, Mission Control thumbnails and partial swipes.
  Final-candidate correctness/lifecycle/packaging/platform acceptance remains
  open. Owner's performance waiver requires no new timing campaign and closes
  no other gate; screen-latency and long-session RSS/GPU comparisons remain
  unperformed. Bounded worker preparation was rejected and remains benchmark-only.
- [ ] Inspect intermediate AA presentation during Window > Zoom and drag resize.
  The owner also reported base-before-AA on window enlargement in Antialiased
  display. PR #56 corrected the resize mode selection. On the installed Metal
  build, fullscreen enlargement showed coarse edges with Wide preview enabled
  and retained the sharp center with blank pending edges when disabled. Ordinary
  Window > Zoom completed visually; its intermediate presentation remains open.

See [accepted Mac checks](COMPLETED.md#metal-acceptance-already-recorded-p17-partial).

**Additional environments and final delivery**

- [ ] Clean-machine installation and additional platform configurations are
  deferred per owner (2026-11-13). Gatekeeper rejected the local ad hoc signed
  bundle. Recheck VirtualBuddy separately: historical Metal crash/SW workaround
  persists; no guest was available in the previous guest check.
- [ ] Establish the supported minimum macOS for JDK/JavaFX/AppKit/launcher/bundle
  together and execute there. Binary floor/plist 11.0 is not runtime acceptance.
- [ ] Check external-display hotplug, mixed Retina scales/refresh rates and frames
  above 4096 physical pixels, including seams and memory. Record Windows/Linux
  and additional Mac configurations; M3 Pro results do not validate other Macs.
  Packaging/initial-render Windows follow-up fixes do not close physical-dialog,
  mixed-DPI or clean-machine gaps.
- [ ] Complete final CI and record the exact committed candidate after review/
  delivery authorization. Local acceptance alone authorizes no commit, push or
  workflow dispatch. Platform gaps stay open until executed or explicitly accepted.

## Render persistence

[P2.7 implementation and macOS results](COMPLETED.md#51-completed-render-retention-and-persistence-p27)

- [ ] **Windows and Linux validation.** Rerun the portable and JavaFX
  persistence tests and the manual switch/restart scenario on Windows and
  Linux desktops, and repeat the Stage A and Stage B timing and memory checks
  there. Until then Stages A and B are validated on macOS only; CI runs the
  portable suite on Ubuntu, macOS and Windows but no JavaFX or manual checks.

## Julia video acceptance

[Development Mac checks and commands](COMPLETED.md#julia-video-acceptance)

- [ ] **Other environments.** Verify GIF-only export on Windows and Linux and
  compare GPU draft output on additional devices.
