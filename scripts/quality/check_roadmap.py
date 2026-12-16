"""Validate the execution queue and local Markdown links into and out of the roadmap."""

from graphlib import CycleError, TopologicalSorter
from pathlib import Path
import re
import subprocess
from urllib.parse import unquote, urlsplit


HEADER = '| ID | Milestone | Priority | Status | Depends on | Next action |'
ROADMAP = Path('ROADMAP.md')
PLANS = Path('docs/roadmap')
LINK = re.compile(r'\[[^\]\n]*\]\(([^)\s]+)\)')


def queue_errors(lines):
    errors = []
    if len(lines) > 500:
        errors.append(f'ROADMAP.md: {len(lines)} lines exceeds 500')
    if lines.count(HEADER) != 1 or lines.count('### Execution order') != 1:
        return errors + ['ROADMAP.md: expected one execution order and one queue header']
    start = lines.index(HEADER)
    if start < lines.index('### Execution order') or lines[start + 1:start + 2] != ['| --- ' * 6 + '|']:
        return errors + ['ROADMAP.md: invalid queue placement or separator']

    tasks = {}
    finished = False
    for number, line in enumerate(lines[start + 2:], start + 3):
        if line.startswith('#'):
            break
        at = f'ROADMAP.md:{number}'
        if not line.strip():
            finished = True
        if finished:
            if line.startswith('|'):
                errors.append(f'{at}: disconnected queue row')
            continue
        fields = [cell.strip() for cell in line.split('|')]
        if len(fields) != 8 or fields[0] or fields[-1]:
            errors.append(f'{at}: expected six queue columns')
            continue
        task, milestone, priority, status, depends, action = fields[1:-1]
        if not re.fullmatch(r'[A-Z][A-Z0-9]*(?:[.-][A-Z0-9]+)*', task):
            errors.append(f'{at}: invalid task ID')
        if task in tasks:
            errors.append(f'{at}: duplicate task ID {task}')
        if milestone not in {'M1', 'M2', 'M3', 'M4', 'M5', 'M6'}:
            errors.append(f'{at}: invalid milestone')
        if priority not in {'High', 'Normal', 'Later'}:
            errors.append(f'{at}: invalid priority')
        if status not in {'Planned', 'In progress', 'Implemented', 'Blocked'}:
            errors.append(f'{at}: invalid active status')
        if not LINK.search(action):
            errors.append(f'{at}: link the action to its criteria')
        tasks[task] = [] if depends == '-' else [item.strip() for item in depends.split(',')]

    if not tasks:
        errors.append('ROADMAP.md: empty queue')
    for task, dependencies in tasks.items():
        if any(dep not in tasks for dep in dependencies):
            errors.append(f'ROADMAP.md: unknown dependency for {task}')
    try:
        TopologicalSorter(tasks).prepare()
    except CycleError as cycle:
        errors.append('ROADMAP.md: dependency cycle ' + ' -> '.join(cycle.args[1]))
    return errors


def prose(text):
    """Ignore fenced examples and inline code when looking for Markdown syntax."""
    fence = None
    for number, line in enumerate(text.splitlines(), 1):
        marker = re.match(r'^ {0,3}(`{3,}|~{3,})', line)
        if fence:
            if line.strip().startswith(fence) and not line.strip().strip(fence[0]):
                fence = None
        elif marker:
            fence = marker[1]
        else:
            yield number, line if line.startswith('#') else re.sub(r'`[^`]*`', '', line)


def anchors(text):
    names = set()
    for _, line in prose(text):
        heading = re.match(r'^#{1,6}\s+(.+)', line)
        if heading:
            slug = re.sub(r'[^\w -]', '', heading[1].strip().lower()).replace(' ', '-')
            name = slug
            index = 0
            while name in names:
                index += 1
                name = f'{slug}-{index}'
            names.add(name)
        names.update(re.findall(r'<a (?:name|id)="([^"]+)"', line))
    return names


def is_plan(path):
    return path == ROADMAP or PLANS in path.parents


def link_errors(root, documents):
    errors = []
    cache = {}
    for source, text in documents.items():
        for number, line in prose(text):
            for url in LINK.findall(line):
                link = urlsplit(url)
                if link.scheme or link.netloc:
                    continue
                path = source.parent / unquote(link.path) if link.path else source
                try:
                    target = (root / path).resolve().relative_to(root)
                except ValueError:
                    if is_plan(source):
                        errors.append(f'{source}:{number}: link outside repository')
                    continue
                if not (is_plan(source) or is_plan(target)):
                    continue
                if not (root / target).exists() or (target.suffix == '.md' and target not in documents):
                    errors.append(f'{source}:{number}: missing target {target}')
                elif link.fragment and target.suffix == '.md':
                    if target not in cache:
                        cache[target] = anchors(documents[target])
                    if unquote(link.fragment) not in cache[target]:
                        errors.append(f'{source}:{number}: missing anchor in {target}')
    return errors


def main():
    root = Path(__file__).resolve().parents[2]
    paths = subprocess.check_output(
        ['git', 'ls-files', '-z', '--cached', '--others', '--exclude-standard', '--', '*.md'],
        cwd=root, text=True).split('\0')
    documents = {Path(p): (root / p).read_text(encoding='utf-8') for p in paths
                 if p and (root / p).is_file() and not (root / p).is_symlink()}
    lines = documents.get(ROADMAP, '').splitlines()
    errors = queue_errors(lines) + link_errors(root, documents)
    for error in errors:
        print(error)
    print(f'Roadmap: {len(lines)}/500 lines, {len(errors)} errors')
    return int(bool(errors))


if __name__ == '__main__':
    raise SystemExit(main())
