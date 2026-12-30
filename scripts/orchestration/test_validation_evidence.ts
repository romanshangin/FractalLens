import assert from 'node:assert/strict';
import { spawn, spawnSync } from 'node:child_process';
import { chmodSync, existsSync, mkdirSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { setTimeout as delay } from 'node:timers/promises';
import { fileURLToPath } from 'node:url';
import test, { type TestContext } from 'node:test';
import { coverageGap, computeApplicationInputs, computeCandidateIdentity, createCodexRunner, runWorkflow, stagePrompt } from './task-orchestrator.ts';
import { main as checkMain } from './check.ts';
import { captureWindowsAssumptions, checkDefinition, checkEnvironment, currentEvidence, definitionHash, evidenceSummary, fxEnvironmentLimit, ProcessStopUnconfirmedError, readsNoMarkdown, runCheck } from './validation-evidence.ts';
import type { CheckContext, CheckDefinition } from './validation-evidence.ts';
import type { CandidateIdentity } from './task-orchestrator.ts';

function fixture(t: TestContext) {
  const root = mkdtempSync(join(tmpdir(), 'fractallens-evidence-test-'));
  t.after(() => rmSync(root, { recursive: true, force: true }));
  const repository = join(root, 'repository');
  const runDirectory = join(root, 'run');
  const hooks = join(root, 'hooks');
  for (const path of [repository, runDirectory, hooks]) mkdirSync(path);
  const git = (...args: string[]) => {
    const result = spawnSync('git', ['-c', `core.hooksPath=${hooks}`, '-c', 'commit.gpgsign=false', ...args], { cwd: repository, encoding: 'utf8' });
    assert.equal(result.status, 0, result.stderr);
    return result.stdout.trim();
  };
  git('init', '-b', 'main');
  git('config', 'user.name', 'Synthetic Author');
  git('config', 'user.email', 'noreply@example.org');
  writeFileSync(join(repository, '.gitignore'), 'ignored/\n');
  mkdirSync(join(repository, 'ignored'));
  writeFileSync(join(repository, 'check.cjs'), `const fs = require('node:fs');
const path = 'ignored/count';
fs.writeFileSync(path, String(Number(fs.existsSync(path) ? fs.readFileSync(path, 'utf8') : 0) + 1));
console.log('Tests run: 7, Failures: 0, Errors: 0, Skipped: 2');
process.exit(Number(process.argv[2] || 0));
`);
  git('add', '--all');
  git('commit', '-m', 'Synthetic base');
  const baseRevision = git('rev-parse', 'HEAD');
  git('switch', '-c', 'chore/evidence');
  const context: CheckContext = { version: 1, repository, runDirectory, baseRevision, stage: 'IMPLEMENT' };
  const computeCandidate = () => computeCandidateIdentity(repository, baseRevision);
  const definition = checkDefinition('synthetic-targeted', [process.execPath, 'check.cjs']);
  const run = (overrides: { context?: CheckContext; definition?: CheckDefinition; computeCandidate?: () => CandidateIdentity; fresh?: boolean; timeoutMs?: number } = {}) => runCheck({ context, definition, computeCandidate, ...overrides });
  const count = () => Number(readFileSync(join(repository, 'ignored/count'), 'utf8'));
  return { root, repository, runDirectory, context, computeCandidate, definition, run, count, git };
}

test('exact candidate evidence survives stages, fresh store loads and staging without executing twice', t => {
  const f = fixture(t);
  const first = f.run();
  assert.equal(first.cached, false);
  assert.equal(first.evidence.result, 'PASS');
  assert.equal(first.evidence.summary, 'Tests run: 7, Failures: 0, Errors: 0, Skipped: 2');
  assert.equal(first.evidence.stage, 'IMPLEMENT');
  assert.ok(first.evidence.timestamp);
  assert.deepEqual(first.evidence.candidate, f.computeCandidate());
  assert.match(first.evidence.logHash, /^sha256:/);
  f.git('add', '--all');
  assert.equal(f.run({ context: { ...f.context, stage: 'VERIFY' } }).cached, true);
  const loaded = currentEvidence(f.runDirectory, f.computeCandidate(), f.repository);
  assert.equal(loaded.length, 1);
  assert.equal(loaded[0].result, 'PASS');
  assert.equal(f.count(), 1);
  assert.match(evidenceSummary(loaded), /PASS synthetic-targeted.*IMPLEMENT/);
});

test('edits, base and merge-base changes invalidate successful checks', t => {
  const f = fixture(t);
  f.run();
  writeFileSync(join(f.repository, 'new-source.txt'), 'Candidate fix\n');
  assert.deepEqual(currentEvidence(f.runDirectory, f.computeCandidate(), f.repository), []);
  assert.equal(f.run({ context: { ...f.context, stage: 'IMPLEMENT_FIXES' } }).cached, false);
  for (const key of ['baseRevision', 'mergeBase'] as const) {
    const candidate = { ...f.computeCandidate(), [key]: 'different-revision' };
    assert.equal(f.run({ computeCandidate: () => candidate }).cached, false);
  }
  assert.equal(f.count(), 4);
});

test('command selectors, runtime environment and definition changes prevent cache hits', t => {
  const f = fixture(t);
  f.run();
  assert.equal(f.run({ definition: { ...f.definition, command: [...f.definition.command, '0'] } }).cached, false);
  const original = process.env.JDK_JAVA_OPTIONS;
  t.after(() => { if (original === undefined) delete process.env.JDK_JAVA_OPTIONS; else process.env.JDK_JAVA_OPTIONS = original; });
  process.env.JDK_JAVA_OPTIONS = '-Dsynthetic.evidence=true';
  assert.equal(f.run().cached, false);
  assert.equal(f.count(), 3);
  const registry = join(f.runDirectory, 'evidence/checks.json');
  const entries = JSON.parse(readFileSync(registry, 'utf8'));
  entries.at(-1).checkDefinitionHash = 'obsolete-definition';
  writeFileSync(registry, JSON.stringify(entries));
  assert.equal(currentEvidence(f.runDirectory, f.computeCandidate(), f.repository).length, 0);
});

test('forced diagnostics execute and later failures supersede previous PASS on the same check key', t => {
  const f = fixture(t);
  f.run();
  // Ignored output can control a synthetic failure without changing the candidate.
  const source = join(f.repository, 'check.cjs');
  writeFileSync(source, readFileSync(source, 'utf8').replace("process.exit(Number(process.argv[2] || 0));", "process.exit(fs.existsSync('ignored/fail') ? 1 : 0);"));
  f.run();
  writeFileSync(join(f.repository, 'ignored/fail'), 'fail');
  const failure = f.run({ fresh: true });
  assert.equal(failure.evidence.result, 'FAIL');
  assert.equal(currentEvidence(f.runDirectory, f.computeCandidate(), f.repository)[0].result, 'FAIL');
  assert.equal(f.run().cached, false);
  rmSync(join(f.repository, 'ignored/fail'));
  assert.equal(f.run().evidence.result, 'PASS');
  assert.equal(f.run().cached, true);
  assert.equal(f.count(), 5);
});

test('non-reusable checks never supply a cached PASS, and their failure invalidates an earlier PASS', t => {
  const f = fixture(t);
  f.run();
  const definition = { ...f.definition, reusable: false };
  assert.equal(definitionHash(definition), definitionHash(f.definition));
  assert.equal(f.run({ definition }).cached, false);
  assert.equal(f.run({ definition }).cached, false);
  assert.equal(f.run().cached, false);
  assert.equal(f.count(), 4);
});

test('distinct selectors retain their own evidence while a fresh failure replaces only its exact key', t => {
  const f = fixture(t);
  f.run();
  const anotherSelector = { ...f.definition, command: [...f.definition.command, '0'] };
  f.run({ definition: anotherSelector });
  const entries = currentEvidence(f.runDirectory, f.computeCandidate(), f.repository);
  assert.equal(entries.length, 2);
  assert.ok(entries.every(entry => entry.result === 'PASS'));
  assert.equal(f.run().cached, true);
  assert.equal(f.run({ definition: anotherSelector }).cached, true);
  assert.equal(f.count(), 2);
});

test('candidate mutations during a successful command are recorded INCOMPLETE', t => {
  const f = fixture(t);
  const definition = checkDefinition('mutating-check', [process.execPath, '-e', "require('node:fs').writeFileSync('mutation.txt', 'changed')"]);
  const result = f.run({ definition });
  assert.equal(result.evidence.exitCode, 0);
  assert.equal(result.evidence.result, 'INCOMPLETE');
  assert.match(result.evidence.summary, /Candidate changed/);
  assert.deepEqual(currentEvidence(f.runDirectory, f.computeCandidate(), f.repository), []);
});

test('missing executable, timeout and identity errors cannot produce PASS evidence', t => {
  const f = fixture(t);
  const unavailable = f.run({ definition: checkDefinition('unavailable', [join(f.root, 'missing')]) });
  assert.equal(unavailable.evidence.result, 'INCOMPLETE');
  assert.match(unavailable.evidence.summary, /ENOENT/);
  const timed = f.run({ definition: checkDefinition('timed', [process.execPath, '-e', 'setInterval(() => {}, 1000)']), timeoutMs: 100 });
  assert.equal(timed.evidence.result, 'INCOMPLETE');
  let reads = 0;
  assert.equal(f.run({ computeCandidate: () => { if (++reads > 1) throw new Error('Identity unavailable'); return f.computeCandidate(); } }).evidence.result, 'INCOMPLETE');
});

test('JavaFX wrapper environment exits yield INCOMPLETE, other nonzero exits FAIL', t => {
  if (process.platform === 'win32') return t.skip('POSIX JavaFX wrapper');
  const f = fixture(t);
  mkdirSync(join(f.repository, 'scripts/ci'), { recursive: true });
  // The stand-in wrapper exits with the code given as its selector argument.
  writeFileSync(join(f.repository, 'scripts/ci/run-fx-tests'), '#!/bin/sh\necho "Tests run: 1, Failures: 0, Errors: 1, Skipped: 0"\nexit "$1"\n', { mode: 0o755 });
  const wrapper = (code: number) => f.run({ context: { ...f.context, stage: 'VERIFY' }, definition: checkDefinition(`fx-exit-${code}`, ['scripts/ci/run-fx-tests', String(code)]) }).evidence;
  for (const code of [3, 4, 5]) {
    const evidence = wrapper(code);
    assert.equal(evidence.result, 'INCOMPLETE', `exit ${code}`);
    assert.equal(evidence.exitCode, code);
    for (const checkId of ['fx-suite', 'fx-fallback-suite']) {
      assert.equal(fxEnvironmentLimit({ ...evidence, checkId }), true);
      assert.equal(fxEnvironmentLimit({ ...evidence, checkId, summary: 'Execution timed out' }), false);
      assert.equal(fxEnvironmentLimit({ ...evidence, checkId, result: 'FAIL' }), false);
    }
    assert.equal(fxEnvironmentLimit(evidence), false);
    assert.match(evidence.summary, new RegExp(`^Environment limit, not a product result: scripts/ci/run-fx-tests exited with ${code} `));
  }
  assert.equal(wrapper(1).result, 'FAIL');
  assert.equal(wrapper(0).result, 'PASS');
  // The same exit code from any other command remains a product failure.
  assert.equal(f.run({ definition: checkDefinition('other-exit-4', [process.execPath, 'check.cjs', '4']) }).evidence.result, 'FAIL');
});

test('timeouts stop the whole check process tree before evidence is recorded', async t => {
  if (process.platform === 'win32') return t.skip('POSIX process groups');
  const f = fixture(t);
  // The check records graceful SIGTERM delivery and starts a descendant in its own process
  // group that would write a marker after the timeout if it survived.
  const script = `const fs = require('node:fs');
const { spawn } = require('node:child_process');
spawn(process.execPath, ['-e', "setTimeout(() => require('node:fs').writeFileSync('ignored/late', 'survived'), 1500)"], { detached: true, stdio: 'ignore' }).unref();
process.on('SIGTERM', () => { fs.writeFileSync('ignored/terminated', 'graceful'); process.exit(143); });
setInterval(() => {}, 1000);
`;
  const definition = checkDefinition('process-tree', [process.execPath, '-e', script]);
  const psReadable = spawnSync('ps', ['-A', '-o', 'pid='], { encoding: 'utf8' }).status === 0;
  if (!psReadable) {
    // Some sandboxes deny ps; termination must then be reported as unconfirmed.
    const unconfirmed = f.run({ definition, timeoutMs: 500 });
    assert.equal(unconfirmed.evidence.result, 'INCOMPLETE');
    assert.match(unconfirmed.evidence.summary, /process tree stop not confirmed/);
    return t.skip('ps is not readable here; descendant termination cannot be checked');
  }
  const result = f.run({ definition, timeoutMs: 500 });
  assert.equal(result.evidence.result, 'INCOMPLETE');
  assert.match(result.evidence.summary, /timed out after 500 ms; process tree stopped/);
  assert.equal(readFileSync(join(f.repository, 'ignored/terminated'), 'utf8'), 'graceful');
  await new Promise(resolve => setTimeout(resolve, 2000));
  assert.equal(existsSync(join(f.repository, 'ignored/late')), false, 'a descendant survived the timeout');
});

test('an unreadable process list never reports a timed-out tree as stopped', t => {
  if (process.platform === 'win32') return t.skip('POSIX process groups');
  const f = fixture(t);
  const bin = join(f.root, 'failing-ps');
  mkdirSync(bin);
  writeFileSync(join(bin, 'ps'), '#!/bin/sh\necho "ps: Operation not permitted" >&2\nexit 1\n', { mode: 0o755 });
  const original = process.env.PATH;
  t.after(() => { process.env.PATH = original; });
  process.env.PATH = `${bin}:${original}`;
  const result = f.run({ definition: checkDefinition('denied-ps', [process.execPath, '-e', 'setInterval(() => {}, 1000)']), timeoutMs: 300 });
  assert.equal(result.evidence.result, 'INCOMPLETE');
  assert.match(result.evidence.summary, /timed out after 300 ms; process tree stop not confirmed/);
  assert.equal(result.stopUnconfirmed, true);
  mkdirSync(join(f.runDirectory, 'evidence', 'checks.json.tmp'), { recursive: true });
  assert.throws(() => f.run({ definition: checkDefinition('denied-ps-unrecorded', [process.execPath, '-e', 'setInterval(() => {}, 1000)']), timeoutMs: 300 }),
    (error: unknown) => error instanceof ProcessStopUnconfirmedError && /evidence was not recorded/.test(error.message));
});

test('a process list failing mid-walk never signals the caller process group', async t => {
  if (process.platform === 'win32') return t.skip('POSIX process groups');
  const f = fixture(t);
  const bin = join(f.root, 'flaky-ps');
  mkdirSync(bin);
  // A sacrificial process group stands in for the caller's group: the synthetic listing reports
  // it as the group shared by the supervisor and the command, so signalling that group kills it.
  const sacrificial = spawn('/bin/sh', ['-c', 'sleep 60'], { detached: true, stdio: 'ignore' });
  t.after(() => { try { process.kill(-sacrificial.pid!, 'SIGKILL'); } catch { /* Already gone. */ } });
  const group = sacrificial.pid!;
  const rootFile = join(bin, 'root.pid');
  const childFile = join(bin, 'child.pid');
  // The first listing is synthetic and always succeeds (no real ps, which some sandboxes deny):
  // the supervisor ($PPID), the command root and its child. Every later listing fails.
  writeFileSync(join(bin, 'ps'), `#!/bin/sh
if [ -e "${bin}/used" ]; then exit 1; fi
: >"${bin}/used"
printf '%s 1 ${group} S\n%s %s ${group} S\n%s %s ${group} S\n' "$PPID" "$(cat "${rootFile}")" "$PPID" "$(cat "${childFile}")" "$(cat "${rootFile}")"
`, { mode: 0o755 });
  const original = process.env.PATH;
  t.after(() => { process.env.PATH = original; });
  process.env.PATH = `${bin}:${original}`;
  const command = `echo $$ >"${rootFile}"; sleep 30 & echo $! >"${childFile}"; wait`;
  const result = f.run({ definition: checkDefinition('flaky-ps', ['/bin/sh', '-c', command]), timeoutMs: 500 });
  assert.equal(existsSync(join(bin, 'used')), true, 'the synthetic first listing was not used');
  assert.equal(result.evidence.result, 'INCOMPLETE');
  assert.match(result.evidence.summary, /process tree stop not confirmed/);
  assert.equal(result.stopUnconfirmed, true);
  await delay(200); // Lets the exit of a killed sacrificial group reach this process.
  assert.equal(sacrificial.exitCode, null, 'the caller process group was signalled');
  assert.equal(sacrificial.signalCode, null, 'the caller process group was signalled');
  // The collected processes themselves are still killed.
  const child = Number(readFileSync(childFile, 'utf8'));
  for (let attempt = 0; ; attempt++) {
    try { process.kill(child, 0); } catch { break; }
    assert.ok(attempt < 50, 'the collected child process kept running');
    await delay(100);
  }
});

test('missing or corrupted execution logs are never reused', t => {
  const f = fixture(t);
  const first = f.run();
  writeFileSync(join(f.runDirectory, 'evidence', first.evidence.log), 'Corrupt output');
  assert.equal(currentEvidence(f.runDirectory, f.computeCandidate(), f.repository).length, 0);
  assert.equal(f.run().cached, false);
  const latest = f.run();
  rmSync(join(f.runDirectory, 'evidence', latest.evidence.log));
  assert.equal(f.run().cached, false);
  assert.equal(f.count(), 3);
});

test('malformed registries, path traversal and concurrent writers fail closed', t => {
  const f = fixture(t);
  f.run();
  const path = join(f.runDirectory, 'evidence/checks.json');
  const entries = JSON.parse(readFileSync(path, 'utf8'));
  entries[0].log = '../outside.log';
  writeFileSync(path, JSON.stringify(entries));
  assert.throws(() => f.run(), /Invalid automated check evidence/);
  writeFileSync(path, '{');
  assert.throws(() => f.run());
  writeFileSync(path, '[]');
  mkdirSync(join(f.runDirectory, 'evidence/active.lock'));
  assert.throws(() => f.run(), /EEXIST/);
  assert.throws(() => currentEvidence(f.runDirectory, f.computeCandidate(), f.repository), /still active/);
  assert.equal(f.count(), 1);
});

test('Node test summary uses the outer totals instead of Maven-looking diagnostic output', t => {
  const f = fixture(t);
  // The parent runner's internal binary reporter is not a normal CLI test run.
  const testContext = process.env.NODE_TEST_CONTEXT;
  delete process.env.NODE_TEST_CONTEXT;
  t.after(() => { if (testContext !== undefined) process.env.NODE_TEST_CONTEXT = testContext; });
  writeFileSync(join(f.repository, 'nested-output.cjs'), "console.log('Tests run: 999, Failures: 0, Errors: 0, Skipped: 123');\n");
  const result = f.run({ definition: checkDefinition('nested-node-tests', [process.execPath, '--test', 'nested-output.cjs']) });
  assert.equal(result.evidence.result, 'PASS');
  assert.equal(result.evidence.summary, '1 tests, 1 passed, 0 failed, 0 skipped', readFileSync(join(f.runDirectory, 'evidence', result.evidence.log), 'utf8'));
});

test('REVIEW and DELIVER do not write check artifacts and evidence cannot be stored in the candidate', t => {
  const f = fixture(t);
  for (const stage of ['REVIEW', 'DELIVER'] as const) assert.throws(() => f.run({ context: { ...f.context, stage } }), /cannot write/);
  assert.equal(existsSync(join(f.runDirectory, 'evidence')), false);
  assert.throws(() => f.run({ context: { ...f.context, runDirectory: f.repository } }), /outside the candidate/);
});

test('check CLI fixes reserved command definitions and supports explicit targeted checks', t => {
  const f = fixture(t);
  const path = join(f.runDirectory, 'context.json');
  writeFileSync(path, JSON.stringify(f.context));
  assert.throws(() => checkDefinition('portable-suite', ['echo', 'fake-pass']), /Reserved/);
  assert.throws(() => checkDefinition('fx-suite', ['echo', 'fake-pass']), /Reserved/);
  if (process.platform !== 'win32') assert.deepEqual(checkDefinition('fx-suite').command, ['scripts/ci/run-fx-tests']);
  if (process.platform === 'darwin') assert.deepEqual(checkDefinition('fx-fallback-suite').command, ['scripts/ci/run-fx-tests', '--fallback']);
  else assert.throws(() => checkDefinition('fx-fallback-suite'), /macOS-only/);
  const portable = checkDefinition('portable-suite').command;
  assert.ok(portable.includes(process.platform === 'win32' ? 'mvnw.cmd' : './mvnw'), 'portable-suite must use the Maven Wrapper');
  assert.ok(!portable.includes('mvn') && !portable.includes('mvn.cmd'), 'portable-suite must not use a system Maven');
  assert.deepEqual(portable.slice(-3), ['--batch-mode', '--no-transfer-progress', 'test']);
  assert.throws(() => checkDefinition('../escape', ['echo']), /Invalid check/);
  assert.throws(() => checkDefinition('unknown'), /requires an executable/);
  const args = ['--context', path, '--check', 'cli-targeted', '--', process.execPath, 'check.cjs'];
  assert.equal(checkMain(args), 0);
  assert.equal(checkMain(args), 0);
  assert.equal(f.count(), 1);
  assert.throws(() => checkMain(['--context', path, '--check', 'portable-suite', '--timeout-seconds', '0']), /Timeout/);
});

test('environment records tool versions without publishing environment variable values', () => {
  const environment = checkEnvironment();
  assert.ok(environment.os);
  assert.ok(environment.arch);
  assert.match(environment.fingerprint, /^sha256:/);
  assert.ok(!JSON.stringify(environment).includes(process.env.PATH!));
});

test('reading or reusing evidence never executes candidate files', t => {
  const f = fixture(t);
  // Candidate wrappers that would leave a marker if the orchestrator ran them while reading evidence.
  const marker = join(f.root, 'executed');
  const script = `#!/bin/sh\necho executed >"${marker}"\necho "Apache Maven 9.9.9"\n`;
  writeFileSync(join(f.repository, 'mvnw'), script, { mode: 0o755 });
  writeFileSync(join(f.repository, 'mvnw.cmd'), `@echo executed>"${marker}"\r\n`);
  mkdirSync(join(f.repository, '.mvn', 'wrapper'), { recursive: true });
  writeFileSync(join(f.repository, '.mvn', 'wrapper', 'maven-wrapper.properties'),
    'distributionUrl=https://repo.maven.apache.org/maven2/org/apache/maven/apache-maven/3.9.16/apache-maven-3.9.16-bin.zip\n');
  const first = f.run();
  assert.equal(first.evidence.result, 'PASS');
  assert.equal(first.evidence.environment.maven, '3.9.16');
  rmSync(marker, { force: true }); // Only the check command itself may run candidate code.
  assert.equal(currentEvidence(f.runDirectory, f.computeCandidate(), f.repository).length, 1);
  assert.equal(f.run().cached, true);
  assert.equal(checkEnvironment(f.repository).fingerprint, checkEnvironment(f.repository).fingerprint);
  assert.equal(existsSync(marker), false, 'a candidate file ran while evidence was read');
});

test('real check CLI evidence passes through stage prompts and resumed VERIFY without another command execution', async t => {
  const f = fixture(t);
  const executor = join(f.root, 'executor.cjs');
  const actualCheck = fileURLToPath(new URL('./check.ts', import.meta.url));
  writeFileSync(executor, `const fs = require('node:fs');
const cp = require('node:child_process');
const input = fs.readFileSync(0, 'utf8');
const stage = input.match(/Execute only stage ([A-Z_]+)/)[1];
const args = process.argv.slice(2);
const output = args[args.indexOf('--output-last-message') + 1];
if (stage === 'IMPLEMENT' || stage === 'VERIFY') {
  const context = JSON.parse(input.match(/--context ("[^"\\n]+") --check/)[1]);
  const result = cp.spawnSync(process.execPath, [${JSON.stringify(actualCheck)}, '--context', context, '--check', 'workflow-targeted', '--', process.execPath, 'check.cjs'], { encoding: 'utf8' });
  if (result.status !== 0) throw new Error(result.stderr);
  if (stage === 'VERIFY' && !result.stdout.includes('CACHED PASS')) throw new Error('Missing cache hit');
}
if (stage === 'REVIEW' || stage === 'VERIFY') {
  if (!input.includes('PASS workflow-targeted')) throw new Error('Missing shared execution evidence');
}
const fence = String.fromCharCode(96).repeat(3);
let status = { IMPLEMENT: 'READY_FOR_REVIEW', REVIEW: 'CLEAN', VERIFY: 'INCOMPLETE', DELIVER: 'DELIVERED' }[stage];
if (stage === 'VERIFY' && fs.existsSync(${JSON.stringify(join(f.root, 'resume'))})) status = 'PASS';
let report = status;
if (status === 'CLEAN' || status === 'PASS') report += '\\n' + fence + 'delivery-handoff\\n{"checks":["Synthetic automated execution evidence assessed"],"limitations":[]}\\n' + fence;
fs.writeFileSync(output, report);
`);
  const options = { task: 'Synthetic task', baseRef: 'origin/main', prBase: 'main', baseRevision: f.context.baseRevision,
    validate: () => ({ status: 'PASS' as const, summary: '' }), beforeDelivery: () => {}, computeCandidate: f.computeCandidate,
    runStage: createCodexRunner({ repository: f.repository, runDirectory: f.runDirectory, command: [process.execPath, executor] }) };
  const paused = await runWorkflow(options);
  assert.equal(paused.status, 'INCOMPLETE', paused.reason);
  assert.ok(paused.checkpoint);
  writeFileSync(join(f.root, 'resume'), 'resume');
  const result = await runWorkflow({ ...options, checkpoint: paused.checkpoint });
  assert.equal(result.status, 'DELIVERED', result.reason);
  assert.equal(f.count(), 1);
  assert.equal(JSON.parse(readFileSync(join(f.runDirectory, 'evidence/checks.json'), 'utf8')).length, 1);
});

test('compact evidence prompts retain role boundaries and independent acceptance requirements', () => {
  const prompt = stagePrompt({ stage: 'VERIFY', task: 'Task', baseRef: 'origin/main', prBase: 'main', baseRevision: 'base',
    verificationRequired: true, repairRound: 0, maxRepairRounds: 3, handoffs: [], evidence: [], checkContext: '/synthetic/run/stage/check-context.json' }, '/synthetic/repository');
  assert.match(prompt, /No current automated execution evidence/);
  assert.match(prompt, /Do not rerun a valid PASS/);
  assert.match(prompt, /missing manual\/platform acceptance remains INCOMPLETE/);
  assert.match(prompt, /never write evidence JSON by hand/);
  const review = stagePrompt({ stage: 'REVIEW', task: 'Task', baseRef: 'origin/main', prBase: 'main', baseRevision: 'base',
    verificationRequired: true, repairRound: 0, maxRepairRounds: 3, handoffs: [], evidence: [], checkContext: '/synthetic/run/stage/check-context.json' }, '/synthetic/repository');
  assert.match(review, /REVIEW must not write/);
  assert.ok(!review.includes('Automated validation runner:'));
  assert.match(prompt, /list required acceptance checks/);
});

test('both implementation stages reject full suites and direct equivalents before execution', t => {
  const f = fixture(t);
  for (const stage of ['IMPLEMENT', 'IMPLEMENT_FIXES'] as const) {
    for (const definition of [checkDefinition('portable-suite'), checkDefinition('portable-clean'),
      ...[['./mvnw', 'test'], ['./mvnw', '-Dtest=*Test', 'test'], ['scripts/ci/run-fx-tests'],
        ['scripts/ci/run-fx-tests', '--fallback'], ['scripts/ci/run-fx-tests', '*FxTest']].map(args => checkDefinition('alias', args))]) {
      assert.throws(() => f.run({ context: { ...f.context, stage }, definition }), /require CLEAN/);
    }
  }
  assert.equal(existsSync(join(f.runDirectory, 'evidence')), false);
});

test('focused GPU profiles and builds without tests remain available before CLEAN', t => {
  const f = fixture(t);
  const wrapper = process.platform === 'win32' ? 'mvnw.cmd' : 'mvnw';
  writeFileSync(join(f.repository, wrapper), process.platform === 'win32' ? '@exit /b 0\r\n' : '#!/bin/sh\nexit 0\n', { mode: 0o755 });
  for (const stage of ['IMPLEMENT', 'IMPLEMENT_FIXES'] as const) {
    const context = { ...f.context, stage };
    for (const definition of [checkDefinition('gpu-smoke'), checkDefinition('fp32-native'),
      checkDefinition('compile-only', [...checkDefinition('portable-suite').command.slice(0, -1), 'verify', '-DskipTests'])]) {
      assert.equal(f.run({ context, definition, fresh: true }).evidence.result, 'PASS');
    }
    for (const flags of [['-DskipTests=false'], ['-DskipTests', '-DskipTests=false'], ['-Pgpu-diagnostics']]) {
      const definition = checkDefinition('still-full', ['./mvnw', ...flags, 'test']);
      assert.throws(() => f.run({ context, definition }), /require CLEAN/);
    }
  }
});

// Testcase excerpt from a minimal Surefire 3.5.5 / JUnit 6.1.3 run with a failed assumption.
const abortedPreference = `  <testcase name="explicitChoiceReplacesAFileThatCannotBeRead" classname="com.shangin.fractal.app.PreferencesStoreTest" time="0.0">
    <skipped type="org.opentest4j.TestAbortedException"><![CDATA[org.opentest4j.TestAbortedException: Assumption failed: Needs POSIX file permissions
\tat org.junit.jupiter.api.Assumptions.throwAssumptionFailed(Assumptions.java:340)
\tat org.junit.jupiter.api.Assumptions.assumeTrue(Assumptions.java:127)
\tat com.shangin.fractal.app.PreferencesStoreTest.explicitChoiceReplacesAFileThatCannotBeRead(PreferencesStoreTest.java:6)
]]></skipped>
  </testcase>`;

test('Windows portable keeps only fresh named Surefire assumptions through later report replacement', t => {
  const f = fixture(t);
  const dir = join(f.repository, 'target', 'surefire-reports');
  mkdirSync(dir, { recursive: true });
  const snapshot = captureWindowsAssumptions(f.repository);
  const cases = [
    ['app.PreferencesStoreTest', 'explicitChoiceReplacesAFileThatCannotBeRead', 'Needs POSIX file permissions'],
    ['render.PersistentFrameStoreTest', 'readOnlyStorageRestoresStoredFramesAndCalculatesNewOnes',
      'Directory write permissions need a POSIX file system'],
    ['render.PersistentRefinementStoreTest', 'anUnreadableStoredAntialiasingIsKeptInsteadOfReplacedWithoutSamples',
      'The file system must deny reading the stored AA'],
  ];
  const rows = cases.map(([type, method, reason], index) => {
    const name = 'com.shangin.fractal.' + type;
    const testcase = abortedPreference.replaceAll('com.shangin.fractal.app.PreferencesStoreTest', name)
      .replaceAll('explicitChoiceReplacesAFileThatCannotBeRead', method)
      .replace('Needs POSIX file permissions', reason);
    const xml = '<testsuite>\n' + testcase + '\n</testsuite>';
    writeFileSync(join(dir, 'TEST-' + name + '.xml'), index === 0 ? xml : xml.replaceAll('\n', '\r\n'));
    return 'Tests run: 7, Failures: 0, Errors: 0, Skipped: 1, Time elapsed: 0 s -- in ' + name;
  }).join('\r\n');
  const total = 'Tests run: 21, Failures: 0, Errors: 0, Skipped: 3';
  const log = rows + snapshot();
  const stale = captureWindowsAssumptions(f.repository);
  assert.equal(stale(), '');
  assert.ok(coverageGap('portable-clean', total, rows, 'win32'));
  rmSync(dir, { recursive: true });
  assert.equal(coverageGap('portable-clean', total, log, 'win32'), false);
  assert.ok(coverageGap('portable-clean', total, log.replace('POSIX file system', 'other'), 'win32'));
});

test('Windows skips require the exact first CDATA line of a JUnit assumption abort', t => {
  const f = fixture(t);
  const dir = join(f.repository, 'target', 'surefire-reports');
  mkdirSync(dir, { recursive: true });
  const file = join(dir, 'TEST-com.shangin.fractal.app.PreferencesStoreTest.xml');
  for (const xml of [
    abortedPreference.replace('Needs POSIX file permissions', 'Needs POSIX file permissions (different)'),
    abortedPreference.replace('<![CDATA[', '<![CDATA[another reason\r\n'),
    abortedPreference.replace('TestAbortedException', 'AssertionFailedError'),
    abortedPreference.replace('explicitChoiceReplacesAFileThatCannotBeRead', 'otherTest'),
    abortedPreference.replace('app.PreferencesStoreTest', 'app.OtherTest'),
  ]) {
    const snapshot = captureWindowsAssumptions(f.repository);
    writeFileSync(file, xml);
    assert.equal(snapshot(), '');
    rmSync(file);
  }
});

// Stands in for the Maven Wrapper: counts its runs in ignored output and exits as told.
function fakeMaven(f: ReturnType<typeof fixture>) {
  writeFileSync(join(f.repository, 'mvnw'), `#!/bin/sh
echo run >>ignored/maven
echo "Tests run: 4, Failures: 0, Errors: 0, Skipped: 0"
if [ -e ignored/exit ]; then echo "[ERROR] SyntheticTest.fails"; exit "$(cat ignored/exit)"; fi
`, { mode: 0o755 });
  f.git('add', '--all');
  f.git('commit', '-m', 'Synthetic Maven Wrapper');
  const log = join(f.repository, 'ignored/maven');
  return () => existsSync(log) ? readFileSync(log, 'utf8').trim().split('\n').length : 0;
}

test('only Maven tests and the JavaFX wrapper are independent of Markdown', () => {
  const accepts = (...command: string[]) => readsNoMarkdown({ checkId: 'synthetic', command, reusable: true });
  assert.ok(accepts('./mvnw', '--batch-mode', '--no-transfer-progress', '-Dtest=SceneTest', 'test'));
  assert.ok(accepts('./mvnw', '-Pgpu-smoke', 'clean', 'test'));
  assert.ok(accepts('C:\\Windows\\System32\\cmd.exe', '/d', '/c', 'mvnw.cmd', '--batch-mode', 'test'));
  assert.ok(accepts('scripts/ci/run-fx-tests', 'MainMenuBarFxTest'));
  for (const command of [['./mvnw', 'verify'], ['./mvnw', 'exec:java', 'test'], ['./mvnw', '-f', 'other.xml', 'test'], ['./mvnw', 'compile'],
    ['sh', './mvnw', 'test'], ['python3', '-m', 'unittest'], ['git', 'diff', '--check']]) {
    assert.ok(!accepts(...command), command.join(' '));
  }
  for (const id of ['portable-suite', 'portable-clean', 'gpu-smoke', 'fp32-native']) assert.ok(readsNoMarkdown(checkDefinition(id)), id);
  for (const id of ['orchestrator-tests', 'publication-tests', 'quality-tests', 'git-diff-check', 'gpu-diagnostics']) {
    assert.ok(!readsNoMarkdown(checkDefinition(id)), id);
  }
});

test('Maven evidence survives Markdown and base changes but no other edit', { skip: process.platform === 'win32' && 'Executable fixture uses a POSIX shebang' }, t => {
  const f = fixture(t);
  const runs = fakeMaven(f);
  const definition = checkDefinition('synthetic-maven', ['./mvnw', '-Dtest=SyntheticTest', 'test']);
  const exact = checkDefinition('synthetic-exact', [process.execPath, 'check.cjs']);
  const maven = (stage: CheckContext['stage'] = 'IMPLEMENT_FIXES') => f.run({ definition, context: { ...f.context, stage } });
  assert.equal(maven().cached, false);
  f.run({ definition: exact });

  writeFileSync(join(f.repository, 'NOTES.md'), 'A documentation repair\n');
  assert.equal(maven().cached, true);
  assert.equal(f.run({ definition: exact }).cached, false, 'other checks may read documentation');
  assert.deepEqual(currentEvidence(f.runDirectory, f.computeCandidate(), f.repository).map(entry => entry.checkId).sort(), ['synthetic-exact', 'synthetic-maven']);
  f.git('add', '--all');
  f.git('commit', '-m', 'Synthetic documentation');
  const moved = computeCandidateIdentity(f.repository, 'HEAD');
  assert.equal(f.run({ definition, computeCandidate: () => moved }).cached, true, 'the base is no input of a test run');
  assert.equal(runs(), 1);

  const source = join(f.repository, 'Source.java');
  const edits: [string, () => void][] = [
    ['added file', () => writeFileSync(source, 'class Source {}\n')],
    ['changed content', () => writeFileSync(source, 'class Source { }\n')],
    ['changed mode', () => chmodSync(source, 0o755)],
    ['data file', () => writeFileSync(join(f.repository, 'fixture.csv'), '1\n')],
    ['deleted tracked file', () => rmSync(join(f.repository, 'check.cjs'))],
  ];
  for (const [index, [name, edit]] of edits.entries()) {
    edit();
    assert.equal(currentEvidence(f.runDirectory, f.computeCandidate(), f.repository).length, 0, name);
    assert.equal(maven().cached, false, name);
    assert.equal(runs(), index + 2, name);
  }
  const before = computeApplicationInputs(f.repository);
  writeFileSync(join(f.repository, 'ignored/output'), 'Build output\n');
  assert.equal(computeApplicationInputs(f.repository), before);

  writeFileSync(join(f.repository, 'ignored/exit'), '1');
  assert.equal(f.run({ definition, fresh: true }).evidence.result, 'FAIL');
  writeFileSync(join(f.repository, 'NOTES.md'), 'Another edit\n');
  assert.equal(currentEvidence(f.runDirectory, f.computeCandidate(), f.repository)[0].result, 'FAIL', 'a later failure still counts after a documentation edit');
  assert.equal(maven().cached, false);
});

test('Markdown edits during a Maven run keep its result while source edits do not', { skip: process.platform === 'win32' && 'Executable fixture uses a POSIX shebang' }, t => {
  const f = fixture(t);
  for (const [file, result] of [['during.md', 'PASS'], ['During.java', 'INCOMPLETE']]) {
    writeFileSync(join(f.repository, 'mvnw'), `#!/bin/sh\necho edited >>${file}\necho "Tests run: 1, Failures: 0, Errors: 0, Skipped: 0"\n`, { mode: 0o755 });
    assert.equal(f.run({ definition: checkDefinition('synthetic-maven', ['./mvnw', 'test', '-Dtest=A']) }).evidence.result, result, file);
  }
});

test('sessions without the orchestrator share results in the Git directory', { skip: process.platform === 'win32' && 'Executable fixture uses a POSIX shebang' }, t => {
  const f = fixture(t);
  const runs = fakeMaven(f);
  const runner = fileURLToPath(new URL('./check.ts', import.meta.url));
  const check = (...args: string[]) => spawnSync(process.execPath, [runner, '--base', 'HEAD', ...args], { cwd: join(f.repository, 'ignored'), encoding: 'utf8' });
  const candidate = f.computeCandidate();
  mkdirSync(join(f.repository, 'src'));
  writeFileSync(join(f.repository, 'src/Source.java'), 'class Source {}\n');

  const missing = check('--status');
  assert.equal(missing.status, 1);
  assert.match(missing.stdout, /MISSING portable-suite: no recorded result/);
  assert.equal(existsSync(join(f.repository, '.git/fractallens-checks')), false, '--status must not write');

  const focused = ['--', './mvnw', '-Dtest=SyntheticTest', 'test'];
  assert.match(check(...focused).stdout, /^PASS focused\nTests run: 4/m);
  assert.match(check(...focused).stdout, /^CACHED PASS focused\n/m);
  assert.equal(runs(), 1);
  const suite = check('--check', 'portable-suite');
  assert.equal(suite.status, 0, suite.stderr);
  assert.match(check('--status').stdout, /PASS portable-suite \| Tests run: 4/);
  writeFileSync(join(f.repository, 'REVIEW.md'), 'A documentation repair\n');
  assert.match(check('--check', 'portable-suite').stdout, /^CACHED PASS portable-suite/m);
  assert.equal(runs(), 2);
  // Checked by BuildInputsTest, so it must run again.
  writeFileSync(join(f.repository, 'src/NOTES.md'), 'Markdown in the build input\n');
  assert.match(check('--status').stdout, /MISSING portable-suite: build or test inputs changed/);
  rmSync(join(f.repository, 'src/NOTES.md'));
  assert.match(check('--no-reuse', '--check', 'portable-suite').stdout, /^PASS portable-suite/m);
  const unrepeatable = check('--status');
  assert.equal(unrepeatable.status, 1);
  assert.match(unrepeatable.stdout, /NOT REUSABLE portable-suite/);
  writeFileSync(join(f.repository, 'src/Source.java'), 'class Source { int changed; }\n');
  assert.match(check('--status').stdout, /MISSING portable-suite: build or test inputs changed since the PASS of /);
  rmSync(join(f.repository, 'REVIEW.md'));
  rmSync(join(f.repository, 'src'), { recursive: true });
  assert.deepEqual(f.computeCandidate(), candidate, 'the store is no part of the candidate');

  writeFileSync(join(f.repository, 'ignored/exit'), '4');
  const failed = check('--fresh', ...focused);
  assert.equal(failed.status, 4, 'the exit code of the command must survive');
  assert.match(failed.stdout, /^FAIL focused[\s\S]*\[ERROR\] SyntheticTest\.fails/m);
  assert.equal(check('--status', '--check', 'portable-suite').status, 1);
  assert.equal(check('--base', 'missing', '--status').status, 1);
});

test('the shared store recovers from an interrupted session but never from a running one', { skip: process.platform === 'win32' && 'Executable fixture uses a POSIX shebang' }, t => {
  const f = fixture(t);
  const runs = fakeMaven(f);
  const lock = join(f.runDirectory, 'evidence/active.lock');
  const checkDirectory = join(f.runDirectory, 'evidence/check-interrupted');
  const run = () => f.run({ context: { ...f.context, stage: 'STANDALONE' }, definition: checkDefinition('synthetic-maven', ['./mvnw', 'test']) });
  const gone = spawnSync(process.execPath, ['--version']).pid;
  mkdirSync(checkDirectory, { recursive: true });
  const abandon = (owner?: number, supervisor?: number) => {
    rmSync(lock, { recursive: true, force: true });
    mkdirSync(lock);
    if (owner !== undefined) writeFileSync(join(lock, 'owner.json'), JSON.stringify({ pid: owner, checkDirectory }));
    if (supervisor !== undefined) writeFileSync(join(checkDirectory, 'supervisor.pid'), String(supervisor));
  };
  abandon(process.pid, gone);
  assert.throws(run, /Another check is running/);
  abandon(gone, process.pid);
  assert.throws(run, /Another check is running/, 'the command may outlive the session that started it');
  abandon();
  assert.throws(run, /Another check is running/);
  assert.equal(runs(), 0);
  const current = (recoverable: boolean) => currentEvidence(f.runDirectory, f.computeCandidate(), f.repository, recoverable);
  assert.throws(() => current(true), /still active/);
  abandon(gone, gone);
  assert.throws(() => current(false), /still active/, 'an orchestrated run stops at any lock');
  assert.deepEqual(current(true), []);
  assert.equal(existsSync(lock), true, 'readers must not remove the lock');
  const takeover = `${lock}.takeover`;
  mkdirSync(takeover);
  assert.throws(run, /Another check is running.*takeover/, 'only one caller may take a lock over');
  assert.equal(existsSync(lock), true);
  rmSync(takeover, { recursive: true });
  assert.equal(run().evidence.result, 'PASS');
  assert.equal(existsSync(lock) || existsSync(takeover), false);
});

test('simultaneous callers never run checks side by side after an interrupted session', { skip: process.platform === 'win32' && 'Executable fixture uses a POSIX shebang' }, async t => {
  const f = fixture(t);
  // mkdir fails if another command is still running.
  writeFileSync(join(f.repository, 'mvnw'), '#!/bin/sh\nmkdir ignored/running || { echo >>ignored/overlap; exit 9; }\nsleep 0.2\nrmdir ignored/running\necho "Tests run: 1, Failures: 0, Errors: 0, Skipped: 0"\n', { mode: 0o755 });
  const evidence = join(f.repository, '.git/fractallens-checks/evidence');
  const checkDirectory = join(evidence, 'check-interrupted');
  const gone = spawnSync(process.execPath, ['--version']).pid;
  mkdirSync(checkDirectory, { recursive: true });
  writeFileSync(join(checkDirectory, 'supervisor.pid'), String(gone));
  const runner = fileURLToPath(new URL('./check.ts', import.meta.url));
  for (let round = 0; round < 5; round++) {
    mkdirSync(join(evidence, 'active.lock'));
    writeFileSync(join(evidence, 'active.lock/owner.json'), JSON.stringify({ pid: gone, checkDirectory }));
    const outcomes = await Promise.all(Array.from({ length: 6 }, () => new Promise<string>(done => {
      const child = spawn(process.execPath, [runner, '--base', 'HEAD', '--fresh', '--', './mvnw', 'test'], { cwd: f.repository });
      let output = '';
      child.stdout.on('data', chunk => { output += chunk; });
      child.stderr.on('data', chunk => { output += chunk; });
      child.on('close', () => done(output));
    })));
    assert.ok(outcomes.some(output => /^PASS focused$/m.test(output)), outcomes.join('\n'));
    for (const output of outcomes) assert.match(output, /^PASS focused$|Another check is running/m);
    assert.equal(existsSync(join(evidence, 'active.lock')), false);
  }
  assert.equal(existsSync(join(f.repository, 'ignored/overlap')), false);
});

test('coverage runs are recorded but never replaced by an earlier result', () => {
  const reusable = (...args: string[]) => checkDefinition('coverage', ['./mvnw', ...args, 'test']).reusable;
  for (const args of [['-Dfractal.coverage=true'], ['-Dfractal.coverage'], ['-D', 'fractal.coverage=true'], ['--define=fractal.coverage=true'],
    ['-Pcoverage'], ['-Pgpu-smoke,coverage'], ['-P', '+coverage,gpu-smoke'], ['-P?coverage'], ['--activate-profiles', 'coverage'], ['--activate-profiles=coverage']]) {
    assert.equal(reusable(...args), false, args.join(' '));
  }
  for (const args of [['-Dfractal.coverage=false'], ['-P!coverage'], ['-P-coverage'], ['-Pgpu-smoke'], ['-Pcoverage-report']]) {
    assert.equal(reusable(...args), true, args.join(' '));
  }
});

test('the shared store keeps a bounded number of results', { skip: process.platform === 'win32' && 'Executable fixture uses a POSIX shebang' }, t => {
  const f = fixture(t);
  fakeMaven(f);
  const context: CheckContext = { ...f.context, stage: 'STANDALONE' };
  const definition = checkDefinition('synthetic-maven', ['./mvnw', 'test']);
  const first = f.run({ context, definition }).evidence;
  const registry = join(f.runDirectory, 'evidence/checks.json');
  writeFileSync(registry, JSON.stringify([first, ...Array(99).fill({ ...first, log: 'check-other/output.log' })]));
  const latest = f.run({ context, definition, fresh: true }).evidence;
  const entries = JSON.parse(readFileSync(registry, 'utf8'));
  assert.equal(entries.length, 100);
  assert.equal(entries.at(-1).log, latest.log);
  assert.equal(existsSync(join(f.runDirectory, 'evidence', first.log)), false);
  assert.equal(existsSync(join(f.runDirectory, 'evidence', latest.log)), true);
});
