# Acceptance for implemented features

[Execution order](../../ROADMAP.md#execution-order) · [Implementation history](COMPLETED.md)

Keep a check open until the required evidence covers its stated scope.
Hardware availability can limit a result to one platform.

## TEST-WORKFLOW

Accepted on the [development Mac](COMPLETED.md#review-workflow-on-macos).
These checks need other hosts.

- [ ] **Windows and Linux.** Run one reviewed source change through CLEAN and
  the delivery gate. Record executions, skips and unavailable suites.
- [ ] **Host without a Vulkan device.** Confirm that a GPU change pauses for
  external results without consuming a repair round.

## TEST-PERFORMANCE

Accepted on the [development Mac](COMPLETED.md#test-suite-runtime-on-macos).
These checks need other hosts.

- [ ] **Windows and Linux.** Time at least three comparable full runs of
  `cf7aec9` and `90c8efb` with the suites available on that host. Report each
  platform separately under the [same threshold](../../benchmarks/TEST_SUITE_RUNTIME.md#combined-assessment).

## TEST-CACHE

[Implemented](COMPLETED.md#shared-check-results-and-parallel-javafx-suite) on the
development Mac.

- [ ] **Development Mac.** Pass an independent review and all required suites on
  the same candidate.
- [ ] **Intermittent failures of `JuliaEditorIntegrationFxTest`.** Two
  [unexplained failures](../../benchmarks/TEST_SUITE_RUNTIME.md#wrong-frame-comparison)
  occurred once each: a keyframe missing from the main view after a cancelled
  export, and an application process that did not exit. On the next occurrence use
  the reported view state to decide between a test and a product defect.
- [ ] **First real task.** Record executions and reused results from implementation
  to delivery in separate sessions, including one repair round.
- [ ] **Reuse decisions.** Compare them with fresh runs on the same revisions.
  Record executions avoided and time saved. Verify that a changed candidate
  still requires fresh review and cannot inherit a verification verdict.
- [ ] **Windows and Linux.** Run `check.ts` without `--context`, repeat an
  unchanged check and recover from an interrupted run.

## Comparison view pausing

[Independent views](COMPLETED.md#independent-views-on-macos), accepted on the
development Mac, use the [admission rule](../../benchmarks/COMPARISON_BUDGET.md#admission)
and the [second-view UI contract](../platform/MACOS_UI.md#second-view).
The single-display check covers resize, switching the active view and
closing it while the other view is paused. Hardware checks below run
independently when the required displays or hosts are available.

**Single-display pause scenarios passed (2026-12-22).** On macOS 27.2.1, Apple M3 Pro,
JDK 26.0.1 and JavaFX 26.0.2, JavaFX reported one 1728 × 1117 display at 2×.
All 24 `ComparisonViewsFxTest` tests passed with AppKit and all 24 passed
with `scripts/ci/run-fx-tests --fallback ComparisonViewsFxTest`. The tests set admission
limits to cross the threshold without exhausting the heap. Resizing paused
only the inactive view. Its frame became collectible, including after a
pending recolor. Switching exchanged the paused and active views. Shrinking
the window or closing the active view resumed rendering. History, iteration
limits and the resumed Julia frame matched the expected results.

Additional diagnostics in a temporary copy exercised JavaFX output-scale
notifications at 1× → 2× → 1×, inspected the pause screen in dark and
simulated light appearance, and checked the `Paused` badge state. Palette
cycling stopped, the Julia path point survived and a running GIF export
finished with all 20 frames. These probes are outside the checked-in suite.
The scale notifications exercise application handling only. Native display
handoff and the order of OS resize and scale events remain untested.

The sandbox lacked a usable Prism pipeline and Metal access. The portable
suite and all 13 GPU smoke tests passed in the desktop environment. GPU
results apply only to the tested M3 Pro. The targeted AppKit run skipped
one optional Newton check and two optional fullscreen checks. All comparison
tests ran in both configurations.

- [ ] **Mixed-scale Mac displays.** Connect two displays with different
  output scales. Choose a size and heap where both views fit on the lower
  scale only. Move the window between displays in both directions during
  rendering. Record actual scales, render sizes and admission decisions.
  Check that the active view keeps rendering, the other pauses with a
  readable reason and badge, and switching reverses their roles. Return
  to the lower scale and verify both canvases resume at the correct size
  with preserved scenes and history and no stale pixels.
- [ ] **Windows.** Repeat the single-display scenario in a graphical session
  with JavaFX controls and check the pause screen at fractional scale.
- [ ] **Linux.** Repeat the same scenario in a graphical desktop session.
- [ ] **Linked navigation elsewhere.** On mixed-scale Mac displays, Windows
  and Linux, pan and zoom [linked views](COMPLETED.md#linked-navigation-on-macos)
  from either side with physical input. Check that both show the same place.
- [ ] **COMPARE-CHECK elsewhere.** On mixed-scale Mac displays, Windows and
  Linux, repeat the [comparison workload](../../benchmarks/COMPARISON_BUDGET.md#workload)
  with both sides rendering. Measure a single-view control on the same machine
  in the same campaign. Record latency per view, peak workers and memory
  against [limits](../../benchmarks/COMPARISON_BUDGET.md#limits) set for that
  machine. Check that workers drain after close and measure memory per pixel
  during resize. In independent and linked modes, resize, switch and close
  either side mid-render. Compare completed CPU frames with standalone
  renders and inspect both canvases for transient stale or mixed pixels.

The separate [comparison workload](../../benchmarks/COMPARISON_CHECK_RESULTS.md)
measured memory, worker counts and gesture latency under load on the
development Mac. [COMPARE-CHECK](COMPLETED.md#comparison-acceptance-on-macos) is complete there.

## Mixed frames after parameter edits

While another Nova relaxation or Julia constant renders on the CPU, the loading
screen covers the canvas, as described in the
[UI contract](../platform/MACOS_UI.md#commands).

[Development Mac checks](COMPLETED.md#parameter-change-frames-on-macos) are
complete. On other hosts, run `ParameterChangeFramesFxTest`. In the application,
apply a Nova relaxation and a Julia constant, then change the value with Undo and
a bookmark at a window size without a cached frame. No displayed frame may combine
two values. Pan, zoom and palette recoloring keep their previews.

- [ ] **Windows.** Run the checks with JavaFX controls.
- [ ] **Linux.** Run the checks in a graphical desktop session.

## Burning Ship Julia

Direct CPU preset with its own editable constant. See the
[formula and navigation contract](../architecture/FRACTAL_DESTINATIONS.md#burning-ship-julia)
and the [shared 2D criteria](BACKLOG.md#61-additional-2d-fractals).

[Development Mac checks](COMPLETED.md#burning-ship-julia-on-macos) are complete.
On other hosts, at a realistic window size check the home view and
the three destinations, pan, zoom to the precision limit and Reset View.
Edit the constant, including invalid input, Reset to Defaults, Escape and
Cancel, then Undo, save and restore the scene. Check palettes, histogram,
orbit traps, antialiasing modes and PNG output, and that Explore Julia
Parameters and Julia GPU stay disabled.

- [ ] **Windows.** Run the checks with JavaFX controls.
- [ ] **Linux.** Run the checks in a graphical desktop session.

## Lyapunov

Direct CPU preset with an editable sequence and iteration counts. See the
[formula and coloring contract](../architecture/FRACTAL_DESTINATIONS.md#lyapunov)
and the [shared 2D criteria](BACKLOG.md#61-additional-2d-fractals).

[Development Mac checks](COMPLETED.md#lyapunov-and-barnsley-fern-on-macos) are complete.
On other hosts, at a realistic window size check the home view, the three
destinations, gallery thumbnails, pan, zoom to the precision limit and Reset
View. Edit the sequence and both counts, including invalid input, Reset to
Defaults, Escape and Cancel, then Undo. Restore a bookmark and a session. Check
palettes, histogram and all antialiasing modes, and compare the decoded PNG with
the view. Verify that orbit traps turn off and stay disabled, that they return
for other fractals, that the Julia and Nova commands stay disabled and that
linking with another fractal is refused. Switch presets and sequences during
rendering without mixed frames. Record first visible progress, completion and
cancellation at the default counts and at 10000 + 10000 iterations.

- [ ] **Windows.** Run the checks with JavaFX controls.
- [ ] **Linux.** Run the checks in a graphical desktop session.

## Barnsley Fern

Direct CPU preset that shows the density of a seeded point cloud, with an
editable point count and seed. See the
[formula and coloring contract](../architecture/FRACTAL_DESTINATIONS.md#barnsley-fern)
and the [shared 2D criteria](BACKLOG.md#61-additional-2d-fractals).

[Development Mac checks](COMPLETED.md#lyapunov-and-barnsley-fern-on-macos) are complete.
On other hosts, at a realistic window size check the home view, the three
destinations, gallery thumbnails, pan, zoom to the precision limit and Reset
View. Edit the point count and seed, including invalid input, Reset to Defaults,
Escape and Cancel, then Undo. Restore a bookmark and a session. Check palettes,
histogram and all antialiasing modes, and compare the decoded PNG with the view.
Verify that the badge shows the points, that orbit traps turn off and stay
disabled, that the other parameter commands stay disabled and that linking with
another fractal is refused. Switch presets and seeds during rendering without
mixed frames. Record first visible progress, completion and cancellation at the
default count and at 10^15 points.

- [ ] **Windows.** Run the checks with JavaFX controls.
- [ ] **Linux.** Run the checks in a graphical desktop session.

## L-system

Direct CPU preset that draws the path of a turtle, with an editable axiom,
rules, generations and angles. See the
[formula and coloring contract](../architecture/FRACTAL_DESTINATIONS.md#l-system)
and the [shared 2D criteria](BACKLOG.md#61-additional-2d-fractals).

[Development Mac checks](COMPLETED.md#l-system-on-macos) are complete.
On other hosts, at a realistic window size check the home view, the three
destinations, gallery thumbnails, pan, zoom to the precision limit and Reset
View. Edit every field, including invalid symbols, unpaired brackets, a path that
is empty, too long or crowded in one place (`F`, `F=F++F`, 16 generations, 90°),
Reset to Defaults, Escape and Cancel, then Undo. Check that long rules can be
read and edited in the sheet and that the whole error is visible.
Restore a bookmark and a session. Check palettes, histogram and all antialiasing
modes, and compare the decoded PNG with the view. Verify that the badge shows the
lines, that orbit traps turn off and stay disabled, that the other parameter
commands stay disabled and that linking with another fractal is refused. Switch
presets and systems during rendering without mixed frames. Record first visible
progress, completion and cancellation for the default and for a dense system
such as `X`, `X=F[+X][-X]`, 12 generations and 30°. Check that applying a long arc,
`F`, `F=F+F`, 20 generations and 0.0001°, does not stall the interface. Edit the
drafts and press Escape right after Apply; neither may change the scene later.

- [ ] **Windows.** Run the checks with JavaFX controls.
- [ ] **Linux.** Run the checks in a graphical desktop session.

## Magnet Type I

Check the [CPU parameter plane](../architecture/FRACTAL_DESTINATIONS.md#magnet-type-i)
against the [shared 2D criteria](BACKLOG.md#61-additional-2d-fractals).

[Development Mac checks](COMPLETED.md#magnet-type-i-on-macos) are complete.
On other hosts, use a graphical session at a realistic window size. Check the fitted home,
all three destinations, gallery thumbnails, pan, zoom to the precision limit,
Reset View and linked navigation with Mandelbrot. Verify that Julia and Nova
commands stay disabled. Switch presets during rendering and undo without
mixed frames. Restore a bookmark and a session, compare the decoded PNG
with a reference, and check palettes, histogram, traps and all AA modes.
Record first visible progress and completion, cancellation and memory use.

- [ ] **Windows.** Check JavaFX on a Windows desktop.
- [ ] **Linux.** Check JavaFX on a Linux desktop.

## Nova

Direct CPU preset of the parameter plane with editable relaxation. See the
[formula and coloring contract](../architecture/FRACTAL_DESTINATIONS.md#nova)
and the [shared 2D criteria](BACKLOG.md#61-additional-2d-fractals).

[Development Mac checks](COMPLETED.md#nova-on-macos) are complete.
On other hosts, at a realistic window size check the home view and
the three destinations, pan, zoom to the precision limit and Reset View.
Edit the relaxation, including invalid input, Reset to Defaults, Escape and
Cancel, then Undo, save and restore the scene. Check palettes, histogram,
orbit traps, antialiasing modes and PNG output, linking with Mandelbrot in
comparison mode, and that the Julia commands stay disabled.

- [ ] **Windows.** Run the checks with JavaFX controls.
- [ ] **Linux.** Run the checks in a graphical desktop session.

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

**UX-16. Estimate export time and storage.** See the [Mac results](COMPLETED.md#julia-export-estimates-on-macos).
Run all four steps per format on Windows and Linux.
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

**UX-14. Record a drag.** See the [Mac results](COMPLETED.md#julia-drag-recording-on-macos).
Check [recording](../platform/MACOS_UI.md#julia-drag-recording) on an active desktop on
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

- [ ] Windows · check Alt interception
- [ ] Linux · check Alt interception

## Julia segment timing

**UX-13. Control segment timing.** See the [Mac results](COMPLETED.md#julia-segment-timing-on-macos).
On Windows and Linux check [Keyframes](../platform/MACOS_UI.md#julia-keyframes)
and the [timeline](../architecture/JULIA_VIDEO_JOB.md#timeline).

1. Mix linear and curved segments, holds, easing and constant speed.
   Check the outline, coincident points, undo, reorder and project restart.
2. Compare preview, scrub and export timestamps and parameters before
   encoding across all modes, including holds, turns, the closing segment
   and boundary slowdown. Check legacy projects retain their timing.

- [ ] Windows
- [ ] Linux

## Julia keyframe order

**UX-12. Reorder keyframes.** See the [Mac results](COMPLETED.md#julia-keyframe-order-on-macos).
Check [Keyframes](../platform/MACOS_UI.md#julia-keyframes) on Windows and
Linux after UX-11 passes on the same host.

1. Insert and duplicate after a middle point. Check selection, coordinate
   editing, coincident markers, the point limit and disabled commands during
   drag, pending input and preview.
2. Move earlier and later, reverse the path and choose a new start on
   closed paths. Undo and redo each operation, checking order, selection,
   overlay and main frame. Save and reopen the reordered project.
3. Compare preview and export playback order for all three modes. Check
   that editing during export leaves the running job unchanged.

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

**JULIA-INTEGRATION.** See the [Mac results](COMPLETED.md#julia-editor-integration-on-macos).
Run on Windows and Linux after UX-10 through UX-16 pass there. Use the
[project and timeline contract](../architecture/JULIA_VIDEO_JOB.md)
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

Resolved by the owner on 2026-12-23 for the development Mac. See the
[recorded decisions](COMPLETED.md#explore-owner-decisions).

- [x] Approve or revise the provisional Live Julia latency and continuity limits.
- [x] Accept or revise the CPU preview fallback.
- [x] Decide whether GPU motion must settle on an exact CPU frame.
  It must, and the [change](COMPLETED.md#exact-frame-after-gpu-motion) is accepted.
- [x] Accept Interesting Places or record required corrections using the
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
  The owner approved settling GPU exploration on the exact CPU frame after
  motion stops. The [change](COMPLETED.md#exact-frame-after-gpu-motion) followed
  on 2026-12-24. The build checked here kept approximate pixels.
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

**Accepted on the development Mac (2026-12-23)**

- [x] Reconcile local evidence with the
  [migration checklist](../platform/METAL_MIGRATION_CHECKLIST.md).
  Run the controlled [Spaces trials](../platform/METAL_MIGRATION_CHECKLIST.md#spaces-and-focus)
  for window return, Mission Control thumbnails and partial swipes.
  The owner's performance waiver requires no new timing campaign and closes
  no other gate. Screen-latency and long-session RSS/GPU comparisons remain
  unperformed. Bounded worker preparation was rejected and remains benchmark-only.

The [December 19 attempts](../platform/METAL_MIGRATION_CHECKLIST.md#controlled-attempts)
produced no valid Spaces trials. On 2026-12-23 default Metal passed the
[controlled trials](../../benchmarks/SPACE_SWITCH_VALIDATION.md#metal-trials-on-the-production-startup-order-2026-12-23)
for window return (11 of 11), Mission Control thumbnails and partial swipes
(5 of 5 each) in all four directions, plus one natural attempt. The controlled
ES2 trials on the current build were not run. The owner
[waived them for M1](COMPLETED.md#metal-spaces-acceptance).

See [accepted Mac checks](COMPLETED.md#metal-acceptance-already-recorded-p17-partial),
including [intermediate AA on enlargement](../platform/METAL_MIGRATION_CHECKLIST.md#window-enlargement-on-metal).

**Additional environments and final delivery**

Spaces and the enlargement check defined the P1.7 scope for M1 and are accepted. Final-candidate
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
