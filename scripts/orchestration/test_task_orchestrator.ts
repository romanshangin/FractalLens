import assert from 'node:assert/strict';
import { spawnSync } from 'node:child_process';
import { chmodSync, existsSync, mkdirSync, mkdtempSync, readFileSync, readdirSync, realpathSync, renameSync, rmSync, symlinkSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { delimiter, dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import test, { type TestContext } from 'node:test';
import { CLAUDE_MODELS, computeCandidateIdentity, createClaudeRunner, createCodexRunner, fxSuiteSupported, main, requiredChecks, validationGate, coverageGap, gpuUnavailable, parseStatus, prepareBase, ROLES, runWorkflow, stagePrompt, stageSummary } from './task-orchestrator.ts';
import type { Request, Stage } from './task-orchestrator.ts';

const validate = () => ({ status: 'PASS' as const, summary: '' });
const BASE = { validate, baseRef: 'origin/main', prBase: 'main', baseRevision: 'synthetic-base', beforeDelivery: () => {} };
const CANDIDATE = { baseRevision: 'synthetic-base', mergeBase: 'synthetic-merge-base', contentId: 'synthetic-content' };

function gitFixture(t: TestContext, withUnrelatedTrackedFile = false) {
  const root = mkdtempSync(join(tmpdir(), 'fractallens-identity-test-'));
  t.after(() => rmSync(root, { recursive: true, force: true }));
  const repository = join(root, 'repository');
  const hooks = join(root, 'empty-hooks');
  mkdirSync(repository);
  mkdirSync(hooks);
  const git = (...args: string[]) => {
    const result = spawnSync('git', ['-c', `core.hooksPath=${hooks}`, '-c', 'commit.gpgsign=false', ...args], { cwd: repository, encoding: 'utf8' });
    assert.equal(result.status, 0, result.stderr);
    return result.stdout.trim();
  };
  git('init', '-b', 'main');
  git('config', 'user.name', 'Synthetic Author');
  git('config', 'user.email', 'noreply@example.org');
  writeFileSync(join(repository, 'tracked.txt'), 'Initial content\n');
  if (withUnrelatedTrackedFile) writeFileSync(join(repository, 'unrelated.txt'), 'Unchanged baseline content\n');
  writeFileSync(join(repository, '.gitignore'), 'ignored/\n');
  git('add', '--all');
  git('commit', '-m', 'Synthetic base');
  git('switch', '-c', 'chore/synthetic-task');
  return { repository, git, identity: () => computeCandidateIdentity(repository, 'main') };
}

test('identity covers tracked, untracked and deleted content and survives staging/commit', t => {
  const fixture = gitFixture(t);
  const { repository, git, identity } = fixture;
  const index = readFileSync(join(repository, '.git/index'));
  const initial = identity();
  assert.deepEqual(identity(), initial);
  assert.deepEqual(readFileSync(join(repository, '.git/index')), index);
  writeFileSync(join(repository, 'tracked.txt'), 'Changed content\n');
  const changed = identity();
  assert.notEqual(changed.contentId, initial.contentId);
  writeFileSync(join(repository, 'untracked file\nwith newline.txt'), 'Untracked content');
  const untracked = identity();
  assert.notEqual(untracked.contentId, changed.contentId);
  git('add', '--all');
  assert.deepEqual(identity(), untracked);
  git('commit', '-m', 'Synthetic candidate');
  assert.deepEqual(identity(), untracked);
  rmSync(join(repository, 'tracked.txt'));
  assert.notEqual(identity().contentId, untracked.contentId);
});

test('identity is independent of unchanged tracked files outside the candidate diff', t => {
  const withoutExtraFile = gitFixture(t);
  const withExtraFile = gitFixture(t, true);
  for (const fixture of [withoutExtraFile, withExtraFile]) {
    writeFileSync(join(fixture.repository, 'tracked.txt'), 'Candidate change\n');
  }
  assert.equal(withoutExtraFile.identity().contentId, withExtraFile.identity().contentId);
});

test('staging and committing a rename preserve candidate identity', t => {
  const { repository, git, identity } = gitFixture(t);
  git('config', 'diff.renames', 'true');
  renameSync(join(repository, 'tracked.txt'), join(repository, 'renamed.txt'));
  const renamed = identity();
  git('add', '--all');
  assert.deepEqual(identity(), renamed);
  git('commit', '-m', 'Synthetic rename');
  assert.deepEqual(identity(), renamed);
});

test('restoring and staging the source of a rename change candidate identity', t => {
  const { repository, git, identity } = gitFixture(t);
  git('config', 'diff.renames', 'true');
  const source = join(repository, 'tracked.txt');
  const original = readFileSync(source);
  renameSync(source, join(repository, 'renamed.txt'));
  git('add', '--all');
  const renamed = identity();
  writeFileSync(source, original);
  git('add', 'tracked.txt');
  assert.notEqual(identity().contentId, renamed.contentId);
});

test('ignored build output does not affect identity; base advancement does', t => {
  const { repository, git, identity } = gitFixture(t);
  const before = identity();
  mkdirSync(join(repository, 'ignored'));
  writeFileSync(join(repository, 'ignored/output.txt'), 'Generated output');
  assert.deepEqual(identity(), before);
  git('switch', 'main');
  git('commit', '--allow-empty', '-m', 'Synthetic base advance');
  git('switch', 'chore/synthetic-task');
  const after = identity();
  assert.notEqual(after.baseRevision, before.baseRevision);
  assert.equal(after.contentId, before.contentId);
});

test('file modes and symlink targets are part of the canonical candidate', t => {
  if (process.platform === 'win32') { t.skip('Requires POSIX executable modes and symlinks'); return; }
  const { repository, git, identity } = gitFixture(t);
  git('config', 'core.filemode', 'true');
  git('config', 'core.symlinks', 'true');
  const before = identity();
  chmodSync(join(repository, 'tracked.txt'), 0o755);
  assert.notEqual(identity().contentId, before.contentId);
  const link = join(repository, 'link.txt');
  symlinkSync('tracked.txt', link);
  const linked = identity();
  git('add', '--all');
  assert.deepEqual(identity(), linked);
  rmSync(link);
  writeFileSync(link, 'tracked.txt');
  assert.notEqual(identity().contentId, linked.contentId);
});

test('unavailable base and unsupported submodule candidates fail closed', t => {
  const { repository, git, identity } = gitFixture(t);
  assert.throws(() => computeCandidateIdentity(repository, 'missing-base'));
  writeFileSync(join(repository, 'tracked.txt'), 'Candidate change\n');
  git('update-index', '--assume-unchanged', 'tracked.txt');
  assert.throws(identity, /Assume-unchanged/);
  git('update-index', '--no-assume-unchanged', 'tracked.txt');
  git('update-index', '--add', '--cacheinfo', `160000,${git('rev-parse', 'HEAD')},nested`);
  assert.throws(identity, /submodules/);
});
function withEvidence(report: string): string {
  return [report, '```delivery-handoff', JSON.stringify({ checks: ['Synthetic check passed'], limitations: [] }), '```'].join('\n');
}

function scripted(reports: string[], options: { verificationRequired?: boolean; maxRepairRounds?: number } = {}) {
  // Successful synthetic fixtures carry the compact publication contract.
  const fixtures = reports.map(report => ['CLEAN', 'PASS'].includes(report.split('\n', 1)[0]) ? withEvidence(report) : report);
  const requests: Request[] = [];
  const result = runWorkflow({ ...BASE, computeCandidate: () => CANDIDATE, task: 'Synthetic task', ...options, runStage: async request => {
    requests.push(request);
    assert.ok(fixtures.length, 'Unexpected extra stage invocation');
    return fixtures.shift()!;
  } });
  return { requests, result };
}

test('default path publishes once after CLEAN and PASS, with sequential role handoffs', async () => {
  const run = scripted(['READY_FOR_REVIEW\nImplemented', 'CLEAN\nReviewed', 'PASS\nVerified', 'DELIVERED\nPR and CI state']);
  assert.equal((await run.result).status, 'DELIVERED');
  assert.deepEqual(run.requests.map(r => r.stage), ['IMPLEMENT', 'REVIEW', 'VERIFY', 'DELIVER']);
  assert.deepEqual(run.requests.at(-1)!.handoffs.map(h => h.status), ['CLEAN', 'PASS']);
  assert.ok(run.requests.every(r => r.verificationRequired));
});

test('explicit policy skips VER while retaining CLEAN review', async () => {
  const run = scripted(['READY_FOR_REVIEW', 'CLEAN', 'DELIVERED'], { verificationRequired: false });
  assert.equal((await run.result).status, 'DELIVERED');
  assert.deepEqual(run.requests.map(r => r.stage), ['IMPLEMENT', 'REVIEW', 'DELIVER']);
  assert.ok(run.requests.every(r => !r.verificationRequired));
  assert.deepEqual(run.requests.at(-1)!.handoffs.map(h => h.status), ['CLEAN']);
});

test('review findings trigger fixes and a fresh review before VER', async () => {
  const run = scripted(['READY_FOR_REVIEW', 'FINDINGS\nFix cancellation', 'READY_FOR_REVIEW\nFixed', 'CLEAN', 'PASS', 'DELIVERED']);
  const result = await run.result;
  assert.equal(result.status, 'DELIVERED');
  assert.equal(result.repairRounds, 1);
  assert.deepEqual(run.requests.map(r => r.stage), ['IMPLEMENT', 'REVIEW', 'IMPLEMENT_FIXES', 'REVIEW', 'VERIFY', 'DELIVER']);
  assert.match(run.requests[2].handoffs.at(-1)!.report, /Fix cancellation/);
  assert.deepEqual(run.requests[2].handoffs.map(h => h.status), ['FINDINGS']);
  assert.deepEqual(run.requests[3].handoffs.map(h => h.report), ['READY_FOR_REVIEW\nFixed', 'FINDINGS\nFix cancellation']);
});

test('VER failure triggers DEV, REV and VER again, discarding stale handoffs', async () => {
  const run = scripted(['READY_FOR_REVIEW', 'CLEAN\nOld', 'FAIL\nIncorrect pixels', 'READY_FOR_REVIEW', 'CLEAN\nNew', 'PASS', 'DELIVERED']);
  assert.equal((await run.result).status, 'DELIVERED');
  assert.deepEqual(run.requests.map(r => r.stage), ['IMPLEMENT', 'REVIEW', 'VERIFY', 'IMPLEMENT_FIXES', 'REVIEW', 'VERIFY', 'DELIVER']);
  assert.match(run.requests[3].handoffs.at(-1)!.report, /Incorrect pixels/);
  assert.deepEqual(run.requests[3].handoffs.map(h => h.status), ['FAIL']);
  assert.deepEqual(run.requests[4].handoffs.map(h => h.status), ['READY_FOR_REVIEW', 'CLEAN', 'FAIL']);
  assert.match(run.requests[4].handoffs[1].report, /CLEAN\nOld/);
  assert.match(run.requests[4].handoffs[2].report, /Incorrect pixels/);
  assert.ok(!run.requests[5].handoffs.some(h => h.status === 'FAIL'));
  assert.deepEqual(run.requests.at(-1)!.handoffs[0].candidate, CANDIDATE);
});

test('fourth review finding stops after exactly three repair rounds', async () => {
  const run = scripted(Array.from({ length: 4 }, () => ['READY_FOR_REVIEW', 'FINDINGS']).flat());
  const result = await run.result;
  assert.equal(result.status, 'BLOCKED');
  assert.equal(result.reason, 'Review repair limit exceeded');
  assert.equal(result.repairRounds, 3);
  assert.equal(run.requests.filter(r => r.stage === 'IMPLEMENT_FIXES').length, 3);
});

test('review and VER repairs share one limit', async () => {
  const run = scripted(['READY_FOR_REVIEW', 'FINDINGS', 'READY_FOR_REVIEW', 'CLEAN', 'FAIL'], { maxRepairRounds: 1 });
  const result = await run.result;
  assert.equal(result.status, 'BLOCKED');
  assert.equal(result.reason, 'Verification repair limit exceeded');
  assert.equal(result.repairRounds, 1);
  assert.equal(run.requests.length, 5);
  assert.ok(run.requests.every(request => request.maxRepairRounds === 1));
});

test('re-review preserves the latest findings without accumulating older rounds', async () => {
  const run = scripted(['READY_FOR_REVIEW', 'FINDINGS\nFirst findings', 'READY_FOR_REVIEW\nFix one',
    'FINDINGS\nRemaining finding', 'READY_FOR_REVIEW\nFix two', 'CLEAN', 'PASS', 'DELIVERED']);
  assert.equal((await run.result).status, 'DELIVERED');
  assert.deepEqual(run.requests[5].handoffs.map(h => h.report), ['READY_FOR_REVIEW\nFix two', 'FINDINGS\nRemaining finding']);
  assert.deepEqual(run.requests[4].handoffs.map(h => h.report), ['FINDINGS\nRemaining finding']);
});

test('delivery receives compact provenance and results without DEV or full REV/VER text', async () => {
  const run = scripted(['READY_FOR_REVIEW\nDeveloper detail marker', 'CLEAN\nReviewer detail marker',
    'PASS\nVerifier detail marker', 'DELIVERED']);
  assert.equal((await run.result).status, 'DELIVERED');
  const request = run.requests.at(-1)!;
  assert.deepEqual(request.handoffs.map(h => h.status), ['CLEAN', 'PASS']);
  assert.ok(request.handoffs.every(h => JSON.parse(h.report).checks[0] === 'Synthetic check passed'));
  assert.ok(request.handoffs.every(h => JSON.stringify(h.candidate) === JSON.stringify(CANDIDATE)));
  assert.doesNotMatch(stagePrompt(request, '/project'), /Developer detail marker|Reviewer detail marker|Verifier detail marker/);
});

test('missing, malformed, ambiguous or oversized compact evidence stops before publication', async () => {
  const valid = withEvidence('CLEAN');
  const invalid = [
    'CLEAN\nNo compact evidence',
    'CLEAN\n```delivery-handoff\ninvalid JSON\n```',
    'CLEAN\n```delivery-handoff\n{"candidate":{}}\n```',
    valid + '\n' + valid,
    'CLEAN\n```delivery-handoff\n' + ' '.repeat(6001) + '\n```',
    'CLEAN\n```delivery-handoff\n' + JSON.stringify({ candidate: CANDIDATE, checks: ['x'.repeat(513)], limitations: [] }) + '\n```',
  ];
  for (const review of invalid) {
    const reports = ['READY_FOR_REVIEW', review, withEvidence('PASS')];
    const stages: Stage[] = [];
    const result = await runWorkflow({ ...BASE, computeCandidate: () => CANDIDATE, task: 'Synthetic', runStage: async request => {
      stages.push(request.stage);
      return reports.shift()!;
    } });
    assert.equal(result.status, 'INCOMPLETE');
    assert.deepEqual(stages, ['IMPLEMENT', 'REVIEW']);
  }
});

test('a passing VERIFY handoff fenced as json stops before publication and names the expected fence', async () => {
  // Regression: a verifier labelled its compact evidence ```json instead of ```delivery-handoff.
  const jsonFenced = ['PASS', '```json', JSON.stringify({ checks: ['Synthetic check passed'], limitations: [] }), '```'].join('\n');
  const reports = ['READY_FOR_REVIEW', withEvidence('CLEAN'), jsonFenced];
  const stages: Stage[] = [];
  const result = await runWorkflow({ ...BASE, computeCandidate: () => CANDIDATE, task: 'Synthetic', verificationRequired: true,
    runStage: async request => { stages.push(request.stage); return reports.shift()!; } });
  assert.equal(result.status, 'INCOMPLETE');
  assert.match(result.reason, /expected exactly one ```delivery-handoff fenced block/);
  assert.deepEqual(stages, ['IMPLEMENT', 'REVIEW', 'VERIFY']);
});

test('model-supplied provenance is rejected instead of trusted', async () => {
  const forged = ['CLEAN', '```delivery-handoff', JSON.stringify({ candidate: CANDIDATE, checks: ['Synthetic'], limitations: [] }), '```'].join('\n');
  let calls = 0;
  const reports = ['READY_FOR_REVIEW', forged];
  const result = await runWorkflow({ ...BASE, computeCandidate: () => CANDIDATE, task: 'Synthetic', runStage: async () => { calls++; return reports.shift()!; } });
  assert.equal(result.status, 'INCOMPLETE');
  assert.equal(calls, 2);
});

test('repository identity changes before or during independent stages stop the workflow', async () => {
  for (const key of ['baseRevision', 'mergeBase', 'contentId']) {
    for (let changeAt = 2; changeAt <= 9; changeAt++) {
      let computations = 0;
      const reports = ['READY_FOR_REVIEW', withEvidence('CLEAN'), withEvidence('PASS'), 'DELIVERED'];
      const stages: Stage[] = [];
      const result = await runWorkflow({ ...BASE, task: 'Synthetic',
        computeCandidate: () => ++computations >= changeAt ? { ...CANDIDATE, [key]: 'changed' } : CANDIDATE,
        runStage: async request => { stages.push(request.stage); return reports.shift()!; },
      });
      assert.equal(result.status, 'INCOMPLETE');
      assert.match(result.reason, /Candidate changed/);
      assert.equal(stages.length, [0, 0, 1, 2, 2, 2, 3, 3, 3, 4][changeAt]);
    }
  }
});

for (const scenario of [
  { reports: ['BLOCKED'], status: 'BLOCKED' },
  { reports: ['READY_FOR_REVIEW', 'FINDINGS', 'BLOCKED'], status: 'BLOCKED' },
  { reports: ['READY_FOR_REVIEW', 'INCOMPLETE'], status: 'INCOMPLETE' },
  { reports: ['READY_FOR_REVIEW', 'CLEAN', 'INCOMPLETE'], status: 'INCOMPLETE' },
  { reports: ['READY_FOR_REVIEW', 'CLEAN', 'PASS', 'BLOCKED'], status: 'BLOCKED' },
  { reports: ['READY_FOR_REVIEW', 'CLEAN', 'PASS', 'INCOMPLETE'], status: 'INCOMPLETE' },
]) {
  test(`terminal ${scenario.status} at stage ${scenario.reports.length} does not launch another role`, async () => {
    const expectedCalls = scenario.reports.length;
    const run = scripted([...scenario.reports]);
    assert.equal((await run.result).status, scenario.status);
    assert.equal(run.requests.length, expectedCalls);
  });
}

test('unknown, decorated, later-line and wrong-role statuses do not advance', async () => {
  for (const report of ['', 'Done\nREADY_FOR_REVIEW', '**READY_FOR_REVIEW**', 'CLEAN', 'READY_FOR_REVIEW with caveats']) {
    const run = scripted([report]);
    assert.equal((await run.result).status, 'INCOMPLETE');
    assert.equal(run.requests.length, 1);
  }
  assert.equal(parseStatus('REVIEW', '\nCLEAN\r\nNo findings'), 'CLEAN');
  assert.equal(parseStatus('REVIEW', 'CLEAN  \t\nNo findings'), 'CLEAN');
  assert.throws(() => parseStatus('REVIEW', ' CLEAN.\nNo findings'), /no valid first-line status/);
});

test('executor rejection stops without trying to repair or deliver', async () => {
  let calls = 0;
  const result = await runWorkflow({ ...BASE, computeCandidate: () => CANDIDATE, task: 'Synthetic task', runStage: async () => { calls++; throw new Error('Unavailable'); } });
  assert.equal(result.status, 'INCOMPLETE');
  assert.equal(calls, 1);
});

test('invalid budgets and empty task fail before invoking an executor', async () => {
  for (const maxRepairRounds of [-1, 4, 0.5, NaN]) {
    await assert.rejects(runWorkflow({ ...BASE, computeCandidate: () => CANDIDATE, task: 'Synthetic', maxRepairRounds, runStage: async () => assert.fail('Must not launch') }));
  }
  await assert.rejects(runWorkflow({ ...BASE, computeCandidate: () => CANDIDATE, task: ' ', runStage: async () => assert.fail('Must not launch') }));
  const run = scripted(['READY_FOR_REVIEW', 'FINDINGS'], { maxRepairRounds: 0 });
  assert.equal((await run.result).repairRounds, 0);
});

test('stage prompts explicitly bind skills, skip policy and role boundaries', () => {
  for (const stage of Object.keys(ROLES) as Stage[]) {
    const prompt = stagePrompt({ ...BASE, stage, task: 'Synthetic task', verificationRequired: false, repairRound: 1, maxRepairRounds: 1, handoffs: [] }, '/project');
    assert.ok(prompt.includes(`Use $${ROLES[stage].skill} at`));
    assert.match(prompt, /verificationRequired=false/);
    assert.match(prompt, /Intended pull-request base ref: origin\/main/);
    assert.match(prompt, /Intended pull-request base branch: main/);
    assert.match(prompt, /Frozen comparison base revision: synthetic-base/);
    assert.match(prompt, /Do not invoke other workflow skills, spawn subagents/);
    assert.match(prompt, /Repair round: 1 of at most 1/);
  }
});

function withSummary(report: string, summary: object): string {
  return [report, '```stage-summary', JSON.stringify(summary), '```'].join('\n');
}

test('stage prompts request a stage-specific console summary block', () => {
  const expected: Record<Stage, RegExp> = {
    IMPLEMENT: /"implemented":\["<what was implemented and how>"\]/,
    IMPLEMENT_FIXES: /"implemented":\["<what was fixed and how>"\]/,
    REVIEW: /"kind":"Critical\|Major\|Minor"/,
    VERIFY: /"kind":"failure\|unverified\|environment"/,
    DELIVER: /"pr":"<PR URL or null>"/,
  };
  for (const stage of Object.keys(ROLES) as Stage[]) {
    const prompt = stagePrompt({ ...BASE, stage, task: 'Synthetic task', verificationRequired: true, repairRound: 0, maxRepairRounds: 3, handoffs: [] }, '/project');
    assert.match(prompt, /include exactly one fenced stage-summary block for the operator console/);
    assert.match(prompt, /opening fence line must be exactly ```stage-summary; a ```json fence or any other info string is not recognized/);
    assert.ok(prompt.includes('\n```stage-summary\n{'), 'prompt shows a literal stage-summary fence');
    assert.match(prompt, expected[stage]);
    const handoffFence = /opening fence line must be exactly ```delivery-handoff; a ```json fence/;
    if (stage === 'REVIEW' || stage === 'VERIFY') {
      assert.match(prompt, handoffFence);
      assert.ok(prompt.includes('\n```delivery-handoff\n{"checks":'), 'prompt shows a literal delivery-handoff fence');
    } else {
      assert.doesNotMatch(prompt, handoffFence);
    }
  }
});

test('stage summaries report implementation, problem counts and the PR link', () => {
  assert.deepEqual(stageSummary('IMPLEMENT', withSummary('READY_FOR_REVIEW\nDetails', {
    implemented: ['Added stage summaries by parsing a fenced JSON block'], problems: [{ kind: 'gap', summary: 'Manual UI check not run' }],
  })), [
    'IMPLEMENT: READY_FOR_REVIEW; 1 problem (1 gap)',
    '  Implemented:', '  - Added stage summaries by parsing a fenced JSON block',
    '  Problems:', '  - [gap] Manual UI check not run',
  ]);
  assert.deepEqual(stageSummary('IMPLEMENT_FIXES', withSummary('READY_FOR_REVIEW', { implemented: ['Fixed the finding'], problems: [] })),
    ['IMPLEMENT_FIXES: READY_FOR_REVIEW', '  Implemented:', '  - Fixed the finding']);
  assert.deepEqual(stageSummary('REVIEW', withSummary('FINDINGS\nDetails', { problems: [
    { kind: 'Major', summary: 'Race in A.java:10' }, { kind: 'Minor', summary: 'Missing test' }, { kind: 'Major', summary: 'Leak in B.java:5' },
  ] })), [
    'REVIEW: FINDINGS; 3 problems (2 Major, 1 Minor)', '  Problems:',
    '  - [Major] Race in A.java:10', '  - [Minor] Missing test', '  - [Major] Leak in B.java:5',
  ]);
  assert.deepEqual(stageSummary('REVIEW', withEvidence(withSummary('CLEAN', { problems: [] }))), ['REVIEW: CLEAN; no problems found']);
  assert.deepEqual(stageSummary('VERIFY', withSummary('PASS', { problems: [] })), ['VERIFY: PASS; no problems found']);
  assert.deepEqual(stageSummary('DELIVER', withSummary('DELIVERED', { pr: 'https://github.com/owner/repo/pull/7', problems: [] })),
    ['DELIVER: DELIVERED; no problems found; PR: https://github.com/owner/repo/pull/7']);
  assert.deepEqual(stageSummary('DELIVER', withSummary('BLOCKED', { pr: null, problems: [{ kind: 'blocker', summary: 'Push rejected' }] })),
    ['DELIVER: BLOCKED; 1 problem (1 blocker)', '  Problems:', '  - [blocker] Push rejected']);
});

test('missing, malformed or duplicate stage summaries fall back without changing the status', () => {
  const fallback = (stage: Stage, status: string) => [`${stage}: ${status} (no valid stage-summary block; expected exactly one \`\`\`stage-summary fence; see report.md)`];
  assert.deepEqual(stageSummary('REVIEW', 'FINDINGS\nFree-form findings'), fallback('REVIEW', 'FINDINGS'));
  assert.deepEqual(stageSummary('VERIFY', 'FAIL\n```stage-summary\n{not json\n```'), fallback('VERIFY', 'FAIL'));
  // Regression: a valid VERIFY payload under a ```json fence is not a stage summary.
  const jsonFenced = ['INCOMPLETE', 'Report', '```json', JSON.stringify({ checks: ['Synthetic'], limitations: [] }), '```',
    '```json', JSON.stringify({ problems: [{ kind: 'unverified', summary: 'Manual check not run' }] }), '```'].join('\n');
  assert.deepEqual(stageSummary('VERIFY', jsonFenced), fallback('VERIFY', 'INCOMPLETE'));
  const duplicate = withSummary(withSummary('PASS', { problems: [] }), { problems: [] });
  assert.deepEqual(stageSummary('VERIFY', duplicate), fallback('VERIFY', 'PASS'));
  assert.deepEqual(stageSummary('REVIEW', withSummary('FINDINGS', { problems: [{ kind: '', summary: 'Unnamed kind' }] })), fallback('REVIEW', 'FINDINGS'));
  assert.deepEqual(stageSummary('REVIEW', withSummary('FINDINGS', { problems: [{ kind: 'Major', summary: 'x'.repeat(513) }] })), fallback('REVIEW', 'FINDINGS'));
  assert.deepEqual(stageSummary('DELIVER', 'DELIVERED\nPR https://github.com/owner/repo/pull/12 is open; CI pending'),
    ['DELIVER: DELIVERED (no valid stage-summary block; expected exactly one \`\`\`stage-summary fence; see report.md); PR: https://github.com/owner/repo/pull/12']);
  // Regression: JSON null, arrays and scalars in the block never throw past a valid status.
  for (const payload of ['null', '[]', '"text"', '7']) {
    assert.deepEqual(stageSummary('IMPLEMENT', `READY_FOR_REVIEW\n\`\`\`stage-summary\n${payload}\n\`\`\``), fallback('IMPLEMENT', 'READY_FOR_REVIEW'));
  }
  assert.deepEqual(stageSummary('DELIVER', 'DELIVERED\nPR https://github.com/owner/repo/pull/13\n```stage-summary\nnull\n```'),
    ['DELIVER: DELIVERED (no valid stage-summary block; expected exactly one \`\`\`stage-summary fence; see report.md); PR: https://github.com/owner/repo/pull/13']);
  assert.deepEqual(stageSummary('REVIEW', '**CLEAN**'), ['REVIEW: no valid first-line status']);
});

test('stage summaries strip terminal control characters from model text', () => {
  const lines = stageSummary('REVIEW', withSummary('FINDINGS', { problems: [{ kind: 'Major\u001b[31m', summary: 'Line one\nline two\u0007' }] }));
  assert.deepEqual(lines, ['REVIEW: FINDINGS; 1 problem (1 Major [31m)', '  Problems:', '  - [Major [31m] Line one line two']);
  assert.ok(lines.every(line => !/[\u0000-\u001f\u007f-\u009f]/.test(line)));
});

test('Claude prompts bind the shared skill file and otherwise match Codex prompts', () => {
  for (const stage of Object.keys(ROLES) as Stage[]) {
    const request = { ...BASE, stage, task: 'Synthetic task', verificationRequired: true, repairRound: 0, maxRepairRounds: 3, handoffs: [] };
    const [binding, ...rest] = stagePrompt(request, '/project', 'claude').split('\n\n');
    assert.equal(binding, `Read ${join('/project', '.agents/skills', ROLES[stage].skill, 'SKILL.md')} in full and follow it as the ${ROLES[stage].skill} workflow skill. Resolve relative links in it against its directory.`);
    assert.ok(!rest.join('\n\n').includes(`$${ROLES[stage].skill}`));
    // Only the JavaFX route differs: unattended Claude Code cannot confirm the gated wrapper.
    const javafx = (paragraph: string) => paragraph.startsWith('Agent sandboxes have no display');
    const codex = stagePrompt(request, '/project').split('\n\n').slice(1);
    assert.deepEqual(rest.filter(paragraph => !javafx(paragraph)), codex.filter(paragraph => !javafx(paragraph)));
    assert.equal(rest.filter(javafx).length, stage === 'IMPLEMENT' || stage === 'IMPLEMENT_FIXES' ? 1 : 0);
  }
});

test('implementation prompts separate developer validation from independent acceptance for both policies', () => {
  for (const stage of Object.keys(ROLES) as Stage[]) {
    for (const verificationRequired of [false, true]) {
      const prompt = stagePrompt({ ...BASE, stage, task: 'Synthetic task', verificationRequired,
        repairRound: 0, maxRepairRounds: 3, handoffs: [] }, '/project');
      if (stage === 'IMPLEMENT' || stage === 'IMPLEMENT_FIXES') {
        assert.match(prompt, /verificationRequired controls the later independent VERIFY stage after REVIEW=CLEAN/);
        assert.match(prompt, /Do not treat independent verification or manual acceptance checks as implementation blockers/);
        assert.match(prompt, /AGENTS\.md or the task explicitly defines them as implementation-stage gates/);
        assert.match(prompt, /required developer self-validation passed, report READY_FOR_REVIEW/);
        assert.match(prompt, /explicitly list verification gaps, including manual UI acceptance not performed/);
        assert.match(prompt, /READY_FOR_REVIEW means ready for independent review, not full task acceptance/);
      } else {
        assert.doesNotMatch(prompt, /report READY_FOR_REVIEW/);
      }
    }
  }
});

test('unavailable manual acceptance allows review then stops at independent verification', async () => {
  const run = scripted(['READY_FOR_REVIEW\nAutomated developer self-validation passed.\n' +
    'Verification gaps: manual UI acceptance not performed.', 'CLEAN',
    'INCOMPLETE\nRequired manual UI acceptance unavailable.']);
  const result = await run.result;
  assert.equal(result.status, 'INCOMPLETE');
  assert.equal(result.repairRounds, 0);
  assert.deepEqual(run.requests.map(r => r.stage), ['IMPLEMENT', 'REVIEW', 'VERIFY']);
  assert.match(run.requests[1].handoffs[0].report, /manual UI acceptance not performed/);
});

test('Codex adapter selects requested models/efforts and consumes only the final report file', async t => {
  const root = mkdtempSync(join(tmpdir(), 'fractallens-adapter-test-'));
  t.after(() => rmSync(root, { recursive: true, force: true }));
  const fake = join(root, 'fake executor.cjs');
  writeFileSync(fake, `const fs = require('node:fs');
const args = process.argv.slice(2);
const output = args[args.indexOf('--output-last-message') + 1];
fs.writeFileSync(output + '.args', JSON.stringify(args));
fs.writeFileSync(output + '.input', fs.readFileSync(0, 'utf8'));
fs.writeFileSync(output, 'CLEAN\\nSynthetic final report');
console.log('FAIL - this log must never be parsed as the report');
`);
  const runner = createCodexRunner({ repository: root, runDirectory: root, command: [process.execPath, fake] });
  for (const stage of Object.keys(ROLES) as Stage[]) {
    assert.equal(await runner({ ...BASE, stage, task: 'Task with `literal` $symbols', verificationRequired: true, repairRound: 0, maxRepairRounds: 3, handoffs: [] }), 'CLEAN\nSynthetic final report');
    const stageDirectory = readdirSync(root).find(name => name.includes(`-${stage}-`))!;
    const reportFile = join(root, stageDirectory, 'report.md.args');
    const args = JSON.parse(readFileSync(reportFile, 'utf8'));
    assert.equal(args[args.indexOf('--model') + 1], ROLES[stage].model);
    assert.equal(args[args.indexOf('--config') + 1], `model_reasoning_effort="${ROLES[stage].effort}"`);
    assert.equal(args.includes('--approve-for-me'), ROLES[stage].escalation === 'allowed');
    if (ROLES[stage].escalation === 'never') {
      assert.equal(args[args.indexOf('--sandbox') + 1], stage === 'REVIEW' ? 'read-only' : 'workspace-write');
      assert.ok(args.includes('approval_policy="never"'));
    } else {
      assert.ok(!args.includes('--sandbox'), '--approve-for-me must not be combined with --sandbox');
    }
    assert.ok(args.includes('--ephemeral'));
    assert.ok(!args.includes('--add-dir'));
    assert.equal(dirname(args[args.indexOf('--output-last-message') + 1]), join(root, stageDirectory));
    assert.ok(!args.some((arg: string) => arg.startsWith('--dangerously')));
    assert.match(readFileSync(reportFile.replace(/\.args$/, '.input'), 'utf8'), /Task with `literal` \$symbols/);
  }
});

test('full workflow uses sequential fake CLI processes and propagates PR/CI report', async t => {
  const root = mkdtempSync(join(tmpdir(), 'fractallens-workflow-test-'));
  t.after(() => rmSync(root, { recursive: true, force: true }));
  const fake = join(root, 'workflow.cjs');
  writeFileSync(fake, `const fs = require('node:fs');
const input = fs.readFileSync(0, 'utf8');
const stage = input.match(/Execute only stage ([A-Z_]+)/)[1];
const statuses = { IMPLEMENT: 'READY_FOR_REVIEW', REVIEW: 'CLEAN', VERIFY: 'PASS', DELIVER: 'DELIVERED' };
const args = process.argv.slice(2);
const fence = String.fromCharCode(96).repeat(3);
let report = statuses[stage] + '\\nSynthetic PR; CI=PENDING';
if (stage === 'REVIEW' || stage === 'VERIFY') report += '\\n' + fence + 'delivery-handoff\\n' + JSON.stringify({ checks: ['Synthetic check passed'], limitations: [] }) + '\\n' + fence;
fs.writeFileSync(args[args.indexOf('--output-last-message') + 1], report);
`);
  const { repository } = gitFixture(t);
  const runner = createCodexRunner({ repository, runDirectory: root, command: [process.execPath, fake] });
  const result = await runWorkflow({ ...BASE, computeCandidate: () => CANDIDATE, task: 'Synthetic', runStage: runner });
  assert.equal(result.status, 'DELIVERED');
  assert.deepEqual(result.history.map(h => h.stage), ['IMPLEMENT', 'REVIEW', 'VERIFY', 'DELIVER']);
  assert.match(result.history.at(-1)!.report, /CI=PENDING/);
  assert.equal(readdirSync(root).filter(name => /^\d+-[A-Z]+-/.test(name)).length, 4);
});

test('stage runners print each stage summary and execution failures to the console', async t => {
  const root = mkdtempSync(join(tmpdir(), 'fractallens-summary-test-'));
  t.after(() => rmSync(root, { recursive: true, force: true }));
  const fake = join(root, 'summary.cjs');
  writeFileSync(fake, `const fs = require('node:fs');
const input = fs.readFileSync(0, 'utf8');
const stage = input.match(/Execute only stage ([A-Z_]+)/)[1];
if (stage === 'VERIFY') process.exit(3);
const fence = String.fromCharCode(96).repeat(3);
const args = process.argv.slice(2);
fs.writeFileSync(args[args.indexOf('--output-last-message') + 1], 'FINDINGS\\n' + fence + 'stage-summary\\n' + JSON.stringify({ problems: [{ kind: 'Minor', summary: 'Synthetic finding' }] }) + '\\n' + fence);
`);
  const lines: string[] = [];
  t.mock.method(console, 'log', (line: string) => { lines.push(line); });
  const runner = createCodexRunner({ repository: root, runDirectory: root, command: [process.execPath, fake] });
  const request = { ...BASE, task: 'Synthetic', verificationRequired: true, repairRound: 0, maxRepairRounds: 3, handoffs: [] };
  await runner({ ...request, stage: 'REVIEW' });
  await assert.rejects(runner({ ...request, stage: 'VERIFY' }));
  assert.deepEqual(lines.filter(line => !/^[A-Z_]+ \(/.test(line)), [
    'REVIEW: FINDINGS; 1 problem (1 Minor)', '  Problems:', '  - [Minor] Synthetic finding',
    'VERIFY: execution failed: Codex execution did not complete successfully',
  ]);
});

test('delivery preserves unrelated dirty work without requiring a clean checkout', async t => {
  const { repository } = gitFixture(t);
  const root = mkdtempSync(join(tmpdir(), 'fractallens-delivery-guard-test-'));
  t.after(() => rmSync(root, { recursive: true, force: true }));
  const fake = join(root, 'delivery.cjs');
  writeFileSync(fake, "const fs=require('node:fs'); const a=process.argv.slice(2); fs.writeFileSync(a[a.indexOf('--output-last-message')+1], 'DELIVERED');");
  writeFileSync(join(repository, 'uncommitted.txt'), 'Unrelated user notes');
  const runner = createCodexRunner({ repository, runDirectory: root, command: [process.execPath, fake] });
  assert.equal(await runner({ ...BASE, stage: 'DELIVER', task: 'Synthetic', verificationRequired: false, repairRound: 0, maxRepairRounds: 3, handoffs: [], candidate: CANDIDATE }), 'DELIVERED');
  assert.equal(readFileSync(join(repository, 'uncommitted.txt'), 'utf8'), 'Unrelated user notes');
});

test('nonzero exit, missing report, missing executable and timeout stop the workflow', async t => {
  const root = mkdtempSync(join(tmpdir(), 'fractallens-executor-test-'));
  t.after(() => rmSync(root, { recursive: true, force: true }));
  const fake = join(root, 'failure.cjs');
  for (const body of ['process.exit(7)', '', 'setInterval(() => {}, 1000)']) {
    writeFileSync(fake, body);
    const runner = createCodexRunner({ repository: root, runDirectory: mkdtempSync(join(root, 'run-')), command: [process.execPath, fake], timeoutMs: 500 });
    const result = await runWorkflow({ ...BASE, computeCandidate: () => CANDIDATE, task: 'Synthetic', runStage: runner });
    assert.equal(result.status, 'INCOMPLETE');
    assert.equal(result.history.length, 0);
    const timedOut = body.includes('setInterval');
    assert.equal(/Codex stage timed out after 0\.5 seconds \(--stage-timeout-minutes\)/.test(result.reason), timedOut, result.reason);
  }
  const runner = createCodexRunner({ repository: root, runDirectory: root, command: [join(root, 'missing-codex')] });
  assert.equal((await runWorkflow({ ...BASE, computeCandidate: () => CANDIDATE, task: 'Synthetic', runStage: runner })).status, 'INCOMPLETE');
});

test('Claude adapter selects requested models/efforts and permission boundaries and consumes only the JSON result', async t => {
  const root = realpathSync(mkdtempSync(join(tmpdir(), 'fractallens-claude-adapter-test-')));
  t.after(() => rmSync(root, { recursive: true, force: true }));
  const repository = join(root, 'repository');
  const runDirectory = join(root, 'run');
  mkdirSync(repository);
  mkdirSync(runDirectory);
  const fake = join(root, 'fake executor.cjs');
  writeFileSync(fake, `const fs = require('node:fs');
const input = fs.readFileSync(0, 'utf8');
const stage = input.match(/Execute only stage ([A-Z_]+)/)[1];
fs.writeFileSync(require('node:path').join(${JSON.stringify(root)}, stage + '.json'), JSON.stringify({ args: process.argv.slice(2), input, cwd: process.cwd() }));
console.log(JSON.stringify({ type: 'system', subtype: 'init' }));
console.error('FAIL - stderr must never be parsed as the report');
console.log(JSON.stringify({ type: 'result', subtype: 'success', is_error: false, result: 'CLEAN\\nSynthetic final report' }));
`);
  const runner = createClaudeRunner({ repository, runDirectory, command: [process.execPath, fake] });
  for (const stage of Object.keys(ROLES) as Stage[]) {
    assert.equal(await runner({ ...BASE, stage, task: 'Task with `literal` $symbols', verificationRequired: true, repairRound: 0, maxRepairRounds: 3, handoffs: [] }), 'CLEAN\nSynthetic final report');
    const { args, input, cwd } = JSON.parse(readFileSync(join(root, `${stage}.json`), 'utf8'));
    const value = (flag: string) => args[args.indexOf(flag) + 1];
    assert.equal(realpathSync(cwd), repository);
    assert.equal(value('--model'), CLAUDE_MODELS[stage].model);
    assert.equal(value('--effort'), CLAUDE_MODELS[stage].effort);
    assert.equal(value('--output-format'), 'stream-json');
    assert.equal(value('--permission-prompts'), 'none');
    assert.equal(value('--disallowedTools'), 'Agent');
    for (const flag of ['--print', '--verbose', '--no-session-persistence', '--disable-slash-commands']) assert.ok(args.includes(flag), flag);
    const settings = JSON.parse(value('--settings'));
    assert.equal(settings.autoMemoryEnabled, false);
    if (ROLES[stage].escalation === 'never') {
      assert.equal(value('--permission-mode'), 'dontAsk');
      assert.equal(value('--tools'), 'Bash,Read,Grep,Glob');
      assert.equal(value('--allowedTools'), 'Bash,Read,Grep,Glob');
      assert.ok(args.includes('--strict-mcp-config'));
      const { filesystem, ...sandbox } = settings.sandbox;
      assert.deepEqual(sandbox, { enabled: true, failIfUnavailable: true, allowUnsandboxedCommands: false, autoAllowBashIfSandboxed: true });
      assert.deepEqual(filesystem, stage === 'REVIEW'
        ? { denyWrite: [`/${repository}`, `/${runDirectory}`] } : { allowWrite: [`/${runDirectory}`] });
    } else {
      assert.equal(value('--permission-mode'), 'auto');
      assert.ok(!args.includes('--tools'));
      assert.ok(!args.includes('--strict-mcp-config'));
      assert.equal(settings.sandbox, undefined);
    }
    assert.ok(!args.some((arg: string) => /^--(dangerously|allow-dangerously|add-dir)/.test(arg) || arg === 'bypassPermissions'));
    assert.ok(input.startsWith(`Read ${join(repository, '.agents/skills', ROLES[stage].skill, 'SKILL.md')} in full`));
    assert.match(input, /Task with `literal` \$symbols/);
    const stageDirectory = join(runDirectory, readdirSync(runDirectory).find(name => name.includes(`-${stage}-`))!);
    assert.equal(readFileSync(join(stageDirectory, 'report.md'), 'utf8'), 'CLEAN\nSynthetic final report');
    const stream = readFileSync(join(stageDirectory, 'execution.log'), 'utf8').trimEnd().split('\n').map(line => JSON.parse(line));
    assert.deepEqual(stream.map(event => event.type), ['system', 'result']);
    assert.deepEqual(JSON.parse(readFileSync(join(stageDirectory, 'output.json'), 'utf8')), stream[1]);
    assert.match(readFileSync(join(stageDirectory, 'stderr.log'), 'utf8'), /stderr must never be parsed/);
  }
});

test('Claude runner uses the last result event and ignores trailing lifecycle events', async t => {
  const root = mkdtempSync(join(tmpdir(), 'fractallens-claude-result-test-'));
  t.after(() => rmSync(root, { recursive: true, force: true }));
  const fake = join(root, 'result.cjs');
  const event = (fields: object) => `console.log(${JSON.stringify(JSON.stringify(fields))});`;
  const result = (index: number, report: string) => event({ type: 'result', subtype: 'success', is_error: false, result_index: index, result: report });
  const lifecycle = event({ type: 'command_lifecycle', state: 'completed' });
  // Claude Code wakes an agent that ended its turn while waiting for a background task,
  // so a stage can emit several results; only the last one is the stage's report.
  for (const [body, report, index] of [
    [`${event({ type: 'system', subtype: 'init' })} ${result(0, 'CLEAN\nOnly report')} ${lifecycle}`, 'CLEAN\nOnly report', 0],
    [`${result(0, 'FAIL\nInterim')} ${event({ type: 'assistant' })} ${result(1, 'FAIL\nInterim again')} ${result(2, 'CLEAN\nFinal report')} ${lifecycle} ${lifecycle}`,
      'CLEAN\nFinal report', 2],
  ] as const) {
    writeFileSync(fake, body);
    const runDirectory = mkdtempSync(join(root, 'run-'));
    const runner = createClaudeRunner({ repository: root, runDirectory, command: [process.execPath, fake] });
    assert.equal(await runner({ ...BASE, stage: 'REVIEW', task: 'Synthetic', verificationRequired: true, repairRound: 0, maxRepairRounds: 3, handoffs: [] }), report, body);
    const stageDirectory = join(runDirectory, readdirSync(runDirectory).find(name => name.includes('-REVIEW-'))!);
    assert.equal(readFileSync(join(stageDirectory, 'report.md'), 'utf8'), report, body);
    assert.equal(JSON.parse(readFileSync(join(stageDirectory, 'output.json'), 'utf8')).result_index, index, body);
    assert.ok(!readdirSync(stageDirectory).includes('error.txt'), body);
  }
});

test('Claude error results, malformed output, nonzero exit, missing executable and timeout stop the workflow', async t => {
  const root = mkdtempSync(join(tmpdir(), 'fractallens-claude-executor-test-'));
  t.after(() => rmSync(root, { recursive: true, force: true }));
  const fake = join(root, 'failure.cjs');
  const output = (fields: object) => `console.log(${JSON.stringify(JSON.stringify({ type: 'result', subtype: 'success', is_error: false, result: 'READY_FOR_REVIEW', ...fields }))});`;
  const lifecycle = `console.log(${JSON.stringify(JSON.stringify({ type: 'command_lifecycle', state: 'completed' }))});`;
  for (const body of [output({ is_error: true }), output({ subtype: 'error_max_turns' }), output({ result: undefined }),
    output({ type: 'assistant' }), 'console.log("READY_FOR_REVIEW")', `${output({})} process.exit(7);`, '', 'setInterval(() => {}, 1000)',
    `${output({})} console.log('{"type":"assistant"}');`, output({}).replace('console.log', 'console.error'),
    `${output({})} setInterval(() => {}, 1000);`,
    // A trailing lifecycle event must not hide a failed final result, a missing result or non-JSON output.
    `${output({})} ${output({ is_error: true })} ${lifecycle}`, `${output({})} ${output({ subtype: 'error_during_execution' })} ${lifecycle}`,
    lifecycle, `${output({ type: 'assistant' })} ${lifecycle}`, `${output({})} ${lifecycle} console.log('READY_FOR_REVIEW');`,
    `${output({})} console.log('READY_FOR_REVIEW'); ${lifecycle}`, `${output({})} console.log('{"type":"assistant"}'); ${lifecycle}`]) {
    writeFileSync(fake, body);
    const runDirectory = mkdtempSync(join(root, 'run-'));
    const runner = createClaudeRunner({ repository: root, runDirectory, command: [process.execPath, fake], timeoutMs: 500 });
    const result = await runWorkflow({ ...BASE, computeCandidate: () => CANDIDATE, task: 'Synthetic', runStage: runner });
    assert.equal(result.status, 'INCOMPLETE', body);
    assert.equal(result.history.length, 0, body);
    const stageDirectory = join(runDirectory, readdirSync(runDirectory).find(name => name.includes('-IMPLEMENT-'))!);
    assert.ok(readdirSync(stageDirectory).includes('error.txt'), body);
    assert.ok(!readdirSync(stageDirectory).includes('report.md'), body);
    const timedOut = body.includes('setInterval');
    assert.equal(/Claude Code stage timed out after 0\.5 seconds \(--stage-timeout-minutes\)/.test(result.reason), timedOut, result.reason);
    assert.equal(readFileSync(join(stageDirectory, 'error.txt'), 'utf8').startsWith('Stage timed out'), timedOut, body);
  }
  const runner = createClaudeRunner({ repository: root, runDirectory: root, command: [join(root, 'missing-claude')] });
  assert.equal((await runWorkflow({ ...BASE, computeCandidate: () => CANDIDATE, task: 'Synthetic', runStage: runner })).status, 'INCOMPLETE');
});

for (const [name, createRunner] of [['Claude Code', createClaudeRunner], ['Codex', createCodexRunner]] as const) {
  test(`${name} timeout kills tool commands in their own process groups and keeps the partial stream`, async t => {
    if (process.platform === 'win32') { t.skip('Process groups and ps are POSIX-only; Windows uses taskkill /t'); return; }
    // A confirmed stop needs a readable process list; the unreadable case has its own test below.
    if (spawnSync('ps', ['-A', '-o', 'pid='], { encoding: 'utf8' }).status !== 0) { t.skip('ps is not readable here'); return; }
    const root = mkdtempSync(join(tmpdir(), 'fractallens-executor-timeout-test-'));
    const pids = join(root, 'tool-pids.json');
    // Registered before any assertion: a failing check must not leave the tool processes running.
    t.after(() => {
      if (existsSync(pids)) {
        for (const pid of JSON.parse(readFileSync(pids, 'utf8')) as number[]) {
          for (const target of [-pid, pid]) { try { process.kill(target, 'SIGKILL'); } catch { /* Already exited. */ } }
        }
      }
      rmSync(root, { recursive: true, force: true });
    });
    // Mirrors an executor tool command: a separate process group with its own child,
    // both holding the inherited stage stdout.
    const tool = join(root, 'tool.cjs');
    writeFileSync(tool, `const nested = require('node:child_process').spawn(process.execPath, ['-e', 'setInterval(() => {}, 1000)'], { stdio: 'inherit' });
require('node:fs').writeFileSync(process.argv[2], JSON.stringify([process.pid, nested.pid]));
setInterval(() => {}, 1000);
`);
    const fake = join(root, 'fake-executor.cjs');
    writeFileSync(fake, `console.log(JSON.stringify({ type: 'system', subtype: 'init' }));
require('node:child_process').spawn(process.execPath, [${JSON.stringify(tool)}, ${JSON.stringify(pids)}], { detached: true, stdio: ['ignore', 'inherit', 'inherit'] });
setInterval(() => {}, 1000);
`);
    const runDirectory = mkdtempSync(join(root, 'run-'));
    const runner = createRunner({ repository: root, runDirectory, command: [process.execPath, fake], timeoutMs: 3000 });
    const result = await runWorkflow({ ...BASE, computeCandidate: () => CANDIDATE, task: 'Synthetic', runStage: runner });
    assert.equal(result.status, 'INCOMPLETE');
    assert.ok(result.reason.includes(`${name} stage timed out after 3 seconds (--stage-timeout-minutes)`), result.reason);
    const stageDirectory = join(runDirectory, readdirSync(runDirectory).find(item => item.includes('-IMPLEMENT-'))!);
    assert.match(readFileSync(join(stageDirectory, 'error.txt'), 'utf8'), /^Stage timed out after 3 seconds .*process tree, including tool commands, was killed/);
    assert.equal(JSON.parse(readFileSync(join(stageDirectory, 'execution.log'), 'utf8')).type, 'system');
    assert.ok(!readdirSync(stageDirectory).includes('output.json'));
    assert.ok(!readdirSync(stageDirectory).includes('report.md'));
    const live = (pid: number) => !/^(|Z.*)$/.test(spawnSync('ps', ['-o', 'stat=', '-p', String(pid)], { encoding: 'utf8' }).stdout.trim());
    const toolPids: number[] = JSON.parse(readFileSync(pids, 'utf8'));
    // SIGKILL delivery is asynchronous; wait for the concrete state instead of a fixed delay.
    for (const deadline = Date.now() + 5000; toolPids.some(live) && Date.now() < deadline;) await new Promise(resolve => setTimeout(resolve, 20));
    assert.deepEqual(toolPids.filter(live), []);
  });

  test(`${name} timeout with an unreadable process list reports an unconfirmed stop`, async t => {
    if (process.platform === 'win32') { t.skip('Process groups and ps are POSIX-only; Windows uses taskkill /t'); return; }
    const root = mkdtempSync(join(tmpdir(), 'fractallens-executor-unconfirmed-test-'));
    t.after(() => rmSync(root, { recursive: true, force: true }));
    const bin = join(root, 'failing-ps');
    mkdirSync(bin);
    writeFileSync(join(bin, 'ps'), '#!/bin/sh\necho "ps: Operation not permitted" >&2\nexit 1\n', { mode: 0o755 });
    const original = process.env.PATH;
    t.after(() => { process.env.PATH = original; });
    process.env.PATH = `${bin}${delimiter}${original}`;
    const fake = join(root, 'fake-executor.cjs');
    writeFileSync(fake, `console.log(JSON.stringify({ type: 'system', subtype: 'init' }));\nsetInterval(() => {}, 1000);\n`);
    const runDirectory = mkdtempSync(join(root, 'run-'));
    const runner = createRunner({ repository: root, runDirectory, command: [process.execPath, fake], timeoutMs: 500 });
    const result = await runWorkflow({ ...BASE, computeCandidate: () => CANDIDATE, task: 'Synthetic', runStage: runner });
    assert.equal(result.status, 'INCOMPLETE');
    assert.match(result.reason, new RegExp(`${name} stage timed out after 0\\.5 seconds .*process tree stop not confirmed`));
    const stageDirectory = join(runDirectory, readdirSync(runDirectory).find(item => item.includes('-IMPLEMENT-'))!);
    const error = readFileSync(join(stageDirectory, 'error.txt'), 'utf8');
    assert.match(error, /process tree stop not confirmed: parts of it, including tool commands, may still run/);
    assert.doesNotMatch(error, /was killed/);
  });
}

test('CLI dry-run plans roles without executing Codex; invalid flags exit nonzero', async () => {
  const script = join(dirname(fileURLToPath(import.meta.url)), 'task-orchestrator.ts');
  for (const skip of [false, true]) {
    const result = spawnSync(process.execPath, [script, '--task', 'Synthetic', '--dry-run', '--codex', 'must-not-be-invoked', ...(skip ? ['--skip-verification'] : [])], { encoding: 'utf8' });
    assert.equal(result.status, 0, result.stderr);
    const plan = JSON.parse(result.stdout);
    assert.equal(plan.verificationRequired, !skip);
    assert.deepEqual(plan.stages.map(({ stage, model }: { stage: Stage; model: string }) => [stage, model]), [
      ['IMPLEMENT', 'gpt-6.2-sol'],
      ['REVIEW', 'gpt-6.2-astra'],
      ...(skip ? [] : [['VERIFY', 'gpt-6-luna']]),
      ['DELIVER', 'gpt-6-luna'],
    ]);
    assert.equal(plan.executor, 'codex');
  }
  const claude = spawnSync(process.execPath, [script, '--task', 'Synthetic', '--dry-run', '--executor', 'claude', '--claude', 'must-not-be-invoked'], { encoding: 'utf8' });
  assert.equal(claude.status, 0, claude.stderr);
  const plan = JSON.parse(claude.stdout);
  assert.equal(plan.executor, 'claude');
  for (const item of plan.stages as { stage: Stage; model: string; effort: string; sandbox: string; escalation: string }[]) {
    assert.deepEqual([item.model, item.effort, item.sandbox, item.escalation],
      [CLAUDE_MODELS[item.stage].model, CLAUDE_MODELS[item.stage].effort, ROLES[item.stage].sandbox, ROLES[item.stage].escalation]);
  }
  await assert.rejects(main(['--task', 'Synthetic', '--dry-run', '--executor', 'gemini']), /--executor must be codex or claude/);
  await assert.rejects(main(['--task', 'Synthetic', '--max-repair-rounds', '4']));
  for (const minutes of ['0', '1441', '1.5', 'thirty']) {
    await assert.rejects(main(['--task', 'Synthetic', '--dry-run', '--stage-timeout-minutes', minutes]), /Stage timeout must be an integer from 1 to 1440 minutes/);
  }
  await assert.rejects(main(['--task', 'Synthetic', '--dry-run', '--stage-timeout-seconds', '1800']), /Unknown option '--stage-timeout-seconds'/);
  await assert.rejects(main(['--unknown']));
  const invalid = spawnSync(process.execPath, [script, '--unknown'], { encoding: 'utf8' });
  assert.equal(invalid.status, 1);
  assert.match(invalid.stderr, /Unknown option '--unknown'/);
});


function remoteFixture(t: TestContext) {
  const fixture = gitFixture(t);
  const remote = join(dirname(fixture.repository), 'remote.git');
  fixture.git('init', '--bare', remote);
  fixture.git('branch', 'release-2', 'main');
  fixture.git('remote', 'add', 'origin', remote);
  fixture.git('push', 'origin', 'main', 'release-2');
  const initial = fixture.git('rev-parse', 'origin/release-2');
  const advance = () => {
    fixture.git('commit', '--allow-empty', '-m', 'Synthetic remote advance');
    const revision = fixture.git('rev-parse', 'HEAD');
    fixture.git('push', 'origin', 'HEAD:refs/heads/release-2');
    // Simulate a tracking ref that has not observed a change made by another client.
    fixture.git('update-ref', 'refs/remotes/origin/release-2', initial);
    return revision;
  };
  return { ...fixture, remote, initial, advance };
}

test('remote base is refreshed once at start, normalized and frozen by SHA', t => {
  const { repository, git, initial, advance } = remoteFixture(t);
  const current = advance();
  assert.equal(git('rev-parse', 'origin/release-2'), initial);
  const base = prepareBase(repository, 'origin/release-2');
  assert.equal(base.baseRef, 'origin/release-2');
  assert.equal(base.prBase, 'release-2');
  assert.equal(base.baseRevision, current);
  const candidate = computeCandidateIdentity(repository, base.baseRevision);
  git('update-ref', 'refs/remotes/origin/release-2', initial);
  assert.deepEqual(computeCandidateIdentity(repository, base.baseRevision), candidate);
  base.assertFresh();
  assert.equal(git('rev-parse', 'origin/release-2'), current);
});

test('base branch names survive in every request and delivery prompt', async () => {
  const requests: Request[] = [];
  const reports = ['READY_FOR_REVIEW', withEvidence('CLEAN'), 'DELIVERED'];
  let refreshes = 0;
  const result = await runWorkflow({ ...BASE, baseRef: 'origin/release-2', prBase: 'release-2',
    task: 'Synthetic', verificationRequired: false, computeCandidate: () => CANDIDATE,
    beforeDelivery: () => { refreshes++; }, runStage: async request => {
      requests.push(request);
      assert.equal(refreshes, request.stage === 'DELIVER' ? 1 : 0);
      return reports.shift()!;
    },
  });
  assert.equal(result.status, 'DELIVERED');
  assert.ok(requests.every(request => request.baseRef === 'origin/release-2' && request.prBase === 'release-2'));
  assert.match(stagePrompt(requests.at(-1)!, '/project'), /Intended pull-request base branch: release-2/);
});

test('remote base advance during review or verification stops before delivery', async t => {
  for (const verificationRequired of [false, true]) {
    const { repository, initial, advance } = remoteFixture(t);
    const base = prepareBase(repository, 'refs/remotes/origin/release-2');
    const stages: Stage[] = [];
    const result = await runWorkflow({ ...base, validate, beforeDelivery: base.assertFresh, task: 'Synthetic', verificationRequired,
      computeCandidate: () => computeCandidateIdentity(repository, base.baseRevision), runStage: async request => {
        stages.push(request.stage);
        assert.equal(request.baseRevision, initial);
        assert.equal(request.candidate?.baseRevision ?? initial, initial);
        if (request.stage === (verificationRequired ? 'VERIFY' : 'REVIEW')) advance();
        return request.stage === 'IMPLEMENT' ? 'READY_FOR_REVIEW'
          : withEvidence(request.stage === 'REVIEW' ? 'CLEAN' : 'PASS');
      },
    });
    assert.equal(result.status, 'INCOMPLETE');
    assert.match(result.reason, /Intended PR base changed/);
    assert.ok(!stages.includes('DELIVER'));
  }
});

test('unavailable remote base fails at startup or before delivery, without publication', async t => {
  const { repository, git } = remoteFixture(t);
  const base = prepareBase(repository, 'origin/release-2');
  git('remote', 'set-url', 'origin', join(dirname(repository), 'missing-remote.git'));
  assert.throws(() => prepareBase(repository, 'origin/release-2'), /Cannot resolve or refresh/);
  const stages: Stage[] = [];
  const reports = ['READY_FOR_REVIEW', withEvidence('CLEAN')];
  const result = await runWorkflow({ ...base, validate, beforeDelivery: base.assertFresh, task: 'Synthetic', verificationRequired: false,
    computeCandidate: () => computeCandidateIdentity(repository, base.baseRevision), runStage: async request => {
      stages.push(request.stage);
      return reports.shift()!;
    },
  });
  assert.equal(result.status, 'INCOMPLETE');
  assert.match(result.reason, /Cannot resolve or refresh/);
  assert.deepEqual(stages, ['IMPLEMENT', 'REVIEW']);
});

test('local branches, tags and commit-only bases are rejected', t => {
  const { repository, git } = gitFixture(t);
  git('tag', 'synthetic-base');
  for (const baseRef of ['main', 'refs/heads/main', 'synthetic-base', git('rev-parse', 'HEAD')]) {
    assert.throws(() => prepareBase(repository, baseRef), /must name a remote-tracking branch/);
  }
});

test('CLI rejects a local PR base before invoking any role', async t => {
  const { repository } = gitFixture(t);
  for (const skill of new Set(Object.values(ROLES).map(role => role.skill))) {
    const directory = join(repository, '.agents/skills', skill);
    mkdirSync(directory, { recursive: true });
    writeFileSync(join(directory, 'SKILL.md'), 'Synthetic skill fixture');
  }
  await assert.rejects(main(['--repo', repository, '--task', 'Synthetic', '--base', 'main',
    '--codex', 'must-not-be-invoked']), /must name a remote-tracking branch/);
});

test('candidate checks permit task-only commit while preserving unrelated user work', async t => {
  const { repository, git } = remoteFixture(t);
  writeFileSync(join(repository, 'notes.txt'), 'Unrelated user work');
  const base = prepareBase(repository, 'origin/main');
  const result = await runWorkflow({ ...base, validate, beforeDelivery: base.assertFresh, task: 'Synthetic', verificationRequired: false,
    computeCandidate: () => computeCandidateIdentity(repository, base.baseRevision), runStage: async request => {
      if (request.stage === 'IMPLEMENT') {
        writeFileSync(join(repository, 'tracked.txt'), 'Task implementation');
        return 'READY_FOR_REVIEW';
      }
      if (request.stage === 'REVIEW') return withEvidence('CLEAN');
      git('add', 'tracked.txt');
      git('commit', '-m', 'Synthetic task delivery');
      return 'DELIVERED';
    },
  });
  assert.equal(result.status, 'DELIVERED');
  assert.equal(readFileSync(join(repository, 'notes.txt'), 'utf8'), 'Unrelated user work');
  assert.equal(git('ls-files', 'notes.txt'), '');
  assert.match(git('status', '--porcelain'), /notes.txt/);
});

test('VERIFY writes build artifacts but candidate mutations prevent a resumable checkpoint', async t => {
  for (const mutateSource of [false, true]) {
    const { repository, identity } = gitFixture(t);
    const reports = ['READY_FOR_REVIEW', withEvidence('CLEAN'), 'INCOMPLETE'];
    const result = await runWorkflow({ ...BASE, task: 'Synthetic', computeCandidate: identity, runStage: async request => {
      if (request.stage === 'VERIFY') {
        mkdirSync(join(repository, 'ignored'));
        writeFileSync(join(repository, 'ignored/report.txt'), 'Diagnostic output');
        if (mutateSource) writeFileSync(join(repository, 'tracked.txt'), 'Forbidden mutation');
      }
      return reports.shift()!;
    } });
    assert.equal(result.status, 'INCOMPLETE');
    assert.equal(Boolean(result.checkpoint), !mutateSource);
  }
});

test('resume retains repair history and budget, reassesses human evidence and requires PASS', async () => {
  const paused = await scripted(['READY_FOR_REVIEW', 'FINDINGS', 'READY_FOR_REVIEW', 'CLEAN', 'INCOMPLETE']).result;
  assert.equal(paused.checkpoint?.nextStage, 'VERIFY');
  assert.equal(paused.checkpoint?.repairRounds, 1);
  const requests: Request[] = [];
  const resume = (checkpoint: NonNullable<typeof paused.checkpoint>, reports: string[], humanEvidence?: string) =>
    runWorkflow({ ...BASE, task: 'Synthetic', checkpoint, humanEvidence, computeCandidate: () => CANDIDATE,
      runStage: async request => { requests.push(request); return reports.shift()!; } });
  const again = await resume(paused.checkpoint!, ['INCOMPLETE'], 'Manual macOS UI acceptance passed');
  assert.equal(again.checkpoint?.repairRounds, 1);
  assert.deepEqual(requests.map(r => r.stage), ['VERIFY']);
  assert.match(stagePrompt(requests[0], '/project'), /Manual macOS UI acceptance passed/);
  const delivered = await resume(again.checkpoint!, [withEvidence('PASS'), 'DELIVERED']);
  assert.equal(delivered.status, 'DELIVERED');
  assert.deepEqual(requests.map(r => r.stage), ['VERIFY', 'VERIFY', 'DELIVER']);
  assert.equal(requests[1].humanEvidence, 'Manual macOS UI acceptance passed');
  assert.equal(delivered.checkpoint, undefined);
  const failed = await resume(paused.checkpoint!, ['FAIL', 'READY_FOR_REVIEW', withEvidence('CLEAN'), 'INCOMPLETE']);
  assert.equal(failed.checkpoint?.repairRounds, 2);
  assert.equal(failed.checkpoint?.humanEvidence, undefined, 'Fixes invalidate manual evidence');
  const exhausted = await runWorkflow({ ...BASE, task: 'Synthetic', checkpoint: failed.checkpoint!,
    maxRepairRounds: 2, computeCandidate: () => CANDIDATE, runStage: async () => 'FAIL' });
  assert.equal(exhausted.status, 'BLOCKED');
  assert.equal(exhausted.checkpoint, undefined);
});

test('invalid checkpoint histories and stale candidates never invoke a resumed executor', async () => {
  const paused = await scripted(['READY_FOR_REVIEW', 'CLEAN', 'INCOMPLETE']).result;
  for (const checkpoint of [
    { ...paused.checkpoint!, repairRounds: 1 },
    { ...paused.checkpoint!, history: [] },
    { ...paused.checkpoint!, history: paused.history.slice(0, -1) },
    { ...paused.checkpoint!, nextStage: 'DELIVER' as 'VERIFY' },
    { ...paused.checkpoint!, candidate: { ...CANDIDATE, contentId: 'other' } },
  ]) {
    await assert.rejects(runWorkflow({ ...BASE, task: 'Synthetic', checkpoint,
      computeCandidate: () => CANDIDATE, runStage: async () => assert.fail('Must not invoke') }));
  }
  const stale = await runWorkflow({ ...BASE, task: 'Synthetic', checkpoint: paused.checkpoint,
    computeCandidate: () => ({ ...CANDIDATE, contentId: 'changed' }), runStage: async () => assert.fail('Must not invoke') });
  assert.match(stale.reason, /Candidate changed before VERIFY/);
  assert.equal(stale.checkpoint, undefined);
});

function pausedCli(t: TestContext, executor?: 'codex' | 'claude') {
  const fixture = remoteFixture(t);
  const { repository } = fixture;
  const root = dirname(repository);
  for (const skill of new Set(Object.values(ROLES).map(role => role.skill))) {
    const directory = join(repository, '.agents/skills', skill);
    mkdirSync(directory, { recursive: true });
    writeFileSync(join(directory, 'SKILL.md'), 'Synthetic skill');
  }
  const log = join(root, 'calls.jsonl');
  const fake = join(root, 'fake-codex');
  writeFileSync(fake, `#!/usr/bin/env node
const fs = require('node:fs');
const input = fs.readFileSync(0, 'utf8');
const stage = input.match(/Execute only stage ([A-Z_]+)/)[1];
const log = ${JSON.stringify(log)};
const previous = fs.existsSync(log) ? fs.readFileSync(log, 'utf8') : '';
const args = process.argv.slice(2);
fs.appendFileSync(log, JSON.stringify({stage, input, executor: args.includes('--print') ? 'claude' : 'codex'}) + '\\n');
let status = stage === 'REVIEW' ? (previous.includes('"stage":"REVIEW"') ? 'CLEAN' : 'FINDINGS')
  : stage === 'VERIFY' ? (input.includes('Manual acceptance passed') ? 'PASS' : 'INCOMPLETE')
  : stage === 'DELIVER' ? 'DELIVERED' : 'READY_FOR_REVIEW';
const fence = String.fromCharCode(96).repeat(3);
if (['CLEAN', 'PASS'].includes(status)) status += '\\n' + fence + 'delivery-handoff\\n' + JSON.stringify({checks:['Synthetic checks passed'], limitations:[]}) + '\\n' + fence;
if (args.includes('--print')) console.log(JSON.stringify({type: 'result', subtype: 'success', is_error: false, result: status}));
else fs.writeFileSync(args[args.indexOf('--output-last-message') + 1], status);
`);
  chmodSync(fake, 0o755);
  const script = join(dirname(fileURLToPath(import.meta.url)), 'task-orchestrator.ts');
  const cli = (...args: string[]) => spawnSync(process.execPath, [script, ...args, '--codex', fake, '--claude', fake], { encoding: 'utf8' });
  const initial = cli('--repo', repository, '--task', 'Synthetic resume', ...(executor ? ['--executor', executor] : []));
  assert.equal(initial.status, 1, initial.stderr);
  const runDirectory = initial.stdout.match(/Private run directory: (.+)/)![1];
  t.after(() => rmSync(runDirectory, { recursive: true, force: true }));
  const stateFile = join(runDirectory, 'state.json');
  const state = () => JSON.parse(readFileSync(stateFile, 'utf8'));
  const calls = () => readFileSync(log, 'utf8').trim().split('\n').map(line => JSON.parse(line));
  return { ...fixture, cli, calls, runDirectory, stateFile, state, root };
}

test('CLI resumes a private checkpoint from VERIFY and consumes it after delivery', t => {
  if (process.platform === 'win32') { t.skip('Executable fixture uses a POSIX shebang'); return; }
  const fixture = pausedCli(t);
  const { cli, runDirectory, state, stateFile, calls, root } = fixture;
  assert.equal(state().checkpoint.repairRounds, 1);
  assert.equal(state().checkpoint.nextStage, 'VERIFY');
  assert.equal(state().executor, 'codex');
  // States written before executor selection have no executor field and resume with Codex.
  const { executor: _executor, ...legacy } = state();
  writeFileSync(stateFile, JSON.stringify(legacy, null, 2));
  const snapshot = readFileSync(join(runDirectory, 'state.json'), 'utf8');
  const dryRun = cli('--resume', runDirectory, '--dry-run');
  assert.equal(dryRun.status, 0, dryRun.stderr);
  assert.deepEqual(JSON.parse(dryRun.stdout).stages.map((stage: { stage: Stage }) => stage.stage), ['VERIFY', 'DELIVER']);
  assert.equal(readFileSync(join(runDirectory, 'state.json'), 'utf8'), snapshot);
  assert.equal(calls().length, 5);
  const paused = cli('--resume', runDirectory);
  assert.equal(paused.status, 1, paused.stderr);
  assert.equal(state().checkpoint.history.length, 6);
  const evidence = join(root, 'manual-evidence.md');
  writeFileSync(evidence, 'Manual acceptance passed: macOS; focus, Apply, Cancel and Escape checked.');
  const resumed = cli('--resume', runDirectory, '--human-evidence', evidence);
  assert.equal(resumed.status, 0, resumed.stderr);
  assert.deepEqual(calls().map(call => call.stage), ['IMPLEMENT', 'REVIEW', 'IMPLEMENT_FIXES', 'REVIEW', 'VERIFY', 'VERIFY', 'VERIFY', 'DELIVER']);
  assert.equal(state().checkpoint, null);
  assert.ok(calls().every(call => call.executor === 'codex'));
  const before = calls().length;
  assert.equal(cli('--resume', runDirectory).status, 1);
  assert.equal(calls().length, before, 'Completed delivery must never replay');
});

test('CLI runs and resumes a Claude Code workflow with the executor saved in its checkpoint', t => {
  if (process.platform === 'win32') { t.skip('Executable fixture uses a POSIX shebang'); return; }
  const { cli, runDirectory, state, calls, root } = pausedCli(t, 'claude');
  assert.equal(state().executor, 'claude');
  assert.equal(state().checkpoint.nextStage, 'VERIFY');
  assert.ok(readdirSync(runDirectory).some(name => /^\d+-REVIEW-/.test(name)
    && readFileSync(join(runDirectory, name, 'output.json'), 'utf8').includes('"type":"result"')));
  const dryRun = cli('--resume', runDirectory, '--dry-run');
  assert.equal(dryRun.status, 0, dryRun.stderr);
  const plan = JSON.parse(dryRun.stdout);
  assert.equal(plan.executor, 'claude');
  assert.equal(plan.stages[0].model, CLAUDE_MODELS.VERIFY.model);
  assert.equal(cli('--resume', runDirectory, '--executor', 'codex').status, 1);
  const evidence = join(root, 'manual-evidence.md');
  writeFileSync(evidence, 'Manual acceptance passed: macOS; focus, Apply, Cancel and Escape checked.');
  const resumed = cli('--resume', runDirectory, '--human-evidence', evidence);
  assert.equal(resumed.status, 0, resumed.stderr);
  assert.deepEqual(calls().map(call => call.stage), ['IMPLEMENT', 'REVIEW', 'IMPLEMENT_FIXES', 'REVIEW', 'VERIFY', 'VERIFY', 'DELIVER']);
  assert.ok(calls().every(call => call.executor === 'claude'));
  assert.ok(calls().every(call => call.input.startsWith('Read ')));
  assert.equal(state().executor, 'claude');
  assert.equal(state().checkpoint, null);
});

test('CLI rejects changed source, branch, remote base, locked runs and policy overrides before execution', t => {
  if (process.platform === 'win32') { t.skip('Executable fixture uses a POSIX shebang'); return; }
  const { cli, runDirectory, calls, repository, git, root } = pausedCli(t);
  const before = calls().length;
  for (const args of [['--skip-verification'], ['--task', 'Other'], ['--max-repair-rounds=3'], ['--base', 'origin/main'], ['--repo', repository], ['--executor', 'codex']]) {
    assert.equal(cli('--resume', runDirectory, ...args).status, 1);
  }
  mkdirSync(join(runDirectory, 'active.lock'));
  assert.equal(cli('--resume', runDirectory).status, 1);
  rmSync(join(runDirectory, 'active.lock'), { recursive: true });
  writeFileSync(join(repository, 'tracked.txt'), 'Modified source');
  assert.match(cli('--resume', runDirectory).stderr, /Checkpoint candidate, branch or remote base changed/);
  git('restore', 'tracked.txt');
  git('switch', '-c', 'chore/other');
  assert.equal(cli('--resume', runDirectory).status, 1);
  git('switch', 'chore/synthetic-task');
  git('commit', '--allow-empty', '-m', 'Advance remote main');
  git('push', 'origin', 'HEAD:refs/heads/main');
  assert.equal(cli('--resume', runDirectory).status, 1);
  assert.equal(calls().length, before);
  const evidence = join(root, 'empty.md');
  writeFileSync(evidence, '');
  assert.equal(cli('--resume', runDirectory, '--human-evidence', evidence).status, 1);
});


test('CLI consumes a checkpoint when resumed execution fails, without blind retry', t => {
  if (process.platform === 'win32') { t.skip('Executable fixture uses a POSIX shebang'); return; }
  const { cli, runDirectory, state, root, calls } = pausedCli(t);
  writeFileSync(join(root, 'fake-codex'), '#!/usr/bin/env node\nprocess.exit(7);\n');
  assert.equal(cli('--resume', runDirectory).status, 1);
  assert.equal(state().checkpoint, null);
  assert.equal(cli('--resume', runDirectory).status, 1);
  assert.equal(calls().length, 5);
});

test('JavaFX suite support requires a POSIX wrapper and, on Linux, a display and sleep inhibitors', t => {
  const root = mkdtempSync(join(tmpdir(), 'fractallens-fx-support-test-'));
  t.after(() => rmSync(root, { recursive: true, force: true }));
  const partial = join(root, 'partial');
  const complete = join(root, 'complete');
  for (const [directory, commands] of [[partial, ['systemd-inhibit']], [complete, ['systemd-inhibit', 'gnome-session-inhibit']]] as const) {
    mkdirSync(directory);
    for (const command of commands) writeFileSync(join(directory, command), '#!/bin/sh\n', { mode: 0o755 });
  }
  assert.equal(fxSuiteSupported('darwin', {}), true);
  assert.equal(fxSuiteSupported('win32', { DISPLAY: ':0', PATH: complete }), false);
  assert.equal(fxSuiteSupported('linux', { PATH: complete }), false);
  assert.equal(fxSuiteSupported('linux', { DISPLAY: ':0', PATH: partial }), false);
  assert.equal(fxSuiteSupported('linux', { DISPLAY: ':0', PATH: complete }), process.platform !== 'win32');
  assert.equal(fxSuiteSupported('linux', { WAYLAND_DISPLAY: 'wayland-0', PATH: complete }), process.platform !== 'win32');
});

test('orchestrator runs fx-suite outside the agent before VERIFY only for build-relevant candidates', { skip: process.platform === 'win32' && 'POSIX JavaFX wrapper' }, async t => {
  const { repository, git } = gitFixture(t);
  mkdirSync(join(repository, 'scripts/ci'), { recursive: true });
  writeFileSync(join(repository, 'scripts/ci/run-fx-tests'), '#!/bin/sh\necho "Tests run: 3, Failures: 0, Errors: 0, Skipped: 0"\n');
  chmodSync(join(repository, 'scripts/ci/run-fx-tests'), 0o755);
  git('add', '--all');
  git('commit', '-m', 'Synthetic JavaFX wrapper');
  const baseRevision = git('rev-parse', 'HEAD');
  const root = realpathSync(mkdtempSync(join(tmpdir(), 'fractallens-fx-suite-test-')));
  t.after(() => rmSync(root, { recursive: true, force: true }));
  const fake = join(root, 'executor.cjs');
  writeFileSync(fake, `const fs = require('node:fs');
const args = process.argv.slice(2);
const output = args[args.indexOf('--output-last-message') + 1];
fs.writeFileSync(output + '.input', fs.readFileSync(0, 'utf8'));
fs.writeFileSync(output, 'INCOMPLETE\\nSynthetic report');
`);
  const registry = (runDirectory: string) => join(runDirectory, 'evidence', 'checks.json');
  const request = (stage: Stage) => ({ ...BASE, baseRevision, stage, task: 'Synthetic', verificationRequired: true, repairRound: 0, maxRepairRounds: 3, handoffs: [] });
  const prompt = (runDirectory: string, stage: Stage) => readFileSync(join(runDirectory, readdirSync(runDirectory).find(name => name.includes(`-${stage}-`))!, 'report.md.input'), 'utf8');

  writeFileSync(join(repository, 'notes.md'), 'Documentation-only candidate\n');
  const docsRun = realpathSync(mkdtempSync(join(root, 'docs-')));
  assert.equal(validationGate(repository, docsRun, baseRevision, 5000)(computeCandidateIdentity(repository, baseRevision), 'run').status, 'PASS');
  await createCodexRunner({ repository, runDirectory: docsRun, command: [process.execPath, fake] })(request('VERIFY'));
  assert.equal(existsSync(registry(docsRun)), false, 'documentation-only candidates must not run fx-suite');
  assert.match(prompt(docsRun, 'VERIFY'), /cannot run here/);

  mkdirSync(join(repository, 'src'));
  writeFileSync(join(repository, 'src/Synthetic.java'), 'class Synthetic {}\n');
  const disabledRun = realpathSync(mkdtempSync(join(root, 'disabled-')));
  await createCodexRunner({ repository, runDirectory: disabledRun, command: [process.execPath, fake] })(request('VERIFY'));
  assert.equal(existsSync(registry(disabledRun)), false, 'the model adapter must not run suites');

  const sourceRun = realpathSync(mkdtempSync(join(root, 'source-')));
  const runner = createCodexRunner({ repository, runDirectory: sourceRun, command: [process.execPath, fake] });
  await runner(request('REVIEW'));
  assert.equal(existsSync(registry(sourceRun)), false, 'REVIEW must not run fx-suite');
  assert.match(prompt(sourceRun, 'REVIEW'), /Do not run Maven builds or tests/);
  writeFileSync(join(repository, 'mvnw'), '#!/bin/sh\necho "Tests run: 2, Failures: 0, Errors: 0, Skipped: 0"\n', { mode: 0o755 });
  const gate = validationGate(repository, sourceRun, baseRevision, 5000, () => true);
  const candidate = computeCandidateIdentity(repository, baseRevision);
  assert.equal(gate(candidate, 'run').status, 'PASS');
  assert.equal(gate(candidate, 'audit').status, 'PASS');
  const executions = () => JSON.parse(readFileSync(registry(sourceRun), 'utf8')).length;
  const executed = executions();
  writeFileSync(join(repository, 'notes.md'), 'Edited after the full suites\n');
  const documented = computeCandidateIdentity(repository, baseRevision);
  assert.notEqual(documented.contentId, candidate.contentId, 'documentation still needs a fresh review');
  assert.equal(gate(documented, 'audit').status, 'PASS');
  assert.equal(gate(documented, 'run').status, 'PASS');
  assert.equal(executions(), executed, 'a documentation edit must not repeat a suite');
  writeFileSync(join(repository, 'src/Synthetic.java'), 'class Synthetic { int changed; }\n');
  assert.equal(gate(computeCandidateIdentity(repository, baseRevision), 'audit').status, 'INCOMPLETE');
  writeFileSync(join(repository, 'src/Synthetic.java'), 'class Synthetic {}\n');
  await runner(request('VERIFY'));
  const evidence = JSON.parse(readFileSync(registry(sourceRun), 'utf8'));
  assert.deepEqual(evidence.map((entry: { checkId: string; result: string; stage: string }) => [entry.checkId, entry.result, entry.stage]), [['portable-clean', 'PASS', 'VERIFY'], ['fx-suite', 'PASS', 'VERIFY'], ...(process.platform === 'darwin' ? [['fx-fallback-suite', 'PASS', 'VERIFY']] : [])]);
  assert.deepEqual(evidence[1].command, ['scripts/ci/run-fx-tests']);
  assert.match(prompt(sourceRun, 'VERIFY'), /PASS fx-suite .*Tests run: 3/);
});

test('an unconfirmed JavaFX check stop ends the workflow before further checks and VERIFY', { skip: process.platform === 'win32' && 'POSIX JavaFX wrapper' }, async t => {
  const { repository, git } = gitFixture(t);
  mkdirSync(join(repository, 'scripts/ci'), { recursive: true });
  writeFileSync(join(repository, 'scripts/ci/run-fx-tests'), '#!/bin/sh\nexec sleep 30\n', { mode: 0o755 });
  mkdirSync(join(repository, 'src/main/java/com/shangin/fractal/ui'), { recursive: true });
  git('add', '--all');
  git('commit', '-m', 'Synthetic JavaFX wrapper');
  writeFileSync(join(repository, 'src/main/java/com/shangin/fractal/ui/Synthetic.java'), 'class Synthetic {}\n');
  const root = realpathSync(mkdtempSync(join(tmpdir(), 'fractallens-fx-unstopped-test-')));
  t.after(() => rmSync(root, { recursive: true, force: true }));
  const bin = join(root, 'failing-ps');
  mkdirSync(bin);
  writeFileSync(join(bin, 'ps'), '#!/bin/sh\necho "ps: Operation not permitted" >&2\nexit 1\n', { mode: 0o755 });
  const original = process.env.PATH;
  t.after(() => { process.env.PATH = original; });
  process.env.PATH = `${bin}:${original}`;
  writeFileSync(join(repository, 'mvnw'), '#!/bin/sh\necho "Tests run: 2, Failures: 0, Errors: 0, Skipped: 0"\n', { mode: 0o755 });
  git('add', 'mvnw');
  git('commit', '-m', 'Synthetic portable wrapper');
  const run = (directory: string) => validationGate(repository, directory, 'HEAD', 300, () => true)(computeCandidateIdentity(repository, 'HEAD'), 'run');
  const runDirectory = realpathSync(mkdtempSync(join(root, 'run-')));
  assert.throws(() => run(runDirectory),
    /fx-suite process tree stop not confirmed/);
  const evidence = JSON.parse(readFileSync(join(runDirectory, 'evidence', 'checks.json'), 'utf8'));
  assert.deepEqual(evidence.map((entry: { checkId: string; result: string }) => [entry.checkId, entry.result]), [['portable-suite', 'PASS'], ['fx-suite', 'INCOMPLETE']]);
  // Fail the registry write only once the JavaFX command starts.
  const unwritable = realpathSync(mkdtempSync(join(root, 'unwritable-')));
  writeFileSync(join(repository, 'scripts/ci/run-fx-tests'), '#!/bin/sh\nmkdir "' + join(unwritable, 'evidence', 'checks.json.tmp') + '"\nexec sleep 30\n');
  assert.throws(() => run(unwritable), /fx-suite process tree stop not confirmed; evidence was not recorded/);
  assert.equal(JSON.parse(readFileSync(join(unwritable, 'evidence', 'checks.json'), 'utf8')).length, 1);
});

test('implementation prompts route JavaFX tests by executor', () => {
  const request = { ...BASE, stage: 'IMPLEMENT' as Stage, task: 'Synthetic', verificationRequired: true, repairRound: 0, maxRepairRounds: 3, handoffs: [] };
  const codex = stagePrompt(request, '/repository', 'codex');
  assert.match(codex, /scripts\/ci\/run-fx-tests/);
  assert.match(codex, /requesting escalated execution/);
  assert.doesNotMatch(codex, /cannot run here/);
  // Unattended Claude Code denies the confirmation-gated wrapper, so it must not be told to run it.
  const claude = stagePrompt(request, '/repository', 'claude');
  assert.match(claude, /JavaFX tests cannot run: the project settings require interactive confirmation for scripts\/ci\/run-fx-tests/);
  assert.match(claude, /Do not attempt JavaFX tests/);
  assert.doesNotMatch(claude, /escalated execution/);
  for (const text of [codex, claude]) {
    assert.match(text, /After CLEAN, even with --skip-verification, the orchestrator itself runs fx-suite/);
    assert.match(text, /explicit affected FxTest class selectors even with --fallback/);
    assert.match(text, /No full portable, JavaFX or fallback runs or direct equivalents before CLEAN/);
  }
});

test('orchestrator selects JavaFX checks from candidate paths and platform', t => {
  const { repository, git } = gitFixture(t);
  const checks = (platform: NodeJS.Platform) => requiredChecks(
    git('ls-files', '--others', '--exclude-standard').split('\n'), platform).filter(id => id.startsWith('fx-'));
  writeFileSync(join(repository, 'notes.md'), 'Documentation-only candidate\n');
  assert.deepEqual(checks('darwin'), []);
  mkdirSync(join(repository, 'src/main/java/com/shangin/fractal/render'), { recursive: true });
  writeFileSync(join(repository, 'src/main/java/com/shangin/fractal/render/Synthetic.java'), 'class Synthetic {}\n');
  assert.deepEqual(checks('darwin'), ['fx-suite']);
  mkdirSync(join(repository, 'src/main/java/com/shangin/fractal/ui'), { recursive: true });
  writeFileSync(join(repository, 'src/main/java/com/shangin/fractal/ui/Synthetic.java'), 'class Synthetic {}\n');
  assert.deepEqual(checks('darwin'), ['fx-suite', 'fx-fallback-suite']);
  assert.deepEqual(checks('linux'), ['fx-suite']);
  rmSync(join(repository, 'src'), { recursive: true });
  mkdirSync(join(repository, 'scripts/macos'), { recursive: true });
  writeFileSync(join(repository, 'scripts/macos/build-macos-menu'), '#!/bin/sh\n');
  assert.deepEqual(checks('darwin'), ['fx-suite', 'fx-fallback-suite']);
});

test('the minimum validation plan includes build, GPU and script obligations', () => {
  assert.deepEqual(requiredChecks(['README.md', 'scripts/macos/README.md']), []);
  assert.ok(requiredChecks(['src/NOTES.md']).includes('portable-suite'), 'BuildInputsTest must see Markdown in the build input');
  assert.deepEqual(requiredChecks(['pom.xml'], 'darwin'), ['portable-clean', 'fx-suite', 'fx-fallback-suite']);
  assert.deepEqual(requiredChecks(['src/test/java/example/gpu/MandelbrotPrecisionNativeTest.java']),
    ['portable-suite', 'fx-suite', 'gpu-smoke', 'fp32-native']);
  assert.deepEqual(requiredChecks(['scripts/ci/run-ci-tests.ps1', 'scripts/orchestration/check.ts']),
    ['portable-clean', 'orchestrator-tests', 'ci-tests', 'ci-fx-tests', 'ci-powershell']);
  assert.deepEqual(requiredChecks(['scripts/quality/tool.py', 'scripts/quality/test_tool.py']), ['quality-tests']);
});

test('missing results and required skips are not passes', () => {
  const partial = 'Tests run: 3, Failures: 0, Errors: 0, Skipped: 1';
  for (const id of ['portable-suite', 'fx-suite', 'fx-fallback-suite', 'gpu-smoke']) {
    assert.ok(coverageGap(id, partial, ''));
    assert.ok(coverageGap(id, partial.replace('3', '1'), ''));
    assert.ok(coverageGap(id, 'exit 0', ''));
  }
  assert.equal(coverageGap('portable-suite', partial, partial + ', Time elapsed: 0 s -- in example.WindowFxTest'), false);
  assert.ok(coverageGap('orchestrator-tests', '3 tests, 2 passed, 0 failed, 1 skipped', ''));
  assert.ok(coverageGap('quality-tests', '', 'OK (skipped=1)'));
  assert.ok(coverageGap('quality-tests', '', ''));
  assert.ok(coverageGap('fx-fallback-suite', partial, partial + ', Time elapsed: 0 s -- in example.DialogRoutingFallbackFxTest'));
});

test('text parameter checks may skip only their AppKit cases, and only outside macOS', () => {
  const gap = (skipped: number, platform: NodeJS.Platform) => {
    const total = 'Tests run: 6, Failures: 0, Errors: 0, Skipped: ' + skipped;
    return coverageGap('fx-suite', total, total + ', Time elapsed: 0 s -- in com.shangin.fractal.ui.TextParameterCheckFxTest', platform);
  };
  for (const platform of ['linux', 'win32'] as const) {
    assert.equal(gap(3, platform), false, platform);
    assert.ok(gap(4, platform), platform);
  }
  assert.equal(gap(0, 'darwin'), false);
  assert.ok(gap(1, 'darwin'));
});

for (const verificationRequired of [true, false]) {
  test('post-CLEAN regression consumes a repair and requires a new review, verify=' + verificationRequired, async () => {
    let revision = 0;
    const events: string[] = [];
    const result = await runWorkflow({ ...BASE, task: 'Regression', verificationRequired, maxRepairRounds: 1,
      computeCandidate: () => ({ ...CANDIDATE, contentId: String(revision) }),
      validate: (candidate, mode) => {
        events.push(mode + candidate.contentId);
        return revision === 1 ? { status: 'FAIL', summary: 'regression outside focused selection' } : validate();
      },
      runStage: async request => {
        events.push(request.stage);
        if (request.stage === 'IMPLEMENT_FIXES') assert.match(request.handoffs[0].report, /outside focused/);
        if (request.stage.startsWith('IMPLEMENT')) { revision++; return 'READY_FOR_REVIEW'; }
        if (request.stage === 'REVIEW') return withEvidence('CLEAN');
        if (request.stage === 'VERIFY') return withEvidence('PASS');
        return 'DELIVERED';
      } });
    assert.equal(result.status, 'DELIVERED', result.reason);
    assert.equal(result.repairRounds, 1);
    assert.deepEqual(events, ['IMPLEMENT', 'REVIEW', 'run1', 'IMPLEMENT_FIXES', 'REVIEW', 'run2',
      ...(verificationRequired ? ['VERIFY'] : []), 'audit2', 'DELIVER']);
  });

  test('missing checks, changed candidates and exhausted budget block delivery, verify=' + verificationRequired, async () => {
    for (const cause of ['missing', 'audit', 'changed', 'failed']) {
      let candidate = CANDIDATE;
      const calls: Stage[] = [];
      const result = await runWorkflow({ ...BASE, task: 'Gate', verificationRequired, maxRepairRounds: 0,
        computeCandidate: () => candidate, validate: (_, mode) => {
          if (cause === 'changed') candidate = { ...CANDIDATE, contentId: 'changed' };
          if (cause === 'failed') return { status: 'FAIL', summary: cause };
          return cause === 'missing' || cause === mode ? { status: 'INCOMPLETE', summary: cause } : validate();
        }, runStage: async ({ stage }) => {
          calls.push(stage);
          return stage === 'IMPLEMENT' ? 'READY_FOR_REVIEW' : withEvidence(stage === 'REVIEW' ? 'CLEAN' : 'PASS');
        } });
      assert.equal(result.status, cause === 'failed' ? 'BLOCKED' : 'INCOMPLETE');
      assert.equal(calls.includes('DELIVER'), false);
      assert.equal(Boolean(result.checkpoint), verificationRequired && cause === 'missing');
      if (result.checkpoint) {
        const resumed = await runWorkflow({ ...BASE, task: 'Gate', checkpoint: result.checkpoint, maxRepairRounds: 0,
          computeCandidate: () => CANDIDATE, validate: () => ({ status: 'INCOMPLETE', summary: 'still missing' }),
          runStage: async () => assert.fail('missing evidence cannot advance') });
        assert.ok(resumed.checkpoint);
        assert.match(resumed.history.at(-1)!.report, /still missing/);
      }
    }
  });
}

test('macOS UI revisions count actual focused and full commands through delivery and resume',
  { skip: process.platform !== 'darwin' && 'macOS fallback fixture' }, async t => {
    const { repository, git } = gitFixture(t);
    const root = dirname(repository);
    const log = join(root, 'commands');
    const ui = 'src/main/java/com/shangin/fractal/ui';
    mkdirSync(join(repository, ui), { recursive: true });
    mkdirSync(join(repository, 'scripts/ci'), { recursive: true });
    for (const file of ['mvnw', 'scripts/ci/run-fx-tests']) {
      writeFileSync(join(repository, file), '#!/bin/sh\necho "' + file + ' $*" >> "' + log +
        '"\necho "Tests run: 2, Failures: 0, Errors: 0, Skipped: 0"\n', { mode: 0o755 });
    }
    git('add', '--all');
    git('commit', '-m', 'Synthetic command counters');
    const baseRevision = git('rev-parse', 'HEAD');
    const commands = () => readFileSync(log, 'utf8').trim().split('\n').map(line => line.trimEnd());
    const focused = ['mvnw -Dtest=SceneTest test', 'scripts/ci/run-fx-tests MainMenuBarFxTest',
      'scripts/ci/run-fx-tests --fallback MainMenuBarFxTest'];
    const full = ['mvnw --batch-mode --no-transfer-progress test', 'scripts/ci/run-fx-tests', 'scripts/ci/run-fx-tests --fallback'];
    for (const rounds of [0, 2]) {
      writeFileSync(log, '');
      const directory = mkdtempSync(join(root, 'run-'));
      const reviewed = new Set<string>();
      let paused = false;
      const options = { ...BASE, task: 'UI', baseRevision, validate: validationGate(repository, directory, baseRevision, 5000),
        computeCandidate: () => computeCandidateIdentity(repository, baseRevision),
        runStage: async ({ stage, repairRound, candidate, validationSummary }: Request) => {
          if (stage.startsWith('IMPLEMENT')) {
            writeFileSync(join(repository, ui, 'Menu.java'), 'class Menu { int revision = ' + repairRound + '; }');
            for (const command of focused) {
              const [file, ...args] = command.split(' ');
              assert.equal(spawnSync(join(repository, file), args, { cwd: repository }).status, 0);
            }
            return 'READY_FOR_REVIEW';
          }
          if (stage === 'REVIEW') {
            reviewed.add(candidate!.contentId);
            assert.deepEqual(commands(), Array(repairRound + 1).fill(focused).flat());
            return repairRound < rounds ? 'FINDINGS' : withEvidence('CLEAN');
          }
          assert.equal(validationSummary, ['portable-suite', 'fx-suite', 'fx-fallback-suite']
            .map(id => id + (paused ? ' CACHED' : ' FRESH')).join(', '));
          if (stage === 'VERIFY' && !paused) { paused = true; return 'INCOMPLETE'; }
          return stage === 'VERIFY' ? withEvidence('PASS') : 'DELIVERED';
        } };
      const first = await runWorkflow(options);
      assert.ok(first.checkpoint, first.reason);
      const resumed = await runWorkflow({ ...options, checkpoint: first.checkpoint });
      assert.equal(resumed.status, 'DELIVERED', resumed.reason);
      assert.equal(reviewed.size, rounds + 1);
      assert.deepEqual(commands(), [...Array(rounds + 1).fill(focused).flat(), ...full]);
      const records = JSON.parse(readFileSync(join(directory, 'evidence/checks.json'), 'utf8'));
      assert.equal(records.length, 3);
      rmSync(join(directory, 'evidence', records[0].log));
      assert.equal(options.validate(options.computeCandidate(), 'audit').status, 'INCOMPLETE');
    }
  });

test('a failure only in the full command blocks the first candidate and is rerun after repair',
  { skip: process.platform === 'win32' && 'POSIX JavaFX wrapper' }, async t => {
    const { repository, git } = gitFixture(t);
    const runDirectory = mkdtempSync(join(dirname(repository), 'repair-'));
    mkdirSync(join(repository, 'scripts/ci'), { recursive: true });
    mkdirSync(join(repository, 'src'));
    const pass = 'echo "Tests run: 1, Failures: 0, Errors: 0, Skipped: 0"\n';
    writeFileSync(join(repository, 'scripts/ci/run-fx-tests'), '#!/bin/sh\n' + pass, { mode: 0o755 });
    writeFileSync(join(repository, 'mvnw'), '#!/bin/sh\n' +
      'if [ "$1" != "-Dtest=FocusedTest" ] && grep -q broken src/fixture; then exit 1; fi\n' + pass, { mode: 0o755 });
    git('add', '--all');
    git('commit', '-m', 'Synthetic regression');
    const baseRevision = git('rev-parse', 'HEAD');
    const stages: Stage[] = [];
    const result = await runWorkflow({ ...BASE, task: 'Repair', baseRevision, verificationRequired: false,
      validate: validationGate(repository, runDirectory, baseRevision, 5000, () => true),
      computeCandidate: () => computeCandidateIdentity(repository, baseRevision),
      runStage: async ({ stage, repairRound }) => {
        stages.push(stage);
        if (stage.startsWith('IMPLEMENT')) {
          writeFileSync(join(repository, 'src/fixture'), repairRound ? 'fixed' : 'broken');
          assert.equal(spawnSync('./mvnw', ['-Dtest=FocusedTest', 'test'], { cwd: repository }).status, 0);
          return 'READY_FOR_REVIEW';
        }
        return stage === 'REVIEW' ? withEvidence('CLEAN') : 'DELIVERED';
      } });
    assert.equal(result.status, 'DELIVERED', result.reason);
    assert.deepEqual(stages, ['IMPLEMENT', 'REVIEW', 'IMPLEMENT_FIXES', 'REVIEW', 'DELIVER']);
    const records = JSON.parse(readFileSync(join(runDirectory, 'evidence/checks.json'), 'utf8'));
    assert.deepEqual(records.map((entry: { result: string }) => entry.result), ['FAIL', 'PASS', 'PASS']);
    assert.notEqual(records[0].candidate.contentId, records[1].candidate.contentId);
  });

test('an unexpected skip in a passing command blocks delivery without spending repairs', async t => {
  // A nested runner must report as an ordinary CLI run, not to this test process.
  const testContext = process.env.NODE_TEST_CONTEXT;
  delete process.env.NODE_TEST_CONTEXT;
  t.after(() => { if (testContext !== undefined) process.env.NODE_TEST_CONTEXT = testContext; });
  const { repository, git } = gitFixture(t);
  const baseRevision = git('rev-parse', 'HEAD');
  const scripts = join(repository, 'scripts/orchestration');
  mkdirSync(scripts, { recursive: true });
  const passing = "require('node:test')('synthetic', () => {});\n";
  writeFileSync(join(scripts, 'test_validation_evidence.ts'), passing);
  for (const skips of [false, true]) {
    writeFileSync(join(scripts, 'test_task_orchestrator.ts'), passing
      + (skips ? "require('node:test')('required coverage', { skip: 'unexpected' }, () => {});\n" : ''));
    for (const verificationRequired of [true, false]) {
      const runDirectory = mkdtempSync(join(dirname(repository), 'skip-'));
      const validate = validationGate(repository, runDirectory, baseRevision, 30_000);
      const stages: Stage[] = [];
      const result = await runWorkflow({ ...BASE, task: 'Skip', baseRevision, verificationRequired, validate,
        computeCandidate: () => computeCandidateIdentity(repository, baseRevision),
        runStage: async ({ stage }) => {
          stages.push(stage);
          if (stage === 'IMPLEMENT') return 'READY_FOR_REVIEW';
          return stage === 'DELIVER' ? 'DELIVERED' : withEvidence(stage === 'REVIEW' ? 'CLEAN' : 'PASS');
        } });
      const [record] = JSON.parse(readFileSync(join(runDirectory, 'evidence/checks.json'), 'utf8'));
      assert.equal(record.result, 'PASS', record.summary);
      assert.equal(result.repairRounds, 0);
      if (!skips) {
        assert.equal(result.status, 'DELIVERED', result.reason);
        continue;
      }
      assert.equal(result.status, 'INCOMPLETE');
      assert.deepEqual(stages, ['IMPLEMENT', 'REVIEW']);
      assert.match(result.history.at(-1)!.report, /required coverage and skips: orchestrator-tests: .* 1 skipped/);
      assert.equal(Boolean(result.checkpoint), verificationRequired);
      // The delivery audit rereads the same log and must reach the same decision.
      assert.equal(validate(computeCandidateIdentity(repository, baseRevision), 'audit').status, 'INCOMPLETE');
    }
  }
});

test('macOS Surefire summaries accept only the opt-ins for that JavaFX mode', () => {
  const totals = (tests: number, skipped: number) => 'Tests run: ' + tests + ', Failures: 0, Errors: 0, Skipped: ' + skipped;
  const row = (name: string, tests: number, skipped: number) =>
    '[WARNING] ' + totals(tests, skipped) + ', Time elapsed: 1 s -- in com.shangin.fractal.ui.' + name;
  // Skipped classes from the 562-test macOS report and the isolated MainMenuBar run.
  const normal = [row('DialogRoutingFallbackFxTest', 3, 3), row('FractalResizeFxTest', 65, 3),
    row('MacContextMenuFxTest', 4, 1), row('JuliaGpuModeFxTest', 163, 1)].join('\n');
  const menu = row('MainMenuBarFxTest', 45, 1);
  assert.equal(coverageGap('fx-suite', totals(562, 8), normal, 'darwin'), false);
  assert.equal(coverageGap('fx-fallback-suite', totals(45, 1), menu, 'darwin'), false);
  assert.ok(coverageGap('fx-suite', totals(45, 1), menu, 'darwin'));
  assert.ok(coverageGap('fx-suite', totals(562, 9), normal + '\n' + menu, 'darwin'));
  assert.ok(coverageGap('fx-suite', totals(163, 2), row('JuliaGpuModeFxTest', 163, 2), 'darwin'));
  assert.ok(coverageGap('fx-fallback-suite', totals(163, 1), row('JuliaGpuModeFxTest', 163, 1), 'darwin'));
  assert.ok(coverageGap('fx-fallback-suite', totals(45, 2), row('MainMenuBarFxTest', 45, 2), 'darwin'));
  assert.ok(coverageGap('fx-fallback-suite', totals(45, 1), menu, 'linux'));
  assert.equal(coverageGap('fx-suite', totals(45, 1), menu, 'linux'), false);
  assert.ok(coverageGap('fx-suite', totals(562, 8), normal.replace('.ui.', '.other.'), 'darwin'));
  assert.ok(coverageGap('fx-suite', totals(562, 8), normal.replace('JuliaGpuModeFxTest', 'OtherFxTest'), 'darwin'));
  assert.ok(coverageGap('fx-suite', totals(562, 9), normal + '\n' + row('JuliaGpuModeFxTest', 163, 1), 'darwin'));
});

test('packaging accepts only the named Windows-only skip on other hosts', () => {
  const output = "test_package_cleanup_removes_read_only_launcher_before_next_build (__main__.PackageRuntimeContractTest) " +
    "... skipped 'Windows read-only deletion semantics'\nRan 18 tests in 3.491s\n\nOK (skipped=1)\n";
  for (const os of ['darwin', 'linux'] as const) {
    assert.equal(coverageGap('packaging-tests', '', output, os), false);
    assert.ok(coverageGap('packaging-tests', '', output.replace('skipped=1', 'skipped=2'), os));
    assert.ok(coverageGap('packaging-tests', '', output.replace('test_package_cleanup', 'test_other'), os));
    assert.ok(coverageGap('quality-tests', '', output, os));
  }
  assert.ok(coverageGap('packaging-tests', '', output, 'win32'));
  assert.equal(coverageGap('packaging-tests', '', 'Ran 18 tests in 3.5s\nOK\n', 'win32'), false);
});

test('FP32 validation follows the probe, precision shader, kernel and gate', () => {
  for (const path of ['main/resources/com/shangin/fractal/gpu/mandelbrot-precision.comp',
    'main/java/com/shangin/fractal/gpu/VulkanMandelbrotKernel.java',
    'main/java/com/shangin/fractal/gpu/MandelbrotPrecisionGate.java',
    'test/java/com/shangin/fractal/gpu/VulkanMandelbrotProbe.java']) {
    assert.deepEqual(requiredChecks(['src/' + path]), ['portable-suite', 'fx-suite', 'gpu-smoke', 'fp32-native'], path);
  }
  assert.ok(!requiredChecks(['src/main/java/com/shangin/fractal/gpu/GpuRuntime.java']).includes('fp32-native'));
});

test('unavailable desktop requires resumed independent verification and preserves all other checks', async t => {
  const { repository, git } = gitFixture(t);
  const root = dirname(repository);
  const runDirectory = mkdtempSync(join(root, 'manual-fx-'));
  const windows = process.platform === 'win32';
  const wrapper = windows ? 'mvnw.cmd' : 'mvnw';
  const pass = 'echo Tests run: 1, Failures: 0, Errors: 0, Skipped: 0';
  writeFileSync(join(repository, wrapper), windows ? '@echo off\r\n' + pass + '\r\n' : '#!/bin/sh\n' + pass + '\n', { mode: 0o755 });
  git('add', '--all');
  git('commit', '-m', 'Synthetic Maven wrapper');
  const baseRevision = git('rev-parse', 'HEAD');
  mkdirSync(join(repository, 'src'));
  writeFileSync(join(repository, 'src/GpuFixture.java'), 'class GpuFixture {}');
  const calls: Request[] = [];
  const options = { ...BASE, task: 'Desktop', baseRevision, maxRepairRounds: 0,
    computeCandidate: () => computeCandidateIdentity(repository, baseRevision),
    validate: validationGate(repository, runDirectory, baseRevision, 5000, () => false, 'darwin'),
    runStage: async (request: Request) => {
      calls.push(request);
      if (request.stage === 'IMPLEMENT') return 'READY_FOR_REVIEW';
      if (request.stage === 'REVIEW') return withEvidence('CLEAN');
      if (request.stage === 'VERIFY') return withEvidence('PASS');
      return 'DELIVERED';
    } };
  const skipped = await runWorkflow({ ...options, verificationRequired: false });
  assert.equal(skipped.status, 'INCOMPLETE');
  assert.equal(skipped.checkpoint, undefined);
  const first = await runWorkflow(options);
  assert.ok(first.checkpoint, first.reason);
  const retry = await runWorkflow({ ...options, checkpoint: first.checkpoint });
  assert.ok(retry.checkpoint);
  assert.deepEqual(calls.map(r => r.stage), ['IMPLEMENT', 'REVIEW', 'IMPLEMENT', 'REVIEW']);
  const resume = { ...options, checkpoint: retry.checkpoint, humanEvidence: 'External fx-suite results' };
  const incomplete = await runWorkflow({ ...resume, runStage: async () => 'INCOMPLETE' });
  assert.ok(incomplete.checkpoint);
  const failed = await runWorkflow({ ...resume, runStage: async () => 'FAIL' });
  assert.equal(failed.status, 'BLOCKED');
  const accepted = await runWorkflow(resume);
  assert.equal(accepted.status, 'DELIVERED', accepted.reason);
  assert.deepEqual(calls.slice(4).map(r => r.stage), ['VERIFY', 'DELIVER']);
  assert.equal(calls[4].humanEvidence, resume.humanEvidence);
  assert.match(calls[4].validationSummary!, /fx-suite/);
  assert.match(calls[4].validationSummary!, /gpu-smoke CACHED/);
  assert.equal(calls[5].humanEvidence, undefined);
  assert.deepEqual(calls[5].handoffs.map(h => h.status), ['CLEAN', 'PASS']);
  const records = JSON.parse(readFileSync(join(runDirectory, 'evidence/checks.json'), 'utf8'));
  const ids = records.map((e: { checkId: string }) => e.checkId);
  assert.deepEqual(ids.filter((id: string) => id !== 'gpu-diagnostics'), ['portable-suite', 'gpu-smoke']);
  const corrupted = await runWorkflow({ ...resume, runStage: async ({ stage }) => {
    assert.equal(stage, 'VERIFY');
    rmSync(join(runDirectory, 'evidence', records[ids.indexOf('gpu-smoke')].log));
    return withEvidence('PASS');
  } });
  assert.equal(corrupted.status, 'INCOMPLETE');
  assert.match(corrupted.reason, /Missing current gpu-smoke/);
});

test('desktop evidence cannot cover a new audit gap, failure or unexpected skip', async () => {
  const paused = await scripted(['READY_FOR_REVIEW', 'CLEAN', 'INCOMPLETE']).result;
  assert.ok(paused.checkpoint);
  for (const issue of ['new fallback gap', 'failure', 'unexpected skip']) {
    const stages: Stage[] = [];
    const result = await runWorkflow({ ...BASE, task: 'Desktop', computeCandidate: () => CANDIDATE,
      checkpoint: paused.checkpoint, humanEvidence: 'External fx-suite results',
      validate: (_, mode) => {
        if (mode === 'audit' && issue !== 'new fallback gap') {
          return { status: issue === 'failure' ? 'FAIL' : 'INCOMPLETE', summary: issue };
        }
        return { status: 'ENVIRONMENT_UNAVAILABLE', summary: 'Missing desktop',
          checks: mode === 'run' ? ['fx-suite'] : ['fx-suite', 'fx-fallback-suite'] };
      },
      runStage: async ({ stage }) => { stages.push(stage); return withEvidence('PASS'); } });
    assert.equal(result.status, 'INCOMPLETE');
    assert.match(result.reason, /Delivery evidence changed/);
    assert.deepEqual(stages, ['VERIFY']);
  }
});

test('GPU platform and device limits pause both native suites without spending repairs', async t => {
  const { repository, git } = gitFixture(t);
  const windows = process.platform === 'win32';
  const root = dirname(repository);
  const run = mkdtempSync(join(root, 'gpu-run-'));
  const absent = 'GpuCapabilityReport[platform=MACOS, state=UNAVAILABLE, devices=[], selectedDevice=Optional.empty, ' +
    'detail=GPU initialization failed: GpuException: No Vulkan 1.1 GPU with a compute queue found]';
  const ready = 'GpuCapabilityReport[platform=MACOS, state=AVAILABLE, devices=[GPU], selectedDevice=Optional[GPU], detail=Ready]';
  const totals = 'echo Tests run: 1, Failures: 0, Errors: 0, Skipped: 0';
  // Change the simulated host without changing the candidate. Either native suite would fail.
  mkdirSync(join(repository, 'ignored'), { recursive: true });
  const device = join(repository, 'ignored/ready');
  const wrapper = windows ? [
    '@echo off', 'if "%1"=="-Pgpu-smoke" exit /b 1', 'if "%1"=="-Pfp32-native" exit /b 1',
    'if not "%1"=="-Pgpu-diagnostics" goto portable',
    'if exist ignored\\ready goto available', 'echo ' + absent, 'echo Native queue healthy: false', 'goto close',
    ':available', 'echo ' + ready, 'echo Native queue healthy: true', ':close', 'echo Shutdown: CLOSED', 'exit /b 0',
    ':portable', totals,
  ].join('\r\n') : [
    '#!/bin/sh', 'case "$1" in', '-Pgpu-smoke|-Pfp32-native) exit 1 ;;', '-Pgpu-diagnostics)',
    'if test -f ignored/ready; then', 'echo "' + ready + '"', 'echo Native queue healthy: true',
    'else', 'echo "' + absent + '"', 'echo Native queue healthy: false', 'fi', 'echo Shutdown: CLOSED ;;',
    '*) ' + totals + ' ;;', 'esac',
  ].join('\n');
  writeFileSync(join(repository, windows ? 'mvnw.cmd' : 'mvnw'), wrapper, { mode: 0o755 });
  git('add', '--all');
  git('commit', '-m', 'Synthetic GPU profiles');
  const baseRevision = git('rev-parse', 'HEAD');
  mkdirSync(join(repository, 'src'));
  writeFileSync(join(repository, 'src/GpuPrecisionNativeTest.java'), 'class GpuPrecisionNativeTest {}');
  const calls: Request[] = [];
  const options = { ...BASE, task: 'GPU', baseRevision, maxRepairRounds: 1,
    computeCandidate: () => computeCandidateIdentity(repository, baseRevision),
    validate: validationGate(repository, run, baseRevision, 5000, () => false, 'darwin'),
    runStage: async (request: Request) => {
      calls.push(request);
      switch (request.stage) {
        case 'IMPLEMENT': return 'READY_FOR_REVIEW';
        case 'REVIEW': return withEvidence('CLEAN');
        case 'VERIFY': return withEvidence('PASS');
        case 'DELIVER': return 'DELIVERED';
        case 'IMPLEMENT_FIXES': return 'BLOCKED';
      }
    } };
  const linux = await runWorkflow({ ...options, validate: validationGate(repository, run, baseRevision, 5000, () => false, 'linux') });
  assert.ok(linux.checkpoint, linux.reason);
  assert.equal(linux.repairRounds, 0);
  assert.match(linux.history.at(-1)!.report, /gpu-smoke, fp32-native/);
  const records = () => JSON.parse(readFileSync(join(run, 'evidence/checks.json'), 'utf8')).map((e: {checkId: string}) => e.checkId);
  assert.deepEqual(records(), ['portable-suite']);
  const paused = await runWorkflow(options);
  assert.ok(paused.checkpoint, paused.reason);
  assert.equal(paused.repairRounds, 0);
  assert.deepEqual(records(), ['portable-suite', 'gpu-diagnostics']);
  const skipped = await runWorkflow({ ...options, verificationRequired: false });
  assert.equal(skipped.status, 'INCOMPLETE');
  assert.equal(skipped.checkpoint, undefined);
  const resume = { ...options, checkpoint: paused.checkpoint, humanEvidence: 'External JavaFX, GPU smoke and FP32 results' };
  const accepted = await runWorkflow(resume);
  assert.equal(accepted.status, 'DELIVERED', accepted.reason);
  assert.deepEqual(calls.slice(-2).map(r => r.stage), ['VERIFY', 'DELIVER']);
  assert.match(calls.at(-2)!.validationSummary!, /gpu-smoke, fp32-native/);
  assert.equal(calls.at(-2)!.humanEvidence, resume.humanEvidence);
  writeFileSync(device, 'available');
  const failed = await runWorkflow(resume);
  assert.equal(failed.status, 'BLOCKED');
  assert.equal(failed.repairRounds, 1);
  assert.equal(calls.at(-1)!.stage, 'IMPLEMENT_FIXES');
  assert.match(calls.at(-1)!.handoffs[0].report, /gpu-smoke/);
  assert.equal(records().at(-1), 'gpu-smoke');
});

test('only explicit Vulkan discovery limits permit external GPU results', () => {
  const report = (detail: string) => 'GpuCapabilityReport[platform=MACOS, state=UNAVAILABLE, devices=[], selectedDevice=Optional.empty, detail=GPU initialization failed: ' +
    detail + ']\r\nNative queue healthy: false\r\nShutdown: CLOSED\r\n';
  for (const reason of ['GpuException: Vulkan 1.1 or newer is required', 'GpuException: vkCreateInstance failed with VkResult -9',
    'UnsatisfiedLinkError: Failed to dynamically load library: missing-moltenvk.dylib(error = null)',
    'UnsatisfiedLinkError: Failed to dynamically load library: vulkan-1.dll']) {
    assert.ok(gpuUnavailable(report(reason)));
    assert.equal(gpuUnavailable(report(reason) + 'Native queue healthy: true\n'), false);
    assert.equal(gpuUnavailable(report(reason).replace('UNAVAILABLE', 'AVAILABLE')), false);
  }
  for (const reason of ['GpuException: vkCreateDevice failed with VkResult -4', 'IllegalStateException: unexpected error',
    'UnsatisfiedLinkError: Failed to dynamically load library: shaderc']) assert.equal(gpuUnavailable(report(reason)), false);
  assert.equal(gpuUnavailable('BUILD FAILURE'), false);
});

test('TAP platform skips require the correct host, exact test, reason and totals', () => {
  const mac = 'ok 1 - macOS UI revisions count actual focused and full commands through delivery and resume # SKIP macOS fallback fixture';
  const posix = 'ok 2 - JavaFX wrapper environment exits yield INCOMPLETE, other nonzero exits FAIL # SKIP POSIX JavaFX wrapper';
  const summary = '106 tests, 105 passed, 0 failed, 1 skipped';
  const gap = (platform: NodeJS.Platform, log: string, totals = summary) => coverageGap('orchestrator-tests', totals, log, platform);
  assert.equal(gap('linux', mac), false);
  assert.equal(gap('win32', mac + '\r\n' + posix, '106 tests, 104 passed, 0 failed, 2 skipped'), false);
  assert.ok(gap('darwin', mac));
  assert.ok(gap('linux', posix));
  assert.ok(gap('linux', mac.replace('macOS fallback fixture', 'unexpected')));
  assert.ok(gap('win32', posix.replace('environment exits', 'other checks')));
  assert.ok(gap('linux', mac + '\n' + mac, '106 tests, 104 passed, 0 failed, 2 skipped'));
  assert.ok(gap('linux', mac, '106 tests, 104 passed, 0 failed, 1 skipped'));
  assert.ok(gap('linux', mac, '106 tests, 106 passed, 0 failed, 0 skipped'));
});

test('every declared Windows skip of the orchestrator tests is an accepted platform skip', () => {
  const declared = ['test_task_orchestrator.ts', 'test_validation_evidence.ts'].flatMap(file =>
    [...readFileSync(new URL('./' + file, import.meta.url), 'utf8')
      .matchAll(/^test\('([^']+)',\s*\{ skip: process\.platform === 'win32' && '([^']+)' \}/gm)]);
  assert.ok(declared.length >= 9);
  for (const [, title, reason] of declared) {
    assert.equal(coverageGap('orchestrator-tests', '2 tests, 1 passed, 0 failed, 1 skipped', `ok 1 - ${title} # SKIP ${reason}`, 'win32'), false, title);
  }
});

test('Windows portable requires evidence for each skipped file permission method', () => {
  const name = 'com.shangin.fractal.app.PreferencesStoreTest';
  const method = 'explicitChoiceReplacesAFileThatCannotBeRead';
  const total = 'Tests run: 7, Failures: 0, Errors: 0, Skipped: 1';
  const row = total + ', Time elapsed: 0.1 s -- in ' + name;
  const proof = 'Surefire assumption: ' + name + '#' + method + ': Needs POSIX file permissions';
  const log = row + '\r\n' + proof + '\r\n';
  for (const id of ['portable-suite', 'portable-clean']) {
    assert.equal(coverageGap(id, total, log, 'win32'), false);
    assert.ok(coverageGap(id, total, log, 'linux'));
    assert.ok(coverageGap(id, total, log, 'darwin'));
    assert.ok(coverageGap(id, total, row, 'win32'));
    assert.ok(coverageGap(id, total, log.replace(method, 'unknown'), 'win32'));
    assert.ok(coverageGap(id, total, log.replace('Needs POSIX file permissions', 'unexpected'), 'win32'));
    assert.ok(coverageGap(id, total, log + proof, 'win32'));
  }
});
