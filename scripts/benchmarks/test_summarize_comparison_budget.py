import json
from pathlib import Path
import tempfile
import unittest

from run_comparison_budget import SIZES, VIEWS, schedule
from summarize_comparison_budget import p95, read_recording, summarize

STEPS = ("drag", "zoom-then-drag")


def recording(views, base_ms, superseded=True, extra=()):
    lines = ["# Java=26", "view,step,phase,trial,input,render,stage,nanos,duration_nanos"]
    for view in views.split("+"):
        for step in STEPS:
            for trial in (-1, 0, 1):
                prefix = f"{view},{step},{'warmup' if trial < 0 else 'sample'},{trial},"
                first = 2 if step == "zoom-then-drag" else 1
                events = [(1, 0, "input_scroll", 0), (1, 0, "preview_publish_post_layout", 5)]
                if first == 2 and superseded:
                    events += [(1, 1, "render_start", 8), (1, 1, "base_publish_post_layout", 9)]
                else:
                    first = 1
                events += [(2, 0, "input_drag", 10), (2, first, "render_start", 12),
                           (2, first, "base_publish_post_layout", 10 + base_ms),
                           (2, first, "complete", 10 + 3 * base_ms),
                           (2, first, "complete_post_layout", 11 + 3 * base_ms)]
                lines += [prefix + f"{i},{r},{stage},{ms * 1_000_000},0" for i, r, stage, ms in events]
    return "\n".join(lines + list(extra)) + "\n# workers_exited_after_close_nanos=2000000\n"


class ComparisonBudgetTest(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name)
        self.launches = []

    def add(self, name, views, text, resources=False, returncode=0, rss=100):
        (self.root / (name + ".csv")).write_text(text)
        self.launches.append(dict(name=name, views=views, size="600x760", resources=resources,
                                  result=dict(returncode=returncode, max_rss_bytes=rss)))
        (self.root / "launches.json").write_text(json.dumps(self.launches))

    def add_resources(self, views, runnable=11, rss=300):
        self.add("resources-" + views, views, recording(views, 900, extra=(
            f"# resource_samples=9; peak_runnable_workers={runnable}; peak_live_workers=22; peak_heap_bytes=50",
            "# live_heap_bytes=40")), resources=True, rss=rss)

    def test_pools_timing_processes_and_keeps_resource_runs_out_of_timings(self):
        self.add("t0", "mandelbrot", recording("mandelbrot", 20))
        self.add("t1", "mandelbrot", recording("mandelbrot", 40))
        self.add_resources("mandelbrot")
        rows, usage = summarize(self.root)
        drag = next(r for r in rows if r["step"] == "drag")
        self.assertEqual((4, 5, 30, 40, 91, 121), (drag["samples"], drag["first_visible_ms_p95"],
                         drag["target_ms_median"], drag["target_ms_p95"], drag["complete_ms_median"], drag["complete_ms_p95"]))
        self.assertEqual(8, next(r for r in rows if r["step"] == "all")["samples"])
        self.assertEqual((300, 11, 40, 3), (usage[0]["max_rss_bytes"], usage[0]["peak_runnable_workers"],
                         usage[0]["live_heap_bytes"], usage[0]["processes"]))

    def test_reports_side_by_side_views_separately(self):
        self.add("t0", "deep+julia", recording("deep+julia", 20))
        self.add_resources("deep+julia", runnable=22)
        rows, _ = summarize(self.root)
        self.assertEqual({"deep", "julia"}, {r["view"] for r in rows})

    def test_target_excludes_the_superseded_render(self):
        trials, _ = read_recording(self.write(recording("julia", 20)))
        self.assertEqual((20, 1), (trials["julia", "zoom-then-drag", 0]["target_ms"],
                                   trials["julia", "zoom-then-drag", 0]["superseded"]))

    def write(self, text):
        path = self.root / "single.csv"
        path.write_text(text)
        return path

    def test_rejects_invalid_campaigns(self):
        with self.assertRaisesRegex(ValueError, "Failed recording"):
            read_recording(self.write(recording("julia", 20, extra=("# FAILED: x",))))
        with self.assertRaisesRegex(ValueError, "workers exited"):
            read_recording(self.write(recording("julia", 20).replace("# workers_exited", "# other")))
        with self.assertRaisesRegex(ValueError, "did not complete"):
            read_recording(self.write(recording("julia", 20).replace(",complete,", ",other,")))
        self.add("t0", "julia", recording("julia", 20))
        with self.assertRaisesRegex(ValueError, "No resource run"):
            summarize(self.root)
        self.add_resources("julia")
        summarize(self.root)
        self.add("t1", "deep", recording("julia", 20))
        with self.assertRaisesRegex(ValueError, "Recorded views differ"):
            summarize(self.root)
        self.launches.pop()
        self.add("t2", "julia", recording("julia", 20), returncode=1)
        with self.assertRaisesRegex(ValueError, "Failed JVM"):
            summarize(self.root)

    def test_rejects_interruption_step_that_interrupted_nothing(self):
        self.add("t0", "julia", recording("julia", 20, superseded=False))
        self.add_resources("julia")
        with self.assertRaisesRegex(ValueError, "superseded a render"):
            summarize(self.root)

    def test_schedule_covers_every_configuration_and_alternates_order(self):
        plan = schedule(VIEWS, SIZES, 3)
        self.assertEqual(40, len(plan))
        self.assertEqual(40, len({p["name"] for p in plan}))
        timing = [(p["views"], p["size"]) for p in plan if not p["resources"]]
        self.assertEqual(timing[:10], list(reversed(timing[10:20])))
        self.assertEqual(10, sum(p["resources"] for p in plan))

    def test_resource_only_campaign_has_usage_without_timings(self):
        self.assertTrue(all(p["resources"] for p in schedule(VIEWS, SIZES, 0)))
        self.add_resources("julia")
        rows, usage = summarize(self.root)
        self.assertEqual(([], 11), (rows, usage[0]["peak_runnable_workers"]))

    def test_p95_uses_nearest_rank(self):
        self.assertEqual(19, p95(range(1, 21)))


if __name__ == "__main__":
    unittest.main()
