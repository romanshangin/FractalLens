# Task orchestrator v1

Local TypeScript deterministic state machine, executed by Codex CLI (default)
or Claude Code (`--executor claude`). No manager model, runtime dependencies,
parallel agents, automatic merge or unknown-result recovery.

## Requirements and launch

Use Node.js 24 or later (native TypeScript type stripping), Git, and one
authenticated stage executor:

- Codex CLI (default, `--executor codex`) that supports `exec`,
  `--approve-for-me`, `--ephemeral`, and `--output-last-message`;
- Claude Code CLI (`--executor claude`) that supports `--print`,
  `--output-format stream-json` with `--verbose`, `--effort`, `--permission-mode auto|dontAsk`,
  `--permission-prompts none`, `--no-session-persistence`, `--tools`,
  `--strict-mcp-config`, `--disable-slash-commands` and `--settings`. Auto mode
  must be available to the configured account. The Claude models in
  [Roles and transitions](#roles-and-transitions) need
  [Claude Code 2.1.354 or later](https://code.claude.com/docs/en/model-config).

GitHub access is needed by the delivery executor. The application build and
Maven dependencies are unchanged.

For TypeScript checking and IntelliJ IDEA editor support, install the locked
development-only Node.js type definitions:

```sh
npm ci --prefix scripts/orchestration
```

`scripts/orchestration/tsconfig.json` explicitly loads the `node` types and uses NodeNext
module resolution, strict checking, and no emitted JavaScript. The scripts
package declares ES modules so `import.meta` and native `.ts` imports match
their runtime behavior. Configure IDEA to use this TypeScript project.
Type definitions are only needed for editing/type checking, not runtime launch.

Inspect the plan without running models or publishing anything:

```sh
node scripts/orchestration/task-orchestrator.ts --task "P2.3 - Task description" --dry-run
```

Execute the workflow:

```sh
node scripts/orchestration/task-orchestrator.ts --task "P2.3 - Task description"
```

Executing the workflow authorizes standard delivery of the validated task:
commit intended changes when needed, push the task branch, and create or update
its PR. It never authorizes force-push, merge, close, or automatic merge.
Implementation establishes or reuses the task branch according to `AGENTS.md`;
delivery does not create or reorganize branches. Run only one workflow at a time
in a checkout and preserve unrelated user-owned work.

Execute the same workflow with Claude Code stage executors:

```sh
node scripts/orchestration/task-orchestrator.ts --executor claude --task "P2.3 - Task description"
```

Both executors share state machine, handoffs, repair budget, candidate identity,
check harness, resume/delivery gates. Only executor, role models and prompt skill
binding differ; each run uses one executor throughout.

Options: `--repo` selects another checkout; `--codex`/`--claude` selects the CLI.
Arguments bypass shells; Windows needs native executables, not `.cmd` wrappers.
Model IDs are passed exactly as listed, subject to account availability; no silent
substitution. `--base` selects the remote-tracking PR base (default `origin/main`).
Refresh `origin/release-2`/`refs/remotes/origin/release-2` from their configured remote
before models; roles receive original ref, normalized PR branch (`release-2`) and
frozen SHA. Local branches (`main`, `refs/heads/main`), commits and tags are rejected
before stages: they cannot prove remote freshness. Use `origin/main`,
`origin/release-2` or `upstream/main`. Missing base/failed refresh stops before models.
Dry-run neither fetches nor mutates.

Freeze base SHA through implementation/review/verification. Before DELIVER,
refresh again; changed/unavailable SHA stops `INCOMPLETE` before executor launch.
Refresh timeout: 30 seconds. This pre-publication check does not lock the remote,
which can advance afterward.

## Roles and transitions

| Stage | Skill | Codex model | Claude Code model | Reasoning effort | Sandbox | Escalation |
| --- | --- | --- | --- | --- | --- | --- |
| IMPLEMENT / IMPLEMENT_FIXES | `implement-task` | `gpt-6.2-sol` | `claude-opus-5-6` | medium | workspace-write | allowed |
| REVIEW | `review-task` | `gpt-6.2-astra` | `claude-opus-5-6` | medium | read-only | never |
| VERIFY | `verify-task` | `gpt-6-luna` | `claude-sonnet-5-6` | medium | workspace-write | never |
| DELIVER | `deliver-task` | `gpt-6-luna` | `claude-sonnet-5-6` | low | workspace-write | allowed |

Executors bind `.agents/skills/<skill>/SKILL.md`: Codex via `$skill`, Claude via
explicit full-file reading. Claude disables skills/slash commands; `.claude/skills`
entries are symlinks to `.agents/skills`, whose `verify-task`/`deliver-task`
frontmatter disables model invocation.

### Codex permissions

REVIEW/VERIFY use explicit `--sandbox`, `approval_policy="never"`, no
`--approve-for-me`; IMPLEMENT/IMPLEMENT_FIXES/DELIVER use approval review via
`--approve-for-me`. VERIFY may write build/test/diagnostic output only in ignored
build paths or outside the repository, never candidate source, tests, build settings,
dependencies, docs or validation-affecting content. Post-VERIFY identity checks
stop on mutations, including nonignored untracked artifacts. Unavailable network/
desktop/access leaves checks `INCOMPLETE`; VERIFY cannot escalate. Sandbox governs
local commands; external MCP/connectors have separate controls.

### Claude Code permissions

All Claude stages use `claude --print --output-format stream-json --verbose`,
role `--model`/`--effort`, `--no-session-persistence`, `--permission-prompts none`
(deny prompts), `--disable-slash-commands`, `--disallowedTools Agent` (no subagents),
`--settings` with `autoMemoryEnabled=false` (no saved-memory reads/writes).

- IMPLEMENT/IMPLEMENT_FIXES/DELIVER: `--permission-mode auto`, classifier review
  equivalent to Codex `--approve-for-me`; user sandbox/permission/MCP settings apply.
- REVIEW/VERIFY: `--permission-mode dontAsk`; only `Bash`, `Read`, `Grep`, `Glob`,
  no `Edit`, `Write`, `NotebookEdit`, `Agent` or web. `--strict-mcp-config` loads
  no MCP. Bash sandbox requires `failIfUnavailable=true`,
  `allowUnsandboxedCommands=false`: no missing-sandbox bypass/unsandboxed retry.
  REVIEW cannot write repository/private run directory; VERIFY may write default
  repository scope and private run registry/logs. Network is limited to configured
  domains; other required access leaves checks `INCOMPLETE`, like Codex.

The Claude Code sandbox is available on macOS, Linux and WSL; on other
platforms REVIEW and VERIFY stop as `INCOMPLETE`. Flag settings combine with
user and managed settings: allowed domains, managed policies and user-level
sandbox `excludedCommands` still apply and are trusted local configuration.
Because `allowUnsandboxedCommands=false` arrives through `--settings`, Claude
Code ignores `excludedCommands` from the shared and personal project settings
files in these stages, so the project's JavaFX wrapper exclusion does not reach
them. Like the Codex sandbox, this governs local commands, not an attestation
that a stage behaved as instructed.

Each invocation is ephemeral with task/latest relevant handoffs only. Codex reads
its final-message file; Claude reads the last stdout `type=result` event's `result`,
requiring `subtype=success`, `is_error=false`. Only `command_lifecycle` may follow;
other trailing events/non-JSON lines mean incomplete execution. Progress/stderr/
diagnostics never select state. First nonempty report line must be a bare role
status such as `CLEAN`, without Markdown or extra text.

Handoffs contain only the evidence needed by the next role:

| Invocation | Supplied evidence |
| --- | --- |
| Initial IMPLEMENT | Task only |
| Initial REVIEW | Latest implementation report |
| IMPLEMENT_FIXES | Latest REVIEW `FINDINGS` or VERIFY `FAIL` report |
| REVIEW after fixes | Latest implementation and previous review; also the failure report for VER-driven fixes |
| VERIFY | Latest implementation and current `CLEAN` review |
| DELIVER | Current REV/VER statuses and compact candidate/check summaries; no DEV report or full REV/VER text |

Re-review covers the complete current diff and closure of prior findings/failures.
Historical evidence is no new `CLEAN`/`PASS`. Older repairs stay privately archived,
not accumulated in prompts; every invocation receives the configured repair limit.

Passing REV/VER reports must include exactly one fenced `delivery-handoff`
JSON block, in addition to their normal report:

```delivery-handoff
{"checks":["<concise command/result/coverage>"],"limitations":[]}
```

Model supplies checks/limitations only; candidate fields are rejected. Limits:
6,000 characters, each array ≤16 nonempty strings ≤512 characters. `checks` must
be nonempty; `limitations` may be empty. No raw logs/full reasoning. Only exact
`delivery-handoff` fence counts (`json` means missing); prompts name/show it.
Missing/malformed/duplicate/oversized/inconsistent evidence stops `INCOMPLETE`
before DELIVER. Skipped VER needs REV evidence only. Full reports stay private.

Every stage report also ends with one fenced `stage-summary` JSON block, which
the runner prints to the console after the stage finishes:

| Stage | Block | Console summary |
| --- | --- | --- |
| IMPLEMENT, IMPLEMENT_FIXES | `{"implemented":["..."],"problems":[{"kind":"blocker\|gap","summary":"..."}]}` | Status, what was implemented and how, blockers and gaps |
| REVIEW | `{"problems":[{"kind":"Critical\|Major\|Minor","summary":"..."}]}` | Status, finding count per severity and each finding, or `no problems found` |
| VERIFY | `{"problems":[{"kind":"failure\|unverified\|environment","summary":"..."}]}` | Status, problem count per kind and each problem, or `no problems found` |
| DELIVER | `{"pr":"<URL or null>","problems":[{"kind":"blocker\|incomplete\|ci","summary":"..."}]}` | Status, problems, PR link |

Same limits as `delivery-handoff`; kinds ≤32 characters. Informational only:
missing/duplicate/malformed `stage-summary` (including a `json` fence) prints status,
expected fence and `report.md` pointer without changing results/workflow. Missing
DELIVER `pr` falls back to its first GitHub PR URL. Replace model control characters
before printing; failed execution prints its failure message instead.

| Stage result | Next step |
| --- | --- |
| IMPLEMENT `READY_FOR_REVIEW` | REVIEW |
| IMPLEMENT `BLOCKED` | STOP |
| REVIEW `FINDINGS` | IMPLEMENT_FIXES, then fresh REVIEW |
| REVIEW `CLEAN` | Run required checks, including under explicit skip policy |
| Required checks pass | Independent VERIFY by default, otherwise delivery evidence audit |
| Required checks fail | Same repair path and budget as VERIFY `FAIL` |
| Required coverage missing | STOP as `INCOMPLETE`, checkpoint when VERIFY enabled |
| REVIEW `INCOMPLETE` | STOP |
| VERIFY `FAIL` | IMPLEMENT_FIXES, then fresh REVIEW and VERIFY |
| VERIFY `PASS` | Audit current evidence, then DELIVER |
| VERIFY `INCOMPLETE` | Save human verification checkpoint; STOP; explicit resume starts at VERIFY |
| Any DELIVER status | STOP; report PR and CI state |
| Missing/invalid status, executor error, or timeout | STOP as `INCOMPLETE` |

At most three repair rounds are allowed across review and verification
failures combined. `--max-repair-rounds 0`, `1`, or `2` can lower that limit;
values above three are rejected. Exceeding the limit returns `BLOCKED` with a
review or verification repair-limit reason. Repairs invalidate old handoffs;
a prior `CLEAN` or `PASS` cannot bypass fresh review after a fix.

`READY_FOR_REVIEW`: implementation and required developer self-validation complete,
not full acceptance. Unavailable independent verification/manual UI acceptance is
a gap, not an IMPLEMENT/IMPLEMENT_FIXES blocker unless `AGENTS.md`/task explicitly
makes it an implementation gate. Developer checks remain mandatory.
`verificationRequired` controls only the independent VERIFY executor. Missing
required VERIFY acceptance yields `INCOMPLETE`, stopping delivery.

Independent verification is required by default. Only explicit caller policy
may skip the stage:

```sh
node scripts/orchestration/task-orchestrator.ts --task "Task description" --skip-verification
```

This passes `verificationRequired=false` to all executors and the delivery
gate. It does not waive developer self-validation, project tests, or acceptance
criteria. The caller must ensure the task permits skipping independent VER;
v1 does not classify risk or decide whether verification is required.

## Post-CLEAN validation

Manual sessions and both executors use the [selection table](../../AGENTS.md#targeted-tests).
Keep the controller under [temporary sleep inhibition](LONG_RUNS.md) for long runs.

1. Compile and run focused checks. After a repair select them from the files
   changed since the reviewed revision and repeat every check that failed.
   Report why they were
   selected, commands, separate fresh and cached results, skips and pending
   checks. Use explicit affected JavaFX classes in normal and fallback mode.
   Run the desktop wrapper directly outside sandboxes. It records its own
   result in the [shared store](#sessions-without-the-orchestrator); a direct run
   counts even without a registry record. Known task failures block handoff.
2. Independently review the complete revision. For FINDINGS, fix, run the
   focused checks of the repair and obtain a new review. Reserve full suites for CLEAN.
3. On CLEAN, run or substantiate all applicable full checks on that identity.
   For manual work run the checks that `check.ts --status` lists as missing during
   independent verification,
   or collect them separately before requesting delivery if VERIFY is explicitly
   skipped. Keep commands, results, coverage, environment and identity together.
   Never use a focused selector as evidence of a full run.
4. In orchestration, `requiredChecks` selects the minimum from tracked and
   untracked paths. `portable-clean` replaces `portable-suite` for build changes.
   GPU paths select `gpu-smoke`. Precision-specific paths, including the
   Mandelbrot precision shader, Vulkan kernel, probe and precision gate, add
   `fp32-native`. Both profiles select specific native tests and may also run
   before CLEAN, as may builds with tests disabled (`verify -DskipTests`).
   Script directories select their AGENTS.md commands. The controller records
   these checks under VERIFY even when no VERIFY model runs. It checks test
   totals and unexpected skips. The orchestrator test command uses TAP to
   match each platform-only skip by host, full test name and reason. POSIX
   wrapper fixtures use fake commands and require no live Linux display.
   Windows portable runs retain matching permission and file identity
   assumptions from newly written Surefire XML in the hashed private log.
   The delivery audit reads that log even if later runs replace the XML.
   Missing method details or unexplained skips block delivery.
   JavaFX allowances depend on the class, suite
   and platform. For example, the native sheet test in MainMenuBarFxTest
   may skip in macOS fallback, but must run with AppKit. In packaging tests
   verbose output identifies the Windows-only cleanup test by name and reason.
   Inspect opt-in skips against task requirements. A class total alone cannot
   identify which individual method skipped.
   Path rules cannot infer every cross-package effect, manual check or special
   profile. VERIFY and DELIVER must reconcile additional requirements against
   current evidence. Missing results block publication even under skip policy.
5. On failure, repair within the same three-round budget and return to step 1.
   On unavailable coverage stop incomplete. Resume rechecks the identity and
   repeats step 3 with exact PASS reuse. With VERIFY skipped there is no
   verification checkpoint. Before publishing, audit current records and log
   integrity without executing more checks. Keep required CI on the reviewed commit.

## Automated check evidence and reuse

### Sessions without the orchestrator

Without `--context`, `check.ts` keeps its registry and logs in
`fractallens-checks` inside the Git directory of the current checkout. Every
session in that checkout shares them, whichever stage it runs. Git never tracks
this directory, and a linked worktree has its own.

```sh
node scripts/orchestration/check.ts --status
node scripts/orchestration/check.ts --check portable-suite
node scripts/orchestration/check.ts -- ./mvnw --batch-mode --no-transfer-progress -Dtest=SceneHistoryTest test
scripts/ci/run-fx-tests MainMenuBarFxTest
```

`--status` runs and writes nothing. It prints the candidate identity, each check
that `requiredChecks` selects as `PASS`, `MISSING`, `NOT REUSABLE`, `COVERAGE GAP`
or its failed result, and the other current results. It exits with 1 unless every
required check shows `PASS`. `NOT REUSABLE` marks a PASS recorded with
`--no-reuse`: verification repeats that check, and delivery accepts it only from
the report of that verification. Path
rules have the limits described in [the validation sequence](#post-clean-validation).
For a missing check it says why no result applies.
`--base` replaces the default, `main` or, without a local `main`, `origin/main`. `--check` defaults to `focused`.

Entries have the stage `STANDALONE`. The CLEAN gate for full suites applies by
rule here, not by code. The runner prints the log path at the start, shows errors
and the end of the log after a failure and returns the exit code of the command.
`run-fx-tests` hands itself over to the runner when Node.js 24 or later and one
of these bases are available and otherwise runs directly without a record. The variable
`FRACTALLENS_CHECK_ACTIVE` marks commands that the runner started.

Coverage runs (`-Dfractal.coverage` or `-Pcoverage`) are recorded but always executed, because
they add to `target/jacoco.exec`.

The store keeps the latest 100 results. One check runs at a time per checkout. A
lock left by an interrupted session is taken over once the recorded runner and
its supervisor have ended. `--status` ignores such a lock and leaves it in place.
The Codex workspace sandbox cannot write the Git directory, so run these commands
with escalation there.

### Orchestrated checks

Each stage receives a private `check-context.json` path and a compact summary of
current automated execution evidence. Run developer self-validation and missing
verification checks through the command shown in the stage prompt. Reserve
full suite IDs for post-CLEAN validation. Desktop wrappers run directly in
an authorized graphical session, outside the agent sandbox. The controller
records the full desktop suites itself.

```sh
node scripts/orchestration/check.ts --context "${CHECK_CONTEXT}" --check portable-suite
node scripts/orchestration/check.ts --context "${CHECK_CONTEXT}" --check orchestrator-tests
node scripts/orchestration/check.ts --context "${CHECK_CONTEXT}" --check git-diff-check
node scripts/orchestration/check.ts --context "${CHECK_CONTEXT}" --check fx-suite
node scripts/orchestration/check.ts --context "${CHECK_CONTEXT}" --check fx-fallback-suite
node scripts/orchestration/check.ts --context "${CHECK_CONTEXT}" --check scene-history-targeted \
  -- ./mvnw --batch-mode --no-transfer-progress -Dtest=SceneHistoryTest test
```

`portable-suite`: repository-root checked-in Wrapper
`./mvnw --batch-mode --no-transfer-progress test`.
`orchestrator-tests`: both TypeScript test files, current Node. `git-diff-check`:
`git diff --check`. `fx-suite`: `scripts/ci/run-fx-tests` without arguments, every
`*FxTest` (POSIX only; rejected on Windows). `fx-fallback-suite`:
`scripts/ci/run-fx-tests --fallback`, the JavaFX fallback routing classes in an
isolated copy of the candidate built without the AppKit bridge (macOS only).
Reserved IDs reject overrides. Windows built-in Maven uses
`mvnw.cmd` through `cmd.exe` with fixed arguments. Other IDs need descriptive
coverage names and executable/argument array after `--`; arguments, selectors,
profiles/JVM flags enter definition hash. No shell: Windows custom commands need
native executables or explicit script interpreters, never implicit `.cmd` execution.

### JavaFX checks before VERIFY

macOS agent sandboxes deny WindowServer access, so JavaFX finds no screens
inside REVIEW or VERIFY, and neither stage may leave its sandbox. After CLEAN and on resume, including the explicit skip route,
the orchestrator itself, in the operator's session and outside any agent
sandbox, therefore runs JavaFX checks through this harness, selected from the
candidate's changes relative to the frozen base: `fx-suite` for `src/`,
`scripts/macos/` or the build (`module-info.java`, `.mvn/`, `pom.xml`, `mvnw`, `mvnw.cmd`,
`scripts/ci/run-fx-tests`), and on macOS also `fx-fallback-suite` for the `ui`
or `app` packages (main or test), `src/main/macos/`, `scripts/macos/` or the
build. Each result is ordinary `VERIFY` evidence: an existing reusable PASS for
the same candidate and environment is reused. The POSIX wrapper cannot run
on Windows, or on Linux
without `DISPLAY`/`WAYLAND_DISPLAY` or without both `systemd-inhibit` and
`gnome-session-inhibit` on `PATH` (the wrapper needs them to keep the system
and display awake). For desktop limitations follow [the resume procedure](#resume-and-human-verification).
Stage prompts tell REVIEW/VERIFY never to start JavaFX runs
and to report required JavaFX coverage absent from evidence (opt-in properties,
JavaFX benchmarks, visible checks) as `INCOMPLETE`. Codex IMPLEMENT stages are
told to run JavaFX tests only through the wrapper with escalated execution (see
`scripts/README.md`). Claude Code IMPLEMENT stages are told not to attempt them
and to report them unverified: the project's `permissions.ask` rule for the
wrapper needs an interactive confirmation that `--permission-prompts none`
denies. Both rely on the orchestrator's own checks after CLEAN. REVIEW prompts also forbid Maven runs: its sandbox denies
repository writes, including `target/`. The orchestrator must run in a
graphical session for these checks to pass; the operator's terminal normally is.

Harness checks identity before/after execution, captures exit/stdout/stderr and
atomically appends private `evidence/checks.json`. Fields: `checkId`, `candidate`,
`checkDefinitionHash`, argument-array `command`, `environment`, original `stage`,
UTC `timestamp`, `result`, `exitCode`, `reusable`, `summary`, relative `log`,
`logHash`; Maven tests and the JavaFX wrapper add `applicationInputs`. Logs stay private/out of prompts. Maven totals retain skips; Node uses
outer reporter totals, not nested diagnostics. Other commands need log coverage
inspection. Exit zero with skips does not pass skipped tests.

Identical calls return `CACHED PASS` without execution only for the latest matching
reusable PASS, intact log and unchanged definition/environment. The files must
match as follows:

- Maven runs limited to `clean`, `compile`, `test-compile` and `test`, and
  `scripts/ci/run-fx-tests`: the same `applicationInputs`. This hash covers path,
  mode and content of every tracked or nonignored untracked file, whether or not
  it differs from the base. Only `*.md` files outside `src/` and `.mvn/` are left
  out. Edits to them and a moved base therefore keep the result. The portable
  `BuildInputsTest` fails if a build or test source names a Markdown file or if
  those two directories contain one.
- Every other check: the exact candidate, because publication, roadmap and
  orchestrator tests read documentation.

This selects check results only. A documentation edit still changes the candidate
identity, so review, verification and delivery handoffs become stale as before.
Only execution creates records; cache hits retain stage/time. Staging/
committing identical content and ignored outputs keep every result. Old records remain for
diagnosis, not current evidence. Later same-key failure supersedes PASS;
FAIL/INCOMPLETE never skip execution.

Strict environment hash: OS/release, architecture, Node version/path, `java -version`
output of the JDK the Maven Wrapper selects (`JAVA_HOME`, else `java` on `PATH`,
probed outside the repository), `.mvn/wrapper/maven-wrapper.properties` (the pinned
Maven version), executable bytes, the resolved locations of the tools that checks take
from `PATH` (not `PATH` itself, which agent applications extend), PATHEXT, JAVA/JDK/MAVEN/MVN, CLASSPATH, NODE,
LD/DYLD, locale, timezone/display identifiers. Values/raw probe output stay inside
a private digest. Computing it never executes candidate files: the orchestrator
reads evidence before every stage, including read-only REVIEW, with its own
permissions, so only the check command itself runs candidate code. Unrelated role-specific Codex/Claude IDs do not invalidate reuse;
any compared environment mismatch reruns even portable checks.

v1 is a local test cache, not attestation. External services, arbitrary variables,
GPU/driver state, desktop focus/appearance, benchmark power and external dependencies
need `--no-reuse`: retain execution, forbid future cache hits. Manual acceptance
uses `--human-evidence` plus independent assessment, never cached PASS. Disable
reuse for custom commands depending on untracked external scripts/mutable ignored
inputs. `--fresh` reruns suspicious evidence or concrete diagnostics; explain why
in the report. `--timeout-seconds`: 1–86,400, default 1,800. Missing executables,
timeout/signal/identity mutation yield INCOMPLETE, never PASS; nonzero exit yields
FAIL, still requiring VERIFY to distinguish environment/product causes. Exception:
exits 3, 4 and 5 of `scripts/ci/run-fx-tests` (no Linux display, no JavaFX screen,
no Linux sleep inhibitors) are environment limits and yield INCOMPLETE with an
`Environment limit` summary, for `fx-suite`, `fx-fallback-suite` and custom checks
running the wrapper. Commands
run under `check-supervisor.ts`: on timeout it stops the whole process tree
(including descendants in other process groups), sends SIGTERM with a 15-second
cleanup grace, then SIGKILL, and evidence is recorded only after every collected
process exited. Termination counts as confirmed only when the process list
(`ps`) is readable and shows every collected process gone; a denied `ps` (some
sandboxes), a tree that does not stop and Windows `taskkill` are reported as
`process tree stop not confirmed`. Without a current process list the
supervisor signals only the processes it already collected, never a process
group, so its own group survives. An unconfirmed stop, or a supervisor that
returned no result, may leave processes running: `check.ts` then prints a
warning to start no further checks, and an orchestrator-run JavaFX check ends
the workflow `INCOMPLETE` before any later check or VERIFY starts. This holds
even when recording the evidence fails: the stop status is reported as an error
instead of the entry.

The stages keep distinct responsibilities:

- IMPLEMENT/IMPLEMENT_FIXES: compile and focused regression/subsystem checks only; after a failure only those affected by the repair, plus the failed ones.
- REVIEW: inspect code/tests/shared evidence; do not repeat valid PASS for confidence.
  Read-only diagnostics for concrete suspected findings are allowed; report them.
  REVIEW cannot write harness records.
- VERIFY: independently map acceptance to current evidence, run missing checks,
  replace suspicious/insufficient evidence; separately report reused/new checks.
  Required UI/native/platform/manual gaps still yield INCOMPLETE.
- DELIVER: use compact review/verification handoffs and check summary; execution
  evidence never replaces CLEAN/PASS gates.

Roles share the full registry/check logs, not private prompts/execution logs.
Prompts contain ≤16 summaries, each ≤1,024 characters; inspect registry for more.
Malformed registries, corrupt/missing logs and concurrent `evidence/active.lock`
writers fail closed. Inspect interrupted processes before stale-lock removal;
no evidence passes to later stages with an active lock. Artifacts live outside
candidate with private permissions; never commit/upload. Contexts/registries are
trusted local inputs, not signed proof against malicious writers. Direct commands
outside the harness are not imported from prose/Maven output.

Resume reuses the private evidence directory after branch/base/candidate guards,
without rerunning earlier stages/matching checks. State format/delivery gates are
unchanged; older checkpoints without registries have no reusable evidence.

## Candidate identity

After successful DEV, compute `{baseRevision, mergeBase, contentId}` for REV/VER/
DELIVER. Recheck before/after independent stages and before DELIVER even if VER is
skipped. Mismatch/calculation failure stops `INCOMPLETE`; delivery mutations are
not undone. Only matching code-stamped REV/VER evidence reaches delivery.

One deterministic algorithm covers tracked paths changed against the frozen base
and nonignored untracked paths:

1. Use the frozen base commit and compute its merge base with HEAD.
2. Enumerate tracked paths changed from the frozen base to the checkout, plus
   nonignored untracked paths, with Git's NUL-delimited output; sort decoded
   UTF-8 paths in JavaScript string order. Disable rename detection so that
   renamed paths are represented as a deletion and an addition.
3. For each present file, hash a newline-terminated JSON record of its
   repository-relative path, Git mode, and SHA-256 of bytes (or symlink target
   bytes). Git's
   `core.filemode` and `core.symlinks` policies govern checkout representations.
   Record deleted changed paths explicitly.
4. Prefix the aggregate SHA-256 input with `fractallens-working-tree-v2` and a
   newline; publish its digest as `sha256:<digest>`.

File timestamps and staging state do not enter the hash. Staging or committing
identical content preserves identity. Ignored generated files do not enter it;
unchanged tracked files outside the candidate diff do not enter it. Unmerged
paths, submodules, unsupported file types, non-UTF-8 paths,
assume-unchanged/skip-worktree flags, and paths escaping the repository fail
closed. The calculator does not mutate the index or write Git objects.

Candidate includes every change from frozen base. Exclude unrelated user edits
from its branch; stage intended task files only. Guard detects local content/base
changes, not complete staging, real test execution or remote PR existence.
DELIVER must verify staging, local/remote task SHA and PR head/base. No atomic
repository lock is provided.

### Standalone stages

Standalone stages share `computeCandidateIdentity` in
`scripts/orchestration/task-orchestrator.ts`, yielding comparable identities.
Resolve base once at first identity; later calculations reuse the handoff's frozen
`baseRevision`, never re-resolve its ref. Run from repository root with Node.js 24+;
after setting base, the command works in POSIX and PowerShell:

```sh
BASE_REVISION="$(git rev-parse --verify 'main^{commit}')"
node --input-type=module -e "const { computeCandidateIdentity } = await import('./scripts/orchestration/task-orchestrator.ts'); console.log(JSON.stringify(computeCandidateIdentity(process.cwd(), process.argv[1])));" "$BASE_REVISION"
```

Use the task's explicit base instead of `main`. Importing this command starts no
workflow, changes no index and writes no Git objects; report all
`{baseRevision, mergeBase, contentId}` fields. Tree IDs, `git stash create`, HEAD,
branch names or custom file/diff SHA-256 are not comparable substitutes. Calculation
failure means unavailable identity/`INCOMPLETE`, never another fingerprint.
Orchestrated stages use the supplied/checked identity, not this command.

## Stop behavior and private artifacts

Executor timeout defaults to 30 minutes; `--stage-timeout-minutes` accepts whole
minutes 1–1,440. No retry; reasons are `Codex stage timed out after <n> minutes`
or `Claude Code stage timed out after <n> minutes`. macOS/Linux stop then kill the
whole executor tree and groups, including separate Bash tool groups; Windows uses
`taskkill /t`. As for checks, the kill counts as confirmed only when a readable
process list shows every collected process gone; otherwise (denied `ps`, a tree
that does not exit within 10 seconds, Windows) the reason and `error.txt` add
`process tree stop not confirmed`, and leftover processes must be stopped before
resuming. Already-detached tools can survive: inspect before restart.
`check.ts` has independent `--timeout-seconds` (default 1,800); long checks require
both limits increased. New `--task` starts IMPLEMENT. Only valid identity-checked
`VERIFY=INCOMPLETE` creates a checkpoint; executor errors/timeouts/mutations,
incomplete review or any delivery result do not. Inspect private artifacts first.

Runs create private system-temp `fractallens-task-*`, with numbered invocation
folders: `prompt.txt`, `execution.log`, `report.md`, applicable error file. Claude
streams stdout JSON into `execution.log`, retaining crash/timeout progress/tools;
stderr → `stderr.log`; final `result` (usage/cost included) → `output.json`.
Root has `result.json` and atomically replaced `state.json`. No `--add-dir` artifact
grant: Codex host writes final-message file; Claude runner derives `report.md`
from final stdout. Prompts forbid reading other roles' private logs/prompts; this
limits context, not same-user read access. Artifacts may contain private task,
machine/diagnostic data: keep private, never commit/upload as evidence. None are
written inside the repository.

Exit code `0` means requested delivery completed, including when reported CI is
pending or failed. It does not mean CI passed or acceptance is complete. Exit
code `1` means `BLOCKED`, `INCOMPLETE`, or an invalid invocation. After DELIVER,
the runner does not poll CI, repair CI failures, or make the human merge decision.

## Resume and human verification

After VERIFY reports `INCOMPLETE`, the run's private `state.json` retains the
task, repository and branch, frozen remote base, executor, verification policy,
shared repair budget, complete stage history, candidate identity and `nextStage=VERIFY`.
For example, a review repair followed by missing UI acceptance retains:

```text
IMPLEMENT       READY_FOR_REVIEW
REVIEW          FINDINGS
IMPLEMENT_FIXES READY_FOR_REVIEW
REVIEW          CLEAN
VERIFY          INCOMPLETE
repairRounds = 1
nextStage = VERIFY
```

If the controller cannot run JavaFX on Windows, lacks a supported graphical
session or receives wrapper environment exit 3, 4 or 5, it lists the unavailable
suites and still checks other obligations. The initial run pauses as INCOMPLETE.
Run each missing suite on a suitable desktop following [AGENTS.md](../../AGENTS.md#javafx-and-visible-behavior),
including the Windows Maven command when applicable. Record candidate identity,
platform, exact commands, totals, outcomes and reasons for skips. A visual check
alone cannot replace suite results.

The same pause applies to `gpu-smoke` and `fp32-native` on unsupported
platforms (including Linux). On macOS and Windows the controller first runs
the headless `./mvnw -Pgpu-diagnostics javafx:run` once per validation attempt.
A fresh capability report can establish an unsupported JVM architecture,
missing Vulkan loader, incompatible driver, insufficient Vulkan version or
absence of a suitable compute device. The diagnostic must finish successfully
and report an unavailable runtime with no selected device and an unhealthy
queue. Unrecognized output does not excuse either suite. Actual native test
failures still use the repair budget. Supply results for each unavailable
profile on a supported machine, including device and driver details. The
delivery audit reads the diagnostic log without launching another probe.

On resume the controller retries available checks. If only JavaFX or GPU
environment limitations remain, saved or new external evidence goes to
independent VERIFY. A PASS for
this candidate covers only the unavailable suites presented to that verifier.
The delivery audit rechecks every other result and rejects new gaps. The
controller never converts external results into cached automated passes.
Failures, unexpected skips, timeouts and missing logs cannot be excused this
way. With `--skip-verification` unavailable results stop the run without a checkpoint.

Perform the missing manual acceptance on that exact candidate. Save a private
UTF-8 evidence file outside the candidate (or in ignored output), describing
which checks ran, their results, platform/environment, and remaining gaps. Then:

```sh
node scripts/orchestration/task-orchestrator.ts --resume "${TEMP_DIR}/fractallens-task-example" \
  --human-evidence "${TEMP_DIR}/manual-acceptance.md"
```

`--resume` alone retries VERIFY without new human evidence. Evidence must be
nonempty, ≤65,536 characters. Verifier receives current implementation, matching
CLEAN review, prior incomplete report and saved/new human evidence, then assesses
coverage/gaps; human evidence neither directly grants PASS nor skips VERIFY.
PASS → DELIVER; FAIL → remaining repair budget/fresh review; INCOMPLETE → another
checkpoint. Fixes invalidate human evidence. IMPLEMENT/REVIEW repeat only if
resumed VERIFY finds a failure needing fixes.

Before models, resume refreshes/requires unchanged remote base SHA, named branch
and fingerprint; changes need fresh review/verification. Task/repository/base/
executor/verification policy/repair limit cannot change; CLI executable/timeout
may. Pre-executor-selection states resume on Codex. `--dry-run` only displays plan,
without fetch/checkpoint consumption/models; it does not establish current base or candidate freshness.

Exclusive `active.lock` prevents concurrent runs; consume checkpoint before models.
Delivery completion, executor errors or unexpected results cannot replay it.
Crash may leave lock/nonresumable state: inspect processes/repository/artifacts
before removal. Never edit `state.json` around gates. Checkpoints/human evidence
are private trusted local inputs, not signed attestations/proof of execution.

## Local validation

```sh
node --test --test-reporter=tap scripts/orchestration/test_task_orchestrator.ts
node --test --test-reporter=tap scripts/orchestration/test_validation_evidence.ts
```

Synthetic handoffs/fake CLIs test routing, shared repair limits, prior findings,
compact handoffs, code-owned identities, invocation artifacts, both executors'
role/model/effort/sandbox/approval arguments, Claude stream-json parsing, bare
statuses (trailing whitespace accepted, decorations rejected), exceptions,
timeouts including separate Bash groups and dry-run. Temporary Git fixtures cover
hashing, ignored outputs, staging/commit invariance, modes/symlinks, user-work
preservation, remote refresh/frozen comparisons and pre-delivery base movement/
unavailability. Resume covers history/budget, human evidence, repeated pauses,
checkpoint consumption, stale source/branch/base and locks. Real synthetic-command
evidence tests cover cross-stage/resume hits, candidate/definition/environment
invalidation, failure supersession, log integrity, unavailable execution, timeout,
mutation/read-only bounds. No model tokens/Git delivery; no proof of live model
availability, authentication, real role behavior, PR/CI or desktop access.
Tests are separate from Maven and currently not in CI.

The Codex adapter follows the official
[non-interactive Codex documentation](https://developers.openai.com/codex/noninteractive)
for execution and final-message output. The Claude Code adapter follows the
[headless mode](https://code.claude.com/docs/en/headless) and
[sandboxing](https://code.claude.com/docs/en/sandboxing) documentation. Flags
were checked against the local CLI help (Claude Code 2.1.311). Sandbox and
permission approvals still apply; v1 does not bypass them to obtain a
successful stage result.
