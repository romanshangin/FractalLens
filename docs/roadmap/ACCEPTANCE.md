# Acceptance for implemented features

[Execution order](../../ROADMAP.md#execution-order) · [Implementation history](COMPLETED.md)

Keep a check open until the required evidence covers its stated scope.
Hardware availability can limit a result to one platform.

## Automated coverage and remaining Mac checks

The following tests cover parts of the first three queue entries. Use the
checklists below for the remaining visible behavior and recovery checks.

| Feature | Automated coverage | Still needs direct observation |
| --- | --- | --- |
| Newton | [NewtonRenderTest](../../src/test/java/com/shangin/fractal/render/NewtonRenderTest.java) checks each trap in each basin at 1280×800, ICE, 300 iterations. | Inspect the displayed image before and after navigation, AA and export. |
| Journey | [JourneyWindowChooserTest](../../src/test/java/com/shangin/fractal/ui/JourneyWindowChooserTest.java) checks chooser ownership. [JourneyExportTest](../../src/test/java/com/shangin/fractal/export/JourneyExportTest.java) exercises interpolation, decoded frames, cache repair and I/O failure. | Check button visibility, actual player timing, interrupted sessions and disk failure. |
| UX-10 | [JuliaVideoProjectTest](../../src/test/java/com/shangin/fractal/ui/JuliaVideoProjectTest.java) checks initial names, suffix handling, retry cancellation, project round trips and invalid projects. | Observe the native panel’s final name and confirm the draft survives cancellation and restart. |

## Newton

See the [shared 2D criteria](BACKLOG.md#61-additional-2d-fractals) as well.

- [ ] **Newton:** CPU basins for z³ − 1 are implemented with a fixed
  [versioned definition and coloring rules](../architecture/SESSION_FORMAT.md).
  At a realistic window size, check all three basins with traps off. Compare
  Point, Cross and Unit circle at the home view with ICE and 300 iterations.
  Check for lost detail in the real basin with Cross and a flat frame with
  Unit circle. Verify navigation, Reset View, palette changes, AA and PNG
  against the displayed scene.

## Journey video export

**Implemented.** [Journey v1](../architecture/JOURNEY_VIDEO.md) saves
versioned `.flj` projects and renders CPU frames in the background for a
looping GIF using JDK ImageIO. A compatible cache lets rendering resume.
GIF encoding always starts at frame zero.

- [ ] **Editor and file panels.** In light and dark appearance, capture two
  Mandelbrot views with a fixed palette. Check that Open, Save As and Export
  GIF open as standalone macOS panels with all buttons visible and that
  cancelling preserves the draft. Save and reopen the project. Compare
  camera positions, duration, frame rate, dimensions and quality.
- [ ] **Playback and recovery.** Play the exported GIF and check the first
  and last views, timing and loop. Interrupt a longer export, reopen the
  same project and export to the same folder. Check that only compatible,
  intact frames are reused and compare the result with a fresh export.
  Exercise disk failure on a real filesystem and verify the original
  destination survives.
- [ ] **Acceptance:** deterministic keyframe/interpolation fixtures, correct
  frame count/order/duration and selected decoded-frame comparisons against
  standalone scene exports. Include deep-zoom interpolation, Julia and
  palette changes and cuts between formulas. Cover invalid parameters,
  encoder/disk failures and destination preservation on cancellation/failure.
  Measure realistic sequence time/storage/memory; verify exported playback and
  applicable macOS/Windows/Linux paths. Apply the batch-rendering gates in [9.9](PERFORMANCE.md#99-promote-only-validated-improvements-separate-preview-and-export);
  interactive preview timings do not establish offline export performance.

## Julia projects

- [ ] **UX-10. Save and reopen animation projects.** Version the scene, ordered
  points, playback, timing and export settings. Test reopening after restart,
  recovery of unsaved work and invalid files without losing the current draft.
  Implemented, pending acceptance. The Path **Project** menu saves and opens
  [editable projects](../architecture/JULIA_VIDEO_JOB.md#editable-projects),
  restores the previous draft and recovers work from normal window close.
  The restart test closes the last window and reads the recovery file in a
  fresh application JVM. In the native panels, confirm a single `.fljp`
  suffix on the default save and correct an invalid suffix. Cancel both
  dialogs and try an invalid project without losing the draft. Reopen a
  saved project after restart and compare the path and settings.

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
