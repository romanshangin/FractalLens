import { spawnSync } from 'node:child_process';
import { createHash } from 'node:crypto';
import { appendFileSync, statSync, closeSync, existsSync, mkdirSync, mkdtempSync, openSync, readFileSync, renameSync, rmSync, writeFileSync } from 'node:fs';
import { arch, release, tmpdir, type } from 'node:os';
import { basename, delimiter, isAbsolute, join, relative, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import type { SupervisedExit } from './check-supervisor.ts';
import type { CandidateIdentity, Stage } from './task-orchestrator.ts';

const SUPERVISOR = fileURLToPath(new URL('./check-supervisor.ts', import.meta.url));
// Time a timed-out check gets after SIGTERM to clean up (for example temporary directories).
const TERMINATION_GRACE_MS = 15_000;
// Exit codes scripts/ci/run-fx-tests uses for a missing environment rather than a test result
// (AGENTS.md, "JavaFX and visible behavior"). They yield INCOMPLETE, never FAIL.
const FX_WRAPPER = 'scripts/ci/run-fx-tests';
const FX_ENVIRONMENT_EXITS: Record<number, string> = {
  3: 'no graphical display (Linux)', 4: 'JavaFX found no screen', 5: 'system and display sleep inhibition unavailable (Linux)',
};

export type CheckEnvironment = { os: string; arch: string; node: string; java?: string; maven?: string; fingerprint: string };
export type CheckDefinition = { checkId: string; command: string[]; reusable: boolean };
export type CheckEvidence = {
  checkId: string;
  candidate: CandidateIdentity;
  checkDefinitionHash: string;
  command: string[];
  environment: CheckEnvironment;
  stage: Stage;
  timestamp: string;
  result: 'PASS' | 'FAIL' | 'INCOMPLETE';
  exitCode: number | null;
  reusable: boolean;
  summary: string;
  log: string;
  logHash: string;
};
// Only documented wrapper environment exits qualify, never timeouts or identity failures.
export function fxEnvironmentLimit(entry: CheckEvidence): boolean {
  return (entry.checkId === 'fx-suite' || entry.checkId === 'fx-fallback-suite')
    && entry.result === 'INCOMPLETE' && entry.exitCode !== null
    && Object.hasOwn(FX_ENVIRONMENT_EXITS, entry.exitCode) && entry.summary.startsWith('Environment limit,');
}

export type CheckContext = { version: 1; repository: string; runDirectory: string; baseRevision: string; stage: Stage };

const digest = (value: string | Buffer): string => `sha256:${createHash('sha256').update(value).digest('hex')}`;
const sameCandidate = (a: CandidateIdentity, b: CandidateIdentity): boolean => a.baseRevision === b.baseRevision
  && a.mergeBase === b.mergeBase && a.contentId === b.contentId;

function mavenCommand(args: string[]): string[] {
  // Use the checked-in Maven Wrapper so the pinned Maven version runs. It is
  // resolved from the repository working directory. The Windows wrapper is a
  // command script, so invoke its interpreter explicitly with fixed arguments;
  // arbitrary custom commands still use argv.
  return process.platform === 'win32' ? [process.env.ComSpec ?? 'cmd.exe', '/d', '/c', 'mvnw.cmd', ...args] : ['./mvnw', ...args];
}

// Reserved IDs have fixed definitions. Targeted checks use explicit argument arrays;
// different selectors, profiles or JVM flags therefore cannot share a PASS.
// fx-suite runs every *FxTest class through the POSIX JavaFX wrapper; fx-fallback-suite runs the
// macOS JavaFX fallback routing classes in an isolated build without the AppKit bridge. Both need a
// graphical session, so agent sandboxes without WindowServer access cannot run them.
const discover = (directory: string) => ['python3', '-m', 'unittest', 'discover', '-s', 'scripts/' + directory, '-p', 'test_*.py'];
const builtins: Record<string, string[]> = {
  'portable-clean': mavenCommand(['--batch-mode', '--no-transfer-progress', 'clean', 'test']),
  'gpu-diagnostics': mavenCommand(['-Pgpu-diagnostics', 'javafx:run']),
  'gpu-smoke': mavenCommand(['-Pgpu-smoke', 'test']),
  'fp32-native': mavenCommand(['-Pfp32-native', 'test']),
  'benchmark-tests': discover('benchmarks'),
  'publication-tests': discover('publication'),
  'quality-tests': discover('quality'),
  'packaging-tests': ['python3', 'scripts/packaging/test_package_runtime.py', '-v'],
  'launcher-tests': ['python3', 'scripts/macos/test_macos_launcher.py'],
  'hook-tests': ['python3', '.claude/hooks/test_guard_main_branch.py'],
  'ci-tests': ['bash', 'scripts/ci/test-run-ci-tests'],
  'ci-fx-tests': ['bash', 'scripts/ci/test-run-fx-tests'],
  'ci-powershell': ['pwsh', '-File', 'scripts/ci/test-run-ci-tests.ps1'],
  'portable-suite': mavenCommand(['--batch-mode', '--no-transfer-progress', 'test']),
  'orchestrator-tests': [process.execPath, '--test', '--test-reporter=tap', 'scripts/orchestration/test_task_orchestrator.ts', 'scripts/orchestration/test_validation_evidence.ts'],
  'git-diff-check': ['git', 'diff', '--check'],
  'fx-suite': ['scripts/ci/run-fx-tests'],
  'fx-fallback-suite': ['scripts/ci/run-fx-tests', '--fallback'],
};
export const BUILTIN_CHECK_IDS = Object.keys(builtins);

export function checkDefinition(checkId: string, command: string[] = [], reusable = true): CheckDefinition {
  if (!/^[a-z][a-z0-9-]{0,79}$/.test(checkId)) throw new Error('Invalid check ID');
  if (builtins[checkId] && command.length) throw new Error('Reserved check IDs cannot override their command');
  if (checkId === 'fx-suite' && process.platform === 'win32') throw new Error('fx-suite requires the POSIX JavaFX test wrapper');
  if (checkId === 'fx-fallback-suite' && process.platform !== 'darwin') throw new Error('fx-fallback-suite is macOS-only');
  const argv = builtins[checkId] ?? command;
  if (!argv.length || argv.some(arg => typeof arg !== 'string' || arg.includes('\0')) || !argv[0].trim()) {
    throw new Error('A check requires an executable and argument array');
  }
  return { checkId, command: [...argv], reusable };
}

export function definitionHash(definition: CheckDefinition): string {
  return digest(JSON.stringify({ protocol: 1, checkId: definition.checkId, command: definition.command }));
}

// Conservatively bind reuse to the inherited environment and toolchain output.
// Values such as JAVA_HOME and JVM flags enter only a private digest, never prompts.
// Evidence is read before every stage, including read-only REVIEW, with the orchestrator's own
// permissions, so this never executes candidate files: the JDK is the one the Maven Wrapper
// selects (JAVA_HOME, else java on PATH), probed outside the repository, and the Maven version
// is read from the wrapper's pinned distribution instead of running ./mvnw --version.
export function checkEnvironment(repository = process.cwd()): CheckEnvironment {
  const javaHome = process.env.JAVA_HOME;
  const result = spawnSync(javaHome ? join(javaHome, 'bin', 'java') : 'java', ['-version'],
    { cwd: tmpdir(), encoding: 'utf8', timeout: 15_000, shell: false });
  const java = JSON.stringify([result.status, (result.error as NodeJS.ErrnoException | undefined)?.code, result.stdout, result.stderr]);
  let wrapper = '';
  try { wrapper = readFileSync(join(repository, '.mvn', 'wrapper', 'maven-wrapper.properties'), 'utf8'); } catch { /* No wrapper. */ }
  return { os: `${type()} ${release()}`, arch: arch(), node: process.version,
    java: `${result.stdout}\n${result.stderr}`.match(/(?:openjdk|java) version "([^"]+)"/i)?.[1],
    maven: wrapper.match(/^distributionUrl=.*\/apache-maven-([\d.]+)-bin\.zip\s*$/m)?.[1],
    fingerprint: digest(JSON.stringify([process.execPath, process.version, type(), release(), arch(), java, wrapper,
      Object.entries(process.env).filter(([key]) => /^(PATH|PATHEXT|JAVA.*|JDK.*|MAVEN.*|MVN.*|CLASSPATH|NODE_.*|LD_.*|DYLD_.*|LANG|LC_.*|TZ|DISPLAY|WAYLAND_DISPLAY)$/.test(key))
        .sort(([a], [b]) => a.localeCompare(b))])),
  };
}

function executableHash(command: string, repository: string): string {
  const paths = isAbsolute(command) || command.includes('/') || command.includes('\\')
    ? [resolve(repository, command)] : (process.env.PATH ?? '').split(delimiter).map(path => join(path, command));
  const extensions = process.platform === 'win32' ? ['', ...(process.env.PATHEXT ?? '.EXE;.CMD;.BAT;.COM').split(';')] : [''];
  for (const path of paths.flatMap(path => extensions.map(extension => path + extension))) {
    try { return digest(readFileSync(path)); } catch { /* Try the next PATH entry. */ }
  }
  return 'unavailable';
}

function executionEnvironment(definition: CheckDefinition, repository: string): CheckEnvironment {
  const environment = checkEnvironment(repository);
  return { ...environment, fingerprint: digest(JSON.stringify([environment.fingerprint, executableHash(definition.command[0], repository)])) };
}

function loadEvidence(runDirectory: string): CheckEvidence[] {
  const file = join(runDirectory, 'evidence', 'checks.json');
  if (!existsSync(file)) return [];
  const entries: unknown = JSON.parse(readFileSync(file, 'utf8'));
  if (!Array.isArray(entries) || entries.some(entry => !entry || typeof entry.checkId !== 'string'
      || !entry.candidate || typeof entry.candidate.baseRevision !== 'string'
      || typeof entry.candidate.mergeBase !== 'string' || typeof entry.candidate.contentId !== 'string'
      || typeof entry.checkDefinitionHash !== 'string' || !Array.isArray(entry.command)
      || !entry.command.length || entry.command.some((arg: unknown) => typeof arg !== 'string')
      || typeof entry.environment?.fingerprint !== 'string' || typeof entry.environment.os !== 'string'
      || typeof entry.environment.arch !== 'string' || typeof entry.environment.node !== 'string'
      || !['IMPLEMENT', 'IMPLEMENT_FIXES', 'REVIEW', 'VERIFY', 'DELIVER'].includes(entry.stage)
      || typeof entry.timestamp !== 'string' || typeof entry.reusable !== 'boolean'
      || !['PASS', 'FAIL', 'INCOMPLETE'].includes(entry.result)
      || !(entry.exitCode === null || Number.isInteger(entry.exitCode))
      || (entry.result === 'PASS' && entry.exitCode !== 0)
      || typeof entry.summary !== 'string' || entry.summary.length > 512
      || typeof entry.log !== 'string' || !/^check-[^/\\]+\/output\.log$/.test(entry.log)
      || typeof entry.logHash !== 'string')) throw new Error('Invalid automated check evidence registry');
  return entries as CheckEvidence[];
}

function validLog(runDirectory: string, entry: CheckEvidence): boolean {
  try { return digest(readFileSync(join(runDirectory, 'evidence', entry.log))) === entry.logHash; }
  catch { return false; }
}

// Select the latest result per exact check key, including failures. A later failure
// must never expose an older PASS as reusable evidence.
export function currentEvidence(runDirectory: string, candidate: CandidateIdentity, repository: string): CheckEvidence[] {
  if (existsSync(join(runDirectory, 'evidence', 'active.lock'))) throw new Error('Automated check execution is still active; do not advance stages');
  const latest = new Map<string, CheckEvidence>();
  for (const entry of loadEvidence(runDirectory)) {
    if (sameCandidate(entry.candidate, candidate)) latest.set(JSON.stringify([entry.checkId, entry.checkDefinitionHash, entry.environment.fingerprint]), entry);
  }
  if (!latest.size) return [];
  const environment = checkEnvironment(repository);
  return [...latest.values()].filter(entry => {
    const definition = checkDefinition(entry.checkId, (BUILTIN_CHECK_IDS as readonly string[]).includes(entry.checkId) ? [] : entry.command, entry.reusable);
    const expectedFingerprint = digest(JSON.stringify([environment.fingerprint, executableHash(definition.command[0], repository)]));
    return definitionHash(definition) === entry.checkDefinitionHash
      && expectedFingerprint === entry.environment.fingerprint && validLog(runDirectory, entry);
  });
}

export function evidenceSummary(entries: CheckEvidence[]): string {
  if (!entries.length) return 'No current automated execution evidence. Missing evidence is not a PASS.';
  // Bounded prompt size; the complete registry and logs remain available on demand.
  return entries.slice(-16).map(entry => `${entry.result} ${entry.checkId}${entry.reusable ? '' : ' (not reusable)'} | ${JSON.stringify(entry.command)} | ${entry.stage} | ${entry.environment.os} ${entry.environment.arch} Java ${entry.environment.java ?? 'unknown'} | ${entry.summary}`.slice(0, 1024)).join('\n');
}

type RunCheckOptions = {
  context: CheckContext;
  definition: CheckDefinition;
  computeCandidate: () => CandidateIdentity;
  fresh?: boolean;
  timeoutMs?: number;
};

// Thrown when recording evidence failed after a command whose process tree may still run, so
// callers block further work even without a registry entry.
export class ProcessStopUnconfirmedError extends Error {
  constructor(checkId: string, cause: unknown) {
    super(`${checkId} process tree stop not confirmed; evidence was not recorded: ${cause instanceof Error ? cause.message : String(cause)}`, { cause });
    this.name = 'ProcessStopUnconfirmedError';
  }
}

export function runCheck(options: RunCheckOptions): { evidence: CheckEvidence; cached: boolean; stopUnconfirmed?: boolean } {
  const execution = { stopUnconfirmed: false };
  try { return recordCheck(options, execution); }
  catch (error) {
    if (execution.stopUnconfirmed) throw new ProcessStopUnconfirmedError(options.definition.checkId, error);
    throw error;
  }
}

// Retain only the relevant assumption details with the immutable command log.
// Later Maven runs can replace the reports before the delivery audit.
const windowsAssumptions = new Map([
  ['com.shangin.fractal.app.PreferencesStoreTest', new Map([
    ['explicitChoiceReplacesAFileThatCannotBeRead', 'Needs POSIX file permissions'],
  ])],
  ['com.shangin.fractal.render.PersistentFrameStoreTest', new Map([
    ['readOnlyStorageRestoresStoredFramesAndCalculatesNewOnes', 'Directory write permissions need a POSIX file system'],
  ])],
  ['com.shangin.fractal.render.PersistentRefinementStoreTest', new Map([
    ['anUnreadableStoredAntialiasingIsKeptInsteadOfReplacedWithoutSamples', 'The file system must deny reading the stored AA'],
    ['unchangedAntialiasingIsNotRewrittenButChangedAntialiasingIs', 'The file system must identify files to detect a rewrite'],
    ['antialiasingColorsWithoutSamplesKeepTheStoredSamples', 'The file system must identify files to detect a rewrite'],
  ])],
]);

export function captureWindowsAssumptions(repository: string): () => string {
  const reports = [...windowsAssumptions].map(([name, methods]) => {
    const file = join(repository, 'target', 'surefire-reports', 'TEST-' + name + '.xml');
    const modified = () => statSync(file, { bigint: true, throwIfNoEntry: false })?.mtimeNs;
    return { name, methods, file, modified, before: modified() };
  });
  return () => {
    const lines: string[] = [];
    for (const { name, methods, file, modified, before } of reports) {
      const after = modified();
      if (after === undefined || after === before) continue;
      const xml = readFileSync(file, 'utf8');
      // JUnit assumption aborts carry their reason on the first CDATA line, before the stack trace.
      const aborted = /<testcase name="([^"]+)" classname="([^"]+)"[^>]*>\s*<skipped type="org\.opentest4j\.TestAbortedException"><!\[CDATA\[([^\r\n]+)\r?\n/g;
      for (const [, method, className, firstLine] of xml.matchAll(aborted)) {
        const reason = methods.get(method);
        if (className === name && reason && firstLine === 'org.opentest4j.TestAbortedException: Assumption failed: ' + reason) {
          lines.push('Surefire assumption: ' + name + '#' + method + ': ' + reason);
        }
      }
    }
    return lines.length ? '\n' + lines.join('\n') + '\n' : '';
  };
}

export function windowsSkipsMatch(name: string, skipped: number, log: string): boolean {
  const methods = windowsAssumptions.get(name);
  if (!methods) return false;
  const prefix = 'Surefire assumption: ' + name + '#';
  const rows = log.split(/\r?\n/).filter(line => line.startsWith(prefix));
  const expected = new Set([...methods].map(([method, reason]) => prefix + method + ': ' + reason));
  return rows.length === skipped && rows.every(row => expected.delete(row));
}

function runsFullMavenTests(args: string[]): boolean {
  if (!args.some(arg => /(^|[\\/])mvnw(\.cmd)?$/.test(arg))
      || !args.some(arg => ['test', 'verify', 'install', 'package'].includes(arg))) return false;
  const property = (name: string) => args.findLast(arg => arg === '-D' + name || arg.startsWith('-D' + name + '='));
  const disabled = (name: string) => {
    const value = property(name);
    return value === '-D' + name || value === '-D' + name + '=true';
  };
  if (disabled('skipTests') || disabled('maven.test.skip')) return false;
  const selector = property('test');
  if (selector) return !/^-Dtest=[^*?]+$/.test(selector);
  // These profiles constrain Surefire includes in pom.xml even without -Dtest.
  return !args.some(arg => arg === '-Pgpu-smoke' || arg === '-Pfp32-native');
}

function recordCheck(options: RunCheckOptions, execution: { stopUnconfirmed: boolean }): { evidence: CheckEvidence; cached: boolean; stopUnconfirmed?: boolean } {
  const { context, definition, computeCandidate, fresh = false, timeoutMs = 30 * 60 * 1000 } = options;
  if (context.stage === 'REVIEW' || context.stage === 'DELIVER') throw new Error('This stage may read evidence but cannot write automated check evidence');
  if (context.stage !== 'VERIFY') {
    const args = definition.command;
    const fx = args.findIndex(arg => /(^|[\\/])run-fx-tests$/.test(arg));
    const selector = args[fx + (args[fx + 1] === '--fallback' ? 2 : 1)];
    if ((fx >= 0 && !selector?.split(',').every(name => /^[A-Za-z0-9_.$]+FxTest(?:#[\w$+]+)?$/.test(name)))
        || runsFullMavenTests(args)) {
      throw new Error('Full suites require CLEAN; use explicit focused selectors during implementation');
    }
  }
  const candidate = computeCandidate();
  const environment = executionEnvironment(definition, context.repository);
  const hash = definitionHash(definition);
  const directory = join(context.runDirectory, 'evidence');
  const location = relative(resolve(context.repository), resolve(context.runDirectory));
  if (!location || (!isAbsolute(location) && location !== '..' && !location.startsWith(`..${process.platform === 'win32' ? '\\' : '/'}`))) {
    throw new Error('Check evidence must be stored outside the candidate repository');
  }
  mkdirSync(directory, { recursive: true, mode: 0o700 });
  const lock = join(directory, 'active.lock');
  mkdirSync(lock, { mode: 0o700 }); // Concurrent calls fail closed rather than duplicating work.
  try {
    const entries = loadEvidence(context.runDirectory);
    const previous = entries.findLast(entry => entry.checkId === definition.checkId && sameCandidate(entry.candidate, candidate)
      && entry.checkDefinitionHash === hash && entry.environment.fingerprint === environment.fingerprint);
    if (!fresh && definition.reusable && previous?.reusable && previous.result === 'PASS' && validLog(context.runDirectory, previous)) {
      if (!sameCandidate(candidate, computeCandidate())) throw new Error('Candidate changed during evidence lookup');
      return { evidence: previous, cached: true };
    }
    const checkDirectory = mkdtempSync(join(directory, 'check-'));
    const log = join(checkDirectory, 'output.log');
    const assumptions = process.platform === 'win32' && ['portable-suite', 'portable-clean'].includes(definition.checkId)
      ? captureWindowsAssumptions(context.repository) : undefined;
    const descriptor = openSync(log, 'wx', 0o600);
    const exitFile = join(checkDirectory, 'exit.json');
    let supervisor;
    try {
      // The supervisor enforces the timeout on the whole process tree and reports only after it
      // stopped. The outer timeout is a backstop for a supervisor that itself fails to finish.
      supervisor = spawnSync(process.execPath, [SUPERVISOR, exitFile, String(timeoutMs), String(TERMINATION_GRACE_MS), '--', ...definition.command],
        { cwd: context.repository, stdio: ['ignore', descriptor, descriptor], shell: false,
          timeout: timeoutMs + TERMINATION_GRACE_MS + 60_000, killSignal: 'SIGKILL' });
    } finally { closeSync(descriptor); }
    let result: SupervisedExit | undefined;
    try { result = JSON.parse(readFileSync(exitFile, 'utf8')); } catch { /* Missing result is incomplete evidence. */ }
    // Without a supervisor result, or after a timeout whose tree stop was not confirmed, parts of
    // the command may still run and mutate the workspace; callers must not start further work.
    // Set before anything else can fail so the status survives a failed registry write.
    execution.stopUnconfirmed = !result || (result.timedOut && !result.stopped);
    rmSync(exitFile, { force: true });
    let unchanged = false;
    try { unchanged = sameCandidate(candidate, computeCandidate()); } catch { /* Identity failure is incomplete evidence. */ }
    const fxWrapper = resolve(context.repository, definition.command[0]) === resolve(context.repository, FX_WRAPPER);
    const environmentLimit = fxWrapper && result && !result.error && !result.timedOut && !result.signal && result.code !== null
      ? FX_ENVIRONMENT_EXITS[result.code] : undefined;
    const status = !unchanged || !result || result.error || result.timedOut || result.signal || environmentLimit ? 'INCOMPLETE' : result.code === 0 ? 'PASS' : 'FAIL';
    if (assumptions && status === 'PASS') appendFileSync(log, assumptions());
    const output = readFileSync(log);
    const text = output.toString('utf8');
    const nodeTestCommand = (definition.command[0] === process.execPath || /^(node|node\.exe)$/.test(basename(definition.command[0]))) && definition.command.includes('--test');
    const nodeCount = (name: string) => [...text.matchAll(new RegExp(`^[ℹ#] ${name} (\\d+)\\s*$`, 'gm'))].at(-1)?.[1];
    const nodeSummary = nodeTestCommand && ['tests', 'pass', 'fail', 'skipped'].every(name => nodeCount(name) !== undefined)
      ? `${nodeCount('tests')} tests, ${nodeCount('pass')} passed, ${nodeCount('fail')} failed, ${nodeCount('skipped')} skipped` : undefined;
    const testSummary = !nodeTestCommand ? [...text.matchAll(/Tests run: (\d+), Failures: (\d+), Errors: (\d+), Skipped: (\d+)/g)].at(-1) : undefined;
    const summary = !unchanged ? 'Candidate changed or could not be established during execution'
      : !result ? `Execution supervisor failed: ${supervisor.error ? (supervisor.error as NodeJS.ErrnoException).code ?? 'unknown error' : `exit ${supervisor.status ?? supervisor.signal}`}`
      : result.error ? `Execution unavailable: ${result.error}`
      : result.timedOut ? `Execution timed out after ${timeoutMs} ms; process tree ${result.stopped ? 'stopped' : 'stop not confirmed'}`
      : result.signal ? `Execution terminated: ${result.signal}`
      : environmentLimit ? `Environment limit, not a product result: ${FX_WRAPPER} exited with ${result.code} (${environmentLimit})`
      : nodeSummary ?? testSummary?.[0] ?? `Command exited with ${result.code}; inspect private log for coverage and skips`;
    const evidence: CheckEvidence = { checkId: definition.checkId, candidate, checkDefinitionHash: hash,
      command: definition.command, environment, stage: context.stage, timestamp: new Date().toISOString(),
      result: status, exitCode: result?.code ?? null, reusable: definition.reusable, summary,
      log: `${basename(checkDirectory)}/output.log`, logHash: digest(output) };
    entries.push(evidence);
    const temporary = join(directory, 'checks.json.tmp');
    writeFileSync(temporary, JSON.stringify(entries, null, 2), { mode: 0o600 });
    renameSync(temporary, join(directory, 'checks.json'));
    return { evidence, cached: false, ...(execution.stopUnconfirmed ? { stopUnconfirmed: true } : {}) };
  } finally { rmSync(lock, { recursive: true }); }
}
