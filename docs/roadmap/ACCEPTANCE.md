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

## Shared Julia editor requirements

[UX-2](COMPLETED.md#explore-julia-and-animation-export-ux) defines the window-scoped
draft. Saving a project restores
editable work and does not resume an interrupted GIF or MP4 export.
Preserve the [video checks](COMPLETED.md#julia-video-acceptance)
and [editor UI checks](COMPLETED.md#explore-julia-and-animation-export-ux)
for each change.

Run UX-10 through UX-16 and the integration scenario in a graphical session.
Use GIF on every platform and MP4 on macOS with the
[native encoder](../architecture/JULIA_VIDEO_JOB.md#macos-mp4-encoding).
In a fallback build without the encoder, confirm MP4 is disabled with an
explanation and GIF still works. This does not cover native MP4.

For each open result, record
the build, environment, UI backend, format where applicable, steps passed,
failures and evidence beside that box. Check it only after all applicable
steps pass. Keep other boxes independent, including the Mac fallback.
For existing Mac results follow the linked history.

## Julia export estimates

**UX-16. Estimate export time and storage.** Run all four steps per format.
Change bitrate only for MP4. Check the combined render and encode rate from
frame acceptance, excluding preparation and finalization.

1. Change duration, frame rate, resolution and MP4 bitrate. Compare the
   displayed size with the [storage estimate](../architecture/JULIA_VIDEO_JOB.md).
2. During a longer export check completed frames, average render and
   encode rate and remaining time. Check finalization, success and cancellation.
3. Refuse insufficient free space before rendering.
4. Reduce free space during export. Check the error, staging cleanup,
   unchanged destination and retry with the submitted settings.
   In a separate GIF run leave enough for the remaining frames plus the
   file allowance but less than the initial estimate minus bytes written.
   Expect completion.

- [ ] macOS with AppKit · GIF
- [ ] macOS with AppKit · MP4
- [ ] macOS with JavaFX fallback · GIF
- [ ] Windows · GIF
- [ ] Linux · GIF

## Julia export frame preview

**UX-15. Preview one export frame.** The development Mac passed the
[frame preview checks](COMPLETED.md#julia-export-frame-preview-on-macos).
The owner accepted it on 2026-12-16 without the environments below.
Repeat the [frame preview](../platform/MACOS_UI.md#julia-export-frame-preview)
checks there when available: Standard, High and Draft (GPU) where supported,
GIF sizes and MP4 sizes where supported, a frame larger than the screen, and comparison at 100% with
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

1. Simplify a long drag into a bounded set of editable points. Check
   exact press and release endpoints, corners, backtracking and remaining
   path capacity. Edit a point, undo and redo, then save and reopen.
2. Cancel with Escape, pause, change modes or close mid-stroke. Check
   that the previous draft and history survive and ordinary drags still work.
3. Check playback fidelity against the drawn route. Compare the outline,
   scrub, preview and pre-encoding export positions at matching times, including
   a sharp turn, a return to the start, two reversals on a straight line
   (x = 10 → 210 → 30 → 310 at y = 80) and a stroke appended to an existing path.

- [ ] macOS with AppKit
- [ ] macOS with JavaFX fallback
- [ ] Windows · check Alt interception
- [ ] Linux · check Alt interception

## Julia segment timing

**UX-13. Control segment timing.** Check [Keyframes](../platform/MACOS_UI.md#julia-keyframes)
and the [timeline](../architecture/JULIA_VIDEO_JOB.md#timeline) on macOS
with AppKit and JavaFX fallback. Repeat on Windows and Linux when available.

1. Mix linear and curved segments, holds, easing and constant speed.
   Check the outline, coincident points, undo, reorder and project restart.
2. Compare preview, scrub and export timestamps and parameters before
   encoding across all modes, including holds, turns, the closing segment
   and boundary slowdown. Check legacy projects retain their timing.

- [ ] macOS with AppKit
- [ ] macOS with JavaFX fallback
- [ ] Windows
- [ ] Linux

## Julia keyframe order

**UX-12. Reorder keyframes.** Depends on [UX-11 on macOS](COMPLETED.md#julia-path-history-on-macos).
Check [Keyframes](../platform/MACOS_UI.md#julia-keyframes) on macOS with AppKit and
the JavaFX fallback. Repeat on Windows and Linux with their UX-11 checks.

1. Insert and duplicate after a middle point. Check selection, coordinate
   editing, coincident markers, the point limit and disabled commands during
   drag, pending input and preview.
2. Move earlier and later, reverse the path and choose a new start on
   closed paths. Undo and redo each operation, checking order, selection,
   overlay and main frame. Save and reopen the reordered project.
3. Compare preview and export playback order for all three modes. Check
   that editing during export leaves the running job unchanged.

- [ ] macOS with AppKit
- [ ] macOS with JavaFX fallback
- [ ] Windows · include [UX-11](#julia-path-history)
- [ ] Linux · include [UX-11](#julia-path-history)

## Julia path history

**UX-11. Undo and redo path edits.** Check the [Path controls](../platform/MACOS_UI.md#julia-path-history)
on Windows and Linux when graphical sessions are available. See the
[development Mac results](COMPLETED.md#julia-path-history-on-macos).

1. Undo and redo a multi-event drag in one step, including insertion by drag.
   Check that a click or a drag back to the original point preserves redo.
2. Restore points, selection, overlay and main frame after Add current,
   coordinate entry, Remove and confirmed Clear Path. Check a new edit drops redo.
3. Check Edit and keyboard shortcuts with map, text and main window focus.
   Keep scene and text undo independent. Check locks during pending input and preview.
4. Reopen the panel and retain history. Open a project and start fresh.

- [ ] Windows
- [ ] Linux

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

## Julia editor integration

**JULIA-INTEGRATION.** Run per platform and format after the applicable
UX-10 through UX-16 checks pass there. On macOS use the recorded UX-10,
UX-11 and UX-15 scope and the corresponding UX-12, UX-13, UX-14 and UX-16
boxes above. Use the [project and timeline contract](../architecture/JULIA_VIDEO_JOB.md)
and the [shared requirements](#shared-julia-editor-requirements). A second
display and additional GPU devices have separate checks.

1. Record a stroke with two reversals (UX-14), duplicate and move a point
   (UX-12). Select a recorded point with a distinct next point. Set Hold
   at Start to 25%, then change its Outgoing Segment from Linear to Curved
   (UX-13). Leave another nonzero segment Linear. Undo and redo each edit
   separately (UX-11). Undoing Curved should restore Linear with the 25%
   hold intact. Compare selection, order, timing, overlay and main frame
   with the states recorded before and after each edit.
2. Select Ping-pong, enable boundary slowdown and set duration, fps and
   resolution. Save, restart and reopen (UX-10). Compare the scene and
   draft with the saved values and check that path undo starts empty.
3. Scrub to the hold and reversal. Compare preview and export parameters
   at the same frame indices. Compare Frame at 100% (UX-15) with Standard
   CPU pixels before encoding at the same resolution. Check scene history.
4. Record the estimate (UX-16), start export and edit the path. Check that
   progress and output follow the submitted timeline and frame count.
   Cancel a second job over an existing file. Check unchanged file bytes,
   no staging file and an editable draft. Retry from frame zero and check
   the new path and final frame count.

- [ ] macOS with AppKit · GIF
- [ ] macOS with AppKit · MP4
- [ ] macOS with JavaFX fallback · GIF
- [ ] Windows · GIF
- [ ] Linux · GIF

## Exploration acceptance

The four features below are implemented. Their remaining checks and product
decisions are listed separately from the implementation history.

### Development Mac checks

- [x] Measure Live Julia drag input to the first captured response using the
  [M1 capture protocol](../../benchmarks/JULIA_EXPLORER_LATENCY.md#m1-captured-response).
  Report CPU and GPU separately at 2400×1520 and 3360×2000. Link all four
  distributions and the paired controls. Record uncertainty in capture
  overhead. This Mac used synthetic AppKit events without WindowServer
  input delivery or drag backlog.
  [Completed on the development Mac](COMPLETED.md#explore-mac-capture).
  The [earlier evidence review](COMPLETED.md#explore-mac-evidence-review)
  covers publication and continuity. [Physical timing](PERFORMANCE.md#optional-live-julia-panel-timing)
  is optional and does not block M1.
- [x] Independently review Live Julia publication, continuity and settling
  against the linked provisional limits. Record any remaining precision or fallback gaps.
- [x] Review gallery previews, keyboard selection, opening, Undo and dismissal
  against the recorded sequence below.
- [x] Review the combined histogram evidence below for pan, first preview
  latency and restored AA.

### Owner decisions

- [ ] Approve or revise the provisional Live Julia latency and continuity limits.
- [ ] Accept or revise the CPU preview fallback.
- [ ] Decide whether GPU motion must settle on an exact CPU frame.
  Track required changes before closing M1.
- [ ] Accept Interesting Places or record required corrections using the
  [completed gallery review](COMPLETED.md#explore-mac-evidence-review).

### Other exploration environments

- [ ] Windows · repeat Live Julia CPU timing and fallback checks.
- [ ] Windows · repeat gallery checks with local shortcuts.
- [ ] Linux · repeat Live Julia CPU timing and fallback checks.
- [ ] Linux · repeat gallery checks with local shortcuts.
- [ ] Other devices · record Live Julia results per device and engine.

### Exploration evidence

Development Mac checks on 2026-12-14 UTC used production code at `46e5a25`.
The keyboard checks used macOS input automation in the running application.

- **Live Julia preview.** Both engines met the provisional
  [publication latency and continuity limits at 1000 iterations](../../benchmarks/JULIA_EXPLORER_LATENCY_RESULTS.md#exploration-acceptance-at-1000-iterations)
  at both Retina sizes. Keep the iteration limit and full GPU resolution.
  CPU preview used median scales 3 and 4 and settled on the exact CPU render.
  The proposed policy would settle GPU exploration on the exact CPU frame
  after motion stops. The current Julia GPU mode still keeps approximate pixels.
- [x] **Map click speed on the development Mac.** Selected Very slow in
  system Dark, quit and relaunched with the same isolated profile in system
  Light. The control remained legible and restored Very slow. For all five
  speeds the FX test checks the published point before the final snap
  (within 0.01 pacing points), exact arrival and the first drag step
  (2 of 40 map points). Time-based drag pacing is covered by `JuliaExplorerTest`.
- **Interesting Places.** In system Light, ⌘⇧G opened the native gallery
  with visible previews and selection. Right, Down, Up selected Seahorse.
  Return opened it (zoom 150, 661 iterations), Undo restored Julia (zoom 1,
  300 iterations), and Escape dismissed the reopened gallery.
- **Histogram colors.** A separate [640×480 progressive buffer probe](../../benchmarks/HISTOGRAM_AA_REUSE_RESULTS.md#progressive-pan-captures)
  compared `f778166` with `46e5a25`. On the latter, all 76,800 revealed
  pixels matched the previous histogram and all 230,400 overlap pixels
  kept their colors. The visible seam removal and unchanged first preview
  (~34 ms) come from the historical
  [screen comparison](COMPLETED.md#implemented-exploration-features-and-evidence). Its original screenshots were not rechecked.
  `PersistentAntialiasingFxTest` covers bit-exact restored histogram AA
  after a Base only restart. The owner accepted the remaining AA completion
  cost on 2026-11-18.

## macOS desktop and Metal

### P1.7. Evaluate Metal as the default macOS Prism pipeline

**Implemented.** Shared `FractalLauncher` selects `mtl,es2,sw` on macOS before
JavaFX and preserves user overrides and Maven/jpackage entry points.

**Open on the development Mac**

- [ ] Reconcile local evidence with the
  [migration checklist](../platform/METAL_MIGRATION_CHECKLIST.md).
  Run the controlled [Spaces trials](../platform/METAL_MIGRATION_CHECKLIST.md#spaces-and-focus)
  for window return, Mission Control thumbnails and partial swipes.
  The owner's performance waiver requires no new timing campaign and closes
  no other gate. Screen-latency and long-session RSS/GPU comparisons remain
  unperformed. Bounded worker preparation was rejected and remains benchmark-only.
- [ ] Inspect intermediate AA presentation during Window > Zoom and drag resize.
  The owner also reported base-before-AA on window enlargement in Antialiased
  display. PR #56 corrected the resize mode selection. On the installed Metal
  build, fullscreen enlargement showed coarse edges with Wide preview enabled
  and retained the sharp center with blank pending edges when disabled. Ordinary
  Window > Zoom completed visually; its intermediate presentation remains open.

See [accepted Mac checks](COMPLETED.md#metal-acceptance-already-recorded-p17-partial).

**Additional environments and final delivery**

The two local checks above define the P1.7 scope for M1. Final-candidate
correctness, lifecycle, packaging and platform acceptance remain open
separately under the [migration checklist](../platform/METAL_MIGRATION_CHECKLIST.md).

- [ ] Clean-machine installation and additional platform configurations are
  deferred per owner (2026-11-13). Gatekeeper rejected the local ad hoc signed
  bundle. Recheck VirtualBuddy separately: historical Metal crash/SW workaround
  persists; no guest was available in the previous guest check.
- [ ] Establish the supported minimum macOS for JDK/JavaFX/AppKit/launcher/bundle
  together and execute there. Binary floor/plist 11.0 is not runtime acceptance.
- [ ] Check external-display hotplug, mixed Retina scales/refresh rates and frames
  above 4096 physical pixels, including seams and memory.
- [ ] Record additional Mac configurations. M3 Pro results do not validate other Macs.
- [ ] Windows · record default pipeline selection, physical dialogs, mixed DPI
  and clean installation after the packaging and initial-render fixes.
- [ ] Linux · record the desktop configuration and platform checks from
  the migration checklist.
- [ ] Complete final CI and record the exact committed candidate after review/
  delivery authorization. Local acceptance alone authorizes no commit, push or
  workflow dispatch. Platform gaps stay open until executed or explicitly accepted.

## Render persistence

[P2.7 implementation and macOS results](COMPLETED.md#51-completed-render-retention-and-persistence-p27)

Rerun portable and JavaFX persistence tests, the manual switch/restart
scenario and Stage A and B timing and memory checks on each desktop.
Only macOS has passed both stages. CI runs the portable suite on Ubuntu,
macOS and Windows but no JavaFX or manual checks.

- [ ] Windows desktop
- [ ] Linux desktop

## Julia video acceptance

[Development Mac checks and commands](COMPLETED.md#julia-video-acceptance)

- [ ] Windows · verify GIF-only export.
- [ ] Linux · verify GIF-only export.
- [ ] Additional devices · compare GPU draft output per device.
