from pathlib import Path
import tempfile
import unittest

from check_roadmap import HEADER, ROADMAP, link_errors, queue_errors


QUEUE = ['### Execution order', HEADER, '| --- | --- | --- | --- | --- | --- |',
         '| P1.7 | M1 | High | Implemented | - | [Metal](#metal) |',
         '| UX-11 | M2 | Normal | Planned | P1.7 | [History](#history) |']


class QueueTest(unittest.TestCase):
    def test_inclusive_limit_counts_blank_lines(self):
        lines = QUEUE + [''] * (500 - len(QUEUE))
        self.assertEqual([], queue_errors(lines))
        self.assertIn('exceeds 500', queue_errors(lines + [''])[0])

    def test_invalid_rows(self):
        for old, new, expected in [
            ('UX-11', 'P1.7', 'duplicate'),
            ('| P1.7 | [History]', '| BAD | [History]', 'unknown dependency'),
            ('| - |', '| UX-11 |', 'cycle'),
            ('Planned', 'Completed', 'invalid active status'),
            ('Planned', 'Deferred', 'invalid active status'),
            ('M2', 'M0', 'invalid milestone'),
            ('Normal', 'Urgent', 'invalid priority'),
            ('[Metal](#metal)', 'No link', 'link the action'),
            ('| M2', 'M2', 'six queue columns'),
        ]:
            with self.subTest(new=new):
                errors = queue_errors([line.replace(old, new) for line in QUEUE])
                self.assertIn(expected, ' '.join(errors))

    def test_missing_or_split_queue(self):
        for lines in ([], QUEUE[:3], QUEUE[:-1] + ['', QUEUE[-1]]):
            self.assertTrue(queue_errors(lines))


class RoadmapLinksTest(unittest.TestCase):
    def test_incoming_outgoing_and_same_document_links(self):
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder).resolve()
            plan = Path('docs/roadmap/PLAN.md')
            other = Path('README.md')
            docs = {
                ROADMAP: '# Start\n[plan](docs/roadmap/PLAN.md#17-test)\n[local](#start)',
                plan: '## 1.7. Test\n[back](../../README.md#guide)\n[web](https://example.org)',
                other: '# Guide\n[queue](ROADMAP.md#start)\n[unrelated](missing.md)\n'
                       '```md\n[example](ROADMAP.md#broken)\n```',
            }
            for path in docs:
                (root / path).parent.mkdir(parents=True, exist_ok=True)
                (root / path).touch()
            self.assertEqual([], link_errors(root, docs))
            for source, link, failure in [
                (ROADMAP, 'missing.md', 'missing target'),
                (other, 'ROADMAP.md#bad', 'missing anchor'),
                (plan, '../../README.md#bad', 'missing anchor'),
                (plan, '#bad', 'missing anchor'),
                (ROADMAP, '../outside', 'outside repository'),
            ]:
                with self.subTest(link=link):
                    broken = dict(docs)
                    broken[source] += f'\n[broken]({link})'
                    errors = link_errors(root, broken)
                    self.assertEqual(1, len(errors))
                    self.assertIn(failure, errors[0])
