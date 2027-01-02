# macOS interface

The window contains a fractal canvas and standard frame. `MainMenuBar` uses
JavaFX system integration: display-top menus on macOS, in-window menus elsewhere.
Rendering, precision limits and pointer gestures are unchanged.

Plain `FractalLauncher` runs before JavaFX; on macOS it sets `mtl,es2,sw` only
when `prism.order` is absent, preserving explicit overrides. Metal addresses
Spaces reliability with an owner-accepted latency cost. Final acceptance:
[migration checklist](METAL_MIGRATION_CHECKLIST.md).
[Startup/overrides](MACOS_RUN.md#javafx-startup-and-prism-selection).

### ES2 focus repaint

When a macOS window regains focus, `FractalSurface` marks the attached
base, retained and progressive pixel buffers dirty on ES2. This lets JavaFX
repaint a frame completed on another Space without starting a calculation,
changing the scene or exposing hidden base tiles. The listener follows the
surface between windows and detaches with it. It cannot refresh Mission
Control or a partial swipe before focus returns.

The installed Prism pipeline determines eligibility, including ES2 selected
after failed Metal initialization. Metal and SW have no listener. If the
internal Prism API is inaccessible, ordinary JavaFX painting continues.
Custom modular launchers need the same qualified export as Maven, the
FractalLens (macOS) IDE configuration and jpackage:
`--add-exports=javafx.graphics/com.sun.prism=com.shangin.fractal`.

`MacEs2FocusFxTest` starts JavaFX directly, bypassing `FractalLauncher` and
its `mtl,es2,sw` preference. The default FX run checks only the active
pipeline, which may be ES2 even when the application uses Metal. To cover
all three pipelines, run each command separately in a macOS desktop session:

```shell
scripts/ci/run-fx-tests MacEs2FocusFxTest -Dfractal.test.focusOrder=es2 -Dfractal.test.expectedPipeline=ES2Pipeline
scripts/ci/run-fx-tests MacEs2FocusFxTest -Dfractal.test.focusOrder=mtl -Dfractal.test.expectedPipeline=MTLPipeline
scripts/ci/run-fx-tests MacEs2FocusFxTest -Dfractal.test.focusOrder=sw -Dfractal.test.expectedPipeline=SWPipeline
```

`focusOrder` sets `prism.order` before JavaFX starts. Always pair it with
`expectedPipeline` so the test checks which pipeline actually started.
Each attached visible image must update once on ES2 focus gain and zero
times on Metal and SW. The test simulates focus changes. For real Space transitions,
follow the [Spaces protocol](../../benchmarks/SPACE_SWITCH_VALIDATION.md).

### System menu focus

Registering commands as JavaFX's application-default system menu prevents Glass
from replacing them with an empty menu on focus loss during Spaces activation.
Commands survive Space/app switches without pointer input over the menu bar.
View close clears registration and releases its commands.

Run the native menu regression in an active macOS desktop session:

```shell
mvn -Dfractal.fx.tests=true "-Djavafx.cachedir=${TEMP_DIR}/fractallens-system-menu" -DreuseForks=false -Dtest=MacSystemMenuFxTest test
```

The regression inspects AppKit before focus loss, during focus on an unowned
menu-less window, after focus return and after disposal. A gated CPU render checks
every JavaFX/AppKit Color/Render action during startup, completion, another render
and its completion. Updating AppKit during the first render simulates open-menu
validation; completion assertions neither refresh menus nor supply pointer input.

2026-10-03, macOS 27.0 arm64/JDK 26.0.1/JavaFX 26.0.2: original regression
reproduced disabled native Edit Palette after completion. Fix: both native menu
and all five MainMenuBar tests passed without skips; `mvn test`: 400 executed,
63 opt-in skips. Development Julia renders showed accessibility actions disabled
during calculation and enabled after completion in the same open Color/Render
menus, without pointer input. Deep Zoom Antialiasing stayed unavailable in standard
mode; palette shortcut opened the editor, then Cancel closed it. Screenshot capture
failed: painted enabled/disabled states unverified. Windows/Linux runtime not run.

For visible acceptance, switch to another Space, activate another application,
then return to FractalLens without moving the pointer onto the menu bar and check
that File through Help remain visible and usable.

2026-09-29: original code lost all nine menus on focus loss; registration fix
passed the native regression (1 test, no skips). `mvn test`: 399 executed,
60 opt-in skips. User confirmed Spaces reproduction sequence and Help opening
in the development build; process inspection excluded an older packaged app
with the same bundle identifier.

The system application menu is named **FractalLens**, including its Hide and Quit
commands. `-Xdock:name` alone does not reliably name this menu in JavaFX 26.
`MacApplicationMenu` updates the Glass application menu after installation and
when the main window regains focus. This small adapter isolates an internal
JavaFX API because the public MenuBar API cannot edit the application menu.

`mvn javafx:run` automatically enables the required module access on macOS.
IntelliJ users can select the shared **FractalLens (macOS)** run configuration.
Custom run configurations and packaged launchers need these VM options:

```text
-Xdock:name=FractalLens
--add-exports=javafx.graphics/com.sun.glass.ui=com.shangin.fractal
--add-opens=javafx.graphics/com.sun.glass.ui.mac=com.shangin.fractal
```

The name takes effect on restart. When packaging with `jpackage`, also use
`--name FractalLens`. Recheck the adapter when upgrading JavaFX.

## Application icon

Startup `ApplicationIcon` loads bundled 1024×1024 RGBA
`src/main/resources/com/shangin/fractal/app/icons/fractallens.png`. macOS Maven/shared
IntelliJ supplies absolute `FractalLens.icns` via `-Xdock:icon`, setting the native
icon before JavaFX; setting only `Application.start()` flashed Java's generic icon.
Custom launchers retain public `Taskbar` fallback; other platforms use `Stage.getIcons()`.
macOS has no window document-proxy icon. Restart to see changes.

For a macOS application bundle, pass these additional `jpackage` options:

```text
--name FractalLens
--icon src/main/resources/com/shangin/fractal/app/icons/FractalLens.icns
```

ICNS includes standard/Retina sizes through 1024 pixels. Matte artwork removes
highlights, glow, gradients and bevels. Unmasked square/native Icon Composer sources:
`design/app-icon/`; glossy original: `design/icon-concepts/`. With Pillow, rebuild
PNG/ICNS/foreground using `python3 scripts/packaging/build_app_icon.py`. Apple's
native-export compatibility mask affects flattened Java/ICNS only, never native
layers. Native compilation/packaging: `design/app-icon/README.md`.

Custom Java launch configurations must supply this VM option before the main class
(replace the project path; retain quotes when it contains spaces):

```text
"-Xdock:icon=/path/to/FractalLens/src/main/resources/com/shangin/fractal/app/icons/FractalLens.icns"
```

API references: [Java Taskbar](https://docs.oracle.com/en/java/javase/25/docs/api/java.desktop/java/awt/Taskbar.html),
[JavaFX Stage icons](https://openjfx.io/javadoc/26/javafx.graphics/javafx/stage/Stage.html#getIcons()),
[Java launcher options](https://docs.oracle.com/en/java/javase/25/docs/specs/man/java.html#extra-options-for-macos).

## Commands

The initial canvas uses 75% of the primary screen's width and height, preserving
the screen proportions, and the window opens centered.

Fullscreen/window resize share behavior. At initial view, stretch the completed
image immediately; after 75 ms stable size, render the fitted frame and replace
preview atomically. Hide intermediate tiles to prevent mixed-aspect side bands/
split contours. While the initial view is still rendering after another place,
such as after zooming out to it, project the last completed frame onto the
resized initial view instead of stretching it.
Zoomed resize preserves center/render-pixel spacing: expansion
reuses center/AA and computes exposed borders using the selected standard/deep
render mode, as pan does. Base only shows base tiles without AA; Base, then
antialiasing shows base tiles before refining them; Antialiased display keeps
new borders hidden until finished AA tiles arrive, preserving reused AA pixels.
Shrinking a complete frame crops without rendering. Subsequent pan retains the resized iteration limit and computes
only exposed strips. Equal dimension parity keeps centered copies on integer
pixels. Interrupted AA publication completes missing display tiles even with
cached samples.

With the Metal Prism pipeline, macOS can show the window at its new size for a
frame or two before JavaFX presents matching content. The uncovered strips would
show the native window background, white by default. `MainView` therefore makes
the content view's layer black through the AppKit bridge when the window is
shown. The scene fill and window background stay unchanged because AppKit tints
the title bar with the window background. Without the bridge the default
background remains.

The native JavaFX regression checks can be run with
`mvn -Dfractal.fx.tests=true -Dtest=FractalResizeFxTest test` on a desktop session.

| Menu | Commands |
| --- | --- |
| FractalLens | Settings… (⌘,), before the system Hide and Quit commands |
| File | Export PNG… (⌘⇧E), Journey Video…; on Windows/Linux, or without the AppKit bridge, also Settings… (Ctrl+, / ⌘,); on Windows/Linux also Quit (Ctrl+Q) |
| Edit | Standard text editing commands for focused text fields |
| View | Zoom In (⌘+, also ⌘=), Zoom Out (⌘−), Reset View (⌘0), Go to Coordinates… (⌘L), Open Second View, Close Active View, Link Navigation, Copy Scene Preset (⌘⇧C), Apply Scene Preset from Clipboard (⌘⇧V), Enter/Exit Full Screen (⌃⌘F) |
| Fractal | Mandelbrot, Julia, Multibrot, Burning Ship, Tricorn, Newton (z³ − 1), Burning Ship Julia, Nova (z³ − 1), Magnet Type I, Lyapunov, Barnsley Fern, L-system |
| Go to | Interesting Places… (⌘⇧G), then the curated views of the current fractal |
| Color | Palette presets, Edit Palette… (⌘⇧P), Orbit Trap, Histogram Coloring, Animate Palette, Reset Colors to Defaults |
| Render | Edit Julia Parameters…, Edit Nova Parameters…, Edit Lyapunov Parameters…, Edit Barnsley Fern Parameters…, Edit L-system Parameters…, Explore Julia Parameters…, Julia GPU |
| Window | Minimize (⌘M), Zoom |
| Help | FractalLens Help, including pointer and keyboard navigation, the render status badge, Render Settings and Navigation |

Choosing another fractal in the Fractal menu returns to the view, center and
scale, that fractal was last left at, without rounding; a fractal not visited yet,
or a remembered view beyond its precision limit at the current render size, opens
at its home view. Choosing the active fractal again resets it to its home view.
A view is remembered whenever a fractal is left, including through Undo, Redo,
a bookmark or a shared preset. The Mandelbrot-to-Julia actions open their own
views. The views are saved on exit beside the last session and restored at the
next launch; see [Session format](../architecture/SESSION_FORMAT.md#storage-locations).

A frame never combines two fractals, Julia constants, Nova relaxations, Lyapunov, Barnsley Fern or L-system parameters. When the
CPU renders another one progressively, the loading screen covers the canvas until
that frame completes: after Edit Julia, Nova, Lyapunov, Barnsley Fern or L-system Parameters, and
when Undo, Redo, a bookmark, a shared preset, an Interesting Place or leaving a
transient Julia path frame changes these parameters within one fractal. If that render
fails, the canvas shows only the previous completed frame, and the next render is
covered again. Julia GPU and parameter map frames replace the old image whole, so
they need no loading screen. Pan, zoom, palette, orbit-trap and iteration changes
keep the previous image as a preview.

Within one run, completed base frames of every fractal share a 320 MiB frame
cache, so returning to a remembered view at the same window
size, iteration limit and Julia constant shows its retained samples without
recalculating them; the least recently used frames are evicted first. A changed
Julia constant, iteration setting or render size, or an evicted frame, renders
normally. Finished antialiasing is kept with its frame in the same budget, so
returning with the same colors shows it without another antialiasing pass. Its
supersamples are kept too while they fit; with them, another palette reuses them,
and its edge scan finds no new pixels (see "Antialiasing candidates"). Supersamples are dropped first when space
runs short; a palette change on a frame shown without them then runs its
antialiasing pass again. How often they fit beside the frames at a given window
size has not been measured since the AA sample cache became compact. A visit without antialiasing, such as Base only, keeps the earlier
antialiasing for the next visit. Antialiasing cancelled before it finished is not
kept, and a palette change during the antialiasing pass keeps only its
supersamples. Choosing or editing a palette during a CPU render, including its antialiasing pass,
restarts the render at the same iteration limit and reuses the base samples and
supersamples already calculated. The frames on screen are recolored at once, without
antialiasing, so tiles of two palettes never mix. The exception is an approximate Julia
GPU or map frame shown under the unfinished one: it has no samples and keeps its colors
until the new frame replaces it. Undo, Redo and Reset Colors during a render do not recolor
the frame under the new one either. Rendered frames are not saved across launches.

Settings… is available at any time, including while a frame renders; applying
changed iterations or a changed render mode restarts the render, while the
Navigation choice never does. Iteration settings are edited in Settings… for every
fractal except Lyapunov, Barnsley Fern and L-system, whose own parameters set the amount of work. Edit Julia Parameters is enabled for Julia and Burning Ship Julia when rendering
is idle. Each keeps its own constant. Edit Nova Parameters is enabled for Nova,
Edit Lyapunov Parameters for Lyapunov, Edit Barnsley Fern Parameters for the fern and
Edit L-system Parameters for L-system. The Orbit Trap choices are disabled for the last three. See
[Render settings (P2.6)](#render-settings-p26).

### Second view

**View > Open Second View** shows the active scene a second time to the right of it.
Each view then has its own fractal, Julia constant, palette, iterations, display quality,
history and render. The first frame of a zoomed scene uses the iteration limit of the
original view, which keeps it when it narrows, so both views count the same iterations.
A few pixels beside the set can still differ slightly in color: the original view reuses
samples of its wider frame, whose coordinates round differently.
The wide navigation preview is an application preference and applies to both.

- An accent-colored outline marks the active view. It covers the outer two points of the
  canvas and is not part of exported images. A mouse press, scroll, pinch or swipe in a
  view, or keyboard focus (Tab), makes that view active. Scroll momentum does not.
- Menus, keyboard navigation, Undo/Redo, bookmarks, presets, Interesting Places and PNG
  export act on the active view. Switching does not stop the render of either view.
- One Julia parameter map is open at a time. It keeps controlling the view it was opened
  for, and focusing it makes that view active. Opening the map for the other view closes it.
- Each view keeps its own Julia path and export settings, but the window runs one Julia video
  export and shows one export frame preview. While an export runs, **Export…** and **Frame…**
  of either view focus its progress window.
- **View > Close Active View** cancels that view's render and gives the window to the other
  view. It is refused while a Julia video export of that view runs. A PNG export continues,
  and its status moves to the remaining view.
- A second view opens only if the [admission rule](../../benchmarks/COMPARISON_BUDGET.md#admission)
  allows it. Otherwise a message says whether memory or processors are missing, and the
  original view does not change.
- The rule is checked again when the window is resized or moves to a display with another
  scale. While both views do not fit, the inactive one is paused: its render stops, its frames
  and cached samples are released, its parameter map closes, palette animation stops and a
  message explains the pause. The badge shows `Paused`. The scene, history, iteration limit and
  Julia path stay, and running exports continue. The active view always renders.
- A paused view resumes when both fit again or when the other view closes. Choosing it, as in
  the first item, resumes it and pauses the other one instead. It then calculates its frame
  again behind the loading screen, unless the frame is stored on disk.
- On exit the active view is saved as the last session. One Julia project is saved for
  **Recover Last Session**: the active view's, otherwise the other view's, otherwise that of
  the view closed last. Closing one view does not write the recovery file. Only the view opened at launch stores
  its completed frames on disk, so after it is closed new frames stay in memory.
- The native loading material covers a whole window. Beside another view the loading screen
  uses its JavaFX background instead.

### Linked navigation

**View > Link Navigation** is a check item, available with two views and off whenever a second
view opens. Turning it on moves the inactive view to the center and pixel spacing of the active
one. Pan and zoom in either view then move both, during the gesture too. Only the location is
shared: fractal, Julia constant, palette, iterations and quality stay separate.

- Mandelbrot, Multibrot (z³), Tricorn, Nova and Magnet Type I can be linked with each other, as can Julia, Newton and
  Burning Ship Julia. Burning Ship, Lyapunov, Barnsley Fern and L-system link only with themselves. For another pair, or a place that the other view cannot
  show, a message explains it and nothing changes.
- A move happens in both views or in neither. A gesture stops at the precision limit of either
  view, or where its coloring cannot be rendered: deep Mandelbrot zoom has no orbit traps. A Go to destination beyond it is refused with a message, and Go to Coordinates marks
  the zoom field.
- A linked move is one step in the history of each view. Undo and Redo act on the active view,
  and the other one follows. When its adjacent step is the same move, it steps through its own
  history as well. Otherwise, for example after a palette change there, the move is added as a
  new step, which clears its Redo. Undoing a change that did not move the view leaves the other
  view alone. The alignment made by turning linking on is a step of the view that moved.
  A command that interrupts a gesture first records the place it reached, in both histories.
- Another fractal, a bookmark, a preset, an orbit trap, Undo or Redo is never blocked. If the other view cannot
  follow the resulting scene, linking turns off and the other view stays where it is.
- Scroll momentum left in the inactive view stops instead of moving both.
- A paused view keeps following without rendering, and resumes at the shared location.
- After a resize the inactive view is aligned with the active one again, without a history step.
- Turning linking off, or closing either view, completes the current move in both views. Later
  navigation affects one view only. Linking is not saved between launches.

A view whose center lies outside the usual pan range of its fractal, which linking can cause,
pans back gradually instead of jumping. At or beyond its home scale, pinching out does nothing,
as with the scroll wheel. Both also apply without linking.

### Julia GPU

**Render > Julia GPU** is a checkable mode, enabled while Julia is shown and the
GPU runtime can run the approximate Julia kernel (also while a frame renders).
When it is on, supported Julia frames are rendered only on the GPU in one pass,
calculation and palette coloring included; the CPU render does not run. The
image is approximate: pixels on the set boundary can differ from the exact
frame. At 300 iterations in the
[measured scenes](../../benchmarks/GPU_JULIA_RESULTS.md) up to 2.61% of
pixels differ in at least one color channel and up to 1.36% by more than one
channel level; at 1000 iterations up to 7.21% and 5.25%. A GPU frame has no
samples, so it has no antialiasing, is not put into the frame cache and cannot
be exported: Export PNG is disabled
while it is shown. Palette changes and Animate Palette render the frame again
on the GPU. Pan, zoom and resize show the usual transformed preview, then the
new GPU frame. The exception is a click or drag on the
[parameter map](#explore-julia-parameters): it settles on an exact CPU frame,
which stays until the next render.

Scenes the kernel does not support render on CPU as usual even with the mode
on: deep zoom, views whose neighboring pixels round to one FP32 coordinate,
Histogram Coloring, orbit traps and more than 10,000 iterations. If the GPU
refuses the kernel at run time, the frame renders on CPU at the same iteration
limit, the mode turns off and the menu item becomes unavailable for the rest of
the session. If a GPU palette frame fails, the status shows Failed once and
Animate Palette stops. The mode is not part of the scene: it is
not recorded in history, bookmarks or the saved session, and it starts off.
Turning it off renders the exact CPU frame. See
[GPU runtime](GPU_RUNTIME.md#julia-gpu-paths).

Other platforms use their shortcut modifier instead of Command. Focused-canvas
arrows pan after zooming; Page Up/Down zoom centrally, Home resets. Pointer-centered
scroll, drag and trackpad remain; menu/key zoom preserves center. Right-click
**Copy Coordinates and Zoom** copies the real/imaginary center and zoom as shareable,
re-enterable plain decimals (see Go to Coordinates for rounding). In Mandelbrot only,
**Open Julia Set Here** and **Open Julia Set Here at Same Zoom** follow it; see
[Mandelbrot to Julia](#mandelbrot-to-julia).
Renderer-independent `FractalContextMenu` owns commands/
lifecycle. macOS uses AppKit `NSMenu` via Objective-C/JNI
`src/main/macos/FractalContextMenu.m`: native appearance, highlighting, keyboard
navigation/tracking, no CSS/custom styling. Styled JavaFX fallback covers other
platforms, unavailable native library or missing JavaFX module access.

Commands are built for each request from the clicked owner-local point and the
state they were taken from; the native menu receives their titles and reports the
selected index (or none) back to Java, which runs that request's command.

Create/cancel native sessions on the JavaFX/AppKit main thread. Native-run-loop
scheduling returns from Java before tracking; selection uses `Platform.runLater`
after tracking. Close/replacement suppresses pending callbacks and releases JNI
global references. Movement, resize, focus loss, scene detachment and canvas
commands cancel tracking. AppKit-consumed input follows system-menu behavior;
JavaFX canvas input uses the existing dismissal filter.

Opening is scheduled in the default run-loop mode so a replacement waits for
the previous menu's tracking loop to unwind. Scheduling it in common modes can
prematurely open and cancel the replacement. The item's target/action explicitly
ends tracking, including when accessibility activates it directly. Both cases
are covered by the native regression suite.

Positioning uses the owning window's content view in logical points, including
its flipped-coordinate convention. There is no manual Retina multiplication or
conversion through the primary screen's height. AppKit positions the popup
within the current display's available area.

During `process-classes`, the `macos-native-menu` profile builds two universal
`arm64`/`x86_64` libraries targeting macOS 11.0. The application JAR carries
`libfractal-menu.dylib` under `com/shangin/fractal/ui/native/` and the MP4 bridge
`libfractal-video.dylib` under `com/shangin/fractal/export/native/`. The video
bridge uses the system AVFoundation, CoreMedia and CoreVideo frameworks.
Use `./mvnw compile javafx:run` for development or `./mvnw package` to build the
JAR. Both builds need the macOS SDK and Xcode Command Line Tools.
Before direct IDE launch, run `./mvnw process-classes` to build the native
libraries into the output directory.
Custom launchers need native access plus:

```text
--enable-native-access=javafx.graphics,org.lwjgl,com.shangin.fractal
--add-exports=javafx.graphics/com.sun.javafx.stage=com.shangin.fractal
--add-exports=javafx.graphics/com.sun.javafx.tk=com.shangin.fractal
```

Both libraries are extracted to process-specific temporary files on load.
The menu bridge schedules its file for removal at JVM exit. The video bridge
tries to remove its file immediately after loading and schedules removal at
JVM exit if needed. The normal Maven launch and shared macOS run configuration
already grant the JavaFX peer access. Distribution signing and notarization
must account for both bridges alongside the other native dependencies.

See [AppKit popup positioning](https://developer.apple.com/documentation/appkit/nsmenu/popup(positioning:at:in:)?language=objc)
and [native tracking cancellation](https://developer.apple.com/documentation/appkit/nsmenu/canceltrackingwithoutanimation()).

Coordinates use an owner sheet with Go/Cancel, exact invalid-draft feedback and
deep-zoom status. Real, Imaginary and Zoom are editable and start as the same
compact text that Copy Coordinates and Zoom copies. The center is rounded half-even
to a power of ten no larger than 0.001 of the current render-grid pixel step
(render pixels, so Retina shows more digits; before the first render, the grid the
window will render), in plain notation: re-entering it lands within 0.0005 render
pixel of the source grid's center. Zoom is relative to the fitted initial view, so
it depends on the window aspect; it has 12 significant digits (relative error at
most 5e-12), plain below 1e12 after rounding and scientific from 1e12 (for example
`2.71828182846E+80`); a zoom below 1 after restore or resize is never shown as 1.
Go compares each field's trimmed text with the text shown: an untouched field
takes the live exact value when Go runs (after a resize, the current one), not a
snapshot from opening, and `1.5` → `1.50` counts as an edit. All fields untouched
is a no-op: no new viewport, render or undo entry. A changed center with an
untouched zoom keeps the current exact scale and only moves the center; a changed
zoom takes the current center for untouched coordinates and replaces the view like
a bookmark. A changed zoom must be at least 1 and, for fractals without deep zoom,
the destination must stay within their double-precision limit; otherwise nothing
changes and the draft stays open with the field focused. Go resolves, validates and
applies in one FX-thread step before the editor closes: native Apply/Enter calls
Java synchronously (the AppKit main thread is the FX thread on macOS) and the sheet
closes only on success or no-op; the JavaFX fallback applies from its Go button.
Live validation while typing never applies. Native editor panels handle Command+X/C/V/A/Z
and Shift+Command+Z in their own fields (by key position on non-Latin layouts, such as
Russian): the JavaFX Edit menu edits only JavaFX text controls, and its Undo must not
change the scene behind a modal editor. Undo, sessions, bookmarks and presets
keep the exact values. Every applied Go is undoable. Palette uses a nonmodal live-gradient draft
editor with Apply/Cancel: only Apply changes the palette. Editing a preset clears
its checkmark to indicate a custom gradient.

Color and Render remain openable during startup and later renders. Their action
items, including palette, orbit-trap and quality choices, are explicitly
disabled while the renderer is busy. Completion updates every action's native
state even when a menu was opened during rendering; hovering or reopening is not
required. Disabling only the parent menu lets AppKit validation leave child items
inactive after the JavaFX parent is re-enabled.

Deep AA is available only in deep zoom. Histogram/orbit traps disable palette
animation; navigation/scene changes stopping it clear its checkmark. Histogram
Coloring depends on the whole frame. While a frame is calculated, its progressive
tiles, the pixels reused across a pan and the wide-preview reserve are all colored
with the histogram of the last completed frame of the same fractal (under the
current palette and offset), so a zoom or pan shows no color jump and revealed edges
match the reused center. Smooth-iteration values outside that histogram's range, such
as the higher values of a deeper zoom, do not clamp to a palette end: the palette
position continues linearly beyond the range at one palette sweep per range width,
wrapping like the offset. When every escaped pixel of the completed frame has the same
value, that value keeps its color and other values continue from it at the smooth
palette's color scale. Before any frame of the fractal has completed, or when it had
no escaped pixels, progressive tiles use the plain palette. A reserve colored with an
older histogram is hidden when a frame completes and returns once the idle reserve is
colored with the new one, so a gesture in between shows no reserve rather than edges
in another mapping. The completed frame is then colored again from its own
histogram, including in Base only, and this completion recolor is authoritative; a
window shrink that crops a completed frame therefore completes through it instead of
synchronously.
Antialiased pixels carried across a pan or resize in Base, then antialiasing or
Antialiased display show the previous frame's histogram until completion; the
completed frame drops them and antialiases those pixels again under its own
histogram (AA copied unchanged from the displayed frame of the same grid and coloring,
for example on Reset View in the home view, is kept). That pass reuses the subpixel
samples and distance tests of the previous frame's histogram pass in standard zoom,
so it samples only newly revealed candidates, while its colors stay exactly those of
a fresh pass ([measurement](../../benchmarks/HISTOGRAM_AA_REUSE_RESULTS.md)).
The completed frame therefore never mixes two mappings, and the AA retained with it
and stored beside it is consistent on revisits. AA stored by earlier builds is discarded once
(`ANTIALIAS_VERSION` 5), because it could hold such mixed colors. After a
completed frame, export captures the scene through independent width/height and
system-save dialogs, then renders off-screen. Active **Cancel Export PNG** remains
available during navigation. Completion is inline/nonmodal; errors use alerts.
macOS size editor is AppKit with shared JavaFX fallback.
[Export contract/acceptance gaps](../architecture/PNG_EXPORT.md).

PNG export progress shares the bottom-left render indicator. Results clear after
four seconds. Export filenames omit the palette; the size editor offers Export…
and an approximate size before compression. Closing during export asks for
confirmation, with No, Return as the default/Escape action; Yes, Close cancels the
export and continues shutdown. macOS system Quit uses the same close-request path.

Color → Palette order: default Ice, Ocean, Fire, Plasma, Forest, Grayscale,
Aurora, Sunset, Twilight, Coral, Desert, Emerald, Amethyst, Copper, Blue & Gold,
Porcelain. The eight Aurora–Copper presets deepen shadows and brighten/saturate
highlights. Blue & Gold cycles navy, blue, cyan, cream, gold, orange and brown.
Porcelain shades from paper white to deep ink blue around a white set. Built-ins
have at least five distinct stops; custom palettes may have two.

Each palette also has an interior color for points that belong to the set:
black for all presets except Porcelain (white). Choosing a preset applies its
gradient and its interior color. Edit Palette edits both: the color stops and,
below them, the interior color, which is always opaque (alpha chosen in the
color panel is dropped). Orbit Trap coloring ignores the interior color.

Color → Reset Colors to Defaults restores the startup Ice palette and its
original stops, the default color scale, and zero offset. It turns off histogram
coloring, orbit traps, and palette animation, updates the menu checkmarks, and
renders the current view again. Fractal, viewport, iteration, Julia, and
antialiasing settings are preserved.

### Mandelbrot to Julia

The selection is the right-clicked point. The render grid is stretched over the
canvas, so render sample `i` covers logical `[i, i + 1) * width / renderWidth` and
the point maps to fractional sample `x * renderWidth / width - 0.5` (likewise
vertically), clamped to the outer sample centers. This uses the render grid, so on
Retina the selection resolves to physical samples, not logical points. The
coordinate is computed in decimal at the viewport's working precision against the
view shown when the menu opened; a command from an earlier view (for example after
navigation while the menu was pending) does nothing.

Julia's constant `c` is binary64, so the parameter boundary is the only conversion:
each component is rounded once to the nearest double (ties to even) with
`JuliaParameters.nearest`, which rejects non-finite results and normalizes signed
zero. Supported precision is therefore that of a double constant: deep Mandelbrot
points closer than about one double ULP of `c` (about `1.1e-16` for components
between 0.5 and 1) open the same Julia set. **Open Julia Set Here** switches to
Julia's fitted initial view. Its overall shape changes continuously with `c`, so
points that are close in a zoomed Mandelbrot view, or far inside or far outside the
set, can look alike there. **Open Julia Set Here at Same Zoom** instead centers the
Julia view exactly on `z = c`, the decimal value of the rounded constant, at the
source viewport's exact scale (the same pixel spacing, so the zoom indicator can
differ from Mandelbrot's because the fitted home views differ). Near `z = c` the
Julia set locally resembles the Mandelbrot set around `c`, so this view shows how
nearby selections differ while the source pixel spacing is well above one ULP of
`c`. That is the supported boundary: below it, selections within one ULP open the
same constant and the same view, and the view shows the Julia set around the
rounded `c` rather than the Mandelbrot detail at that scale. The view is never
centered on the exact selection, which can be up to half a ULP from `z = c`, many
screens away at deep zoom. Both actions keep
iterations, coloring and antialiasing, cancel the current render and show the
loading screen until the Julia frame completes. Each is one history step, so Undo
returns to the exact source Mandelbrot scene and Redo reopens the Julia set. A live
Julia preview is not part of these actions.

### Interesting Places

Go to → Interesting Places… (⌘⇧G) opens a nonmodal window listing curated places
grouped by fractal, in Fractal menu order. Each card shows a preview, the place's
name and a short description. The window opens immediately; a progress indicator
stands in for the catalog until it loads and for each preview until it renders in
the background. Previews are base-quality renders of the place with its own
palette at the window's display scale and stay cached for the rest of the run, so
reopening the window on the same display shows them at once. Hiding the window
stops pending previews.

On macOS with the AppKit bridge the window is a native panel (`FractalGalleryPanel.m`,
`MacGalleryPanel`): a resizable child panel of the main window, centered over it,
with an `NSCollectionView` whose sections are the fractals. The first place starts
selected; arrow keys move the selection, a click selects, and Return, Enter or a
double click opens the selected place. Selection, text and backgrounds use system
colors, so the panel follows light and dark appearance, and long descriptions show
in full as a tooltip. Elsewhere, or if the native panel cannot be created, a
JavaFX window shows the same content: clicking a card, or pressing Return or Space
on the focused card, opens the place.

Opening a place closes the window and is one history step with the same behavior
as restoring a bookmark: the current render is cancelled, the loading screen covers
a change of fractal, Julia constant, Nova relaxation, Lyapunov, Barnsley Fern or L-system parameters, Undo returns to the previous
scene and Redo reopens the place. A
place that cannot be rendered at the current size shows an error and leaves the
window open. The place sets the fractal, exact viewport, Julia constant, iterations
and coloring, so Settings then shows the place's iteration values; the antialiasing
modes chosen in Settings are kept. The window's hint states this. Bookmarks are not
read or changed. Escape, Close or the window's close button dismisses the window.
If the catalog cannot be loaded the window shows an error; invalid entries are left
out with a notice. Catalog format, sources and validation:
[Interesting Places gallery](../architecture/SCENE_GALLERY.md).

## Design references and implementation boundary

- [Designing for macOS](https://developer.apple.com/design/human-interface-guidelines/designing-for-macos/)
- [Menus](https://developer.apple.com/design/human-interface-guidelines/menus)
- [Going full screen](https://developer.apple.com/design/human-interface-guidelines/going-full-screen)
- [JavaFX MenuBar](https://openjfx.io/javadoc/26/javafx.controls/javafx/scene/control/MenuBar.html)

This is a JavaFX implementation with native macOS menus, window controls, and
file chooser. Settings, Julia Parameters and Add Bookmark use native
AppKit sheets with JavaFX fallback, and Interesting Places a native AppKit panel
with a JavaFX fallback window. The coordinate and gradient editors use JavaFX controls, not
AppKit or SwiftUI. Scene controls are grouped under their task menus; there
are currently no separate application-wide preferences.

## Validation

Native canvas menu checks (require an unlocked, focused desktop session):

```sh
mvn -Dfractal.fx.tests=true -Dtest=MacContextMenuFxTest \
    -Djavafx.cachedir=/tmp/fractallens-javafx-cache test
mvn -Dfractal.fx.tests=true -Dfractal.fx.fullscreen=true -Dtest=MacContextMenuFxTest \
    -Djavafx.cachedir=/tmp/fractallens-javafx-cache test
mvn -Dfractal.fx.tests=true \
    '-Dtest=FractalResizeFxTest#contextMenuDismissesWithoutSwallowingCanvasInput' \
    -Djavafx.cachedir=/tmp/fractallens-javafx-cache test
```

Native tests cover AppKit target/action, cancellation/stale selection, scene
detachment, resize, repeated close and publication during tracking. Optional
fullscreen visits every display and enters/exits fullscreen. A test-only FFM probe
inspects tracking/invokes NSMenu actions, without JavaFX substitution/global keys.
The JavaFX-menu test directly covers fallback. Use separate processes or
`-DreuseForks=false`: these classes shut down JavaFX.

2026-09-10: macOS 26.6.2, Apple M3 Pro, JDK 26.0.2, JavaFX 26.0.2, built-in
3456×2234 Liquid Retina XDR. Three native tests and JavaFX fallback passed in
separate JVMs: frame completion/publication during NSMenu tracking, resize,
detachment, stale-selection suppression, immediate replacement, target/action,
fullscreen entry/exit. Probe supplies no separate cancellation: production action
must finish tracking.

Running app: right-click exposed native accessibility `menu`/Objective-C `choose:`.
Escape, outside click and app focus change dismissed it. Keyboard/accessibility
selection closed it and updated clipboard. Pasting into a temporary coordinate
draft verified exact center and `Zoom: 1.25`, then `Zoom: 1` after initial-view
restart. Cancel discarded the pasted draft.

JAR contains arm64/x86_64; runtime checked only on arm64, not Intel/Windows.
Final `mvn package`: 405 tests, 0 failures/errors, 42 opt-in skips. Separate GUI:
four selected tests pass, no skips; reports `target/native-menu-validation/`.
`git diff --check` passed. One physical display only: multi-display/mixed-DPI/
negative-origin placement remains a separate roadmap hardware gate.

Resize: `mvn -Dfractal.fx.tests=true -Dtest=FractalResizeFxTest test`.
Add `-Dfractal.fx.fullscreen=true` for two native fullscreen/window cycles at
approximately 650,000× and 426 billion×. macOS windows check full coverage/center
pixels, saving `target/fullscreen-zoom-60-qa.png` and
`target/fullscreen-zoom-120-qa.png`. No-op scroll/click must preserve pending work.
Zoomed expansion immediately shows completed border base pixels; AA replaces
in place without clearing base/revealing a transparent stair-step. Reported
trackpad fixture runs eight separate zooms, awaiting complete refinement each time.

`mvn -o test`: 299 tests, 0 failures, 0 errors, 2 skipped native GPU tests.
The final UI changes also pass `mvn -o -q -DskipTests compile`.

Checked in a locally packaged macOS app: canvas-only window, native menu
commands, formula selection, keyboard zoom, stable center coordinates,
coordinate validation, gradient Apply/Cancel, full-screen entry and exit,
and the native PNG save sheet. The save sheet was opened without saving a file.

The application-menu fix was checked on Microsoft OpenJDK 25.0.4 with JavaFX
26.0.2. A test bundle deliberately named MenuNameCheck displayed **FractalLens**
in the actual native menu, with **Hide FractalLens** and **Quit FractalLens** items.

The icon was checked in Finder using a locally packaged `.app`. A separate
Java launch on Microsoft OpenJDK 25.0.4 read back the actual native Dock image:
1024×1024 with transparent corners and the selected artwork. The macOS window
has no document-proxy icon. PNG alpha and all eight ICNS representations were
also decoded and checked successfully.

Matte icon opened in Icon Composer and compiled with Xcode `actool`. JavaFX
`-Xdock:icon` launch read native Dock images before/after `ApplicationIcon.install()`:
both match Mandelbrot (mean RGB difference 2.24/255 at 128×128, native resampling
allowed). Maven forwarded the correct absolute ICNS. Compilation and
`git diff --check` passed. Covers startup flash, not just initialized icon.

### Viewport mode indicator

A compact translucent badge sits 12 logical pixels from the bottom-left corner
of the viewport. A blue dot marks **Standard** rendering; a soft coral dot marks
**Deep Zoom**, following the controller's actual precision policy. The badge is
informational, with no click action, and is not included in PNG exports.

macOS badge: content-view AppKit overlay from `libfractal-menu`
(`FractalStatusBadge.m`, `MacStatusBadge`). SDK 26+ on macOS 26+ uses Liquid Glass
`NSGlassEffectView`; older SDK/OS uses within-window popover `NSVisualEffectView`.
Older SDK builds compile without Liquid Glass. Small system font: 11 pt medium,
tabular digits; native mini spinner/tooltip. It consumes clicks/scroll/gestures,
exposes text/details to accessibility, is created on show and released on hide/
close, and rises above later loading material. `MacStatusBadgeFxTest` reads native
state: topmost after loading attachment, 12-point left/bottom inset after resize.
Unavailable bridge/Windows/Linux use JavaFX label (11 px system font, 12 px tooltip).

The badge stays visible over the loading screen, so the first render of a
restored deep-zoom scene shows its mode and progress instead of only the icon.
Its width reserves every digit and a three-digit percentage, so progress
changes never resize it; it changes width only when the state or wording does
(for example `Rendering 42%` → `Complete 7.50 s`).

Help → FractalLens Help explains **Render status**: Standard/Deep Zoom and dot
colors; `Waiting`, whole-frame/AA `Rendering N%`, `Complete`/duration, `Interrupted`, `Paused`,
`Failed`; PNG progress/outcomes in the badge. **Render Settings** explains File →
Settings… standard/deep Base only, Base, then antialiasing, Antialiased display.
**Navigation** explains the Wide preview choice.
Native/JavaFX Help share text; both scroll.

Badge shows exact ready-pixel base progress (including reuse), refinement state
and latest viewport duration without hover. Tooltip contains `Zoom: …` and
`Iterations: …` (effective limit), `Points: …` for Barnsley Fern or `Lines: …` for L-system. When a preview is available, it also shows
`Preview render: …` and `Preview step: … px (requested … px)`. Preview timing
is worker elapsed time for the latest published request, including reuse and
coloring, excluding queue/idle time and UI upload. Partial coverage is labelled
`(partial)`. A recolor/reuse request reports its own duration, not an accumulated
original calculation time. Clearing the preview removes these details. A step coarsened by the storage
policy is explicitly labelled `limited by preview budget`. The duration continues
across work quanta within the same request. Zoom uses the
Go to Coordinates text (12 significant digits). Iterations below one million are
integers; larger limits use three significant digits in powers of ten, with an
approximation mark if rounded. Cancel/failure is never a completed duration; render/recolor
failures use application errors. Post-completion deep AA adds refinement time,
excluding idle; palette animation/export never replace viewport timing.

P1.1 validation on an active macOS 27.0 desktop: a Page Up render from a restored
deep Mandelbrot scene visibly advanced through 0%, 30%, and 68% before showing
`Complete 7.50 s`. The opt-in JavaFX regression starts from a completed frame,
injects a recolor failure on the worker path, and checks the error dialog's
message in the application window. This is functional evidence, not a render
performance measurement.

### Render settings (P2.6)

FractalLens → Settings… (⌘,) replaces Display Quality/Deep Zoom Antialiasing and the
former Render → Edit Iteration Settings… menu items with one application window:
**Render Settings** (scene) and **Navigation** (application preference, see
[Wide navigation preview](#wide-navigation-preview)).
macOS uses the parameter-sheet bridge's owner AppKit sheet, right-aligned labels/
hints, `NSTextField` iteration fields and `NSPopUpButton` choices. Bridge
failure/Windows/Linux use the shared JavaFX form with text fields and combo boxes.
Return/Apply commits; Escape/Cancel discards. Reset to Defaults changes only drafts
(base iterations 300, 50 additional per zoom level, standard Antialiased display,
deep Base only, Wide preview at its application default) until Apply. Initial focus
is Base iterations, with its value selected. With macOS Keyboard navigation off,
AppKit skips pop-ups/buttons like System Settings: no focus/stale ring,
Return/Escape still work. Native text is unselectable; hints cannot take focus.
Tab visits only the text fields and, with Keyboard navigation on, the pop-ups/buttons.
Enabled during rendering: Apply cancels/restarts rendering.

On macOS, Settings… sits in the system application menu, as in native apps:
FractalLens → Settings… (⌘,), followed by a separator and the Hide commands.
JavaFX's public MenuBar API cannot add to that system-owned menu, and Glass's
internal separator insertion ignores the requested position, so
`MacApplicationMenuCommand` and `src/main/macos/FractalApplicationMenu.m` insert a
native `NSMenuItem` and separator through the AppKit bridge. Glass builds a new
application menu for each window's menu bar and for its default menu bar, so the
bridge observes `NSApp.mainMenu` and moves both items into the current application
menu; the command stays available while another window has focus. AppKit invokes it
on the main thread and Java only queues `showSettings` with `Platform.runLater`,
for the focused main window or else the most recent one. The item and separator are
removed with the last closed main window. When the bridge is unavailable (Windows,
Linux, load failure) or no application menu exists yet, Settings… stays in File with
the JavaFX ⌘, accelerator; on macOS it moves once the main window gains focus.

Render Settings starts with the scene's `IterationSettings`: **Base iterations**
(the limit at the initial view, a positive whole number) and **Additional per zoom
level** (iterations added each time the zoom doubles, zero or a positive whole
number). Both editors share `SettingsWindow` validation: Apply or Return with an
invalid draft keeps the window open with every draft, shows one validation message
and moves focus to the first invalid field; correcting it clears the message. Apply
changes the scene's iterations and antialiasing modes as one scene change: one Undo
restores both, and only one render restarts. Applying unchanged settings changes
nothing. Changed iterations discard the previous frame's antialiasing refinement;
an antialiasing-only change keeps the in-place presentation switch described below.

Render Settings offers the same three presentations for standard zoom and for
deep zoom. Both are stored in the scene's `AntialiasSettings` as
`InteractiveRenderMode` values (`renderMode` and `deepZoomRenderMode`):

| Mode | Scene value | Presentation |
| --- | --- | --- |
| Base only | `BASE_ONLY` | Progressive base samples; the frame completes without antialiasing |
| Base, then antialiasing | `FAST` | Progressive base samples, then antialiased tiles in place |
| Antialiased display | `REFINED` | Only refined antialiased target tiles are shown |

Defaults preserve earlier behavior: standard Antialiased display, deep Base only.
Mandelbrot/Julia requiring precise rendering use the deep setting, all other
frames the standard setting; both remain editable at any zoom. Deep AA uses
candidate-only `refineDeep`; Antialiased display shows refined tiles only and
may take much longer than base rendering. AA is deterministic: repeated passes
over the same frame, coloring and mode produce identical pixels. Deep AA
samples the primary reference cannot resolve use the recovery reference of a
fixed lattice point near the sample (16 pixels apart), then exact iteration,
so no sample depends on worker scheduling or on which samples ran first.

#### Antialiasing candidates

With smooth palettes, interactive AA chooses its pixels from base phases (smooth
iterations times color scale, before the palette offset), not from displayed
colors. Each pixel gets an edge strength: infinite when a 3x3 neighbor lies on the
other side of the set boundary or, outside deep zoom, when the formula's distance
estimate places the boundary within half a pixel; otherwise the largest cyclic
phase difference to a neighbor. A palette selects the pixels whose strength
exceeds its phase threshold (`PaletteEdgeThresholds`): the widest phase step over
which none of its linear-light channels can change by the color edge contrast
(0.10, or 0.20 in deep zoom), at most `contrast / 11`. 11 bounds the contrast slope
of every built-in palette, so all of them, and every edited palette at least as
smooth, share that threshold and one candidate set, which contains every pixel the
color-contrast test would choose for any of them at any offset.

Cached samples keep their strength, and recoloring shows AA only where the current
palette's threshold selects it. The image therefore depends on the frame and the
palette alone: recoloring equals a direct pass under the new palette, and Ice,
Fire, Ice, Fire repeats exactly without new samples. A steeper edited palette has a
smaller threshold and more candidates; the first switch to it on a frame
antialiases that frame again in place, sampling only the missing pixels, after
which switching between it and any smoother palette needs no pass and repeats
exactly. The same pass follows a render whose pass skipped reused AA pixels under a
palette steeper than the earlier passes. The threshold is bounded below at
`1/32` of the shared one, which covers a black-to-white stop about 0.01 of the
palette wide; a sharper stop may lose AA where neighboring phases straddle it
closely, rather than supersampling most of the frame. A changed color scale changes
the phases and samples again.

The AA sample cache stores each entry in flat primitive arrays (about 60 bytes
charged for 16 phases, against about 270 for the former per-pixel objects), so
its default 512 MiB budget holds every pixel of a 2592x1738 Retina window as a
direct candidate. The cache never evicts: a candidate that does not fit is
rejected and the frame is marked as missing samples; space held by replaced
entries is reclaimed first. The pass that rejected it still shows its AA, and no
second pass follows; every later palette change, on that frame or on its
retained copy, runs one in-place pass that samples only the rejected candidates,
so each switch still repeats a direct render. Such a pass that skips no reused AA
pixel, at a threshold no larger than the earlier passes', and stores every
sample it takes, for example after a pan moved other samples out, clears the
mark. Palette
animation on such a frame replaces that pass with each animation step and shows
the rejected candidates' base colors until it stops.
Histogram Coloring and Orbit Trap have no base phase and keep the color-contrast
test. PNG export keeps its own color-contrast test.

Cost, exploratory (`aa-benchmark`, Ice, 3024x1964, Apple M3 Pro, Java 26.0.1,
two alternating control/candidate process pairs of five samples each, against
`main` at `d4c2b7f`): candidates grew by 34% (overview), 12% (seahorse), 13%
(Julia) and 29% (deep) against Ice's color edges. Median AA time stayed within
±4% for the direct scenes (160 → 159 ms, 826 → 845 ms, 803 → 833 ms) and rose
from 9.5 s to 12.5 s (+31%) in deep zoom. Steeper palettes such as Fire already
chose more pixels, so their increase is smaller. The per-palette thresholds that
followed review keep these built-in candidate sets unchanged. Measuring an edited
palette's threshold takes about 10-13 ms once, on the recolor or AA thread.

Base only completes at `RenderStatus.COMPLETE` after base, without refinement.
All modes show whole-frame `Rendering N%`, no separate `Refining…`. Base only
counts ready samples; AA modes allocate half to base (50%) and half to published
AA pixels. Reuse counts immediately: a half-width pan of a complete frame starts
near 50% in every mode. Progress is monotonic; AA modes reach 100% only on last
AA publication. Base-only switching removes displayed AA, including interrupted-
render retained previews, and hides cached AA from recoloring. Smooth-only cached
samples remain for reuse. On completed frames, all colorings (Histogram Coloring/
Orbit Trap included) retain removed AA colors/mask: switching back with unchanged
coloring restores them without AA work. Palette/coloring changes discard retained
colors; smooth cache still avoids new subsample calculation. Deep-AA reference
orbits build only when new subsamples are needed.

When the visible frame is complete and the new scene differs only in its
antialiasing modes, the controller changes the presentation of that frame in
place instead of starting a render; no samples are recalculated. This also holds
for Undo and Redo of the settings, because restoring such a scene keeps the AA
mask of the visible frame:

| Change | Result |
| --- | --- |
| To Base only | The visible frame is recolored from its base samples; its AA colors and cached AA samples are kept |
| Between Base, then antialiasing and Antialiased display on a fully antialiased frame | Nothing is recalculated or republished; the render completes at once |
| From Base only (or a partly antialiased frame) to either antialiasing mode | Kept AA colors are restored when the coloring is unchanged; any remaining AA tiles are applied in place over the visible base, reusing cached AA samples, so only pixels never antialiased need new subsamples |

Antialiased display hides base until AA tiles arrive, except mode switches keep
already-visible base to avoid blanking. Pan/zoom/resize use normal frame reuse
and the selected mode. Both scene modes persist through Undo/Redo, bookmarks,
shared presets/restore; unlike the old transient Deep Zoom Antialiasing switch,
leaving deep zoom does not clear its mode. PNG export keeps independent adaptive AA.

### Wide navigation preview

The wide preview is **enabled by default**. Its former sample/time-capped
implementation passed campaign TG2-4's declared timing v2, memory v2,
availability, thermal and exact-control gates. The byte-budget/continued-work
policy below passed the declared gates in
[QB2](../../benchmarks/WIDE_PREVIEW_VALIDATION.md#byte-budget-comparison-qb2-with-sleep-inhibition-2026-11-0910)
at default settings on the tested Apple Silicon matrix, with active-desktop and
sleep-inhibitor cleanup checks. QB1 remains inconclusive and environment-limited.
Earlier campaigns rejected it or were inconclusive. The preview is a separate
coarse CPU raster that fills uncovered areas beneath the existing pan/zoom
images. It contains actual fractal samples, without AA, and is allowed
in all three display modes, including Antialiased display. It never covers an
opaque exact/AA pixel and never contributes samples, validity, progress or pixels
to export. Areas outside the available reserve still show the palette background.

`WidePreviewSettings` owns the extent, target physical-pixel step and resource
policy. The initial request is twice the screen width and height at step eight;
the preview storage byte budget can raise that step on large/HiDPI targets. The controller's
`setWidePreviewSettings(WidePreviewSettings.CANDIDATE)` enables the candidate;
passing `DISABLED` disables it. Changes cancel old work/publication and replace the reserve
without interrupting the exact frame.

Settings… → **Navigation → Wide preview** (Off/On) is the user switch,
through `FractalView.setWidePreviewSettings`. It is an application preference, not
scene state: it is excluded from scene JSON, undo/redo, bookmarks and export, and
switching it neither restarts nor changes the exact frame. An explicit change is
saved at once as `widePreview=on|off` in `preferences.properties`, beside
`last-session.json`, and restored at startup. Without an explicit choice nothing is
written and `WidePreviewSettings.DEFAULT` (on) applies, so a later default change reaches
users who never chose. Applying Settings with an unchanged choice records nothing.
Unreadable, malformed, oversized (over 64 KiB) or unknown values fall back to the
default; the next explicit choice replaces the file atomically. See [the preview contract and measurement policy](../../benchmarks/WIDE_PREVIEW_VALIDATION.md),
[the TG2-4 retain decision](../../benchmarks/WIDE_PREVIEW_VALIDATION.md#follow-up-campaigns-tg2-3-aborted-and-tg2-4-retain)
and [the calibrated memory-gate follow-up](../../benchmarks/MEMORY_GATE_V2.md).

Navigation also offers **Preview area** (1.5×, 2×, 3× or 4× window width and
height; default 2×) and **Preview quality** (16, 8, 4 or 2 physical pixels per
sample; default 8). Smaller steps request finer previews. The application now
plans against a **256 MiB estimate of preview frame/display storage**, rather than
the former fixed 262,144-sample default. The estimate includes two CPU frames
(samples and validity), ten ARGB raster allowances for publication/upload/image
transitions, deep-coordinate axis storage, tile bookkeeping and 4 MiB fixed
headroom. Orbit-trap planes increase the estimate. This is a conservative planning
model, not a measured heap or process RSS cap: garbage awaiting collection,
backend orbit/transient allocations, JVM/native caches and exact/AA frames can
increase process memory beyond it. Custom programmatic policies retain their
explicit `sampleLimit` ceiling; the application ceiling is 16,777,216 samples,
above what the byte budget permits.

The requested step is used whenever its grid fits. If it does not fit, the grid
is coarsened and the badge tooltip says `limited by preview budget`, with both
requested and effective steps. Multiple choices may still coincide at the memory
limit. The preview lies under the exact frame, so quality differences appear in
newly exposed areas. Changing either choice cancels old preview work and clears
its pixels without restarting the exact render.
Size and quality remain editable and are retained while preview is off.
Apply saves `widePreviewExtent` and `widePreviewPixelStep` with the switch;
old files use the current size/quality defaults. Invalid values fall back
independently. Reset to Defaults resets all five drafts; Cancel discards them.
Historical TG2-4 performance acceptance applies to the former capped
implementation. The larger byte-budget policy and continued idle calculation
passed the full declared gates in QB2 at default extent 2x and requested step
8 px on the measured Apple Silicon matrix. Other quality/extent choices,
sustained deep-zoom behavior and other platforms remain outside that acceptance.

Preparation runs only after the visible frame and its AA finish. Navigation
cancels it without blocking FX; compatible finished coarse samples survive for
the next idle calculation. During pan/zoom, the previous reserve remains an
approximation until replaced, including when adaptive iterations change with
zoom. Explicit iteration-policy, formula/Julia parameter, palette/trap or preview
configuration changes remove incompatible reserve pixels. The reserve uses the
visible frame's iteration limit. The two-second work setting is now a
cooperative quantum, not a total deadline: the same backend and frame continue
while the visible renderer remains idle. Each quantum allows at least one new
region, even if a slow region/reference exceeds two seconds, to avoid starvation.
Cancellation polling reads a per-quantum progress flag set by completed-region
callbacks; it does not repeatedly count the ready mask after the deadline.
Navigation/close still cancels regardless of progress; registered workers drain
before reuse. A backend that returns without progress fails once instead of
spinning. Cells it has not reached stay transparent. An earlier fixed 4096-iteration cap showed
slowly escaping deep-zoom samples as black interior where the exact frame is
colored. Precise visible rendering and export are unchanged.

While Color Cycling is active, the controller cancels reserve work once, hides
its raster and suspends all reserve replenishment/recoloring. Visible palette
animation continues. Stopping the cycle resumes the reserve with the last
palette actually applied to the visible frame; navigation cancels obsolete work
through the normal generation boundary. Stopping also cancels palette work in
flight, so a palette chosen during the cycle may not be shown yet; the scene's
palette wins, and the visible frame is recolored with it when it shows another one. With Histogram Coloring the reserve is
colored with the completed visible frame's histogram, see Histogram Coloring
above. A complete reserve is recolored and
published once without creating a calculation backend or rebuilding deep orbits.
The surface reuses one WritableImage and one upload array when the coarse grid
size is unchanged, including across palette invalidation and cycling pauses.

Known limitation: for Histogram Coloring and Orbit Trap there are no cached AA
samples, so finished AA colors survive only on the visible frame. A pan made
while Base only is shown drops them; switching back to an antialiasing mode
calculates AA for the new frame again. Smooth palettes keep their cached samples
across pans.

### P2.6 acceptance

The owner accepted P2.6 on 2026-10-27. Candidate: `main` at `b9af941`, which
contains PR #26 (Settings window and modes) and PR #31 (Settings sheet focus
fix). Environment: Apple Silicon, macOS 27.0.1, Maven JDK 26.0.1, JavaFX 26.0.2;
graphical checks ran in an active desktop session.

Manual owner checks on the running application, in light and dark appearance:

| Area | Result |
| --- | --- |
| Settings window | Opens as a sheet from File → Settings… (⌘,) with the current scene's modes; Return applies and Undo restores; Escape and Cancel discard the draft; Reset to Defaults changes only the draft; opening during a render works and Apply restarts it; a repeated ⌘, opens no second window; text and pop-up buttons are laid out without clipping. |
| Keyboard focus | With macOS Keyboard navigation on, Standard zoom is focused and Tab moves between the pop-up buttons and buttons. With it off, no control is focused and Tab does nothing. Clicking a hint never takes focus. |
| Render modes | In every mode the badge shows `Rendering N%`, rising to `Complete …`, with no `Refining…`. Base only completes without an AA pass and removes the loading screen. On a completed frame, switching between all three modes changes the image in place, and finished AA reappears at once. Switching during the base render and during the AA pass shows no stale or mixed pixels. |
| Deep zoom | The same mode checks passed for Mandelbrot and Julia deeper than about `1e-14`. |
| Responsiveness and persistence | Switching a large frame to Base only causes no noticeable stall. Relaunch restores both modes; bookmarks and copied presets carry them. |

The first manual pass found two keyboard-focus defects in the native sheet:
selectable labels became Tab stops, and the first pop-up button kept a focus ring
while Keyboard navigation was off. PR #31 fixed both with native regressions,
and the owner rechecked both Keyboard navigation settings.

Review: the PR #26 candidate returned one Minor finding, the Settings sheet
focus defect, and the PR #31 fix review was clean. The owner accepted this chain
as review closure for P2.6.

Independent verification on `main` passed: `./mvnw clean test` reported 596 tests
with zero failures and 128 opt-in skips; the native JavaFX suites passed 99
tests with two opt-in fullscreen skips; the JavaFX fallback suite without the
native bridge passed 41 tests with one native-only skip. Publication and
secret checks (Gitleaks 8.30.1) were clean.

The owner accepted the Histogram Coloring and Orbit Trap limitation described
above. Not verified: Windows, Linux, Intel Mac and the opt-in fullscreen tests.

### P2.1 acceptance

Acceptance on 2026-10-12 reconciled the open roadmap checkboxes with the implementation;
no production behavior was changed. Source base:
`3fdc50d71bdb2f654dd7e092821959d5ed93d376`, with additional menu-to-frame tests.
Environment: Apple Silicon, macOS 27.0.1, Maven JDK 26.0.2, JavaFX 26.0.2; the graphical
checks ran in an active desktop session.

| Requirement | Current acceptance evidence |
| --- | --- |
| Iteration editing | Both values remain drafts until Apply. Native and JavaFX forms cover reset, cancellation and invalid input; the menu regression waits for a completed frame with the new iteration settings, checks its actual iteration limit and the badge tooltip. |
| Julia editing | One dialog edits both finite components, with Reset to Defaults and Cancel. The menu regression applies a custom constant and compares every completed base-frame sample's iterations, escape flag and smooth value with a direct CPU calculation. Invalid input followed by Cancel preserves the scene and completed frame. |
| Zoom and effective iterations | Badge tests check compact large values and compare the post-zoom tooltip with the completed render request. Manual keyboard zoom changed the displayed scale and iteration budget; Home returned to the initial view. |
| Persistence and formula identity | Portable scene/JSON and render-job tests cover serialization, legacy defaults and parameter-sensitive formula identity. Closing and relaunching the current worktree with `mvn javafx:run` restored iteration values `420`/`70` and Julia values `-0.4`/`0.6`, confirmed in both editors and the first completed frame's badge. |

Checks executed:

```sh
mvn -Dtest=IterationSettingsTest,FractalSceneTest,FractalSceneJsonTest,AdaptiveIterationPolicyTest,RenderValueFormatTest test
mvn -Dfractal.fx.tests=true -Djavafx.cachedir=/tmp/fractallens-p21-final-cache \
    -DreuseForks=false \
    '-Dtest=FractalDialogsFxTest,MainMenuBarFxTest,MacIterationSheetFxTest,FractalResizeFxTest#renderBadgeShowsProgressAndLatestOutcomeWithoutHover+renderBadgeTooltipTracksTheRenderedSceneAfterZoom+canvasKeyboardNavigationUsesCameraAndIgnoresModifiedKeys' test
mvn test
mvn javafx:run
```

The targeted portable run passed 31 tests. The final graphical/native run passed 21
tests without skips. The full portable run reported 503 tests: 431 executed, 72 opt-in
skips, no failures/errors. JavaFX test forks emitted the existing native-access warning
for `javafx.graphics`; it did not prevent these checks.

Manual checks covered initial selected-field focus, keyboard Enter, validation
without losing drafts, Apply, Reset, Cancel/Escape, return to canvas keyboard
navigation, visible completion and restart. Light/dark JavaFX form snapshots and
native inherited-appearance tests passed; the live desktop used dark appearance.
The original user settings were restored after the checks. Reports and snapshots
remain ignored local output under `target/`, not published evidence.

Windows, Linux and Intel Mac runtime behavior was not exercised in this
acceptance; the shared JavaFX forms were exercised directly on macOS. GPU
hardware checks and multi-display/native-sheet expansion are separate roadmap
work and were not rerun for this test/documentation change.

### JavaFX dialog appearance

Coordinate and palette editors, Help, errors and export-completion messages now
share a system-font stylesheet, light/dark backgrounds and inputs, and the JavaFX
platform's system accent color. Appearance updates while a dialog is open;
preference listeners are removed when it closes. Buttons use consistent spacing
with the primary action on the right. Enter confirms, Escape cancels, and the
initial editable value is selected. Closing a modal dialog restores the owner's
previous focus when the owner is active. A non-modal one, such as Help or export
progress, leaves the owner's current focus unchanged.

Iteration settings are now part of Settings (see
[Render settings (P2.6)](#render-settings-p26)): base iterations and the additional
iterations per zoom level are applied together only after Apply. Reset to Defaults
restores both fields in the open window, and Cancel leaves the scene unchanged.

Dark Mode HIG audit (2026-10-04), against Apple's
[Dark Mode guidance](https://developer.apple.com/design/human-interface-guidelines/dark-mode):
the dialogs follow the system appearance and accent, and do not expose an
application-specific theme setting. The 13 active-desktop JavaFX tests passed
without skips. Reviewed content snapshots showed readable light/dark forms and
validation messages without overlapping actions. The palette menu regression
now waits for the requested coloring in the completed render, rather than only
for the synchronous scene-setting update.

This is partial alignment, not full HIG compliance. Background, input, label, border and
error colors are custom light/dark values, rather than AppKit semantic colors. Text
fields and buttons remain JavaFX controls. Native desktop tinting is not implemented for
these opaque backgrounds. Increase Contrast and Reduce Transparency, separately and
together, and a live system appearance change in the running application were not
manually verified in this audit. DialogPane snapshots do not prove native window-frame
behavior. Native sheets remain an open roadmap item.

Calculated contrast for normal states is 14.94:1 / 13.00:1 for body text,
5.77:1 / 7.58:1 for hints and 6.00:1 / 7.17:1 for errors (light / dark).
These exceed Apple's 4.5:1 minimum; the light hints and errors fall short of
the suggested 7:1 for custom small text. The accent-label luminance rule chooses
the higher-contrast black or white label for the current accent; hover, pressed,
disabled and all system accent variants were not exhaustively measured.

Coordinate validation retains exact decimal input, highlights the invalid field
and focuses it without closing the dialog. Palette Apply commits the current
typed positions even without a preceding Enter; invalid or out-of-range drafts
remain visible and cannot be applied. Inline errors clear after correction.
Horizontal padding belongs to content rather than the DialogPane itself so
wrapped validation text is measured correctly and stays clear of the buttons.

Validation on macOS (2026-09-11): three graphical regression tests passed without skips,
covering light/dark appearance, system accent, button order, initial and restored focus,
exact coordinates, invalid palette drafts, Apply and Escape. Snapshots for both editors,
Help and alerts were visually reviewed and are saved in `target/dialog-qa/`, alongside
the graphical test report. Manual keyboard checks also confirmed coordinate validation
with Return and correction with Tab.

```sh
mvn -q -Dfractal.fx.tests=true -Dtest=FractalDialogsFxTest -Djavafx.cachedir=/tmp/fractallens-javafx-cache test
mvn -q package
```

The package build passed: 408 tests, no failures/errors, 45 opt-in tests skipped. These
are owner-associated JavaFX WINDOW_MODAL dialogs. The roadmap separately tracks reduced
modality and native AppKit sheets; this appearance step does not implement those later
changes. Windows runtime verification remains outstanding.

### Native iteration settings sheet

Superseded: the separate iteration sheet and Render → Edit Iteration Settings… were
removed when iteration settings moved into Settings…; see
[Render settings (P2.6)](#render-settings-p26). The record below describes the
earlier implementation.

On macOS, Edit Iteration Settings now opens a real owner-associated AppKit
`NSPanel` sheet with two `NSTextField` controls, Reset to Defaults, Cancel and
Apply. The native window background and secondary text use semantic `NSColor`
values; the other controls retain AppKit's default appearance. No application
appearance override is installed. The sheet inherits the native appearance and
keeps input drafts during validation and appearance changes.

Presentation uses `beginSheet:completionHandler:` rather than a blocking native
modal loop. Results are dispatched to JavaFX with `Platform.runLater`; only
Apply changes the scene, and only while the owner remains visible. Owner closure
disposes the session, unregisters its listener and suppresses pending results.
Repeated opening while a sheet is active leaves that sheet in place. Native
creation failures and non-macOS platforms retain the shared JavaFX form.

The native menu and iteration sheet share one JNI-backed window-handle resolver.
It accesses the internal JavaFX Glass peer inside the native bridge, avoiding
duplicate cross-module Java reflection. Missing peers and zero handles fail
before native presentation; JavaFX upgrades still require bridge validation.

Active-desktop checks on Apple Silicon covered applying both values, reset and cancel,
invalid drafts including integer overflow, and owner closure/disposal before a queued
Apply result. A separate appearance test verifies inherited Aqua and Dark Aqua from the
native owner without modifying system preferences. Forcing a high-contrast appearance
alone was normalized by macOS to ordinary Aqua without the global accessibility setting,
so that experiment does not verify Increase Contrast. Manual checks in the current
application confirmed the dark sheet layout, initial selection, Tab, Return, Escape,
Reset and Apply, including opening and cancelling in full screen and returning to
windowed mode. Light/high-contrast layout, live OS preference changes, Increase
Contrast, Reduce Transparency, multiple displays, VoiceOver, Intel macOS and the Windows
and Linux fallback runtime are unverified. Other dialogs were still JavaFX at this
validation point; this first native form did not establish application-wide HIG
compliance.

Final validation on 2026-10-04: the portable suite reported 500 tests, no
failures/errors and 69 opt-in skips. The targeted desktop suite reported 18 tests, no
failures/errors and one skip (the separately gated native context menu full-screen
test). Sheet full-screen behavior was checked manually as described above.

```sh
mvn -Dfractal.fx.tests=true "-Djavafx.cachedir=${TEMP_DIR}/fractallens-sheet-cache" \
  -DreuseForks=false -Dtest=MainMenuBarFxTest,FractalDialogsFxTest,MacIterationSheetFxTest,MacContextMenuFxTest test
```

### Native bookmark name sheet

Bookmarks → Add Bookmark uses the shared asynchronous AppKit `NSPanel` bridge
with a single native name field, Save and Cancel. There is no Reset action.
The field receives initial focus; Return saves and Escape cancels. Invalid
drafts stay editable with an inline error using a limit of 80 characters
(Unicode code points), including non-ASCII names and emoji. Validation is
shared with the JavaFX fallback and bookmark storage. The sheet inherits the
owner's native appearance and suppresses queued Save callbacks after owner
closure. It cannot overlap Iteration Settings or Julia Parameters sheets.
The JavaFX dialog is retained on other platforms and on native bridge failure.

Developer regression command (active macOS desktop required):

```shell
mvn -Dfractal.fx.tests=true "-Djavafx.cachedir=${TEMP_DIR}/fractallens-bookmark-sheet" -DreuseForks=false -Dtest=MacBookmarkSheetFxTest,MacIterationSheetFxTest,MacJuliaSheetFxTest,MainMenuBarFxTest,FractalDialogsFxTest,MacSystemMenuFxTest test
```

Developer checks on 2026-10-14 used macOS 27.0.1, Apple Silicon and JavaFX 26.0.2.
The graphical command passed 40 tests without skips, covering native Save and
Cancel, invalid-draft retention, inherited Aqua/Dark Aqua, owner closure,
duplicate opening, editor overlap and native menu availability. `mvn clean test`
passed 442 executed tests with 92 opt-in skips. An isolated source copy built
without the `macos-native-menu` profile passed seven JavaFX tests, including
the actual Add Bookmark fallback, persistence workflow and character validation.
Storage regressions cover 80 ASCII, Cyrillic and supplementary Unicode characters,
replacement, restart/readback, deletion and legacy single-file compatibility.

A separate temporary-profile application launch visibly exposed an AppKit
accessibility `sheet` with one focused name field and Save/Cancel. Empty Return
showed the character-based error; correcting the field to a name containing
an emoji and pressing Return saved it and immediately enabled Restore/Delete.
Repeated opening, Cancel and Escape left no extra bookmarks. The live desktop
used dark appearance; light layout, Intel macOS, Windows/Linux desktop,
fullscreen and multiple displays were not visually checked for this sheet.

### Native Julia parameters sheet

On macOS, Edit Julia Parameters opens an owner-associated AppKit `NSPanel`
sheet using the same native presentation and lifecycle as Iteration Settings.
`MacParameterSheet` and `FractalParameterSheet.m` share the native controls,
semantic colors, asynchronous completion and owner-closure disposal. The
editors retain separate value types, defaults and validation rules.

Julia's Real and Imaginary fields start with the current scene constant.
Reset to Defaults changes both drafts to `-0.8` and `0.156`, or to `-0.75` and
`-1.1` for Burning Ship Julia, without applying or closing. The AppKit sheet and JavaFX fallback use the same finite-double
input rules. Apply validates both components before atomically updating the
scene on the JavaFX thread. Empty,
malformed, NaN, infinite and overflowing values keep the sheet open with an
inline error and the invalid field selected. Return applies; Escape and Cancel
leave the scene unchanged. Closing the owner or disposing a session suppresses
queued Apply results. Reopening an active editor keeps the existing sheet;
opening the other parameter editor is ignored until that sheet closes.
JavaFX remains the fallback on other platforms or if native presentation fails.

Edit Nova Parameters opens a sheet with one Relaxation field and follows the same
Apply, Reset to Defaults, Escape, Cancel and closing rules. It accepts numbers
from 0.1 to 3; Reset to Defaults sets the draft to `1.0`. Other values keep the
sheet open with an inline error. The JavaFX fallback uses the same input rules.

Edit Lyapunov Parameters follows the same rules with three fields: Sequence (2 to 32
letters A and B, using both, in either case), Warm-up iterations and Measured iterations
(whole numbers from 1 to 10000). Reset to Defaults sets the drafts to `AB`, `200` and
`400`. An error selects the first invalid field and keeps every draft.

Edit Barnsley Fern Parameters follows the same rules with two fields: Points (a whole
number from 1 to 10^15, also written like `1e12`) and Seed (a whole number from 0 to
2147483647). Reset to Defaults sets the drafts to `1e12` and `1`.

Edit L-system Parameters follows the same rules with five fields: Axiom, Rules (such as
`F=F+G, G=F-G`), Generations, Turn angle and Start angle. Spaces in the first two are
ignored. The [formula contract](../architecture/FRACTAL_DESTINATIONS.md#l-system) lists the
symbols and ranges. A path that is empty, too long or has too many lines in one place
selects Generations. Reset to Defaults restores the dragon curve. Only the built figure
shows where lines crowd, so Apply and Enter build it in the background, and the sheet closes
or shows the error when it is ready. Until then the editor stays usable. An edit, Reset to Defaults, Cancel or Escape withdraws the Apply.
Edits are checked at once for everything else.

At the P2.1 validation point, coordinate/palette editors, Help and application
alerts still required native conversion or removal of unnecessary modality.
The later P2.4 implementation and its acceptance are described below.

Validation on 2026-10-12 used macOS 27.0.1 on Apple Silicon, JavaFX 26.0.2,
Maven JDK 26.0.2 (Java release target 25), and desktop launcher JDK 25
(update 4, patch 1):

- `mvn clean test` passed with 507 tests, no failures/errors and 76 opt-in
  skips. The final `mvn test` after the overlapping-editor guard passed with
  the same counts.
- The active-desktop suite below passed 22 tests with no failures/errors/skips.
  It covers both native editors, inherited Aqua/Dark Aqua, finite Julia input,
  reset/cancel, queued-result suppression, duplicate/cross-editor opening,
  JavaFX forms, and exact completed-frame Julia samples against a CPU reference.
- An isolated source copy with the `macos-native-menu` profile disabled passed
  all 15 `MainMenuBarFxTest` and `FractalDialogsFxTest` tests. The missing native
  library warning was expected; this checks fallback on macOS rather than
  Windows/Linux runtime behavior.
- A separate temporary development bundle running the candidate application
  and a temporary session store confirmed the dark native layout, initial
  selection, Tab, Return, inline NaN validation/correction, Reset followed by
  Apply or Cancel, Escape, full-screen opening/cancellation and return to the
  window. Applied values were confirmed by reopening the editor and by the
  temporary saved scene. The user's open application/session was preserved.
  The first custom launch omitted module exports needed for application-menu
  naming; repeating with the configured exports removed those Java exceptions.
  macOS emitted a sandbox-extension diagnostic for the temporary bundle, without
  preventing the checked interactions.

```sh
mvn -Dfractal.fx.tests=true "-Djavafx.cachedir=${TEMP_DIR}/fractallens-native-julia-cache" \
  -DreuseForks=false \
  -Dtest=MacJuliaSheetFxTest,MacIterationSheetFxTest,MainMenuBarFxTest,FractalDialogsFxTest test
```

Aqua/Dark Aqua inheritance and draft preservation were checked automatically; light
layout was not visually inspected. Live OS preference changes, Increase Contrast, Reduce
Transparency, VoiceOver, multiple displays, Intel macOS, and Windows/Linux fallback
execution are unverified.

### Native windows (P2.4)

The production modal-entry audit now routes all application forms and actionable
messages through AppKit when the bridge is available:

| Entry point | macOS presentation | Fallback |
| --- | --- | --- |
| Julia Parameters / Add Bookmark | Existing native field sheets | JavaFX owner-modal forms |
| Settings (P2.6) | Native sheet with labelled iteration text fields and pop-up buttons | JavaFX owner-modal form with text fields and combo boxes |
| Go to Coordinates | Native three-field sheet (Real, Imaginary, Zoom); exact decimal parsing, shared Java validation and a selectable hint with the deep-zoom state | JavaFX owner-modal form with the same fields and validation |
| Export PNG dimensions | Native two-field sheet with the shared memory-budget validation and live size estimate | JavaFX owner-modal form with the same validation, invalid-field selection and estimate |
| Render/export/bookmark/preset errors | Asynchronous `NSAlert` sheet | JavaFX owner-modal alert |
| Close while exporting (including system Quit) | Asynchronous `NSAlert` decision; Return/Escape defaults to returning | JavaFX owner-modal decision |
| Edit Palette | Nonmodal native panel with position fields, color wells, add/remove, live gradient preview and an interior color well | Nonmodal JavaFX editor with the same preview and an interior color picker |
| Help | Nonmodal native scrollable text panel | Nonmodal JavaFX Help window |
| Interesting Places | Nonmodal resizable child `NSPanel` with an `NSCollectionView` of places by fractal; previews rendered in Java at the panel's backing scale | Nonmodal JavaFX window with the same content |
| PNG destination / overwrite decision | JavaFX `FileChooser` system save panel | Platform system save panel |
| Export progress / completion | Existing in-window status | Same |

The palette preview shows the draft gradient using the same OKLab implementation
as the renderer. It changes as valid positions or colors change; invalid drafts
remain editable and retain the last valid preview. Apply commits the palette to
the canvas once, preserving scene-history behavior; Cancel, Escape and window
closure discard drafts. The native editor supports alpha and retains at least
two stops. Palette and Help do not prevent canvas navigation or other editors.
Repeated opening keeps the existing window. Owner shutdown closes these windows.

Native callbacks dispatch application actions with `Platform.runLater`. Closing
the owner or disposing a session suppresses already queued results. The shared
owner registry prevents overlapping native modal editors; errors and close
confirmations wait for the current sheet instead of falling back into a second
modal window. Native panels inherit system appearance, use semantic colors and
restore the previous JavaFX focus when the owner becomes active. JavaFX remains
the fallback on bridge failure and on Windows/Linux. No native modal run loop or
worker wait is introduced on the JavaFX thread.

Developer validation commands:

```shell
mvn clean test
mvn -Dfractal.fx.tests=true "-Djavafx.cachedir=${TEMP_DIR}/fractallens-p24-fx" \
  -DreuseForks=false \
  -Dtest=MacModalWindowsFxTest,FractalResizeFxTest,MacBookmarkSheetFxTest,MacIterationSheetFxTest,MacJuliaSheetFxTest,FractalDialogsFxTest,MainMenuBarFxTest test
```

For fallback routing, copy the source tree and `pom.xml` to an isolated directory
without generated classes, then run there (`scripts/ci/run-fx-tests --fallback`
now performs this isolated run with the Maven Wrapper):

```shell
mvn -P'!macos-native-menu' -Dfractal.fx.tests=true -Dfractal.fallback.tests=true \
  "-Djavafx.cachedir=${TEMP_DIR}/fractallens-p24-fallback-cache" -DreuseForks=false \
  -Dtest=DialogRoutingFallbackFxTest,FractalResizeFxTest,FractalDialogsFxTest,MainMenuBarFxTest test
```

Developer desktop inspection on 2026-10-15 used an isolated temporary application
profile on Apple Silicon. Dark native coordinate, palette, export-size and Help
layouts were inspected. Initial selection, invalid coordinate/size drafts,
coordinate correction with Tab/Return, gradient-preview changes, and Escape
cancellation were checked. The application completed its initial CPU render.
This was scoped developer inspection, not independent verification or full manual
acceptance. The tests cover exact coordinate application, export bounds,
alpha-preserving palette apply/add/remove, queued alerts, close decisions,
owner-closure suppression and existing native forms/fallbacks.

The final developer checks passed: `mvn clean test` and `mvn test` each reported
560 tests (454 executed, 106 opt-in skips, no failures/errors); the six-class
native desktop suite passed 46 tests without skips. The isolated fallback suite
reported 34 tests (33 executed, one native-only overlap test skipped, no failures/
errors); that overlap scenario passed in the native run. The fallback-routing
class explicitly asserts that the bridge is absent. Existing JavaFX native-access
warnings and the deliberately missing-library fallback warning were retained.

Repair-round developer validation on 2026-10-15 explicitly covers translucent
preview pixels and the existing render/recolor error and export-close workflows.
The preview bitmap declares nonpremultiplied alpha to match the straight ARGB
supplied by the palette. An AppKit color readback regression for `0x20804020`
failed on an isolated copy with the original bitmap format (red read as `1.0`
instead of `128/255`) and passed with the fix. Error tests inspect native alert
text or the JavaFX fallback and retain the failed-status/completed-frame checks.
Export-close tests wait for each asynchronous answer and hold the export
coordinator at a deterministic gate until confirmed closure, then check executor
drain and absence of the cancelled output.

The repair-round `mvn clean test` passed 560 tests (454 executed, 106 opt-in
skips). `MacModalWindowsFxTest,FractalResizeFxTest` passed 31 executed tests;
`DialogRoutingFallbackFxTest,FractalResizeFxTest` in an isolated build without the
native bridge passed 29 executed tests. Both graphical runs skipped only the two
separately gated fullscreen tests. No additional manual UI acceptance was
performed in this repair round; these checks are developer self-validation.

Full manual acceptance remains pending: light layout, live OS appearance and
accessibility changes, VoiceOver, all focus/keyboard combinations, native color panel
interactions, full-screen transitions, and mixed-DPI/negative-origin/display- edge
context menus on multiple physical displays. Windows/Linux and Intel Mac runtime checks
are unverified; the universal native library is compiled for both macOS architectures.
These gaps were closed by the [P2.4 acceptance](#p24-acceptance) on 2026-10-27.

The export-close Escape repair preserves Return on the safe default button.
An `NSButton` has one key equivalent, and setting the default button cell restores
Return, so assigning Escape to that same button cannot support both keys.
A local AppKit key monitor routes unmodified Escape only for the confirmation's
own window to **No, Return**. The monitor uses a weak session reference and is
removed on either completion or disposal, including owner closure. Keyboard
regressions dispatch native `NSEvent` key-down events through `NSApplication`
and check the false result, sheet cleanup and continued owner visibility.

Escape-repair developer checks on 2026-10-15 passed `mvn clean test` (561 reported, 454
executed, 107 opt-in skips) and the seven-class native desktop command above with
`-Dfractal.fx.fullscreen=true` (77 executed, no skips). Both runs had no
failures/errors. The final keyboard regression failed for Escape, while Return passed,
on an isolated build with the pre-repair native source; both keys passed with the
repair. The universal arm64/x86_64 bridge compiled with warnings treated as errors. In
the running application with a temporary profile, a 4000×4000 Julia export continued
after Escape dismissed its close confirmation and after Return dismissed a freshly
reopened confirmation. The PNG finished successfully and the application then closed
normally. These are developer self-validation results; fresh independent review and
verification remain required for the changed candidate. The broader P2.4 acceptance gaps
above were open at that time; fallback runtime checks were not repeated for this
native-only repair.

The JavaFX palette-preview repair on 2026-10-15 routes color, add/remove and position
edits through the existing validation callback. Only a fully valid draft reaches the
preview, using `previewStops()` rather than committed spinner values. A regression
compares every preview pixel across invalid text and color changes, add/remove,
correction and a subsequent color change before Apply. It failed against the incoming
implementation and passed after the repair. Developer checks passed `mvn clean test`
(562 reported, 454 executed, 108 opt-in skips), `FractalDialogsFxTest` in the active
desktop (7 executed, no skips), and an isolated build without the native bridge running
`DialogRoutingFallbackFxTest,FractalDialogsFxTest,MainMenuBarFxTest` (35 reported, 34
executed, one native-only overlap skip). All final runs had no failures/errors; the
expected missing-library fallback warnings were retained. Visible fallback inspection
checked invalid-text retention, Apply rejection, clearing the error and updating the
gradient after correction, and Escape cancellation. Color-change preview correctness was
checked by the pixel regression; selecting a color through the live JavaFX popup was not
established during this inspection. No Windows/Linux or Intel Mac runtime acceptance was
added. Fresh independent review and verification remain required for this changed
candidate.

### P2.4 acceptance

The owner accepted P2.4 on 2026-10-27. Manual acceptance ran on Apple Silicon
macOS against `main` at `02a1180` in an isolated application profile, with the
built-in Retina display and an external 1x display (LG FHD) placed both to the
right of it and to its left (negative origin). Most steps were driven through
desktop automation; the owner checked the remaining steps by hand.

Passed:

- Go to Coordinates: initial selection, an invalid draft kept on Return,
  correction with Tab and Return, Escape.
- Edit Palette: nonmodal window, system color panel with alpha, add and remove
  stops, Apply, Undo after Apply, Cancel.
- Help: a single window on repeated opening, Escape.
- Native `NSAlert` sheet for an invalid clipboard preset.
- Full screen with an open sheet or palette window, and its exit.
- Live switching to light appearance, Increase Contrast, Reduce Transparency
  and VoiceOver (owner).
- Go to Coordinates, palette, color panel and Help on the external display
  with a negative origin (owner).
- Canvas context menu on both displays, away from the bottom corners described
  below.

Acceptance found two Minor display defects, both fixed in PR #35: a new palette
stop showed a rounded midpoint such as `0.5249999999999999`, and the Go to
Coordinates hint showed the zoom with dozens of digits after wheel zoom.

Accepted platform limitation: when a window fills a display that sits next to
a taller display with a different bottom edge, a right-click within a few
points of the window's bottom corner nearest the outer edge makes AppKit place
the menu off that display. With the external display on the right, the menu is
clipped at its right edge (within about 5–12 pt of the bottom-left corner);
with it on the left in full screen, the menu flashes and disappears (within
about 45 pt of the bottom-right corner). A pure AppKit probe reproduces both
cases with `popUpMenuPositioningItem:` and `popUpContextMenu:`, and the menu
opens normally about 40 pt from the corner and in the middle of the edge. The
Java anchor coordinates were verified to be correct, so FractalLens does not
work around this AppKit placement.

Observation: a right-click on an inactive window only activates it, as for
other AppKit windows.

Independent review and verification were not separate workflow stages for this
acceptance. Windows, Linux and Intel Mac are covered only by the portable CI suite.

### Cross-platform startup and scene replacement coverage

Formula selection, curated destinations and Reset View cover the previous frame
until the replacement reaches full `RenderStatus.COMPLETE`, or finishes with
`FAILED`. Restoring a scene with a different formula uses the same cover. This
applies on Windows and Linux as well as macOS. The application icon also covers
the first render on every platform, both for a fresh scene and a restored
session. Startup resize or request replacement keeps the cover until full
completion; a failed render dismisses it so the error remains accessible.
Pan, zoom and ordinary later resize remain progressive; the status indicator
stays above the cover. This prevents new formula tiles from
being composited over pixels of the previous formula.

The AA sample cache admission budget includes conservative array headers,
alignment, growth slack, its hash table and current snapshot indices, rather than
phase payload alone. Reaching that budget preserves completed AA pixels and
rejects further samples; the next palette change samples them again in place.
Growth copies the arrays, so old and new arrays coexist briefly, and a snapshot
still in use keeps its generation of arrays alive; neither is charged to the
budget.

<a id="explore-julia-parameters"></a>
In a Julia view, **Render > Explore Julia Parameters…** opens a non-modal
Mandelbrot map. When the Julia GPU kernel can render the view, the map renders
on the GPU and automatically enables **Render > Julia GPU**; otherwise it renders
on the CPU (see [CPU parameter map](#cpu-parameter-map)). The map needs palette
coloring without Histogram Coloring or an orbit trap, outside deep zoom; in other
views the command explains this instead of opening the map.
The map is a single owned JavaFX utility window. Selecting Explore again
brings that window forward. The owner remains interactive. AppKit attaches
the map as a child window above its owner. Dragging the main window moves
the map with it (checked manually only). Minimizing the owner hides the map
with it. AppKit marks the map as a full-screen auxiliary window and hides it
on app deactivation.
On macOS without the bridge, JavaFX raises the panel only while the owner
has keyboard focus. It clears the floating level on focus loss and close.
Other platforms use standard JavaFX ownership.
The main window can close with the map open. While the map is open, the lower-left
badge shows only a dot and Standard. The mode stays selected after the map closes. Drag to vary the Julia constant at the current camera position,
Shift-drag for one-tenth sensitivity, or click to move to a new point.
The map is drawn in the main scene's palette, color scale and offset (stretched
eightfold for its 80-iteration limit, without histogram or orbit-trap coloring)
and is colored again whenever those settings change while it is open (Animate
Palette's moving offset is not followed). Until its CPU
preview is ready, the map shows the palette's first color.
The window uses the standard title bar and follows the system appearance and
accent color. The map is 360 × 247 logical points, inset from the window edges,
and shows the default Mandelbrot view (center −0.75, vertical span 2.4).
An **Explore / Path** segmented control above the map switches modes; one
segment is always selected. The segments are one Tab stop, and the arrow
keys switch between them. The panel keeps its
width in both modes; its height follows the rows of the selected mode. The
control is drawn by JavaFX in the macOS style (system accent for focus, no
AppKit control or SF Symbol inside the JavaFX window) and is the same on other
platforms; this is an accepted deviation from native controls (see UX-3 in
[editor history](../roadmap/COMPLETED.md#explore-julia-and-animation-export-ux)). Switching modes keeps the path draft, its selection, playback mode, duration and
**Slow near boundary**; leaving Path stops a running preview.

On macOS the floating map exposes a single accessibility toolbar in both
modes. Its children are the visible controls in scene order. Their parent
lookup stops at the toolbar, so AppKit can skip layout containers without
re-entering the window's child lookup. Each control retains its own subtree.
The role does not change the visual layout or keyboard focus order.

Run `scripts/ci/run-fx-tests JuliaGpuModeFxTest#pathExposesTheThreeInputFieldsToAppKit`
repeatedly in fresh JVMs. The test checks the native hierarchy in Explore
and Path, including the parent of each text field before and after adding a
point. Also check a fresh launch with an accessibility client and inspect
the JavaFX thread log. A populated tree can mask a callback stack overflow.

In **Explore**, below the map, **Re** and **Im** show the Mandelbrot marker's current coordinates
to three decimal places. The marker and coordinates follow the visible Julia
frame, including while a click, drag, undo, or redo is waiting for rendering.
Large off-map values use scientific notation.
**Move speed**, at the bottom in Explore, offers **Very slow** (0.25×), **Slow** (0.5×),
**Default** (1×), **Fast** (2×), and **Very fast** (4×). The selection is an
application preference. It takes effect on the next map click and does not
affect path previews. Each preset keeps
the adaptive slowdowns and smooth start and finish. For every preset, cruise
time grows in proportion to distance under comparable rendering conditions.
The speeds below are for **Default**. Other presets multiply them by their
selected factor, including the reduced speeds near the boundary and where
the Julia image changes quickly.
Speeds and distances of clicks and of the boundary slowdown are measured in
points of the original 280 × 192 map (2.4/191 parameter units each, about
1.29 points of the current map), so the speed in the parameter plane does not
depend on the map's drawn size; "map points" below means these points.
In quiet areas the point moves at 40 logical map points per second. With
**Default**, 72 points take about 2.0 s at 60–120 Hz, including acceleration
and braking. Where the displayed Julia frames change quickly, measured on edges
in a 64 by 40 sample of each frame, it slows down to
as little as 10 points per second; the speed falls within about 0.1 s and
recovers over about 0.4 s. Near the Mandelbrot set's boundary, where the Julia
set changes most for the smallest step, the speed also falls in proportion to
the distance from the boundary: from 40 points per second at 8 map points away to
3 points per second on the boundary. Outside the set the distance comes from the
exterior distance estimate (1,000 iterations), which also sees filaments thinner
than a map point; inside it comes from a 1,000-iteration sample of the map grid,
accurate to about a map point (a dent thinner than a point, such as the main
cardioid's cusp, is not resolved). This slowdown starts once the map's preview
is ready. A path that follows the boundary, such as one through Seahorse Valley,
takes several times as long as one through quiet areas. The click eases in over
140 ms. Near the target, a braking limit based on the remaining distance reduces
the step over the final 1.5 map points. At 0.01 map points or less, the next
frame uses the exact selection. A frame longer than 50 ms advances only as far
as a 50 ms frame.
During a drag, the point closes 5% of the remaining distance to the latest
pointer position every 8.33 ms (one 120 Hz frame), compounded over each frame's
time, so the motion takes the same time at any frame rate: a 25 ms frame closes
about 14%. The first frame of a motion counts as one step, and a frame longer
than 50 ms counts as 50 ms. The same motion continues after release, rendering the exact
drop position once the remaining distance is within 0.01 map points at the
gesture's scale. The scene is recorded after that frame is displayed.
Movement under four map points from the press remains a click.
Once a Julia view the map supports has finished rendering, the GPU kernel is
prepared in the background, which takes a fraction of a second. Once it is
ready, the map's first frame and a gesture started at once do not wait for
shader compilation. Opening the map during the view's first render or before
the kernel is ready waits for the rest of that work.
The Julia GPU kernel renders at full canvas resolution. A local filter, a
second GPU pass, dims isolated near-white pixels before publication. Pointer updates coalesce while a
frame is rendering.

When a click or drag reaches its target, the map records the point as one
history entry and the main view renders the exact CPU frame of that point with
the selected display quality, although **Render > Julia GPU** stays on. The last
GPU frame stays on the canvas until exact pixels replace it. PNG export becomes
available once the exact frame is ready. A new gesture cancels the exact render
and continues on the GPU. A resize, navigation, palette or iteration change
that interrupts it renders the changed view exactly, also after the map closed.
Closing the map does not stop it. If the exact render fails, the map pauses at
the settled point, and **Render > Explore Julia Parameters…** retries it. After
the exact frame has completed, the Julia GPU mode applies again: a resize, pan,
zoom, settings change or Undo/Redo with the map open shows a GPU frame, as does
opening the map.

Turning off Julia GPU, a kernel refusal or a GPU
error during exploration stops the gesture at the last published point and
keeps the same map and path draft. Exploration continues on CPU when supported.
A transient path preview returns to the committed scene. Fast GPU draft
exports still report GPU loss as an error. PNG export calculates the committed
scene on demand. Resizing or editing the main view with the map open keeps the
visible Julia point and the bright-point filter while the GPU can render.
Closing the map during a gesture while a resize, zoom, or pan is queued or
rendering keeps the changed view and renders the selected point exactly in it.
Restoring a saved scene or using Undo/Redo cancels any active map gesture.
Restoring Julia keeps the map open at the saved constant, paused if needed.
Escape or closing the map during a click or drag commits the last visible point
and renders its exact frame.

#### Julia parameter video path

Choose **Path** to draft a Julia video path. Click empty map space to append a
keyframe, or use **Add current** to append the main window's Julia constant.
Click near a keyframe to select the nearest one. The arrows beside **Point i
of n** reach even coincident or off-map points in insertion order. A gold
outline marks the selection. Drag a point to move it, or Shift-drag at
one-tenth sensitivity. Both coordinates and the spline update during the drag.
**Remove** selects the following point or, at the end, the preceding one.
Delete and Backspace also remove a point outside text fields.

<a id="julia-drag-recording"></a>
**Record a drag.** In Path, hold Option (Alt on Windows/Linux) when pressing
the primary mouse button and draw on the map. Release to append the stroke
as one undoable edit and select its endpoint. Escape, switching modes,
pausing or closing the map discards an unfinished stroke. Recording requires
two free slots and no pending coordinate edit or preview.

The editor keeps the press and release positions clipped to the map. It
reduces the trace to at most 64 editable points or the remaining capacity,
whichever is smaller. It compares distance from the segment with the distance
traveled back from the furthest position along it, so even straight-line
reversals count. It splits at the largest error until it reaches one logical
map point of tolerance or runs out of slots. Long strokes are also compacted
during capture using the same rule with a quarter-point tolerance and a
256-point budget, so fine detail can be lost. A stroke with
no distinct points after simplification leaves the path unchanged.
Recorded segments start linear with automatic pacing and no hold. Playback
uses the shared video timing and does not reproduce pointer speed.

Selecting a keyframe, by clicking, adding, the arrows or **Remove**, shows its
Julia frame in the main window, as do dragging it and applying typed
coordinates. The frame is temporary: the scene, its history and **Add current**
keep the committed Julia constant. A newer selection cancels a frame still
rendering, so a frame of an earlier selection never appears after it; during
a drag the frame in progress finishes and the latest position follows.
Choosing **Explore**, closing the map, removing the last selected point or
clearing the path restores the committed view. A new main-window render, such
as a pan, zoom or settings change, takes precedence and shows the committed
view without a further restore. While a resize or navigation waits to render,
a selection cancels an earlier keyframe frame still rendering and shows nothing
until that render, which keeps the committed view. On the CPU map the keyframe frame uses the
same approximate preview renderer as playback. Palette animation pauses while
a keyframe is shown.

Type or paste finite Julia coordinates into **Re** and **Im**. Negative values,
exponents and points outside the map are allowed. The fields show round-trip
binary64 text. Enter applies both values together. Escape reverts a pending
edit in both fields. With no pending edit or preview, Escape closes the map
even when a coordinate field has focus.
Until applied or reverted, edits stay in the session draft with inline feedback
and block point changes, **Clear Path**, **Preview** and **Export…**. The
draft retains duplicate points and signed zeros. Preview and export require
two distinct points (opposite zeros coincide) and a representable spline.
A hint explains a missing or invalid path.

The main window keeps the draft for the session, independently of the map:
the keyframes, the selected keyframe, **Playback**, **Slow near boundary** and the timing
that Preview and Export share: the **Duration** text, kept as entered even
while invalid, and the frame rate. Choosing **Explore**, closing and reopening
the map, switching to another fractal and back to Julia, or recovering from a
render failure keeps it. The other last accepted export settings are kept by
the same window.
**Clear Path** removes every keyframe after a confirmation; Cancel, the default
button, and Escape keep the draft unchanged, while **Playback**, **Slow near boundary** and
**Duration** stay set. An export already
in progress renders the path it started with, so editing or clearing the draft
does not affect it.

<a id="julia-keyframes"></a>
**Keyframes.** Insert Current After Selection inserts the committed Julia
constant after the selected point. Duplicate inserts a copy there. Both
select the insertion and stop at 1,024 points. Coincident copies remain
editable with the arrows and Re/Im fields. The highlighted copy wins a
map hit tie. Playback merges adjacent coincident points without a hold.

Move Earlier and Move Later shift the selection one position without wrapping.
Reverse Path reverses the whole list. In Closed path, Start Here rotates
the list to put the selected point first without changing direction.
Selection follows the point. Each change takes one undo step. The menu
requires a selection and locks during a drag, pending input or preview.
If Undo empties the path while Keyframes has focus, focus returns to the
map so the next keyboard Redo restores the point.

**Segment motion.** In Keyframes, choose Outgoing Segment (Curved or Linear),
Speed (Automatic, Constant or Ease In and Out) and Hold at Start (0, 10, 25
or 50% of the segment time). The hold shortens motion within the same duration.
Constant ignores Slow near boundary on this segment. Changing any speed from
Automatic or adding a hold replaces whole-path easing with segment timing.
Choose Ease In and Out on each segment that should accelerate and brake.

Settings follow the starting point through reordering and undo. A duplicate
inherits them. Only the last point in a coincident run controls the next
segment. Controls are disabled where there is no outgoing segment. Ping-pong
retraces the same motion in reverse, including holds.

<a id="julia-path-history"></a>
**Path history.** The ↶ and ↷ buttons undo and redo the last 100 point edits in
this window. With Path focused outside text fields, Edit → Undo and Redo
(⌘Z and ⇧⌘Z on macOS, Ctrl+Z and Ctrl+Shift+Z elsewhere) use the same history.
Text fields keep their own editing commands. The main window keeps scene history.
Pending coordinate text, dragging and preview lock path undo and redo.

A drag includes insertion on empty space. Moving an existing point restores
that point selected on undo. Selection alone and unchanged coordinates add no
step. Add current, applying both coordinates, Remove and confirmed Clear Path
each restore their before and after selections. Duration, frame rate and playback stay unchanged.
Closing the map keeps history. Replacing the project resets it. Project files
and recovery snapshots exclude undo and redo.

In Path, **Project → Save Project As…** saves the committed scene, path,
selection, pending Re/Im text, playback, timing and both formats’ accepted
settings to a [.fljp project](../architecture/JULIA_VIDEO_JOB.md#editable-projects).
The default filename is `Julia.fljp`. On macOS the save panel adds the
extension from the file type filter. If the chosen name lacks the lowercase
`.fljp` suffix, the editor shows an error and reopens the panel with a
suggested filename. Only the confirmed path is written. Cancel writes nothing.
**Open Project…** asks before replacing work. Cancel keeps the current draft.
Opening stops preview, shows the saved scene and keeps the saved point selected.
**Restore Previous Project** swaps back to the work replaced by the last open
in this window. Scene Undo remains separate. A running export keeps its snapshot.

**Recover Last Session** opens the most recent draft saved on normal main
window close, even if the map closed earlier. A blank default draft leaves
the previous recovery copy intact. Recovery is local and optional. Save a
project explicitly to keep multiple drafts or protect work against a crash.

**Playback** selects one cycle for both Preview and Export. **One way** (default)
travels from first to last. **Ping-pong** goes there and back within the same
duration. **Closed path** draws and follows a return segment through
the first point. With two points it behaves like Ping-pong. The two cyclic
modes omit a duplicate start at the end, so a looping player supplies that
frame on the next cycle. Preview plays once. Playback mode is locked during
preview and while a coordinate edit is pending.

Preview and Export share one duration, target frame rate, **Slow near
boundary** setting and timeline. **Duration** (5 seconds by default) accepts
the same values as the export dialog, more than 0 and up to 3600 seconds with
up to nine decimal places; an invalid entry stays in the field with an inline
message and disables **Preview** until corrected. The caption beside it shows
the frame rate (30 fps with MP4 available, otherwise 20 fps, by default), which is chosen in the export settings.
The primary **Export…** button opens the export settings with Path's duration
and frame rate; choosing **Continue…** there writes the accepted
duration and frame rate back to Path, even while the map is open, whereas
Cancel leaves Path unchanged. **Move speed** belongs to **Explore** only and
does not affect Preview or Export. **Slow near boundary** uses the video job's
Mandelbrot boundary field.

The **Preview time** slider selects the nearest sampled frame, from zero
through the last frame. Arrow keys step by one frame. Its readout uses the
nominal timestamp in seconds. Seeking prepares the same timeline in the
background and uses the latest request, including during boundary-field
preparation. During continuous seeking the current render finishes and
publishes before the latest requested frame starts. Intermediate requests
are discarded. The selected frame stays in the main window until **Stop**,
Escape, leaving Path, a change of accepted timing or a main-view render.
Path edits are locked while scrubbing. **Export…** remains available and
exports the full cycle. During playback the slider follows submitted frames.

<a id="julia-export-frame-preview"></a>
**Frame…**, beside the slider, renders the slider's frame as the export would
pass it to the encoder and opens it in **Export Frame Preview**. It uses the
resolution, quality and format of the last accepted export settings (choose
**Continue…** in **Export…** to accept new ones; the save dialog can then be
cancelled) with Path's current duration and frame rate. At 100%, one image pixel
covers one screen pixel without smoothing, so a 1920 × 1080 frame is 960 × 540
points on a 2x Retina display. Larger frames scroll or pan by dragging. The caption
gives the frame number, time, size and quality. GIF color reduction and MP4
compression are not included.

The window is non-modal and leaves the scrubbed frame in the main window. It is
a snapshot: later path or scene edits do not change it. Choosing **Frame…** again
replaces it and cancels a frame still rendering, even if the new request is
refused. Escape or closing the
window cancels it as well. Starting an export cancels a frame still rendering.
While an export runs, **Frame…** focuses its progress window instead. Settings
the export refuses are reported with the same reason. During playback the
button is disabled.

The secondary **Preview** button plays the draft in the main Julia view with
the export's frames and timestamps: frame `i` is due at `i / fps` and playback
lasts the actual duration `frameCount / fps`, as in the MP4 file; GIF delays
round each frame start to the nearest hundredth of a second. The duration
cannot change during playback. The playback clock starts once the first frame
is visible and keeps running while later frames render, so slow renders skip
intermediate frames without stretching the playback, and the first and last sampled frames
and any Ping-pong reversal are always shown. A last frame that appears only after the duration has passed
stays for one frame interval. Playback starts from the first keyframe: a keyframe frame not yet started is
dropped, and one still rendering is replaced by the first preview frame.
**Stop** or Escape ends playback and restores the
committed Julia view, as does finishing playback or closing the map. A new
main-window render ends playback and takes precedence. Palette animation pauses
during preparation and playback, and resumes afterward. Keyframe edits, keyframe
frames and playback leave scene history unchanged.

#### Export a Julia parameter video

After adding at least two distinct keyframes, choose **Export…** in **Path**.
**Export Julia Animation** keeps **Duration** directly below **Format**
when you switch between GIF and MP4. The macOS sheet shrinks to fit the
visible rows when you collapse **Advanced** or switch to GIF from expanded MP4
settings. The macOS sheet and JavaFX dialog start with MP4 when the native encoder is available, otherwise
GIF. The main window remembers the last submitted format and keeps separate
resolution, frame rate and quality settings for each format. Switching formats
retains unfinished edits while the dialog is open. Duration stays common.
Choose **Custom** to enter dimensions or a frame rate. Only active values
are validated. **Continue…** accepts the settings and opens the save dialog.
Cancelling the save dialog returns to those settings.

- **MP4** starts at 1080p and 30 fps. Other sizes are 720p, 1440p, 4K and Custom.
- **GIF** starts at 640 × 360 and 20 fps. Other sizes are 480 × 270,
  800 × 450, 960 × 540, 1280 × 720 and Custom.

While either settings dialog is open, a gold outline in the main view
shows the chosen resolution's framing. Shaded sides fall outside the export.
The inset compares the live view (gray) and export (gold), including extra
area beyond the window for wider output. Both grids share the center and
vertical span. Their horizontal spans scale with `(width - 1) / (height - 1)`
in render pixels. Invalid dimensions hide the guide. Closing settings removes
it without changing the camera, scene, history or encoded pixels.

The live estimate shows frame count, actual duration and estimated storage.
For both formats the progress window shows completed frames and, after the
first frame, average export speed in frames per second and estimated time
remaining. Speed includes rendering and encoding up to frame acceptance,
excluding preparation and finalization. The final average stays visible on
success. If the destination runs low on space before or during export, the
settings reopen with an error so you can retry in another folder. After a successful
export the progress window stays open until it is closed, its view closes or
that view starts another export.

The job uses the current Julia scene and the map's **Playback** and
**Slow near boundary** settings. **Standard** (Base) and **High** (Antialiased) render offline on the CPU.

For **GIF**, available on every platform, select a `.gif`
file in the save dialog. The animation loops forever, each frame has its own
palette of up to 256 colors, and the frame rate is limited to 50 frames per
second because GIF stores frame delays in hundredths of a second. For GIF the
dialog shows the playing time of the encoded delays, rounded to hundredths of a
second. The size estimate is an upper bound. You can keep using the main window, and the export
continues if the parameter map closes. **Cancel** waits for rendering to stop and for the palette of the frame being
encoded (up to about a second for a 4K frame);
the file is written to a staging file beside the destination and replaces it
only when complete, so cancellation or failure preserves an existing file. Each
export starts from the first frame. Closing the main window also cancels the
job. A failed export returns to the settings in the main window
with the submitted values so you can correct them or choose another destination.

For a full-color video on macOS, choose **MP4** and use **Advanced** to set
the codec (**H.264** by default, or **HEVC**) and target average bitrate (1–240 Mbps,
default 20 Mbps). Select an `.mp4` file in the save dialog. Custom dimensions
must be even, and AVFoundation checks the selected size, frame rate and bitrate
before rendering. The size estimate uses the target bitrate and can differ
from the final file. On cancellation or failure, an existing destination is
preserved. If the macOS encoder does not stop within 10 seconds, the dialog closes
and new MP4 exports are refused until it does
([details](../architecture/JULIA_VIDEO_JOB.md#macos-mp4-encoding)).
Each MP4 export starts from the first frame. When the native encoder
bridge is unavailable, the format menu explains why MP4 is disabled and GIF
remains available.

**Draft (GPU)** (Fast GPU draft) renders approximate single-precision frames with the Julia
GPU kernel to check the motion quickly. It is offered only while the main
window's GPU runtime is available (otherwise the quality menu shows it disabled
with the reason); it is never replaced by CPU frames. Boundary details can
differ from Base and flicker, the estimate ends with "Approximate GPU draft",
and the job manifest (the GIF comment or the MP4 user comment) records the
draft quality, GPU kernel, bright-point filter and device. **Reduce isolated bright points**
appears only for this quality and runs the bright-point
filter of Explore Julia Parameters on every frame. The settings are checked at
the keyframes; before rendering, the export checks every frame of the timeline
(orbit traps, palette, at most 10,000 iterations, the view's single-precision
limit, `c` within ±4 and the GPU memory budget) and refuses the job with the
first unsupported frame. If the GPU becomes unavailable during the job, the
export stops with an error and preserves an existing destination. The save
dialog suggests `Julia draft.gif` or `Julia draft.mp4`.

Histogram coloring is unavailable for video because each frame would normalize
its colors separately.
See [Julia video job](../architecture/JULIA_VIDEO_JOB.md) for the file format.

### CPU parameter map

Where the GPU kernel cannot render the view (no usable Vulkan device, as on
Windows and Linux today, the GPU disabled with `-Dfractal.gpu.enabled=false`, or
a view beyond the kernel's FP32 precision), the map renders its frames with the
CPU preview and leaves **Render > Julia GPU** off. Opening the map keeps the
current frame on screen; the first gesture replaces it. Gestures, pacing, the
marker and coordinates, move speed and history work as on the GPU.

During a gesture each frame calculates binary64 samples on a grid with the
view's center and `s` times its pixel spacing, colors them with the scene's
palette, applies the same bright-point filter at that resolution and shows each
sample as an `s` by `s` block of canvas pixels (nearest sample). The scene's
iteration limit is kept. The scale `s`, from 1 to 8, is the finest whose samples
are predicted to cost at most 25 ms, from the cost per sample of the previous
CPU frame (40 ns per sample is assumed before the first one), so a slower view,
a larger canvas or a higher iteration limit renders coarser rather than slower.
These frames are approximate and cannot be exported themselves.

When the point settles, the map records it as one history entry and the main
view renders the exact frame of that point with the selected display quality;
that frame can be exported. A new gesture cancels it. Resizing, zooming or
panning the main view with a CPU map open renders the main view exactly and
keeps the map open. While a CPU map is open, for its final point, and for a
resize or navigation requested while it was open that renders after it closes,
the main view renders on the CPU even if **Render > Julia GPU** is turned on (for example
after zooming back into the kernel's range); the mode applies once the map
closes, and turning it off keeps the CPU map open.
Histogram Coloring, an orbit trap or deep zoom pauses the map with an
explanation. Returning to a supported view resumes exploration automatically.
If a CPU path preview fails after submitting a frame, playback stops and the
canvas returns to the committed scene while the map stays paused.
If rendering fails on CPU, choose **Render > Explore Julia Parameters…**
to retry in the same panel. The path draft survives the pause.

### Journey Video

File → Journey Video… opens a modeless JavaFX editor with system decoration
and platform file choosers. The editor follows the system light or dark
appearance and accent color while open and refreshes both on reopening.
On macOS its Open, Save As and Export GIF panels are standalone
application-modal dialogs rather than sheets, because a sheet is much wider
than the narrow editor. Windows and Linux keep the editor as the owner.
Add Current View captures the main scene. Escape
or close during export requests cancellation. Closing the main window also
cancels the job. See [Journey video](../architecture/JOURNEY_VIDEO.md) for
the project, frame cache and playback rules.
