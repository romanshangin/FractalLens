# FractalLens project instructions

## Communication and repository language

- Speak Russian to the user, using the informal form of address.
- Use English for all repository content: production comments, Javadocs, tests,
  test names/comments, assertions, UI/error/log messages, documentation,
  benchmark notes, commits and new identifiers. Add Russian only for explicitly
  requested Russian localization.
- Report what changed, why, checks performed and remaining gaps. Do not claim full
  verification with missing/failed required tests or unchecked relevant visible
  behavior. Distinguish implementation completion from verification completion.
- Distinguish product defects from environment failures with concrete evidence.
- "Continue" means execute the next clear accepted-plan or `ROADMAP.md` item,
  not repeat the plan.

## Project overview and sources of truth

FractalLens is a JavaFX desktop fractal explorer: Mandelbrot, Julia, Burning
Ship, Tricorn and cubic Multibrot; arbitrary-precision Mandelbrot/Julia deep
zoom; progressive cancellable CPU rendering with frame reuse, antialiasing and
palettes; sessions, bookmarks, undo/redo and PNG export; optional LWJGL/Vulkan
GPU rendering (macOS MoltenVK, disabled by default); native macOS
AppKit/Objective-C integration and launcher. It ships macOS/Windows
distributions and keeps Linux code portable.

It is a single Maven module with Java module `com.shangin.fractal`
(`src/main/java/module-info.java`). The main class
`com.shangin.fractal.app.FractalLauncher` starts JavaFX through
`FractalFxApplication`; `FractalApplication` is a plain-Java compatibility entry
point using the same bootstrap. Java, JavaFX, JUnit and LWJGL versions come from
`pom.xml` properties.

Keep portable Java, JavaFX and CPU rendering compatible with macOS, Windows and
Linux. The roadmap and its linked plans define packaging and hardware
acceptance targets. macOS-specific
AppKit integration must degrade safely elsewhere.

| Source | Owns |
| --- | --- |
| [ROADMAP.md](ROADMAP.md#execution-order) | Work order, milestone and active feature requirements |
| [Acceptance](docs/roadmap/ACCEPTANCE.md) | Pending checks for implemented features and platform limitations |
| [Completed work](docs/roadmap/COMPLETED.md) | Historical decisions, implementation and scoped acceptance evidence |
| [Performance](docs/roadmap/PERFORMANCE.md) | GPU platform gates, research dependencies and promotion criteria |
| [Backlog](docs/roadmap/BACKLOG.md) | Deferred features and their requirements |
| `pom.xml` | Dependency/plugin versions, Maven profiles, launch/test settings |
| `docs/platform/MACOS_RUN.md` | macOS launch and application identity |
| `docs/platform/MACOS_UI.md` | Current UI behavior and native/JavaFX boundary |
| `docs/platform/GPU_RUNTIME.md` | GPU scope, runtime flags and CPU fallback |
| `docs/architecture/SESSION_FORMAT.md`, `PNG_EXPORT.md`, `SCENE_GALLERY.md`, `JULIA_VIDEO_JOB.md` | Scene file format, history, bookmarks; export pipeline; Interesting Places catalog; Julia video timeline and job manifest |
| `docs/development/CI.md`, `TASK_ORCHESTRATOR.md`, `PUBLICATION.md`, `LONG_RUNS.md` | CI, task workflow orchestration and evidence reuse, evidence publication and secret exposure response, sleep inhibition for long runs |
| `docs/packaging/RUNTIME_PACKAGING.md` | jlink/jpackage DMG/EXE runtime artifacts |
| `benchmarks/README.md`, relevant `*_BENCHMARK.md`, `*_VALIDATION.md`, `*_RESULTS.md` | Measurement protocols and evidence |
| `scripts/README.md` | Build, CI, packaging, publication, quality, benchmark and orchestration tools |
| Existing tests | Executable behavioral contract |

Resolve source conflicts explicitly: identify stale documentation/tests or an
intentional task change, prefer the contract's owning source, and report conflicts
that affect implementation or verification. Do not duplicate `pom.xml` version
declarations without a specific reason.

A direct user task takes precedence over autonomous roadmap selection; use the
roadmap for that task's requirements, dependencies and acceptance. An unspecified
"continue" follows the execution order in `ROADMAP.md`, section "Remaining work
by function". Do not start lower-priority optimization with open dependencies or
decision gates. Task workflows may strengthen, never weaken, these project
constraints.

Keep historical benchmark results tied to their original implementation. Record
new experiments separately with environment, inputs, code state and decision.

## Roadmap maintenance

- Keep `ROADMAP.md` at **500 lines or fewer**, including blanks. Check with
  `python3 scripts/quality/check_roadmap.py` before handoff.
  Move detail to the owning document before exceeding the limit. Preserve
  readable wrapping and every requirement.
- Keep the milestone, execution order, short next actions and active feature
  criteria in the root file. Follow the linked plan before selecting work.
  Keep one authoritative checklist per task. Link to it from the queue.
- Use one execution row per independently scheduled task. Keep its ID stable,
  assign a milestone, priority and status, list outstanding prerequisite IDs
  and link the next action to its goal, scope and acceptance criteria.
  Use separate checklist items for independently verifiable outcomes.
  Resolve dependencies when their required scope passes and remove references
  to retired rows. Record platform-specific blockers in the linked plan.
  See [queue format](scripts/README.md#roadmap-checks).
- Move deferred proposals to the backlog and detailed experiments to the
  performance plan. Keep protocols and results in `benchmarks/` and current
  product contracts in their architecture or platform documents.
- On implementation, move outstanding checks to the acceptance plan with
  their dependencies, platform scope and blockers. Keep research gates with
  their experiments. Record accepted work in the history with evidence links
  and update the queue in the same change. Never close an untested platform.
- When moving entries, preserve IDs, dependencies, decisions, acceptance
  criteria and evidence scope. Compare checklist items against the base,
  account for every status change and check incoming and outgoing links
  including anchors. Implementation reports the line count and migration
  checks. Review checks for lost requirements and stale links. Verification
  uses the linked acceptance criteria for the affected scope.

## Repository map

- `src/main/java/com/shangin/fractal/`: Java packages (see "Architecture constraints").
- `src/main/macos/`: AppKit bridge (`Fractal*.m`), Dock launcher `FractalLauncher.c`, `Info.plist`.
- `src/main/resources/com/shangin/fractal/`: app icons, GLSL compute shaders (`gpu/*.comp`), JavaFX CSS.
- `src/test/java/`: JUnit tests mirroring main packages; benchmark mains (`*Benchmark.java`).
- `.github/workflows/`: CI (see `docs/development/CI.md`); `.qodana/` with
  `scripts/quality/`: Qodana baseline and acceptance; `packaging/`: runtime-artifact
  license inventory; `design/app-icon/`: icon sources.
- `target/`, `node_modules/`, `.idea/` and raw benchmark output are not source; do
  not edit or commit them.

Main runtime flow: `FractalLauncher` -> `FractalFxApplication` -> `MainView`
(menus/indicators) -> `FractalView` (input/camera/debounce) ->
`FractalRenderController` -> `FractalRenderService` ->
`PrecisionSelectingRenderBackend`, which picks `DirectDoubleRenderBackend` when
doubles are safe and a deep-zoom backend otherwise. Batch progress uses the
caller executor (FX in the UI); stale generations never publish.
`FractalColorizer`/`coloring` colors frames; `FractalSurface`/`SurfaceBuffer`
displays them. `scene/FractalScene` is the reproducible state behind session
restore, bookmarks, shared presets, undo/redo and export.

## Build and run

```shell
./mvnw compile              # on macOS also builds the AppKit bridge
./mvnw compile javafx:run   # run the app; needs a graphical session
```

- macOS profiles activate automatically; `scripts/macos/build-macos-menu` compiles
  the Objective-C bridge during `process-classes` (needs Xcode Command Line
  Tools), and `javafx:run` uses `scripts/macos/macos-java` so the Dock shows
  `FractalLens`. On Windows, `runtime-windows` adds LWJGL natives (no Vulkan path).
- GPU toggles such as `JAVA_TOOL_OPTIONS=-Dfractal.gpu.mandelbrot.enabled=true`
  are in `docs/platform/GPU_RUNTIME.md`; installers in
  `docs/packaging/RUNTIME_PACKAGING.md`.

## Project rules

- Inspect existing flow, dependencies and object lifecycle before editing.
- Make the smallest correct change; do not refactor unrelated code.
- Keep public APIs stable unless the task explicitly requires a change. Reuse abstractions
  instead of adding parallel logic.
- Use the JDK/existing dependencies when reasonable. Justify any new dependency,
  check modular-build and all-platform compatibility, run available platform
  checks and identify platforms not actually verified.
- Prefer readable code; keep methods/classes focused.
- Leave no temporary diagnostics, experimental switches or benchmark code in the
  production path without an explicit purpose.
- Never hide failures, failing tests or unexpected warnings to pass validation.
  Suppress warnings only narrowly, with an understood, unavoidable and documented
  reason.
- Add/update tests for observable behavior changes; fix root causes.
- Update docs for changes to visible behavior, platform support, launch/test
  commands, benchmark protocols, roadmap acceptance, fallback paths or
  precision/performance decisions.
- Complete roadmap items only after acceptance passes. Proposals/expected
  speedups are not completed features.

### Privacy and published data

- Before committing new/generated evidence, run the Git policy's publication
  checks; keep `scripts/publication/public_benchmark_files.json` and the benchmark
  index consistent. Never attach personal self-hosted runners or expose secrets
  to pull requests.
- Per `docs/development/PUBLICATION.md`, archive raw logs, dumps and unselected
  evidence privately; publish only reviewed, explicitly selected sanitized data,
  label redacted derivatives, and never imply private inputs are public or
  historical checks were rerun.
- Never commit credentials, tokens, private keys, recovery codes or other
  secrets. Inspect new evidence, logs, reports and generated files for secrets
  and personal machine data; GitHub masking is insufficient.
- Explicitly approved public identity:
  - Surname: `Shangin`, including `com.shangin` and `com.shangin.fractal` identifiers.
  - Contact email: `shangin.ro@gmail.com`.
  Do not rewrite history solely to remove these. This exception permits no other
  personal/machine data, including prohibited fields containing an allowlisted
  value. Expanding the allowlist requires explicit user approval.
- Apart from that email, never publish login names, home directories, email
  addresses, computer/host names, serial numbers, hardware UUIDs, MAC addresses,
  private/public IPs or machine-specific temporary/workspace paths in repository
  files, evidence, Actions logs or uploads. Use repository-relative paths or
  `${USER_HOME}`, `${PROJECT_DIR}`, `${TEMP_DIR}`.
- Benchmark provenance may contain only reproducibility-relevant details:
  OS/version, architecture, CPU/GPU model, core/memory counts, driver/runtime
  versions, power/thermal state. Filter system reports to these fields; never
  upload unfiltered hardware/software profiler output.
- For a live secret, or before publishing historical/generated evidence, follow
  "Secret exposure response" in `docs/development/PUBLICATION.md`: revoke/rotate
  first; file deletion neither removes history nor invalidates credentials.
  Shared-history rewrites and published log/artifact deletion require explicit
  owner authorization.

## Architecture constraints

Preserve package boundaries; move responsibilities only for a clear reason.

| Area | Responsibility (key types) |
| --- | --- |
| `app` | Startup/integration: launchers, last-session and bookmark stores, macOS app menu, icon, runtime-artifact smoke entry |
| `scene` | Immutable `FractalScene` and settings records, `FractalSceneJson`, `SceneHistory` (undo/redo) |
| `formula` | `FractalFormula` implementations, presets, destinations, samples |
| `math` | Coordinates/numeric types: `PreciseComplex`, `BigDecimal`-based `Viewport` |
| `render` | CPU/deep-zoom rendering, reuse, progress publication: `FractalRenderService` (lifecycle, generations), `RenderBackend` implementations, `RenderBudget` (workers and caches shared by views), `FrameReusePlanner`, `FrameReprojection`, `RenderGrid`/`RenderTarget` |
| `config` | Iteration-limit policies (adaptive limit) |
| `controller` | `FractalRenderController`: camera bridge, iteration policy, reuse, recoloring, `RenderStatus` |
| `ui` | JavaFX presentation, input, menus, dialogs: `MainView`, `FractalView`, `FractalSurface`, AppKit wrappers (`Mac*`), FX-launched benchmark mains |
| `coloring` | Palettes, gradients, smooth/histogram/orbit-trap coloring |
| `export` | `AdaptivePngExportService` (tiled high-res), `PngExporter`, interactive AA service |
| `gpu` | Optional Vulkan/LWJGL runtime: MoltenVK session, Mandelbrot/palette kernels, precision gate, diagnostics |

UI must not implement fractal math; formulas must not depend on JavaFX; CPU
execution must not require GPU code.

### Rendering and concurrency

Asynchronous, cancellable rendering requires accounting for old/new scene races
in rendering, orchestration, transitions, publication, cancellation and lifecycle.

- Never publish tiles, progress or frames from cancelled/superseded generations.
  Scene changes, resize, pan, zoom and reset must not receive stale pixels.
- Preserve atomic publication against seams, bands and mixed frames.
- Keep calculation, worker waits and heavy I/O off the JavaFX Application Thread;
  mutate its scene graph only there. Native callbacks from other threads dispatch
  application actions through `Platform.runLater`.
- Explicitly close `AutoCloseable` resources, executors and native handles;
  unregister listeners when their owner lifecycle ends.
- Verify idempotent close and cancellation during partial work. A cancelled
  coordinator `Future` is drained only after registered workers actually stop.
- Reuse changes must cover pan in every direction, no overlap, zero shift, resize,
  antialiasing and iteration-limit changes.
- Judge publication optimizations by gesture-to-visible latency, not throughput alone.

### macOS integration

Prefer native macOS behavior; retain a working JavaFX fallback.

- Do not imitate standard window buttons, title bars or system menus. Keep
  standard JavaFX decoration so AppKit provides the native frame/controls.
- Native bridges must preserve Windows/Linux and startup on library-load failure.
  Keep the JavaFX context-menu fallback when AppKit is unavailable.
- Use popup coordinates relative to the owning content view, in logical points;
  account for its flipped coordinates. Never multiply by Retina scale or convert
  via primary-display height.
- Cancel native menu sessions on close, replacement, resize, window movement,
  focus loss and scene detachment.
- JNI/Objective-C callbacks must not mutate JavaFX UI directly.
- Launcher changes must preserve JVM/application arguments, `@argfiles`,
  `JDK_JAVA_OPTIONS`, exit status and paths with spaces; never modify the installed JDK.
- Identity acceptance requires the visible Dock tooltip `FractalLens`; process
  name/`localizedName` is insufficient.
- Preserve `./mvnw compile javafx:run` development launch (`javafx-maven-plugin` run goal).

### GPU rules

GPU rendering is optional; CPU is the default and mandatory fallback.

- Local speedup alone cannot justify enabling GPU by default.
- Every GPU change needs a CPU reference and conformance check. Never weaken
  precision gates for performance or tolerate mismatches where exact output is required.
- Report unavailable devices/capabilities accurately; fall back to CPU.
- Do not generalize Apple Silicon results to Intel/AMD Mac or Windows.
- Opt-in native GPU tests do not replace the portable CPU suite.
- Promotion requires passing the correctness, latency, throughput, memory
  and platform gates in the [performance plan](docs/roadmap/PERFORMANCE.md).

## Numerical correctness and deep zoom

Numerical correctness takes priority over local performance gains.

- Preserve decimal viewport inputs; never prematurely convert to `double` or
  reconstruct exact coordinates from rounded values.
- Validate coordinates, scale, dimensions and iteration limits before expensive work.
- Preserve center, pixel spacing, dimension parity and mapping when changing grids.
- Mandelbrot assumptions need separate proof for Julia, Burning Ship, Tricorn or Multibrot.
- Julia uses pixel `z0` and fixed `c`; perturbation uses `delta z0`, not a copied
  Mandelbrot `delta c` formulation. Do not use Mandelbrot cardioid/interior shortcuts.
- Julia backend selection cannot rely on viewport spacing alone: orbit precision
  can fail near the critical point.
- Keep exact fallback correct and bounded; never silently publish approximate wrong frames.
- Formula/precision changes need sample and complete-frame checks at known coordinates.
- Small frames do not prove realistic-window usability. Measure realistic frames
  and time to first visible progress.

## Testing rules

Match validation to risk. Use the checked-in pinned Maven Wrapper: `./mvnw` on
macOS/Linux, `mvnw.cmd` or `.\mvnw.cmd` on Windows. Commands below use POSIX form;
system `mvn` is not recorded validation. Surefire sets
`fractal.gpu.enabled=false`, so tests are CPU-only by default.

### Mandatory sleep inhibition for long tests

All long-running tests (multi-minute suites, sustained checks, runs of unknown
or extended duration), especially performance/benchmark campaigns, MUST keep
both system and display awake with temporary OS-level inhibition on the machine
running them, following `docs/development/LONG_RUNS.md` (platform methods,
pre-run checks, cleanup). On macOS wrap the whole command in
`caffeinate -di <command>`; bare `caffeinate -i` does not protect the display.
If protection fails or the graphical session locks, stop affected measurements
and report an environment blocker. The protection must end with the run; never
change persistent sleep settings or leave a detached keep-awake process.

### Targeted tests

Run nearest tests first during development. In sessions outside the orchestrator
start Maven and script checks through the check runner, so later stages can
[reuse the result](#reusing-automated-execution-evidence):

```shell
node scripts/orchestration/check.ts -- ./mvnw --batch-mode --no-transfer-progress -Dtest=RelevantTest test
```

Separate multiple classes with commas. Use the union of applicable rows,
including deletions and both sides of moves. The task can require extra checks.

| Change | IMPLEMENT and IMPLEMENT_FIXES | After independent CLEAN, before delivery |
| --- | --- | --- |
| Source, resources or native code | Compile affected code, nearest regression and affected subsystem tests | Portable, full JavaFX, applicable fallback, GPU, native, benchmark and visible acceptance |
| Tests under src/ | Compile and run changed tests and affected neighbors, including failure paths | Same suites as source |
| Maven, dependencies, module or build wrappers | Clean compile/test-compile and selected build and behavior checks | Clean portable, affected script suites, JavaFX and applicable fallback |
| Scripts and hooks | Matching script tests below and focused reproducer | Require matching results, plus build rows for build wrappers |
| Documentation only | Check requirements, links, roadmap and publication hygiene | Confirm hygiene, no unrelated application suites |

After a failed review or validation, apply the table to the files changed since
the reviewed revision and repeat every check that failed. Do not repeat checks
of unaffected areas. Their earlier results remain developer evidence, and the
full suites after CLEAN cover the complete candidate. A repair limited to
Markdown needs no application test.

Before CLEAN never run full portable, FX or fallback suites, including direct
equivalents. Use explicit affected class selectors in both JavaFX modes, e.g.
`scripts/ci/run-fx-tests MainMenuBarFxTest` and on Mac
`scripts/ci/run-fx-tests --fallback MainMenuBarFxTest`. No wildcards or omitted
selectors. Report selection rationale, exact commands, fresh results, cache hits,
skips and outstanding checks. Task failures or missing available focused checks
block READY_FOR_REVIEW. Report unavailable desktop or hardware checks as gaps.

After CLEAN follow [the validation sequence](docs/development/TASK_ORCHESTRATOR.md#post-clean-validation)
even when independent VERIFY is explicitly skipped. Require all applicable
results for this candidate, including manual acceptance. A missing, skipped or
failed required check blocks delivery. Repairs require focused checks, a fresh
independent review and full validation of the new candidate. Suites whose
recorded PASS still covers the new candidate are not repeated.

### Portable test suite

After CLEAN and before delivery for changes under `src/` (production, resources including CSS,
shaders/native sources, tests), or to `pom.xml`, `.mvn/`, `mvnw`, `mvnw.cmd`, run
`./mvnw test` as the recorded check:

```shell
node scripts/orchestration/check.ts --check portable-suite
```

After build/dependency/module changes or possible stale output, use
`./mvnw clean test`:

```shell
node scripts/orchestration/check.ts --check portable-clean
```

Targeted tests never replace this suite. Also run applicable opt-in JavaFX, GPU,
native and benchmark checks. For `scripts/` changes, run matching script tests.
Build/CI wrappers such as `scripts/macos/build-macos-menu` and
`scripts/ci/run-ci-tests` also require the full portable suite. Documentation-only
changes need no application suite. If environment failure or a user constraint
blocks it, report the limitation and exact checks run; do not imply full validation.

CI runs `./mvnw --batch-mode --no-transfer-progress -Dfractal.gpu.enabled=false clean test`
through `scripts/ci/run-ci-tests` on Ubuntu (`ci.yml`) and macOS/Windows
(`portable-ci.yml`); see `docs/development/CI.md`.

### Script tests

Run from the repository root for each changed directory:

| Changed directory | Command |
| --- | --- |
| `scripts/orchestration/` | `node --test --test-reporter=tap scripts/orchestration/test_task_orchestrator.ts scripts/orchestration/test_validation_evidence.ts` (Node.js 24 or later) |
| `scripts/benchmarks/` | `python3 -m unittest discover -s scripts/benchmarks -p 'test_*.py'` |
| `scripts/publication/` | `python3 -m unittest discover -s scripts/publication -p 'test_*.py'` |
| `scripts/quality/` | `python3 -m unittest discover -s scripts/quality -p 'test_*.py'` |
| `scripts/packaging/` | `python3 scripts/packaging/test_package_runtime.py -v` |
| `scripts/ci/` | `bash scripts/ci/test-run-ci-tests` and `bash scripts/ci/test-run-fx-tests`; for PowerShell changes also `scripts/ci/test-run-ci-tests.ps1` in a PowerShell session |
| `scripts/macos/` | `python3 scripts/macos/test_macos_launcher.py` (macOS with native developer tools) |
| `.claude/settings.json` hooks | `python3 .claude/hooks/test_guard_main_branch.py` |

Analyzer tests do not run campaigns; PowerShell on macOS is not Windows acceptance.
Identify unrun platform-specific script tests.

### Reusing automated execution evidence

`scripts/orchestration/check.ts` records automated checks and returns a matching
earlier PASS without running it. It serves orchestrated stages and separate
sessions alike. All sessions in one checkout share the results, and
`scripts/ci/run-fx-tests` records there by itself. Before running a required
check in any stage, list what is current and what is missing:

```shell
node scripts/orchestration/check.ts --status
```

A PASS is reusable only with the same check definition, environment and intact
log. Maven tests and the JavaFX wrapper also need identical files except
Markdown outside `src/` and `.mvn/`, which neither the build nor a test reads
(`BuildInputsTest`). A
changed base alone does not invalidate them. Every other check needs the exact
candidate. A `--no-reuse` result shows as `NOT REUSABLE`; verification runs
that check again. See "Automated check evidence and reuse" in
`docs/development/TASK_ORCHESTRATOR.md`.

Prose handoffs are insufficient. Do not repeat valid PASS for confidence alone,
and never waive a required check by hand because an edit looks harmless: let the
runner decide. Reuse waives no portable, subsystem, visible or
independent-review requirement; a required skip is not PASS.

### JavaFX and visible behavior

Model tests alone cannot validate visible UI changes.

- Add/update appropriate JavaFX tests. Inspect the running app for layout, system
  menus, window-manager, appearance, focus or animation behavior.
- Check light/dark appearance for color/native-material changes.
- Check dialog focus, Enter, Escape, Cancel, Apply and validation errors; preserve
  invalid drafts for correction.
- Fractal changes/Reset View must not expose stale or mixed pixels.
- Remove loading only after full `RenderStatus.COMPLETE`, or finish correctly on `FAILED`.
- Viewport-dependent menu tests must await initial rendering before actions.
- Explicitly list unchecked visual behavior.

JavaFX integration is opt-in: `*FxTest` classes (mostly `ui/`, a few in `app/`)
are gated by `@EnabledIfSystemProperty(fractal.fx.tests)`. On macOS/Linux run
them only through the wrapper:

```shell
scripts/ci/run-fx-tests RelevantFxTest
```

Without a selector it runs every `*FxTest`; further arguments may only be
`-Dfractal.<name>=<value>` properties (for example `-Dfractal.fx.fullscreen=true`).
It returns a recorded PASS that still applies; `--fresh` as the first argument
repeats the run.

On a Mac with at least 8 cores the complete suite has two phases, and every class
keeps its own JVM. The first phase runs one class at a time. The second runs
classes tagged `parallel-desktop` in three JVMs. Tag a new class only if it needs
neither a focused window, native menus or panels, nor the system clipboard, and
passes repeatedly in the complete suite. Tag its methods that need real focus
`exclusive-desktop`; they stay in the first phase. Untagged classes run there too.
On macOS, `scripts/ci/run-fx-tests --fallback [<selector>]` checks the JavaFX
fallback without the AppKit bridge: it builds an isolated copy of the candidate
with `-P'!macos-native-menu' -Dfractal.fallback.tests=true` and defaults to the
fallback routing classes from `docs/platform/MACOS_UI.md`.
Each phase runs `./mvnw --batch-mode --no-transfer-progress -Dfractal.fx.tests=true
-Djavafx.cachedir=<fresh temp dir> -DreuseForks=false -Dtest=<selector> test`,
under system and display sleep inhibition (macOS `caffeinate -di`; Linux
`systemd-inhibit` with `gnome-session-inhibit`, refusing to start without
both). On Windows run that Maven command with a fresh
`fractallens-fx-<task>` directory in `$env:TEMP` (avoids other runs' `.lock`
interference; never publish the resolved path).

- JavaFX tests and JavaFX-initializing benchmarks need an active graphical
  session (macOS-native ones, a macOS one).
- Agent sandboxes on macOS never provide one: the Claude Code Bash sandbox and
  the Codex Seatbelt sandbox deny WindowServer access, so JavaFX finds no screens
  (`Screen.getMainScreen`). Never start a JavaFX run inside them, not even as a
  probe. Run the wrapper outside the sandbox as a direct command with no `cd`,
  `&&`, pipe, redirect or `bash` prefix: in Claude Code it then matches the
  `sandbox.excludedCommands` entry described in `scripts/README.md`; in Codex,
  request escalated execution for it.
- Orchestrated REVIEW and VERIFY cannot leave their sandbox. They never run
  JavaFX checks. After CLEAN the controller runs `fx-suite` and applicable
  macOS `fx-fallback-suite` checks outside the sandbox. If the desktop is
  unavailable, [resume with external results](docs/development/TASK_ORCHESTRATOR.md#resume-and-human-verification)
  for independent VERIFY on the same candidate. Missing coverage blocks
  delivery. Explicit VERIFY skip requires sufficient automated results.
- JavaFX-initializing benchmarks have no wrapper; run them only where commands
  reach the desktop session directly, otherwise report them unverified.
- Wrapper exit 4 (no screen), exit 3 (Linux without a display) and exit 5
  (Linux without the sleep inhibitors) are environment limits, not product failures; rerun unchanged in the desktop
  session or report the check unverified.
- `-DreuseForks=false` is needed when combining suites that call `Platform.exit()`.
- `No toolkit found`, Prism, CVDisplayLink, `Screen.getMainScreen` and cache `.lock`
  failures may be environmental; classify with evidence before blaming the product.
- A skipped test is not a pass.

### GPU tests

Run native GPU tests (`*NativeTest` in `gpu/`) separately:

```shell
./mvnw -Pgpu-smoke test     # native GPU smoke
./mvnw -Pfp32-native test   # FP32 precision, MandelbrotPrecisionNativeTest
```

Results apply only to the tested device, driver and platform.
The native runtime supports macOS and Windows. On those hosts, use the
headless `./mvnw -Pgpu-diagnostics javafx:run` to check Vulkan availability.
An unsupported host or confirmed missing Vulkan device is an environment
gap. Keep the native suites outstanding for a suitable machine and follow
[the resume procedure](docs/development/TASK_ORCHESTRATOR.md#resume-and-human-verification).
A successful diagnostic alone does not pass either suite. Investigate actual
native test failures and unexpected skips.

### macOS launcher tests

After launcher, bundle-metadata or launch-option changes, run:

```shell
python3 scripts/macos/test_macos_launcher.py
```

Launch current sources/rebuilt bridge, including `compile`:

```shell
./mvnw compile javafx:run
```

Manually verify Dock identity and affected system behavior.

### Benchmarks

Benchmarks are opt-in Maven profiles (see `pom.xml`); never wire them into the
default build. Headless profiles typically run as
`./mvnw -P<profile> verify -DskipTests` (exact goals per protocol doc);
JavaFX-launched ones as
`./mvnw -P<profile> javafx:run`, and their `ui/*Benchmark` drivers compile only in
those profiles or `-Pgraphical-benchmarks`. Protocols and properties are in
`benchmarks/README.md` and the matching `benchmarks/*_BENCHMARK.md`; paired A/B
campaigns, frozen builds and analyzers live in `scripts/benchmarks/`.

### Test design

- Regression tests should fail before the fix and pass after it.
- Test observable behavior unless an internal contract is itself under test.
- Coordinate concurrency deterministically; do not replace flaky checks with
  longer `sleep` when a concrete state can be awaited.
- Use decimal fixtures/math properties for precision regressions.
- Reuse/publication tests must inspect frames/pixels, not callbacks alone.
- Assert UI state after relevant JavaFX queue work.
- Keep native unit/contract tests alongside real-platform validation.

## Task workflow

Repository changes run through stages implement -> review -> verify -> deliver.
Each stage has one skill, `.agents/skills/<stage>-task/`, read by Codex.
`.claude/skills/<stage>-task` are symlinks to those folders for Claude Code; edit
only `.agents/skills/`. A new skill also needs its symlink (exactly
`../../.agents/skills/<name>`) and an entry in `SKILL_LINKS` in
`scripts/publication/check_public_data.py`, which rejects every other symlink.
Claude skills on Windows need a checkout with symlinks enabled. `verify-task` and
`deliver-task` run only when invoked explicitly (`disable-model-invocation` for
Claude, `agents/openai.yaml` for Codex).
`scripts/orchestration/task-orchestrator.ts` runs the whole workflow with Codex
(default) or `--executor claude`.
When an agent starts a workflow stage in a separate session outside the
orchestrator (for example a Claude Code session started for `review-task`,
`verify-task` or `deliver-task`), it starts that session with the stage's model
and reasoning effort from the orchestrator: `CLAUDE_MODELS` for Claude Code,
`ROLES` for Codex, as listed in `docs/development/TASK_ORCHESTRATOR.md` ("Roles
and transitions"). Read the current values there rather than copying them. If the
session cannot be started with them, report the model and effort it actually uses.

This file holds all project-wide agent instructions; stage-specific rules (such
as review severity definitions) live in the workflow skills, and detailed
procedures in the documents listed under "Project overview and sources of
truth". `CLAUDE.md` only imports this file (`@AGENTS.md`) so every Claude Code
session loads it, including those that cannot read `AGENTS.md` directly; add
nothing else there.

## Git policy

- Check `git status` before editing. Inspect pre-existing staged/unstaged diffs
  in dirty trees to distinguish user changes.
- Start every repository-changing task on a new task branch before any edit,
  including docs/one-line changes. Never edit on `main`; read-only analysis,
  reviews and checks need no branch. Exception: reuse a non-`main` branch the
  user already selected/created for this task. For Claude Code,
  `.claude/settings.json` enforces this with a `PreToolUse` hook that blocks
  Edit/Write/NotebookEdit on files in a checkout whose branch is `main`, judged
  by the target file's path, not the working directory. Its logic is inlined in
  the command so no script is located at run time. It does not cover
  shell-command edits.
- Branch from `main` unless the user names another base; verify base and merge
  base. With pre-existing changes, branch in place (for example
  `git switch -c <branch>`) without stashing, resetting or disturbing them.
- Names: `feature/<description>` for functionality, `fix/<description>` for defects,
  `chore/<description>` for maintenance/tooling/CI/docs; use concise lowercase
  English with hyphens. Mixed tasks follow their primary purpose; honor user names.
- Never switch branches if that would overwrite, move or disturb user changes.
  Preserve unrelated user-owned changes; never use `git reset --hard` or similar
  destructive commands.
- Exclude IDE metadata, temporary/generated files and unrelated benchmark
  artifacts unless explicitly in scope.
- Before committing new/generated evidence (benchmarks, logs, reports, generated
  files, diagnostics), run:

  ```shell
  python3 scripts/publication/check_public_data.py
  python3 scripts/publication/check_secrets.py
  python3 scripts/publication/check_secrets.py --tree
  ```

  The first secret scan covers full Git history; `--tree` instead covers tracked
  plus non-ignored untracked files, including uncommitted changes. Ignored output
  and nested worktrees such as `.claude/worktrees/` are outside the candidate.
  One scan cannot cover both. Findings show path/rule/line without matched values.
  Gitleaks is required (CI: 8.30.1); put it on `PATH` or use `--gitleaks <path>`.
  `scripts/publication/install-gitleaks` is Linux x64 CI-only. Report secret scans
  as not run if Gitleaks is unavailable.
- Do not commit/push unless explicitly asked. A non-`--dry-run` request for
  `scripts/orchestration/task-orchestrator.ts` authorizes that run's standard
  delivery per `docs/development/TASK_ORCHESTRATOR.md`: commit intended changes,
  push the task branch and create/update its PR. It never authorizes force-push,
  merge, close or auto-merge, nor later tasks/runs.
- Never push directly to `main`; merge only through PRs. Do not create, merge or
  close PRs without explicit instruction; never bypass CI failures.
