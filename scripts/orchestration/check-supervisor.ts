// Runs one automated check command for runCheck and enforces its timeout on the whole process
// tree. Usage: check-supervisor.ts <result-file> <timeout-ms> <grace-ms> -- <executable> <arguments>
// The result file records how the command ended; it is written only after the tree has stopped.
import { spawn } from 'node:child_process';
import { writeFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { terminateProcessTree } from './process-tree.ts';

export type SupervisedExit = { code: number | null; signal: NodeJS.Signals | null; error?: string; timedOut: boolean; stopped: boolean };

const [resultFile, timeoutText, graceText, separator, executable, ...args] = process.argv.slice(2);
if (!resultFile || separator !== '--' || !executable) {
  console.error('Usage: check-supervisor.ts <result-file> <timeout-ms> <grace-ms> -- <executable> <arguments>');
  process.exit(2);
}

// Lets the standalone store recognize a lock whose command may still run.
writeFileSync(join(dirname(resultFile), 'supervisor.pid'), String(process.pid), { mode: 0o600 });
const child = spawn(executable, args, { stdio: ['ignore', 'inherit', 'inherit'], shell: false });
let termination: Promise<boolean> | undefined;
const timer = setTimeout(() => {
  if (child.pid !== undefined) termination = terminateProcessTree(child.pid, Number(graceText));
}, Number(timeoutText));

let finished = false;
const finish = async (exit: Omit<SupervisedExit, 'timedOut' | 'stopped'>) => {
  if (finished) return; // A spawn failure can report both 'error' and 'exit'.
  finished = true;
  clearTimeout(timer);
  const stopped = termination ? await termination : true;
  const result: SupervisedExit = { ...exit, timedOut: termination !== undefined, stopped };
  writeFileSync(resultFile, JSON.stringify(result), { mode: 0o600 });
};
child.once('error', error => { void finish({ code: null, signal: null, error: (error as NodeJS.ErrnoException).code ?? 'unknown error' }); });
child.once('exit', (code, signal) => { void finish({ code, signal }); });
