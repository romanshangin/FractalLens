import { spawn, spawnSync } from 'node:child_process';
import { createHash } from 'node:crypto';
import { accessSync, closeSync, constants, existsSync, lstatSync, mkdirSync, mkdtempSync, openSync, readFileSync, readlinkSync, realpathSync, renameSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { delimiter, dirname, isAbsolute, join, relative, resolve } from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';
import { parseArgs } from 'node:util';
import { killProcessTree } from './process-tree.ts';
import { BUILTIN_CHECK_IDS, checkDefinition, currentEvidence, evidenceSummary, fxEnvironmentLimit, windowsSkipsMatch, runCheck, type CheckEvidence } from './validation-evidence.ts';

export type Stage = 'IMPLEMENT' | 'IMPLEMENT_FIXES' | 'REVIEW' | 'VERIFY' | 'DELIVER';
export type Executor = 'codex' | 'claude';
export type FinalStatus = 'DELIVERED' | 'BLOCKED' | 'INCOMPLETE';
export type CandidateIdentity = Readonly<{ baseRevision: string; mergeBase: string; contentId: string }>;
export type Handoff = { stage: Stage; status: string; report: string; candidate?: CandidateIdentity };
export type Request = {
  stage: Stage;
  task: string;
  baseRef: string;
  prBase: string;
  baseRevision: string;
  verificationRequired: boolean;
  repairRound: number;
  maxRepairRounds: number;
  handoffs: Handoff[];
  candidate?: CandidateIdentity;
  humanEvidence?: string;
  validationSummary?: string;
  checkContext?: string;
  evidence?: CheckEvidence[];
};
export type Checkpoint = {
  candidate: CandidateIdentity;
  repairRounds: number;
  nextStage: 'VERIFY';
  history: Handoff[];
  humanEvidence?: string;
};
export type WorkflowResult = {
  status: FinalStatus;
  reason: string;
  repairRounds: number;
  history: Handoff[];
  checkpoint?: Checkpoint;
};

export const ROLES = {
  IMPLEMENT: { skill: 'implement-task', model: 'gpt-6.2-sol', effort: 'medium', sandbox: 'workspace-write', escalation: 'allowed', statuses: ['READY_FOR_REVIEW', 'BLOCKED'] },
  IMPLEMENT_FIXES: { skill: 'implement-task', model: 'gpt-6.2-sol', effort: 'medium', sandbox: 'workspace-write', escalation: 'allowed', statuses: ['READY_FOR_REVIEW', 'BLOCKED'] },
  REVIEW: { skill: 'review-task', model: 'gpt-6.2-astra', effort: 'medium', sandbox: 'read-only', escalation: 'never', statuses: ['CLEAN', 'FINDINGS', 'INCOMPLETE'] },
  VERIFY: { skill: 'verify-task', model: 'gpt-6-luna', effort: 'medium', sandbox: 'workspace-write', escalation: 'never', statuses: ['PASS', 'FAIL', 'INCOMPLETE'] },
  DELIVER: { skill: 'deliver-task', model: 'gpt-6-luna', effort: 'low', sandbox: 'workspace-write', escalation: 'allowed', statuses: ['DELIVERED', 'BLOCKED', 'INCOMPLETE'] },
} as const;

// Claude Code roles keep the skill, status, sandbox and escalation policy of ROLES.
export const CLAUDE_MODELS = {
  IMPLEMENT: { model: 'claude-opus-5-6', effort: 'medium' },
  IMPLEMENT_FIXES: { model: 'claude-opus-5-6', effort: 'medium' },
  REVIEW: { model: 'claude-opus-5-6', effort: 'medium' },
  VERIFY: { model: 'claude-sonnet-5-6', effort: 'medium' },
  DELIVER: { model: 'claude-sonnet-5-6', effort: 'low' },
} as const satisfies Record<Stage, { model: string; effort: string }>;

export type Role = Omit<(typeof ROLES)[Stage], 'model' | 'effort'> & { readonly model: string; readonly effort: string };

export function roleFor(executor: Executor, stage: Stage): Role {
  return executor === 'claude' ? { ...ROLES[stage], ...CLAUDE_MODELS[stage] } : ROLES[stage];
}

function isExecutor(value: unknown): value is Executor {
  return value === 'codex' || value === 'claude';
}

export function prepareBase(repository: string, baseRef: string): {
  baseRef: string;
  prBase: string;
  baseRevision: string;
  assertFresh: () => void;
} {
  const git = (...args: string[]): string => {
    const result = spawnSync('git', args, { cwd: repository, encoding: 'utf8', timeout: 30_000, killSignal: 'SIGKILL' });
    if (result.error || result.status !== 0) throw new Error(`Cannot resolve or refresh intended PR base: ${baseRef}`);
    return result.stdout.trim();
  };
  const ref = git('rev-parse', '--symbolic-full-name', '--verify', '--end-of-options', baseRef);
  if (!ref.startsWith('refs/remotes/')) {
    throw new Error('--base must name a remote-tracking branch, such as origin/main; local branches, tags and commit IDs are unsupported');
  }
  const name = ref.slice('refs/remotes/'.length);
  const remote = git('remote').split('\n').filter(item => item && name.startsWith(`${item}/`))
    .sort((a, b) => b.length - a.length)[0];
  if (!remote) throw new Error(`No configured remote for PR base: ${baseRef}`);
  const prBase = name.slice(remote.length + 1);
  git('check-ref-format', `refs/heads/${prBase}`);
  const refresh = (): string => {
    git('fetch', '--no-tags', '--no-write-fetch-head', '--', remote, `+refs/heads/${prBase}:${ref}`);
    return git('rev-parse', '--verify', '--end-of-options', `${ref}^{commit}`);
  };
  const baseRevision = refresh();
  return { baseRef, prBase, baseRevision, assertFresh: () => {
    if (refresh() !== baseRevision) throw new Error('Intended PR base changed since workflow start; fresh review and verification are required');
  } };
}

function candidateGit(repository: string): (...args: string[]) => Buffer {
  return (...args) => {
    const result = spawnSync('git', ['--no-optional-locks', ...args], { cwd: repository, maxBuffer: 64 * 1024 * 1024 });
    if (result.error || result.status !== 0) throw new Error('Cannot establish Git candidate state');
    return result.stdout;
  };
}

function decodePaths(bytes: Buffer): string[] {
  const decoded = bytes.toString('utf8');
  if (!Buffer.from(decoded).equals(bytes)) throw new Error('Non-UTF-8 candidate paths are unsupported');
  return decoded.split('\0').filter(Boolean);
}

// Files of the checkout and a canonical line per path: its mode and content hash.
function inspectCheckout(repository: string): {
  tracked: string[]; untracked: string[]; record: (path: string) => string | undefined;
} {
  const git = candidateGit(repository);
  const tracked = new Map<string, string>();
  if (decodePaths(git('ls-files', '-v', '-z')).some(entry => /^[a-zS] /.test(entry))) {
    throw new Error('Assume-unchanged and skip-worktree paths are unsupported candidates');
  }
  const stageEntries = decodePaths(git('ls-files', '--stage', '-z'));
  for (const entry of stageEntries) {
    const separator = entry.indexOf('\t');
    const [mode, , stage] = entry.slice(0, separator).split(' ');
    if (stage !== '0' || mode === '160000') throw new Error('Unmerged paths and submodules are unsupported candidates');
    tracked.set(entry.slice(separator + 1), mode);
  }
  const untracked = decodePaths(git('ls-files', '--others', '--exclude-standard', '-z'));
  const fileMode = spawnSync('git', ['config', '--bool', '--get', 'core.filemode'], { cwd: repository, encoding: 'utf8' });
  if (fileMode.error || (fileMode.status !== 0 && fileMode.status !== 1)) throw new Error('Cannot establish Git file-mode policy');
  const observeExecutable = fileMode.stdout.trim() !== 'false';
  const symlinkPolicy = spawnSync('git', ['config', '--bool', '--get', 'core.symlinks'], { cwd: repository, encoding: 'utf8' });
  if (symlinkPolicy.error || (symlinkPolicy.status !== 0 && symlinkPolicy.status !== 1)) throw new Error('Cannot establish Git symlink policy');
  const root = realpathSync(repository);
  // One line per path; undefined for a path that is absent from the checkout.
  const record = (path: string): string | undefined => {
    const file = join(root, path);
    let stat;
    try { stat = lstatSync(file); }
    catch (error) {
      if (['ENOENT', 'ENOTDIR'].includes((error as NodeJS.ErrnoException).code ?? '')) return undefined;
      throw error;
    }
    const parent = relative(root, realpathSync(dirname(file)));
    if (isAbsolute(parent) || parent === '..' || parent.startsWith(`..${process.platform === 'win32' ? '\\' : '/'}`)) {
      throw new Error('Candidate path escapes repository');
    }
    if (!stat.isFile() && !stat.isSymbolicLink()) throw new Error('Unsupported candidate file type');
    const mode = stat.isSymbolicLink() || (symlinkPolicy.stdout.trim() === 'false' && tracked.get(path) === '120000') ? '120000'
      : observeExecutable ? (stat.mode & 0o111 ? '100755' : '100644') : tracked.get(path) ?? '100644';
    const bytes = stat.isSymbolicLink() ? readlinkSync(file, { encoding: 'buffer' }) : readFileSync(file);
    return JSON.stringify([path, mode, createHash('sha256').update(bytes).digest('hex')]) + '\n';
  };
  return { tracked: [...tracked.keys()], untracked, record };
}

export function computeCandidateIdentity(repository: string, base = 'origin/main'): CandidateIdentity {
  const git = candidateGit(repository);
  const baseRevision = git('rev-parse', '--verify', '--end-of-options', `${base}^{commit}`).toString().trim();
  const mergeBase = git('merge-base', baseRevision, 'HEAD').toString().trim();
  const { untracked, record } = inspectCheckout(repository);
  const changed = decodePaths(git('diff', '--no-renames', '--name-only', '-z', baseRevision));
  const hash = createHash('sha256').update('fractallens-working-tree-v2\n');
  for (const path of [...new Set([...changed, ...untracked])].sort()) {
    hash.update(record(path) ?? JSON.stringify([path, 'deleted']) + '\n');
  }
  return Object.freeze({ baseRevision, mergeBase, contentId: `sha256:${hash.digest('hex')}` });
}

// Markdown that neither builds nor application tests read. Inside src/ and .mvn/ it is an input,
// because BuildInputsTest rejects it there.
const isDocumentation = (path: string): boolean => /\.md$/i.test(path) && !/^(src|\.mvn)\//.test(path);

// Identifies what application builds and tests can read, whatever the base: every file of the
// checkout except documentation. BuildInputsTest checks that they read none.
// It only selects reusable check results and never replaces the candidate identity.
export function computeApplicationInputs(repository: string): string {
  const { tracked, untracked, record } = inspectCheckout(repository);
  const hash = createHash('sha256').update('fractallens-application-inputs-v1\n');
  for (const path of [...new Set([...tracked, ...untracked])].filter(path => !isDocumentation(path)).sort()) {
    hash.update(record(path) ?? '');
  }
  return `sha256:${hash.digest('hex')}`;
}

function sameCandidate(a: CandidateIdentity | undefined, b: CandidateIdentity): boolean {
  return a?.baseRevision === b.baseRevision && a.mergeBase === b.mergeBase && a.contentId === b.contentId;
}

export function parseStatus(stage: Stage, report: string): string {
  // Trailing whitespace is formatting noise; decorations and extra words still fail closed.
  const status = report.trim().split(/\r?\n/, 1)[0].trimEnd();
  if (!(ROLES[stage].statuses as readonly string[]).includes(status)) {
    throw new Error(`${stage} returned no valid first-line status`);
  }
  return status;
}

function compactHandoff(handoff: Handoff): Handoff {
  const blocks = [...handoff.report.matchAll(/^```delivery-handoff\s*\r?\n([\s\S]*?)^```\s*$/gm)];
  if (blocks.length !== 1 || blocks[0][1].length > 6000) throw new Error('Missing or oversized delivery handoff (expected exactly one ```delivery-handoff fenced block)');
  const data = JSON.parse(blocks[0][1]);
  const summaries = (value: unknown): value is string[] => Array.isArray(value) && value.length <= 16
    && value.every(item => typeof item === 'string' && item.trim().length > 0 && item.length <= 512);
  if (!data || Object.keys(data).some(key => key !== 'checks' && key !== 'limitations')
      || !summaries(data.checks) || data.checks.length === 0 || !summaries(data.limitations)) {
    throw new Error('Invalid delivery handoff');
  }
  return { stage: handoff.stage, status: handoff.status, candidate: handoff.candidate, report: JSON.stringify({
    checks: data.checks, limitations: data.limitations,
  }) };
}

// [JSON template, usage note] for each stage's stage-summary block.
const SUMMARY_GUIDANCE: Record<Stage, [string, string]> = {
  IMPLEMENT: ['{"implemented":["<what was implemented and how>"],"problems":[{"kind":"blocker|gap","summary":"<text>"}]}', 'list blockers and verification gaps as problems'],
  IMPLEMENT_FIXES: ['{"implemented":["<what was fixed and how>"],"problems":[{"kind":"blocker|gap","summary":"<text>"}]}', 'list blockers and verification gaps as problems'],
  REVIEW: ['{"problems":[{"kind":"Critical|Major|Minor","summary":"<finding with file reference>"}]}', 'one problem per finding, empty when there are none'],
  VERIFY: ['{"problems":[{"kind":"failure|unverified|environment","summary":"<text>"}]}', 'empty when every required check passed'],
  DELIVER: ['{"pr":"<PR URL or null>","problems":[{"kind":"blocker|incomplete|ci","summary":"<text>"}]}', 'empty problems when delivery completed and CI is not failing'],
};

// The runner finds report blocks by their fence info string, so name it literally; models otherwise tend to write ```json.
function fencedBlockInstruction(name: string, template: string): string {
  return `Its opening fence line must be exactly \`\`\`${name}; a \`\`\`json fence or any other info string is not recognized. Close it with \`\`\`. Format:\n\`\`\`${name}\n${template}\n\`\`\``;
}

type StageSummary = { implemented: string[]; problems: { kind: string; summary: string }[]; pr?: string };

// Model text reaches the operator terminal; drop control characters such as ANSI escapes.
function consoleText(value: string): string {
  return value.replace(/[\u0000-\u001f\u007f-\u009f\u2028\u2029]+/g, ' ').trim();
}

function parseStageSummary(report: string): StageSummary | undefined {
  const blocks = [...report.matchAll(/^```stage-summary\s*\r?\n([\s\S]*?)^```\s*$/gm)];
  if (blocks.length !== 1 || blocks[0][1].length > 6000) return undefined;
  let data;
  try { data = JSON.parse(blocks[0][1]); } catch { return undefined; }
  // JSON null, arrays and scalars are malformed summaries, never a reason to fail the stage.
  if (data === null || typeof data !== 'object' || Array.isArray(data)) return undefined;
  const text = (value: unknown, limit: number): value is string => typeof value === 'string' && value.trim().length > 0 && value.length <= limit;
  const implemented = data.implemented ?? [];
  const problems = data.problems ?? [];
  if (!Array.isArray(implemented) || implemented.length > 16 || !implemented.every(item => text(item, 512))
      || !Array.isArray(problems) || problems.length > 16
      || !problems.every(item => text(item?.kind, 32) && text(item?.summary, 512))
      || (data.pr !== undefined && data.pr !== null && !text(data.pr, 512))) return undefined;
  return { implemented, problems: problems.map(item => ({ kind: item.kind, summary: item.summary })), pr: data.pr ?? undefined };
}

// Console summaries are informational: an absent or malformed block never changes a stage result.
export function stageSummary(stage: Stage, report: string): string[] {
  let status: string;
  try { status = parseStatus(stage, report); } catch { return [`${stage}: no valid first-line status`]; }
  const summary = parseStageSummary(report);
  const pr = stage === 'DELIVER' ? summary?.pr ?? report.match(/https:\/\/github\.com\/[^\s/]+\/[^\s/]+\/pull\/\d+/)?.[0] : undefined;
  const prSuffix = pr ? `; PR: ${consoleText(pr)}` : '';
  if (!summary) return [`${stage}: ${status} (no valid stage-summary block; expected exactly one \`\`\`stage-summary fence; see report.md)${prSuffix}`];
  const counts = new Map<string, number>();
  for (const problem of summary.problems) counts.set(consoleText(problem.kind), (counts.get(consoleText(problem.kind)) ?? 0) + 1);
  const total = summary.problems.length;
  const implementation = stage === 'IMPLEMENT' || stage === 'IMPLEMENT_FIXES';
  const problems = total === 0 ? (implementation ? '' : '; no problems found')
    : `; ${total} problem${total === 1 ? '' : 's'} (${[...counts].map(([kind, count]) => `${count} ${kind}`).join(', ')})`;
  return [
    `${stage}: ${status}${problems}${prSuffix}`,
    ...(summary.implemented.length ? ['  Implemented:', ...summary.implemented.map(item => `  - ${consoleText(item)}`)] : []),
    ...(total ? ['  Problems:', ...summary.problems.map(item => `  - [${consoleText(item.kind)}] ${consoleText(item.summary)}`)] : []),
  ];
}

function deliveryHandoffs(review: Handoff, verification: Handoff | undefined, expected: CandidateIdentity): Handoff[] {
  const handoffs = [review, ...(verification ? [verification] : [])].map(compactHandoff);
  if (handoffs.some(handoff => !sameCandidate(handoff.candidate, expected))) throw new Error('Stale candidate handoff');
  return handoffs;
}

// Only an identity-checked VERIFY=INCOMPLETE is resumable. Unknown execution
// results and delivery mutations require inspection, never an automatic retry.
function validateCheckpoint(checkpoint: Checkpoint, maxRepairRounds: number): {
  implementation: Handoff; review: Handoff;
} {
  if (!checkpoint || checkpoint.nextStage !== 'VERIFY' || !Array.isArray(checkpoint.history)
      || !Number.isInteger(checkpoint.repairRounds) || checkpoint.repairRounds < 0
      || checkpoint.repairRounds > maxRepairRounds
      || (checkpoint.humanEvidence !== undefined && typeof checkpoint.humanEvidence !== 'string')) {
    throw new Error('Invalid verification checkpoint');
  }
  let next: Stage = 'IMPLEMENT';
  let rounds = 0;
  let implementation: Handoff | undefined;
  let review: Handoff | undefined;
  for (const [index, handoff] of checkpoint.history.entries()) {
    if (!handoff || handoff.stage !== next || parseStatus(handoff.stage, handoff.report) !== handoff.status) {
      throw new Error('Invalid checkpoint history');
    }
    switch (handoff.stage) {
      case 'IMPLEMENT':
      case 'IMPLEMENT_FIXES':
        if (handoff.status !== 'READY_FOR_REVIEW') throw new Error('Checkpoint implementation is not ready');
        implementation = handoff;
        review = undefined;
        next = 'REVIEW';
        break;
      case 'REVIEW':
        if (handoff.status === 'CLEAN') {
          compactHandoff(handoff);
          review = handoff;
          next = 'VERIFY';
        } else if (handoff.status === 'FINDINGS') {
          rounds++;
          next = 'IMPLEMENT_FIXES';
        } else throw new Error('Checkpoint review is incomplete');
        break;
      case 'VERIFY':
        if (handoff.status === 'FAIL') {
          rounds++;
          next = 'IMPLEMENT_FIXES';
        } else if (handoff.status !== 'INCOMPLETE') throw new Error('Checkpoint verification is not incomplete');
        if (handoff.status === 'INCOMPLETE' && index === checkpoint.history.length - 1 && !sameCandidate(handoff.candidate, checkpoint.candidate)) {
          throw new Error('Stale checkpoint verification');
        }
        break;
      default: throw new Error('Delivery checkpoints cannot be resumed');
    }
    if (rounds > maxRepairRounds || (index === checkpoint.history.length - 1
        && (handoff.stage !== 'VERIFY' || handoff.status !== 'INCOMPLETE'))) {
      throw new Error('Checkpoint is not a verification pause');
    }
  }
  if (!implementation || !review || next !== 'VERIFY' || rounds !== checkpoint.repairRounds
      || !sameCandidate(review.candidate, checkpoint.candidate)) throw new Error('Stale or incomplete checkpoint');
  return { implementation, review };
}

export async function runWorkflow(options: {
  task: string;
  baseRef: string;
  prBase: string;
  baseRevision: string;
  beforeDelivery: () => void;
  validate: ValidationGate;
  verificationRequired?: boolean;
  maxRepairRounds?: number;
  checkpoint?: Checkpoint;
  humanEvidence?: string;
  computeCandidate: () => CandidateIdentity;
  runStage: (request: Request) => Promise<string>;
}): Promise<WorkflowResult> {
  const { task, baseRef, prBase, baseRevision, beforeDelivery, runStage, computeCandidate, verificationRequired = true, maxRepairRounds = 3 } = options;
  if (!task.trim()) throw new Error('Task must not be empty');
  if (!Number.isInteger(maxRepairRounds) || maxRepairRounds < 0 || maxRepairRounds > 3) {
    throw new Error('Repair limit must be an integer from 0 to 3');
  }
  const resumed = options.checkpoint ? validateCheckpoint(options.checkpoint, maxRepairRounds) : undefined;
  if (options.checkpoint && !verificationRequired) throw new Error('Cannot skip verification on resume');
  let stage: Stage = resumed ? 'VERIFY' : 'IMPLEMENT';
  let repairRounds = options.checkpoint?.repairRounds ?? 0;
  const history: Handoff[] = [...(options.checkpoint?.history ?? [])];
  let implementation: Handoff | undefined = resumed?.implementation;
  let review: Handoff | undefined = resumed?.review;
  let verification: Handoff | undefined;
  let repairCause: Handoff | undefined;
  let validationSummary: string | undefined;
  let manualChecks: string[] = [];
  let reReviewEvidence: Handoff[] = [];
  let expectedCandidate: CandidateIdentity | undefined = options.checkpoint?.candidate;
  let humanEvidence = [options.checkpoint?.humanEvidence, options.humanEvidence].filter(Boolean).join('\n\n') || undefined;
  const finish = (status: FinalStatus, reason: string): WorkflowResult => ({ status, reason, repairRounds, history });

  while (true) {
    let handoff: Handoff;
    try {
      if (stage === 'DELIVER') beforeDelivery();
      const independentStage = stage === 'REVIEW' || stage === 'VERIFY' || stage === 'DELIVER';
      if (independentStage && !sameCandidate(expectedCandidate, computeCandidate())) {
        return finish('INCOMPLETE', `Candidate changed before ${stage}`);
      }
      let automatedFailure: string | undefined;
      if (stage === 'VERIFY' || stage === 'DELIVER') {
        const validation = options.validate(expectedCandidate!, stage === 'VERIFY' ? 'run' : 'audit');
        if (!sameCandidate(expectedCandidate, computeCandidate())) return finish('INCOMPLETE', 'Candidate changed during validation');
        if (stage === 'VERIFY') {
          validationSummary = validation.summary;
          manualChecks = validation.status === 'ENVIRONMENT_UNAVAILABLE' && resumed && verificationRequired && humanEvidence?.trim()
            ? validation.checks : [];
        }
        // Only the environment gaps presented to this candidate's verifier can be covered by its PASS.
        const coveredByVerifier = validation.status === 'ENVIRONMENT_UNAVAILABLE'
          && validation.checks.length > 0 && validation.checks.every(id => manualChecks.includes(id))
          && (stage === 'VERIFY' || (verification?.status === 'PASS' && sameCandidate(verification.candidate, expectedCandidate!)));
        if (validation.status !== 'PASS' && !coveredByVerifier) {
          if (stage === 'DELIVER') return finish('INCOMPLETE', 'Delivery evidence changed: ' + validation.summary);
          // Feed automated failures into the existing repair budget and checkpoint logic.
          const status = validation.status === 'ENVIRONMENT_UNAVAILABLE' ? 'INCOMPLETE' : validation.status;
          automatedFailure = status + '\nPost-CLEAN checks: ' + validation.summary;
        } else if (stage === 'VERIFY' && !verificationRequired) {
          stage = 'DELIVER';
          continue;
        }
      }
      const handoffs = stage === 'IMPLEMENT' ? []
        : stage === 'IMPLEMENT_FIXES' ? [repairCause!]
        : stage === 'REVIEW' ? [implementation!, ...reReviewEvidence]
        : stage === 'VERIFY' ? [implementation!, review!, ...(history.at(-1)?.stage === 'VERIFY' ? [history.at(-1)!] : [])]
        : deliveryHandoffs(review!, verification, expectedCandidate!);
      const report = automatedFailure ?? await runStage({ stage, task, baseRef, prBase, baseRevision, verificationRequired, repairRound: repairRounds, maxRepairRounds, handoffs,
        candidate: independentStage ? expectedCandidate : undefined, validationSummary, humanEvidence: stage === 'VERIFY' ? humanEvidence : undefined });
      handoff = { stage, status: parseStatus(stage, report), report, candidate: independentStage ? expectedCandidate : undefined };
      if (independentStage && !sameCandidate(expectedCandidate, computeCandidate())) {
        history.push(handoff);
        return finish('INCOMPLETE', `Candidate changed during ${stage}; inspect any completed delivery mutations`);
      }
      if ((stage === 'IMPLEMENT' || stage === 'IMPLEMENT_FIXES') && handoff.status === 'READY_FOR_REVIEW') {
        expectedCandidate = Object.freeze({ ...computeCandidate() });
        humanEvidence = undefined;
      }
      if (stage === 'REVIEW' && handoff.status === 'CLEAN') compactHandoff(handoff);
      if (stage === 'VERIFY' && handoff.status === 'PASS') deliveryHandoffs(review!, handoff, expectedCandidate!);
    } catch (error) {
      // The stage may have performed mutations before failing. Never retry it blindly.
      return finish('INCOMPLETE', `${stage} handoff preparation or execution failed: ${error instanceof Error ? error.message : String(error)}; inspect private stage artifacts`);
    }
    history.push(handoff);

    switch (handoff.stage) {
      case 'IMPLEMENT':
      case 'IMPLEMENT_FIXES':
        if (handoff.status === 'BLOCKED') return finish('BLOCKED', `${stage} reported BLOCKED`);
        implementation = handoff;
        review = undefined;
        validationSummary = undefined;
        manualChecks = [];
        verification = undefined;
        stage = 'REVIEW';
        break;
      case 'REVIEW':
        review = handoff;
        reReviewEvidence = [];
        if (handoff.status === 'INCOMPLETE') return finish('INCOMPLETE', 'Review is incomplete');
        if (handoff.status === 'CLEAN') {
          stage = 'VERIFY';
          break;
        }
        if (repairRounds >= maxRepairRounds) return finish('BLOCKED', 'Review repair limit exceeded');
        repairRounds++;
        repairCause = handoff;
        reReviewEvidence = [handoff];
        stage = 'IMPLEMENT_FIXES';
        break;
      case 'VERIFY':
        verification = handoff;
        if (handoff.status === 'INCOMPLETE' && !verificationRequired) return finish('INCOMPLETE', handoff.report);
        if (handoff.status === 'INCOMPLETE') return { ...finish('INCOMPLETE', 'Verification is incomplete'),
          checkpoint: { candidate: expectedCandidate!, repairRounds, nextStage: 'VERIFY', history, humanEvidence } };
        if (handoff.status === 'PASS') {
          stage = 'DELIVER';
          break;
        }
        if (repairRounds >= maxRepairRounds) return finish('BLOCKED', 'Verification repair limit exceeded');
        repairRounds++;
        repairCause = handoff;
        reReviewEvidence = [review!, handoff];
        stage = 'IMPLEMENT_FIXES';
        break;
      case 'DELIVER':
        return finish(handoff.status as FinalStatus, `Delivery reported ${handoff.status}; workflow stopped`);
    }
  }
}

// macOS agent sandboxes (Claude Code, Codex) deny WindowServer access, so JavaFX finds no
// screens there. JavaFX checks therefore run as a direct, sandbox-excluded command or, before
// VERIFY, from the orchestrator itself in the operator's graphical session.
const FX_ORCHESTRATOR_NOTE = 'After CLEAN, even with --skip-verification, the orchestrator itself runs fx-suite (and on macOS fx-fallback-suite) outside the agent sandbox for relevant candidates when it runs in a graphical session.';
// Codex IMPLEMENT may request escalation for the wrapper. Unattended Claude Code cannot: the
// project settings require confirmation (permissions.ask) for scripts/ci/run-fx-tests and the
// stage runs with --permission-prompts none, so Claude Code denies the command.
const FX_IMPLEMENT_GUIDANCE: Record<Executor, string> = {
  codex: 'Agent sandboxes have no display: JavaFX reports no screens (Screen.getMainScreen) inside them. Run JavaFX tests only as the direct command scripts/ci/run-fx-tests [--fallback] <selector> [-Dfractal.<name>=<value>] outside the sandbox (--fallback: macOS JavaFX fallback without the AppKit bridge, isolated build) by requesting escalated execution. Never run them through plain ./mvnw inside the sandbox. If escalation is unavailable, report JavaFX checks as unverified; a missing-screen failure is an environment limit, not a product failure. ' + FX_ORCHESTRATOR_NOTE,
  claude: 'Agent sandboxes have no display: JavaFX reports no screens (Screen.getMainScreen) inside them. In this unattended Claude Code stage JavaFX tests cannot run: the project settings require interactive confirmation for scripts/ci/run-fx-tests (its sandbox.excludedCommands entry) and permission prompts are disabled, so the command is denied. Do not attempt JavaFX tests, neither through the wrapper nor through plain ./mvnw; report them as unverified. ' + FX_ORCHESTRATOR_NOTE,
};
const FX_INDEPENDENT_GUIDANCE = 'This stage\'s sandbox has no display: JavaFX tests (*FxTest with fractal.fx.tests=true) and JavaFX-initializing benchmarks cannot run here, so do not attempt them. After CLEAN, even with --skip-verification, the orchestrator runs JavaFX checks outside the agent sandbox: fx-suite (every *FxTest through scripts/ci/run-fx-tests) when the candidate changes src/, the AppKit bridge build or the Maven build, and on macOS fx-fallback-suite (scripts/ci/run-fx-tests --fallback: fallback routing classes in an isolated build without the AppKit bridge) when it changes the ui/app packages, the AppKit bridge or the build. Assess controller evidence and any same-candidate external desktop or GPU results supplied on resume. Missing required coverage remains INCOMPLETE.';

// Paths whose changes can affect JavaFX integration test results. Fallback routing depends on the
// UI/app packages, the AppKit bridge, its build script and the build itself.
const BUILD_PATH = /^(src\/main\/java\/module-info\.java$|\.mvn\/|pom\.xml$|mvnw$|mvnw\.cmd$|scripts\/ci\/run-fx-tests$)/;
const FX_RELEVANT_PATH = new RegExp(`^src/|^scripts/macos/|${BUILD_PATH.source}`);
const FX_FALLBACK_RELEVANT_PATH = new RegExp(`^src/(main|test)/java/com/shangin/fractal/(ui|app)/|^src/main/macos/|^scripts/macos/|${BUILD_PATH.source}`);

export function candidatePaths(repository: string, baseRevision: string): string[] {
  const paths = (...args: string[]): string[] => {
    const result = spawnSync('git', ['--no-optional-locks', ...args], { cwd: repository, encoding: 'utf8', maxBuffer: 64 * 1024 * 1024 });
    if (result.error || result.status !== 0) throw new Error('Cannot list candidate paths');
    return result.stdout.split('\0').filter(Boolean);
  };
  return [...paths('diff', '--no-renames', '--name-only', '-z', baseRevision), ...paths('ls-files', '--others', '--exclude-standard', '-z')];
}

function onPath(command: string, environment: NodeJS.ProcessEnv): boolean {
  return (environment.PATH ?? '').split(delimiter).some(directory => {
    try { accessSync(join(directory, command), constants.X_OK); return true; } catch { return false; }
  });
}

// The POSIX wrapper needs a graphical session and, on Linux, the system and display sleep
// inhibitors it uses (docs/development/LONG_RUNS.md); without them it refuses to start.
export function fxSuiteSupported(platform: NodeJS.Platform = process.platform, environment: NodeJS.ProcessEnv = process.env): boolean {
  if (platform === 'win32') return false;
  return platform !== 'linux' || (Boolean(environment.DISPLAY || environment.WAYLAND_DISPLAY)
    && onPath('systemd-inhibit', environment) && onPath('gnome-session-inhibit', environment));
}

export function requiredChecks(paths: string[], platform: NodeJS.Platform = process.platform): string[] {
  const executablePaths = paths.filter(path => !isDocumentation(path));
  const changed = (pattern: RegExp) => executablePaths.some(path => pattern.test(path));
  const checks: string[] = [];
  if (changed(BUILD_PATH) || changed(/^scripts\/(macos\/build-macos-menu|ci\/run-ci-tests(\.ps1)?)$/)) {
    checks.push('portable-clean');
  } else if (changed(/^src\//)) checks.push('portable-suite');
  if (changed(FX_RELEVANT_PATH)) checks.push('fx-suite');
  if (platform === 'darwin' && changed(FX_FALLBACK_RELEVANT_PATH)) checks.push('fx-fallback-suite');
  if (changed(/^src\/.*(\/gpu\/|Gpu|GPU|Vulkan|Molten)/)) checks.push('gpu-smoke');
  if (changed(/^src\/.*(PrecisionNative|Fp32|fp32)/)
      || changed(/^src\/.*\/gpu\/(mandelbrot-precision\.comp|VulkanMandelbrot(Kernel|Probe)\.java|MandelbrotPrecisionGate(Test)?\.java)$/)) {
    checks.push('fp32-native');
  }
  const scripts: Record<string, string[]> = {
    orchestration: ['orchestrator-tests'], benchmarks: ['benchmark-tests'], publication: ['publication-tests'],
    quality: ['quality-tests'], packaging: ['packaging-tests'], macos: ['launcher-tests'], ci: ['ci-tests', 'ci-fx-tests'],
  };
  for (const [directory, ids] of Object.entries(scripts)) {
    if (executablePaths.some(path => path.startsWith('scripts/' + directory + '/'))) checks.push(...ids);
  }
  if (changed(/^scripts\/ci\/.*\.ps1$/)) checks.push('ci-powershell');
  if (changed(/^\.claude\/(settings\.json|hooks\/)/)) checks.push('hook-tests');
  return checks;
}

type Validation = { status: 'PASS' | 'FAIL' | 'INCOMPLETE'; summary: string }
  | { status: 'ENVIRONMENT_UNAVAILABLE'; summary: string; checks: string[] };
type ValidationGate = (candidate: CandidateIdentity, mode: 'run' | 'audit') => Validation;

// Surefire totals include disabled classes and opt-in methods. Keep allowances local
// to the suite that omits them, never to an explicitly selected GPU profile.
function fxSkipLimit(id: string, name: string, platform: NodeJS.Platform, tests: number): number {
  if (id === 'fx-fallback-suite' && platform === 'darwin') {
    // The isolated build has no native sheets.
    return name === 'MainMenuBarFxTest' ? 1 : name === 'FractalResizeFxTest' ? 3 : 0;
  }
  if (id !== 'fx-suite') return 0;
  if (name === 'DialogRoutingFallbackFxTest') return tests;
  if (name === 'FractalResizeFxTest') return 3; // Newton and two fullscreen cases
  if (platform === 'darwin') {
    return name === 'JuliaGpuModeFxTest' || name === 'MacContextMenuFxTest' ? 1 : 0; // fullscreen
  }
  if (['MacBookmarkSheetFxTest', 'MacContextMenuFxTest', 'MacEs2FocusFxTest', 'MacGalleryPanelFxTest',
    'MacJuliaSheetFxTest', 'MacLoadingMaterialFxTest', 'MacModalWindowsFxTest', 'MacStatusBadgeFxTest',
    'MacSystemMenuFxTest', 'MacWindowBackgroundFxTest'].includes(name)) return tests;
  // Native sheets and MP4 encoding are macOS-only.
  const unavailable: Record<string, number> = {
    MainMenuBarFxTest: 1, JuliaGpuModeFxTest: 2, JuliaEditorIntegrationFxTest: 1,
    JuliaExportEstimateFxTest: 7, JuliaVideoExportFxTest: 12, TextParameterCheckFxTest: 3,
  };
  return unavailable[name] ?? 0;
}

// Match the TAP test name and skip reason together. A sandbox denying ps is
// not a platform exclusion and still leaves process-tree coverage incomplete.
function nodeCoverageGap(summary: string, log: string, platform: NodeJS.Platform): boolean {
  const totals = summary.match(/^(\d+) tests, ([1-9]\d*) passed, 0 failed, (\d+) skipped$/);
  if (!totals || Number(totals[1]) !== Number(totals[2]) + Number(totals[3])) return true;
  const allowed = new Set<string>();
  if (platform !== 'darwin') {
    allowed.add('macOS UI revisions count actual focused and full commands through delivery and resume # SKIP macOS fallback fixture');
  }
  if (platform === 'win32') {
    allowed.add('file modes and symlink targets are part of the canonical candidate # SKIP Requires POSIX executable modes and symlinks');
    for (const executor of ['Codex', 'Claude Code']) {
      for (const suffix of ['kills tool commands in their own process groups and keeps the partial stream',
        'with an unreadable process list reports an unconfirmed stop']) {
        allowed.add(executor + ' timeout ' + suffix + ' # SKIP Process groups and ps are POSIX-only; Windows uses taskkill /t');
      }
    }
    for (const title of ['CLI resumes a private checkpoint from VERIFY and consumes it after delivery',
      'CLI runs and resumes a Claude Code workflow with the executor saved in its checkpoint',
      'CLI rejects changed source, branch, remote base, locked runs and policy overrides before execution',
      'CLI consumes a checkpoint when resumed execution fails, without blind retry',
      'Maven evidence survives Markdown and base changes but no other edit',
      'Markdown edits during a Maven run keep its result while source edits do not',
      'sessions without the orchestrator share results in the Git directory',
      'the shared store recovers from an interrupted session but never from a running one',
      'simultaneous callers never run checks side by side after an interrupted session',
      'the shared store keeps a bounded number of results']) {
      allowed.add(title + ' # SKIP Executable fixture uses a POSIX shebang');
    }
    for (const title of ['timeouts stop the whole check process tree before evidence is recorded',
      'an unreadable process list never reports a timed-out tree as stopped',
      'a process list failing mid-walk never signals the caller process group']) {
      allowed.add(title + ' # SKIP POSIX process groups');
    }
    for (const title of ['JavaFX wrapper environment exits yield INCOMPLETE, other nonzero exits FAIL',
      'orchestrator runs fx-suite outside the agent before VERIFY only for build-relevant candidates',
      'an unconfirmed JavaFX check stop ends the workflow before further checks and VERIFY',
      'a failure only in the full command blocks the first candidate and is rerun after repair']) {
      allowed.add(title + ' # SKIP POSIX JavaFX wrapper');
    }
  }
  const skipped = [...log.matchAll(/^ok \d+ - (.+ # SKIP(?: .*)?)$/gm)];
  return skipped.length !== Number(totals[3]) || skipped.some(match => !allowed.delete(match[1]));
}

// Exit zero alone does not establish that the selected tests ran.
export function coverageGap(id: string, summary: string, log: string, platform: NodeJS.Platform = process.platform): boolean {
  if (id === 'orchestrator-tests') return nodeCoverageGap(summary, log, platform);
  if (!/^(portable-|fx-|gpu-smoke|fp32-native)/.test(id)) {
    if (id.startsWith('ci-')) return !log.includes('contract passed');
    const tests = Number(log.match(/^Ran (\d+) tests? in /m)?.[1]);
    if (!(tests > 0)) return true;
    if (/^OK\s*$/m.test(log)) return false;
    return !(id === 'packaging-tests' && platform !== 'win32' && tests > 1
      && /^OK \(skipped=1\)\s*$/m.test(log)
      && /^test_package_cleanup_removes_read_only_launcher_before_next_build \([^)]+\) \.\.\. skipped 'Windows read-only deletion semantics'\r?$/m.test(log));
  }
  const total = summary.match(/^Tests run: (\d+), Failures: 0, Errors: 0, Skipped: (\d+)$/);
  if (!total || Number(total[1]) <= Number(total[2])) return true;
  // Account only for known opt-in classes outside this suite's scope.
  let remaining = Number(total[2]);
  const accounted = new Set<string>();
  for (const match of log.matchAll(/Tests run: (\d+), Failures: 0, Errors: 0, Skipped: (\d+), .*? -- in (\S+)/g)) {
    const skipped = Number(match[2]);
    if (!skipped) continue;
    const name = match[3].split('.').at(-1)!;
    if (accounted.has(name)) return true;
    accounted.add(name);
    const portableOptIn = id.startsWith('portable-')
      && /((Native|Fx)Test|JuliaVideoMp4ExportTest|Baseline(Fx|Input)BenchmarkTest|JuliaDeepZoomLatencyTest)$/.test(name);
    const windowsAssumption = platform === 'win32' && id.startsWith('portable-') && windowsSkipsMatch(match[3], skipped, log);
    if (!portableOptIn && !windowsAssumption && (!match[3].startsWith('com.shangin.fractal.ui.')
        || skipped > fxSkipLimit(id, name, platform, Number(match[1])))) return true;
    remaining -= skipped;
  }
  return remaining !== 0;
}

const nativeGpuCheck = (id: string) => id === 'gpu-smoke' || id === 'fp32-native';

// The headless diagnostic exits successfully even without a device. Only explicit
// discovery limits qualify. Unknown initialization problems still face the native tests.
export function gpuUnavailable(log: string): boolean {
  const reports = log.split(/\r?\n/).filter(line => line.startsWith('GpuCapabilityReport['));
  if (reports.length !== 1 || !/^Native queue healthy: false\r?$/m.test(log)
      || !/^Shutdown: CLOSED\r?$/m.test(log) || /^Native queue healthy: true\r?$/m.test(log)) return false;
  const detail = reports[0].match(/^GpuCapabilityReport\[platform=(?:MACOS|WINDOWS), state=UNAVAILABLE, devices=\[\], selectedDevice=Optional\.empty, detail=(.*)\]$/)?.[1];
  if (!detail) return false;
  return /^Unsupported (?:Windows|macOS) JVM architecture: /.test(detail)
    || /^GPU initialization failed: GpuException: (?:No Vulkan 1\.1 GPU with a compute queue found|Vulkan 1\.1 or newer is required|vkCreateInstance failed with VkResult -9)$/.test(detail)
    || /^GPU initialization failed: UnsatisfiedLinkError: Failed to dynamically load library: .*(?:vulkan|moltenvk)/i.test(detail);
}

// The controller owns full runs outside agent sandboxes. Delivery only reads evidence.
export function validationGate(repository: string, runDirectory: string, baseRevision: string, timeoutMs: number,
    desktopSupported: () => boolean = fxSuiteSupported, gpuPlatform: NodeJS.Platform = process.platform): ValidationGate {
  return (candidate, mode) => {
    const checks = requiredChecks(candidatePaths(repository, baseRevision));
    const computeCandidate = () => computeCandidateIdentity(repository, baseRevision);
    const results: string[] = [];
    const unavailable: string[] = [];
    const noDesktop = checks.some(id => id.startsWith('fx-')) && !desktopSupported();
    const gpuIndex = checks.findIndex(nativeGpuCheck);
    let noGpu = gpuPlatform !== 'darwin' && gpuPlatform !== 'win32';
    if (gpuIndex >= 0 && !noGpu) checks.splice(gpuIndex, 0, 'gpu-diagnostics');
    const records = mode === 'audit' || noDesktop || gpuIndex >= 0 ? currentEvidence(runDirectory, candidate, repository) : [];

    for (const checkId of checks) {
      let entry = records.find(record => record.checkId === checkId);
      if ((checkId.startsWith('fx-') && noDesktop) || (nativeGpuCheck(checkId) && noGpu)) {
        if (!entry) {
          unavailable.push(checkId);
          continue;
        }
        // Check recorded failures and skips before considering external results.
        results.push(checkId + ' RECORDED');
      } else if (mode === 'run') {
        if (!sameCandidate(candidate, computeCandidate())) throw new Error('Candidate changed before ' + checkId);
        const result = runCheck({ context: { version: 1, repository, runDirectory, baseRevision, stage: 'VERIFY' },
          // Probe on each resume because device availability can change.
          definition: checkDefinition(checkId, [], checkId !== 'gpu-diagnostics'), computeCandidate, timeoutMs });
        if (result.stopUnconfirmed) throw new Error(checkId + ' process tree stop not confirmed; stop leftover processes before resuming');
        entry = result.evidence;
        results.push(checkId + (result.cached ? ' CACHED' : ' FRESH'));
        console.log('Validation: ' + checkId + (result.cached ? ' CACHED ' : ' FRESH ') + entry.result + ' ' + consoleText(entry.summary));
      }
      // runCheck and currentEvidence return only entries that cover this candidate.
      if (!entry) return { status: 'INCOMPLETE', summary: 'Missing current ' + checkId };
      const summary = checkId + ': ' + entry.summary + ' (' + entry.log + ')';
      if (fxEnvironmentLimit(entry)) {
        unavailable.push(checkId);
        continue;
      }
      if (entry.result !== 'PASS') return { status: entry.result, summary };
      const log = readFileSync(join(runDirectory, 'evidence', entry.log), 'utf8');
      if (checkId === 'gpu-diagnostics') {
        noGpu = gpuUnavailable(log);
        continue;
      }
      if (coverageGap(checkId, entry.summary, log)) {
        return { status: 'INCOMPLETE', summary: 'Check required coverage and skips: ' + summary };
      }
      // The environment fingerprint does not include live GPU availability.
      if ((nativeGpuCheck(checkId) && noGpu) || (checkId.startsWith('fx-') && noDesktop && !entry.reusable)) {
        unavailable.push(checkId);
      }
    }
    if (unavailable.length) {
      results.push('Unavailable in this environment: ' + unavailable.join(', '));
      return { status: 'ENVIRONMENT_UNAVAILABLE', checks: unavailable, summary: results.join('; ') };
    }
    return { status: 'PASS', summary: results.join(', ') };
  };
}

export function stagePrompt(request: Request, repository: string, executor: Executor = 'codex'): string {
  const role = ROLES[request.stage];
  const canRunChecks = request.stage === 'IMPLEMENT' || request.stage === 'IMPLEMENT_FIXES' || request.stage === 'VERIFY';
  const skillFile = join(repository, '.agents/skills', role.skill, 'SKILL.md');
  return [
    executor === 'claude'
      ? `Read ${skillFile} in full and follow it as the ${role.skill} workflow skill. Resolve relative links in it against its directory.`
      : `Use $${role.skill} at ${skillFile}.`,
    `Execute only stage ${request.stage}. Do not invoke other workflow skills, spawn subagents, or start other chats.`,
    `The first nonempty line of your final report must be exactly one of: ${role.statuses.join(', ')}.`,
    'Use a bare status without Markdown decoration. Then provide the handoff required by the skill.',
    `Intended pull-request base ref: ${request.baseRef}.`,
    `Frozen comparison base revision: ${request.baseRevision}. Use this SHA for branch-base and diff provenance throughout this run.`,
    `Intended pull-request base branch: ${request.prBase}. Use this branch for PR creation/update; do not substitute main.`,
    `verificationRequired=${request.verificationRequired}. This is explicit caller policy; required project tests still apply.`,
    request.stage === 'IMPLEMENT' || request.stage === 'IMPLEMENT_FIXES'
      ? 'verificationRequired controls the later independent VERIFY stage after REVIEW=CLEAN. ' +
        'For GPU work check platform and gpu-diagnostics first. Report unsupported platforms or confirmed device absence as environment gaps; native test failures still block handoff. ' +
        'Compile affected code and run focused regression and subsystem checks only. Use explicit affected FxTest class selectors even with --fallback. ' +
        'No full portable, JavaFX or fallback runs or direct equivalents before CLEAN. Report rationale, exact commands, fresh results, cache hits, skips and outstanding checks. ' +
        'Do not treat independent verification or manual acceptance checks as implementation blockers unless ' +
        'AGENTS.md or the task explicitly defines them as implementation-stage gates. ' +
        'When implementation is complete and required developer self-validation passed, report READY_FOR_REVIEW ' +
        'and explicitly list verification gaps, including manual UI acceptance not performed. ' +
        'READY_FOR_REVIEW means ready for independent review, not full task acceptance.'
      : '',
    `Repair round: ${request.repairRound} of at most ${request.maxRepairRounds}.`,
    request.candidate ? `Orchestrator-computed candidate (do not invent or recompute an alternative ID): ${JSON.stringify(request.candidate)}` : '',
    request.checkContext && canRunChecks ? `Automated validation runner: ${JSON.stringify(process.execPath)} ${JSON.stringify(join(repository, 'scripts/orchestration/check.ts'))} --context ${JSON.stringify(request.checkContext)} --check <checkId>. Built-ins: ${BUILTIN_CHECK_IDS.join(', ')}. Other automated checks: descriptive ID followed by -- <executable> <arguments>. Use this runner to retain execution evidence except for direct desktop wrapper commands required by AGENTS.md; never write evidence JSON by hand. A matching PASS returns CACHED PASS without execution. Use --fresh for a concrete diagnostic reason; use --no-reuse for changing external, desktop, hardware or benchmark assumptions. After an edit call the runner again: it reuses Maven and JavaFX results when only Markdown changed and reruns other checks.` : '',
    request.validationSummary ? 'Post-CLEAN controller checks: ' + request.validationSummary : '',
    request.evidence ? `Automated execution evidence for the current candidate and environment (inspect coverage and skips):\n${evidenceSummary(request.evidence)}\nDo not rerun a valid PASS merely for general confidence. State reused versus freshly executed checks. Evidence never substitutes for CLEAN review or authorizes delivery.` : '',
    request.checkContext ? `Full automated check registry: ${join(dirname(dirname(request.checkContext)), 'evidence', 'checks.json')}. The registry and referenced check output logs are shared between roles; other roles' private prompts/execution logs remain out of scope.` : '',
    request.evidence && request.stage === 'REVIEW' ? 'REVIEW must not write to the registry or invoke its writing runner. Read code/tests/evidence; run narrow diagnostics only to confirm or falsify a concrete finding.' : '',
    request.evidence && request.stage === 'VERIFY' ? 'Independently list required acceptance checks, map them to sufficient current evidence, then run only missing checks. Replace stale, insufficient or suspicious evidence; explain forced reruns. Command success does not prove every criterion; missing manual/platform acceptance remains INCOMPLETE.' : '',
    request.stage === 'IMPLEMENT' || request.stage === 'IMPLEMENT_FIXES' ? FX_IMPLEMENT_GUIDANCE[executor] : FX_INDEPENDENT_GUIDANCE,
    request.stage === 'DELIVER' ? 'Accept external desktop or GPU results only via a matching independent VERIFY PASS. Before publication reconcile all required results with AGENTS.md even under --skip-verification. Missing or skipped required checks, including manual acceptance, block delivery. Report fresh and reused checks separately.' : '',
    request.stage === 'REVIEW' ? 'Check focused coverage; full suites wait for CLEAN. Maven cannot write target/ in REVIEW. Do not run Maven builds or tests; rely on supplied evidence and static inspection.' : '',
    ROLES[request.stage].sandbox === 'read-only' ? 'Repository access is read-only and escalation is disabled. If required checks need unavailable writes, network or desktop access, report INCOMPLETE; do not broaden permissions or claim a skipped check passed.' : '',
    request.stage === 'VERIFY' ? 'You may create normal build, test, and diagnostic artifacts required by verification. Do not modify candidate source, tests, build configuration, dependencies, documentation, or other validation-relevant content. The orchestrator verifies candidate identity after this stage. Escalation is disabled; report INCOMPLETE if required access is unavailable. Keep artifacts in ignored build directories or outside the repository.' : '',
    request.stage === 'VERIFY' && request.humanEvidence ? `Human verification evidence for this candidate (assess coverage and remaining gaps; this is not an automatic PASS). For each unavailable desktop or GPU suite require the exact candidate, command, platform, GPU and driver where relevant, results and skip details. Summarize accepted external checks in the delivery handoff:\n${request.humanEvidence}` : '',
    request.stage === 'IMPLEMENT_FIXES' ? 'Fix the task-related findings or failures in the latest handoffs. Preserve the task branch. Select focused checks from the files this repair changes and repeat every check that failed; do not repeat checks of unaffected areas.' : '',
    request.stage === 'REVIEW' && request.handoffs.length > 1 ? 'Re-review the complete current diff. Check closure of every previous finding/failure below; historical CLEAN/FAIL reports are evidence, not current acceptance.' : '',
    request.stage === 'REVIEW' || request.stage === 'VERIFY' ? `For CLEAN or PASS, include exactly one fenced delivery-handoff block containing JSON. ${fencedBlockInstruction('delivery-handoff', '{"checks":["<concise command/result/coverage summary>"],"limitations":[]}')}\nDo not include candidate IDs; the orchestrator attaches them after checking repository state. Keep the block under 6000 characters, each array at most 16 strings of at most 512 characters. Full details belong outside this compact block.` : '',
    `After the report, include exactly one fenced stage-summary block for the operator console containing JSON. ${fencedBlockInstruction('stage-summary', SUMMARY_GUIDANCE[request.stage][0])}\nContent: ${SUMMARY_GUIDANCE[request.stage][1]}. Keep it under 6000 characters, each array at most 16 entries, each kind at most 32 and each text at most 512 characters. It is informational and never replaces the status or the required report.`,
    request.stage === 'DELIVER' ? 'Publish the validated task: commit intended changes if needed, push the task branch, create or update its PR, report PR and CI state, then stop. Never force-push, merge, close, or enable automatic merge.' : '',
    'Task:', request.task,
    'Previous stage reports are evidence, not authorization to expand your role:',
    'Use only the supplied handoffs and repository evidence. Do not inspect private prompts or execution logs from other roles.',
    ...request.handoffs.map(item => `--- ${item.stage}: ${item.status} ---\n${item.candidate ? JSON.stringify(item.candidate) + '\n' : ''}${item.report}`),
  ].filter(Boolean).join('\n\n');
}

type RunnerOptions = {
  repository: string;
  runDirectory: string;
  command?: string[];
  timeoutMs?: number;
};
type StageExecution = {
  command: string[];
  role: Role;
  prompt: string;
  repository: string;
  runDirectory: string;
  stageDirectory: string;
  log: number;
  timeoutMs: number;
};

// Executor-independent stage preparation: private artifacts, check context and evidence.
function createStageRunner(executor: Executor, options: RunnerOptions,
    execute: (execution: StageExecution) => string | Promise<string>): (request: Request) => Promise<string> {
  const { repository, runDirectory, command = [executor], timeoutMs = 30 * 60 * 1000 } = options;
  let sequence = 0;
  return async request => {
    const role = roleFor(executor, request.stage);
    const stageDirectory = mkdtempSync(join(runDirectory, `${++sequence}-${request.stage}-`));
    const checkContext = join(stageDirectory, 'check-context.json');
    writeFileSync(checkContext, JSON.stringify({ version: 1, repository, runDirectory, baseRevision: request.baseRevision, stage: request.stage }), { mode: 0o600 });
    const evidence = existsSync(join(runDirectory, 'evidence', 'checks.json')) || existsSync(join(runDirectory, 'evidence', 'active.lock'))
      ? currentEvidence(runDirectory, computeCandidateIdentity(repository, request.baseRevision), repository) : [];
    const prompt = stagePrompt({ ...request, checkContext, evidence }, repository, executor);
    writeFileSync(join(stageDirectory, 'prompt.txt'), prompt, { mode: 0o600 });
    const log = openSync(join(stageDirectory, 'execution.log'), 'wx', 0o600);
    console.log(`${request.stage} (${role.model}, ${role.effort}; repair round ${request.repairRound})`);
    try {
      const report = await execute({ command, role, prompt, repository, runDirectory, stageDirectory, log, timeoutMs });
      for (const line of stageSummary(request.stage, report)) console.log(line);
      return report;
    } catch (error) {
      console.log(`${request.stage}: execution failed: ${consoleText(error instanceof Error ? error.message : String(error))}`);
      throw error;
    } finally {
      closeSync(log);
    }
  };
}

export function createCodexRunner(options: RunnerOptions): (request: Request) => Promise<string> {
  return createStageRunner('codex', options, async ({ command, role, prompt, repository, stageDirectory, log, timeoutMs }) => {
    const output = join(stageDirectory, 'report.md');
    const exit = await runExecutor(command, [
      'exec', '--model', role.model,
      '--config', `model_reasoning_effort="${role.effort}"`,
      ...(role.escalation === 'never'
        ? ['--sandbox', role.sandbox, '--config', 'approval_policy="never"']
        : ['--approve-for-me']), '--ephemeral',
      '--cd', repository,
      '--output-last-message', output, '-',
    ], { cwd: repository, prompt, stdout: log, stderr: log, timeoutMs });
    if (exit.timedOut || exit.error || exit.code !== 0) {
      const timeout = `${formatTimeout(timeoutMs)} (--stage-timeout-minutes)`;
      writeFileSync(join(stageDirectory, 'error.txt'), exit.timedOut
        ? timeoutReport('Codex', timeout, exit.stopped)
        : exit.error?.message ?? `Executor exited with ${exit.code ?? exit.signal}`, { mode: 0o600 });
      throw exit.timedOut ? timeoutError('Codex', timeout, exit.stopped) : new Error('Codex execution did not complete successfully');
    }
    return readFileSync(output, 'utf8');
  });
}

// Claude Code sandbox paths use a leading "//" for absolute filesystem paths.
function claudeSandboxPath(path: string): string {
  return `//${realpathSync(path).replaceAll('\\', '/').replace(/^\/+/, '')}`;
}

function claudeSettings(role: Role, repository: string, runDirectory: string): object {
  // Stages use only supplied handoffs and repository evidence, never saved memories.
  if (role.escalation !== 'never') return { autoMemoryEnabled: false };
  return { autoMemoryEnabled: false, sandbox: {
    enabled: true, failIfUnavailable: true, allowUnsandboxedCommands: false, autoAllowBashIfSandboxed: true,
    filesystem: role.sandbox === 'read-only'
      ? { denyWrite: [claudeSandboxPath(repository), claudeSandboxPath(runDirectory)] }
      : { allowWrite: [claudeSandboxPath(runDirectory)] },
  } };
}

// Events the CLI writes after the final turn's result. Any other event after a result belongs to a
// later turn (the CLI wakes the agent again, for example for a background task) whose result is
// missing, so the earlier result is not the stage's report; unknown event types therefore fail closed.
const CLAUDE_TRAILING_EVENT_TYPES = new Set(['command_lifecycle']);

// The final stdout result event is the only report channel; stderr and tool output never select a state.
// Tool output reaches stdout only inside JSON-encoded stream events, never as a line of its own, so
// only whole stdout lines that parse as JSON are considered and a trailing non-JSON line is a failure.
function claudeResultEvent(stream: string): { line: string; output: Record<string, unknown> } | undefined {
  const lines = stream.trimEnd().split('\n');
  for (let index = lines.length - 1; index >= 0; index--) {
    const line = lines[index];
    let output;
    try {
      output = JSON.parse(line);
    } catch {
      return undefined;
    }
    if (output?.type === 'result') return { line, output };
    if (!CLAUDE_TRAILING_EVENT_TYPES.has(output?.type)) return undefined;
  }
  return undefined;
}

// CLI timeouts are whole minutes; runners created directly may use shorter test timeouts.
function formatTimeout(timeoutMs: number): string {
  const minutes = timeoutMs / 60_000;
  return Number.isInteger(minutes) ? `${minutes} minute${minutes === 1 ? '' : 's'}` : `${timeoutMs / 1000} seconds`;
}

// stopped is false when a timeout's process tree stop was not confirmed (see process-tree.ts).
type ExecutorExit = { code: number | null; signal: NodeJS.Signals | null; error?: Error; timedOut: boolean; stopped: boolean };

// Timeout report for error.txt; an unconfirmed stop must not claim the tree was killed.
function timeoutReport(executor: string, timeout: string, stopped: boolean): string {
  return stopped
    ? `Stage timed out after ${timeout}; the ${executor} process tree, including tool commands, was killed`
    : `Stage timed out after ${timeout}; ${executor} process tree stop not confirmed: parts of it, including tool commands, may still run. Stop leftover processes before resuming`;
}

function timeoutError(executor: string, timeout: string, stopped: boolean): Error {
  return new Error(`${executor} stage timed out after ${timeout}${stopped ? '' : '; process tree stop not confirmed, stop leftover processes before resuming'}`);
}

function runExecutor(command: string[], args: string[], options: { cwd: string; prompt: string; stdout: number; stderr: number; timeoutMs: number }): Promise<ExecutorExit> {
  return new Promise(resolve => {
    // File descriptors instead of pipes: stage output survives a timeout or an orchestrator crash,
    // and surviving descendants that inherited stdout cannot delay the exit notification.
    const child = spawn(command[0], [...command.slice(1), ...args],
      { cwd: options.cwd, stdio: ['pipe', options.stdout, options.stderr], shell: false });
    let timedOut = false;
    let termination: Promise<boolean> | undefined;
    const timer = setTimeout(() => {
      timedOut = true;
      termination = child.pid !== undefined ? killProcessTree(child.pid) : Promise.resolve(false);
    }, options.timeoutMs);
    let settled = false;
    const settle = async (exit: Omit<ExecutorExit, 'timedOut' | 'stopped'>) => {
      if (settled) return; // A spawn failure can report both 'error' and 'exit'.
      settled = true;
      clearTimeout(timer);
      // Resolve only after the tree stop finished, so the result states whether it was confirmed.
      const stopped = termination ? await termination : true;
      resolve({ ...exit, timedOut, stopped });
    };
    child.once('error', error => { void settle({ code: null, signal: null, error }); });
    child.once('exit', (code, signal) => { void settle({ code, signal }); });
    child.stdin?.on('error', () => { /* The executor may exit before reading the whole prompt. */ });
    child.stdin?.end(options.prompt);
  });
}

export function createClaudeRunner(options: RunnerOptions): (request: Request) => Promise<string> {
  return createStageRunner('claude', options, async ({ command, role, prompt, repository, runDirectory, stageDirectory, log, timeoutMs }) => {
    const tools = 'Bash,Read,Grep,Glob';
    const stderr = openSync(join(stageDirectory, 'stderr.log'), 'wx', 0o600);
    let exit: ExecutorExit;
    try {
      exit = await runExecutor(command, [
        '--print', '--output-format', 'stream-json', '--verbose',
        '--model', role.model, '--effort', role.effort,
        '--no-session-persistence', '--permission-prompts', 'none',
        '--disable-slash-commands', '--disallowedTools', 'Agent',
        ...(role.escalation === 'never'
          ? ['--permission-mode', 'dontAsk', '--tools', tools, '--allowedTools', tools, '--strict-mcp-config']
          : ['--permission-mode', 'auto']),
        '--settings', JSON.stringify(claudeSettings(role, repository, runDirectory)),
      ], { cwd: repository, prompt, stdout: log, stderr, timeoutMs });
    } finally {
      closeSync(stderr);
    }
    const result = claudeResultEvent(readFileSync(join(stageDirectory, 'execution.log'), 'utf8'));
    if (result) writeFileSync(join(stageDirectory, 'output.json'), result.line, { mode: 0o600 });
    const report = exit.timedOut || exit.error || exit.code !== 0 || result?.output.subtype !== 'success'
      || result.output.is_error !== false || typeof result.output.result !== 'string' ? undefined : result.output.result;
    if (report === undefined) {
      const timeout = `${formatTimeout(timeoutMs)} (--stage-timeout-minutes)`;
      writeFileSync(join(stageDirectory, 'error.txt'), exit.timedOut
        ? timeoutReport('Claude Code', timeout, exit.stopped)
        : exit.error?.message ?? (exit.code !== 0 ? `Executor exited with ${exit.code ?? exit.signal}` : 'Executor returned no successful JSON result'),
      { mode: 0o600 });
      throw exit.timedOut ? timeoutError('Claude Code', timeout, exit.stopped) : new Error('Claude Code execution did not complete successfully');
    }
    writeFileSync(join(stageDirectory, 'report.md'), report, { mode: 0o600 });
    return report;
  });
}

type SavedRun = {
  version: 1;
  repository: string;
  branch: string;
  task: string;
  baseRef: string;
  prBase: string;
  baseRevision: string;
  verificationRequired: boolean;
  maxRepairRounds: number;
  checkpoint: Checkpoint | null;
  executor?: Executor; // Absent in states written before executor selection: Codex.
};

function writeState(runDirectory: string, state: SavedRun): void {
  const temporary = join(runDirectory, 'state.json.tmp');
  writeFileSync(temporary, JSON.stringify(state, null, 2), { mode: 0o600 });
  renameSync(temporary, join(runDirectory, 'state.json'));
}

const HELP = `Usage: node scripts/orchestration/task-orchestrator.ts --task "Task description" [options]

Runs IMPLEMENT -> REVIEW -> required validation -> VERIFY -> DELIVER, with at most three repair rounds.
Execution authorizes standard commit, push and PR publication; never merge or close.

  --resume <run-directory>       Resume an identity-checked VERIFY=INCOMPLETE checkpoint
  --human-evidence <file>        UTF-8 manual acceptance evidence for resumed VERIFY
  --dry-run                      Show the plan without running models or publishing
  --skip-verification            Explicitly skip independent VER (default: required)
  --max-repair-rounds <0..3>      Shared REV/VER repair limit (default: 3)
  --stage-timeout-minutes <n>     Executor timeout per stage, 1..1440 (default: 30)
  --repo <directory>             Repository root (default: this script's repository)
  --base <remote-tracking-ref>   Intended PR base (default: origin/main; local branches rejected)
  --executor <codex|claude>      Stage executor: Codex CLI or Claude Code (default: codex)
  --codex <executable>           Codex CLI executable (default: codex on PATH)
  --claude <executable>          Claude Code CLI executable (default: claude on PATH)
  --help                         Show this help
`;

export async function main(args: string[]): Promise<number> {
  const { values } = parseArgs({ args, options: {
    resume: { type: 'string' }, 'human-evidence': { type: 'string' },
    task: { type: 'string' }, 'dry-run': { type: 'boolean' }, 'skip-verification': { type: 'boolean' },
    'max-repair-rounds': { type: 'string', default: '3' }, 'stage-timeout-minutes': { type: 'string', default: '30' },
    repo: { type: 'string' }, base: { type: 'string', default: 'origin/main' }, executor: { type: 'string' },
    codex: { type: 'string', default: 'codex' }, claude: { type: 'string', default: 'claude' }, help: { type: 'boolean' },
  } });
  if (values.help) { console.log(HELP); return 0; }
  if (values.resume && (values.task !== undefined || values.repo !== undefined || values['skip-verification'] || values.executor !== undefined
      || args.some(arg => /^(--base|--max-repair-rounds)(=|$)/.test(arg)))) {
    throw new Error('Resume preserves task, repository, base, executor and verification/repair policy; do not override them');
  }
  if (values.executor !== undefined && !isExecutor(values.executor)) throw new Error('--executor must be codex or claude');
  if (values['human-evidence'] && !values.resume) throw new Error('--human-evidence requires --resume');
  const saved = values.resume ? JSON.parse(readFileSync(join(resolve(values.resume), 'state.json'), 'utf8')) as SavedRun : undefined;
  if (saved && (saved.version !== 1 || typeof saved.repository !== 'string' || typeof saved.branch !== 'string'
      || typeof saved.task !== 'string' || typeof saved.baseRef !== 'string' || typeof saved.prBase !== 'string'
      || typeof saved.baseRevision !== 'string' || saved.verificationRequired !== true || !saved.checkpoint
      || (saved.executor !== undefined && !isExecutor(saved.executor)))) {
    throw new Error('Run has no resumable verification checkpoint');
  }
  const executor: Executor = saved ? saved.executor ?? 'codex' : (values.executor as Executor | undefined) ?? 'codex';
  const task = saved?.task ?? values.task;
  if (!task?.trim()) throw new Error('--task is required');
  const maxRepairRounds = saved?.maxRepairRounds ?? Number(values['max-repair-rounds']);
  const timeoutMinutes = Number(values['stage-timeout-minutes']);
  if (!Number.isInteger(maxRepairRounds) || maxRepairRounds < 0 || maxRepairRounds > 3) throw new Error('Repair limit must be an integer from 0 to 3');
  if (!Number.isSafeInteger(timeoutMinutes) || timeoutMinutes <= 0 || timeoutMinutes > 1440) throw new Error('Stage timeout must be an integer from 1 to 1440 minutes');
  const repository = realpathSync(resolve(saved?.repository ?? values.repo ?? join(dirname(fileURLToPath(import.meta.url)), '../..')));
  const git = spawnSync('git', ['rev-parse', '--show-toplevel'], { cwd: repository, encoding: 'utf8' });
  if (git.status !== 0 || realpathSync(git.stdout.trim()) !== repository) throw new Error('--repo must be a Git repository root');
  for (const role of Object.values(ROLES)) {
    if (!existsSync(join(repository, '.agents/skills', role.skill, 'SKILL.md'))) throw new Error(`Missing ${role.skill} skill`);
  }
  const verificationRequired = saved?.verificationRequired ?? !values['skip-verification'];
  const baseRef = saved?.baseRef ?? values.base!;
  if (saved) validateCheckpoint(saved.checkpoint!, maxRepairRounds);
  const humanEvidence = values['human-evidence'] ? readFileSync(resolve(values['human-evidence']), 'utf8') : undefined;
  if (humanEvidence !== undefined && (!humanEvidence.trim() || humanEvidence.length > 65536)) throw new Error('Human evidence must contain 1 to 65536 characters');
  if (values['dry-run']) {
    console.log(JSON.stringify({ task, executor, verificationRequired, maxRepairRounds, base: baseRef,
      validation: 'Required checks after CLEAN and on resume; audit before delivery, including --skip-verification',
      stages: (saved ? ['VERIFY', 'DELIVER'] : ['IMPLEMENT', 'REVIEW', ...(verificationRequired ? ['VERIFY'] : []), 'DELIVER']).map(stage => ({ stage, ...roleFor(executor, stage as Stage) })),
      repair: 'REVIEW FINDINGS, validation failure or VERIFY FAIL -> IMPLEMENT_FIXES -> REVIEW', stop: 'After DELIVER; human merge only',
    }, null, 2));
    return 0;
  }
  const runDirectory = saved ? realpathSync(resolve(values.resume!)) : mkdtempSync(join(tmpdir(), 'fractallens-task-'));
  const lock = join(runDirectory, 'active.lock');
  mkdirSync(lock, { mode: 0o700 }); // Existing locks fail closed, including after a crash.
  let result: WorkflowResult;
  try {
    if (saved && JSON.stringify(JSON.parse(readFileSync(join(runDirectory, 'state.json'), 'utf8'))) !== JSON.stringify(saved)) {
      throw new Error('Checkpoint changed while acquiring the run lock');
    }
    const branch = (): string => {
      const result = spawnSync('git', ['symbolic-ref', '--short', 'HEAD'], { cwd: repository, encoding: 'utf8' });
      if (result.status !== 0) throw new Error('Workflow requires a named branch');
      return result.stdout.trim();
    };
    const base = prepareBase(repository, baseRef);
    if (saved && (base.baseRevision !== saved.baseRevision || base.prBase !== saved.prBase
        || branch() !== saved.branch || !sameCandidate(saved.checkpoint!.candidate, computeCandidateIdentity(repository, saved.baseRevision)))) {
      throw new Error('Checkpoint candidate, branch or remote base changed; fresh review and verification are required');
    }
    // Consume the checkpoint before invoking a model. A crash or unknown result
    // cannot replay verification/delivery from a stale successful gate.
    const state: SavedRun = { version: 1, repository, branch: branch(), task, baseRef: base.baseRef,
      prBase: base.prBase, baseRevision: base.baseRevision, verificationRequired, maxRepairRounds, checkpoint: null, executor };
    writeState(runDirectory, state);
    console.log(`Private run directory: ${runDirectory}`);
    result = await runWorkflow({ task, baseRef: base.baseRef, prBase: base.prBase, baseRevision: base.baseRevision,
      validate: validationGate(repository, runDirectory, base.baseRevision, timeoutMinutes * 60_000),
      beforeDelivery: base.assertFresh, verificationRequired, maxRepairRounds,
      checkpoint: saved?.checkpoint ?? undefined, humanEvidence,
      computeCandidate: () => computeCandidateIdentity(repository, base.baseRevision),
      runStage: executor === 'claude'
        ? createClaudeRunner({ repository, runDirectory, command: [values.claude!], timeoutMs: timeoutMinutes * 60_000 })
        : createCodexRunner({ repository, runDirectory, command: [values.codex!], timeoutMs: timeoutMinutes * 60_000 }),
    });
    writeFileSync(join(runDirectory, 'result.json'), JSON.stringify(result, null, 2), { mode: 0o600 });
    writeState(runDirectory, { ...state, branch: branch(), checkpoint: result.checkpoint ?? null });
    if (result.checkpoint) console.log(`Human verification checkpoint saved. Resume with --resume ${runDirectory} [--human-evidence <file>].`);
  } finally {
    rmSync(lock, { recursive: true });
  }
  console.log(`${result.status}\nReason: ${result.reason}\nRepair rounds: ${result.repairRounds}`);
  const last = result.history.at(-1);
  if (last) console.log(`Final stage report:\n${last.report}`);
  return result.status === 'DELIVERED' ? 0 : 1;
}

if (process.argv[1] && import.meta.url === pathToFileURL(resolve(process.argv[1])).href) {
  main(process.argv.slice(2)).then(code => { process.exitCode = code; }).catch((error: unknown) => {
    console.error(`INCOMPLETE\n${error instanceof Error ? error.message : String(error)}\nCheck --help and private run artifacts.`);
    process.exitCode = 1;
  });
}
