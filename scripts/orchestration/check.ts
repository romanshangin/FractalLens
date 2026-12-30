import { spawnSync } from 'node:child_process';
import { mkdirSync, readFileSync, realpathSync } from 'node:fs';
import { join, resolve } from 'node:path';
import { pathToFileURL } from 'node:url';
import { parseArgs } from 'node:util';
import { candidatePaths, computeCandidateIdentity, coverageGap, requiredChecks, ROLES } from './task-orchestrator.ts';
import { BUILTIN_CHECK_IDS, checkDefinition, currentEvidence, missingReason, ProcessStopUnconfirmedError, runCheck, STANDALONE_STORE, type CheckContext, type CheckEvidence } from './validation-evidence.ts';

const UNCONFIRMED_STOP_WARNING = 'Stop of the command\'s process tree was not confirmed; parts of it may still run. Do not start further checks; report INCOMPLETE.';

const HELP = `Usage: node scripts/orchestration/check.ts [--base <ref>] [--check <id>] [--fresh] [--no-reuse] [--timeout-seconds <1..86400>] [-- <executable> <arguments>]
       node scripts/orchestration/check.ts [--base <ref>] --status
       node scripts/orchestration/check.ts --context <check-context.json> --check <id> [options] [-- <executable> <arguments>]

Without --context, results are kept in the Git directory of the current checkout and shared by all
sessions that work in it. --status runs nothing; it lists the checks this candidate requires after
CLEAN and other current results. --base defaults to main, or origin/main without it, and --check to "focused".
Built-ins: ${BUILTIN_CHECK_IDS.join(', ')}. Other IDs require an explicit command.`;

function standaloneContext(requested?: string): CheckContext {
  // A clone of one branch has no local main.
  const base = requested ?? ['main', 'origin/main'].find(ref => spawnSync('git', ['merge-base', ref, 'HEAD']).status === 0) ?? 'main';
  const git = (...args: string[]): string => {
    const result = spawnSync('git', args, { encoding: 'utf8' });
    if (result.error || result.status !== 0) throw new Error(`Cannot establish the checkout or its base ${base}; run inside the repository or pass --base`);
    return result.stdout.trim();
  };
  const repository = realpathSync(git('rev-parse', '--show-toplevel'));
  const runDirectory = join(realpathSync(git('rev-parse', '--absolute-git-dir')), STANDALONE_STORE);
  return { version: 1, repository, runDirectory, baseRevision: git('rev-parse', '--verify', '--end-of-options', `${base}^{commit}`), stage: 'STANDALONE' };
}

const logPath = (context: CheckContext, entry: CheckEvidence): string => join(context.runDirectory, 'evidence', entry.log);

function printStatus(context: CheckContext): number {
  const candidate = computeCandidateIdentity(context.repository, context.baseRevision);
  console.log(`Candidate: ${JSON.stringify(candidate)}`);
  const records = currentEvidence(context.runDirectory, candidate, context.repository, true);
  const describe = (entry: CheckEvidence): string => `${entry.summary} | ${entry.timestamp} | ${logPath(context, entry)}`;
  const required = requiredChecks(candidatePaths(context.repository, context.baseRevision));
  let missing = 0;
  console.log(required.length ? 'Required after CLEAN:' : 'Required after CLEAN: no automated suite');
  for (const id of required) {
    const entry = records.find(record => record.checkId === id);
    const status = !entry ? 'MISSING' : entry.result !== 'PASS' ? entry.result
      : coverageGap(id, entry.summary, readFileSync(logPath(context, entry), 'utf8')) ? 'COVERAGE GAP'
      : entry.reusable ? 'PASS' : 'NOT REUSABLE';
    if (status !== 'PASS') missing++;
    console.log(`  ${status} ${id}${entry ? ` | ${describe(entry)}` : `: ${missingReason(context.runDirectory, candidate, context.repository, id)}`}`);
  }
  const others = records.filter(record => !required.includes(record.checkId));
  if (others.length) console.log('Other current results:');
  for (const entry of others) console.log(`  ${entry.result}${entry.reusable ? '' : ' (not reusable)'} ${entry.checkId} ${JSON.stringify(entry.command)} | ${describe(entry)}`);
  return missing ? 1 : 0;
}

// The command output stays in the log. Show what a failure needs first.
function printFailure(log: string): void {
  const lines = readFileSync(log, 'utf8').trimEnd().split(/\r?\n/);
  const errors = lines.filter(line => /^(\[ERROR\]|not ok |FAIL:|ERROR:)/.test(line)).slice(0, 40);
  console.log([...errors, '--- End of the log ---', ...lines.slice(-30)].join('\n'));
}

export function main(args: string[]): number {
  const { values, positionals } = parseArgs({ args, allowPositionals: true, options: {
    context: { type: 'string' }, check: { type: 'string' }, base: { type: 'string' }, status: { type: 'boolean' }, fresh: { type: 'boolean' },
    'no-reuse': { type: 'boolean' }, 'timeout-seconds': { type: 'string', default: '1800' }, help: { type: 'boolean' },
  } });
  if (values.help) {
    console.log(HELP);
    return 0;
  }
  if (values.context && (!values.check || values.base !== undefined || values.status)) throw new Error('--context requires --check and accepts neither --base nor --status');
  if (values.status && (values.check || values.fresh || values['no-reuse'] || positionals.length)) throw new Error('--status runs no check');
  if (!values.context && !values.status && !values.check && !positionals.length) throw new Error('--check, --status or a command is required');
  const timeout = Number(values['timeout-seconds']);
  if (!Number.isSafeInteger(timeout) || timeout < 1 || timeout > 86400) throw new Error('Timeout must be 1 to 86400 seconds');
  const standalone = !values.context;
  const context: CheckContext = standalone ? standaloneContext(values.base) : JSON.parse(readFileSync(resolve(values.context!), 'utf8'));
  if (values.status) return printStatus(context);
  if (standalone) mkdirSync(context.runDirectory, { recursive: true, mode: 0o700 });
  else if (context.version !== 1 || typeof context.repository !== 'string' || typeof context.runDirectory !== 'string'
      || typeof context.baseRevision !== 'string' || !Object.hasOwn(ROLES, context.stage)) throw new Error('Invalid check context');
  context.repository = realpathSync(context.repository);
  context.runDirectory = realpathSync(context.runDirectory);
  const result = runCheck({ context, definition: checkDefinition(values.check ?? 'focused', positionals, !values['no-reuse']),
    computeCandidate: () => computeCandidateIdentity(context.repository, context.baseRevision), fresh: values.fresh, timeoutMs: timeout * 1000,
    onStart: standalone ? log => console.log(`Running; output: ${log}`) : undefined });
  const { evidence } = result;
  console.log(`${result.cached ? 'CACHED ' : ''}${evidence.result} ${evidence.checkId}\n${evidence.summary}`);
  if (standalone) console.log(`${result.cached ? `Recorded ${evidence.timestamp}; repeat with --fresh. ` : ''}Log: ${logPath(context, evidence)}`);
  if (standalone && evidence.result !== 'PASS') printFailure(logPath(context, evidence));
  if (result.stopUnconfirmed) console.log(UNCONFIRMED_STOP_WARNING);
  if (evidence.result === 'PASS') return 0;
  // Callers of a wrapper rely on its exit codes, for example the environment limits of run-fx-tests.
  return standalone ? evidence.exitCode || 1 : 1;
}

if (process.argv[1] && import.meta.url === pathToFileURL(resolve(process.argv[1])).href) {
  try { process.exitCode = main(process.argv.slice(2)); }
  catch (error) {
    console.error(`INCOMPLETE\n${error instanceof Error ? error.message : String(error)}`);
    if (error instanceof ProcessStopUnconfirmedError) console.error(UNCONFIRMED_STOP_WARNING);
    process.exitCode = 1;
  }
}
