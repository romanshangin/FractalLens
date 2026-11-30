# Repository scripts

Run from the repository root unless a tool specifies otherwise. Tools/tests by function:

| Directory | Responsibility | Entry points |
| --- | --- | --- |
| `orchestration/` | Task stages, candidate identity and reusable check evidence | `task-orchestrator.ts`, `check.ts` |
| `benchmarks/` | Frozen builds, measurement drivers, thermal probe, analyzers and plots | `prepare_baseline_build.py`, `run_baseline_pairs.py`, `run_frame_preparation.py`, `run_pipeline_latency.py`, `run_baseline_memory.py`, `summarize_*.py`, `timing_gate_v2.py` |
| `ci/` | Buffered, privacy-filtered test output for Bash and PowerShell; JavaFX test runner | `run-ci-tests`, `run-ci-tests.ps1`, `run-fx-tests` |
| `macos/` | AppKit (`libfractal-menu.dylib`) and AVFoundation MP4 (`libfractal-video.dylib`) bridge builds, development launcher | `build-macos-menu`, `macos-java` |
| `packaging/` | Runtime installers, package contracts and application icon generation | `package_runtime.py`, `build_app_icon.py` |
| `publication/` | Redaction, public-data policy, secret scanning and benchmark allowlist | `privacy.py`, `check_public_data.py`, `check_secrets.py`, `install-gitleaks` |
| `quality/` | Qodana bootstrap and report acceptance | `prepare-qodana`, `check_qodana.py` |

Node metadata/TypeScript configuration: `orchestration/`. Install development types:

```sh
npm ci --prefix scripts/orchestration
```

Common validation commands:

```sh
node --test scripts/orchestration/test_task_orchestrator.ts scripts/orchestration/test_validation_evidence.ts
python3 -m unittest discover -s scripts/benchmarks -p 'test_*.py'
python3 -m unittest discover -s scripts/publication -p 'test_*.py'
python3 -m unittest discover -s scripts/quality -p 'test_*.py'
python3 scripts/packaging/test_package_runtime.py
bash scripts/ci/test-run-ci-tests
bash scripts/ci/test-run-fx-tests
python3 scripts/macos/test_macos_launcher.py
```

macOS launcher checks need macOS/native developer tools. Run
`scripts/ci/test-run-ci-tests.ps1` in PowerShell for wrapper checks. Desktop/hardware
acceptance follows `AGENTS.md`; analyzer tests do not execute campaigns.

## JavaFX tests outside agent sandboxes

`ci/run-fx-tests [--fallback] [<selector>] [-Dfractal.<name>=<value> ...]` runs
the opt-in `*FxTest` classes with the flags from `AGENTS.md` ("JavaFX and
visible behavior"), a fresh JavaFX cache and system plus display sleep
inhibition (`docs/development/LONG_RUNS.md`): `caffeinate -di` on macOS;
`systemd-inhibit --what=idle:sleep --mode=block` with
`gnome-session-inhibit --inhibit idle:suspend` on Linux.
`--fallback` (macOS only) copies tracked and non-ignored untracked candidate
files, without build output, to an isolated temporary directory and runs the
fallback routing classes there with `-P'!macos-native-menu'
-Dfractal.fallback.tests=true`. It rejects any other argument (exit 2), so its
command line stays a fixed Maven invocation. Exit 3 means Linux without
`DISPLAY`/`WAYLAND_DISPLAY`; exit 4 means JavaFX found no screen; exit 5 means
Linux without both inhibitors, so the run would not be protected from sleep
or screen locking. All three are environment limits and reserved for the
wrapper: a test command that itself exits with 3, 4 or 5 is reported as exit 1. On SIGTERM, SIGINT or SIGHUP it exits and removes its
temporary directories.

macOS agent sandboxes deny WindowServer access, so the wrapper must run outside
them. Agents cannot change their own sandbox settings; the repository owner
enables it for Claude Code in the shared `.claude/settings.json`, which
contains:

```json
{
  "sandbox": {
    "excludedCommands": ["scripts/ci/run-fx-tests", "scripts/ci/run-fx-tests *"]
  },
  "permissions": {
    "ask": ["Bash(scripts/ci/run-fx-tests)", "Bash(scripts/ci/run-fx-tests *)"]
  }
}
```

Entries match the whole command text, so agents invoke the wrapper directly,
without `cd`, `&&`, pipes, redirects or a `bash` prefix; both forms cover runs
with and without arguments. The `ask` rules take precedence over `allow` rules
and auto mode, so every unsandboxed run needs explicit confirmation.
Non-interactive Claude sessions cannot confirm, so the wrapper does not run
there; the agent reports JavaFX coverage as unverified and orchestrated
workflows rely on the orchestrator-run checks before VERIFY. Keep the entries in project
settings, not `~/.claude/settings.json`: orchestrated REVIEW/VERIFY pass
`allowUnsandboxedCommands=false` through `--settings`, which makes Claude Code
ignore project `excludedCommands` but not user-level ones, so a user-level entry
would let those stages leave their sandbox. Codex has no per-command exclusion
here; interactive or IMPLEMENT Codex sessions request escalated execution for
the wrapper. Orchestrated VERIFY instead relies on the orchestrator-run
`fx-suite` and `fx-fallback-suite` checks.

[Orchestrator/check harness](../docs/development/TASK_ORCHESTRATOR.md);
[benchmark protocols/publication](../benchmarks/README.md). Historical commands
retain original paths/hashes. `prepare_baseline_build.py` passes
`-Dfractal.graphicalBenchmarks=true` so snapshots keep the opt-in graphical
benchmark drivers (older revisions ignore it) and selects current/legacy
native helpers by revision; moving tools neither changes snapshot identity nor
reruns measurements.
