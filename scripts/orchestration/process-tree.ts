import { spawnSync } from 'node:child_process';
import { setTimeout as delay } from 'node:timers/promises';

type ProcessEntry = { ppid: number; pgid: number; zombie: boolean };

// Undefined when the process list cannot be read (for example ps denied by a sandbox): callers
// must then treat descendants and termination as unknown, never as absent.
function processTable(): Map<number, ProcessEntry> | undefined {
  const result = spawnSync('ps', ['-A', '-o', 'pid=,ppid=,pgid=,stat='], { encoding: 'utf8', timeout: 10_000 });
  if (result.error || result.status !== 0) return undefined;
  const table = new Map<number, ProcessEntry>();
  for (const line of result.stdout.split('\n')) {
    const [pid, ppid, pgid, stat = ''] = line.trim().split(/\s+/);
    const numbers = [pid, ppid, pgid].map(Number);
    if (numbers.every(Number.isSafeInteger)) table.set(numbers[0], { ppid: numbers[1], pgid: numbers[2], zombie: stat.startsWith('Z') });
  }
  // A readable list always contains the calling process.
  return table.has(process.pid) ? table : undefined;
}

function signal(target: number, name: NodeJS.Signals): void {
  try { process.kill(target, name); } catch { /* Already exited. */ }
}

// Tool commands can start their own process groups (Claude Code Bash tools, Maven forks), so
// killing a root process or its group leaves descendants running. Stop the whole tree first so
// nothing can fork or be reparented away while it is collected.
type Tree = { pids: Set<number>; groups: Set<number>; complete: boolean };

function stopTree(rootPid: number): Tree {
  const pids = new Set<number>();
  const groups = new Set<number>();
  let table: Map<number, ProcessEntry> | undefined = new Map();
  for (let fresh = [rootPid]; fresh.length > 0;) {
    for (const pid of fresh) {
      if (pid === process.pid) continue;
      signal(pid, 'SIGSTOP');
      pids.add(pid);
    }
    table = processTable();
    // Without a current table the caller's own group cannot be excluded, so a partial walk
    // signals only the collected processes, never a group.
    if (!table) return { pids, groups: new Set(), complete: false };
    for (const [pid, entry] of table) if (pids.has(pid)) groups.add(entry.pgid);
    fresh = [...table].filter(([pid, entry]) => !pids.has(pid) && pids.has(entry.ppid)).map(([pid]) => pid);
  }
  // Without a separate group the root shares the caller's group, which must survive.
  groups.delete(table.get(process.pid)?.pgid ?? -1);
  for (const group of [...groups]) if (group <= 1) groups.delete(group);
  return { pids, groups, complete: true };
}

function deliver(tree: Tree, name: NodeJS.Signals): void {
  for (const group of tree.groups) signal(-group, name);
  for (const pid of tree.pids) signal(pid, name);
}

function taskkill(rootPid: number): void {
  spawnSync('taskkill', ['/pid', String(rootPid), '/t', '/f'], { stdio: 'ignore', timeout: 10_000 });
}

async function waitUntilGone(pids: Set<number>, timeoutMs: number): Promise<boolean> {
  for (const deadline = Date.now() + timeoutMs; ;) {
    const table = processTable();
    if (!table) return false;
    if (![...pids].some(pid => table.has(pid) && !table.get(pid)!.zombie)) return true;
    if (Date.now() >= deadline) return false;
    await delay(100);
  }
}

// Forces the whole tree (SIGKILL) without a cleanup grace and resolves once every collected
// process has exited. Returns false unless termination of the complete tree was confirmed.
export async function killProcessTree(rootPid: number): Promise<boolean> {
  if (process.platform === 'win32') {
    taskkill(rootPid);
    return false; // taskkill reports no confirmation of the whole tree.
  }
  const tree = stopTree(rootPid);
  deliver(tree, 'SIGKILL');
  // A partial walk leaves descendants unknown, so their termination cannot be confirmed.
  return tree.complete && waitUntilGone(tree.pids, 10_000);
}

// Lets the tree clean up (SIGTERM) before forcing it (SIGKILL), and resolves only once every
// collected process has exited, so callers never record a result while descendants still run.
// Returns false unless termination of the complete tree was confirmed.
export async function terminateProcessTree(rootPid: number, graceMs: number): Promise<boolean> {
  if (process.platform === 'win32') {
    taskkill(rootPid);
    return false; // taskkill reports no confirmation of the whole tree.
  }
  const tree = stopTree(rootPid);
  if (!tree.complete) {
    // Descendants are unknown; force what is known and report the stop as unconfirmed.
    deliver(tree, 'SIGKILL');
    return false;
  }
  deliver(tree, 'SIGTERM');
  deliver(tree, 'SIGCONT');
  if (await waitUntilGone(tree.pids, graceMs)) return true;
  deliver(tree, 'SIGKILL');
  return waitUntilGone(tree.pids, 10_000);
}
