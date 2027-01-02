import csv
import json
from pathlib import Path
import tempfile
import unittest

import run_deep_interleave_screen as screen

POLICY = Path(__file__).resolve().parents[2] / "benchmarks/policies/9-3-deep-interleave-screen.json"
GOOD = {"time": "t", "ac_power": True, "nominal_thermal": True, "sleep_inhibited": True}
COLUMNS = ("workload,width,height,variant,phase,run,pass_ms,first_tile_ms,cancel_tail_ms,completed_tiles,tiles,"
           "samples,fingerprint,allocated_bytes,gc_ms").split(",")


class DeepInterleaveScreenTest(unittest.TestCase):
    def setUp(self):
        temporary = tempfile.TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        self.root = Path(temporary.name)
        self.policy = json.loads(POLICY.read_text())
        for campaign in self.policy["campaigns"]:
            campaign.update(process_groups=8, samples=4)
        self.ratios = {"scalar": 1.0, "repeat": 1.0, "lanes2": 0.7, "lanes4": 0.6}
        self.overrides = {}

    def campaign(self, tail=0.1, fingerprint=lambda variant: "ab"):
        directory = self.root / "campaign"
        directory.mkdir()
        (directory / "policy.json").write_text(json.dumps(self.policy))
        records = []
        plan = screen.launches(self.policy, self.root, {"dependencies": []}, self.root / "java", directory)
        for record in plan:
            record.update(before=GOOD, after=GOOD, result={"returncode": 0})
            records.append(record)
            campaign = next(c for c in self.policy["campaigns"] if c["size"] == record["size"])
            rows, variant = [], record["variant"]

            def add(workload, phase, run):
                cancelled = phase in screen.TRIGGERS
                ratio = self.overrides.get((workload, variant), self.ratios[variant] if workload == "glitch-aa" else 1.0)
                rows.append([workload, 1, 1, variant, phase, run, 400 * ratio * (1 + record["group"] * 1e-4), 10 * ratio,
                             (tail if variant != "scalar" else 0.1) if cancelled else -1, 1 if cancelled else 2, 2,
                             5, fingerprint(variant), 100, 1])
            for workload in campaign["workloads"]:
                add(workload, "cold", -campaign["warmups"] - 1)
                for run in range(1, campaign["warmups"] + 1):
                    add(workload, "warmup", -run)
                for run in range(campaign["samples"]):
                    add(workload, "sample", run)
            for trigger in screen.TRIGGERS:
                for run in range(campaign["cancel_trials"]):
                    add("glitch-aa", trigger, run)
            self.write(directory / (record["name"] + ".csv"), COLUMNS, rows)
        (directory / "launches.json").write_text(json.dumps(records))
        (directory / "CAMPAIGN_COMPLETE").touch()
        return directory

    @staticmethod
    def write(path, columns, rows):
        with path.open("w", newline="") as stream:
            writer = csv.writer(stream)
            writer.writerow(columns)
            writer.writerows(rows)

    def baseline(self, aa=440):
        directory = self.root / "baseline"
        directory.mkdir()
        self.write(directory / "samples.csv", ["fixture", "width", "height", "phase", "aa_ms"],
                   [["deep-glitch-aa", *size.split("x"), phase, value] for size in ("480x270", "1512x982")
                    for phase, value in (("cold_fixture", 9999), ("sample", aa))])
        return [directory]

    def test_published_policy_and_balanced_orders(self):
        screen.validate_policy(json.loads(POLICY.read_text()))
        for position in range(4):
            self.assertEqual({order[position] for order in screen.ORDERS}, set(range(4)))
        followers = [pair for order in screen.ORDERS for pair in zip(order, order[1:])]
        self.assertEqual(len(set(followers)), 12)

    def test_relaxed_or_unbalanced_policy_is_rejected(self):
        for change in (lambda p: p.update(target_max_ratio=0.95), lambda p: p["campaigns"][0].update(process_groups=6),
                       lambda p: p["campaigns"][1]["workloads"].update({"glitch-aa": "scope"})):
            policy = json.loads(POLICY.read_text())
            change(policy)
            with self.assertRaises(ValueError):
                screen.validate_policy(policy)

    def test_passing_lanes_select_the_faster_count(self):
        result = screen.summarize(self.campaign(), self.baseline())
        self.assertEqual((result["decision"], result["selected"]), ("justified", "lanes4"))

    def test_near_tie_prefers_two_lanes(self):
        self.ratios.update(lanes2=0.61)
        result = screen.summarize(self.campaign(), self.baseline())
        self.assertEqual(result["selected"], "lanes2")

    def test_missed_target_or_control_regression_is_not_justified(self):
        self.ratios.update(lanes2=0.85)
        self.overrides["short-aa", "lanes4"] = 1.2
        result = screen.summarize(self.campaign(), self.baseline())
        self.assertEqual((result["decision"], result["selected"]), ("not_justified", None))

    def test_slow_base_pass_does_not_block(self):
        self.overrides["glitch-base", "lanes4"] = 1.5
        self.assertEqual(screen.summarize(self.campaign(), self.baseline())["decision"], "justified")

    def test_late_cancellation_blocks(self):
        self.assertEqual(screen.summarize(self.campaign(tail=4), self.baseline())["decision"], "not_justified")

    def test_unrepresentative_pass_or_drifting_control_is_inconclusive(self):
        directory = self.campaign()
        self.assertEqual(screen.summarize(directory, self.baseline(aa=800))["decision"], "inconclusive")

    def test_drifting_repeat_control_is_inconclusive(self):
        self.ratios.update(repeat=0.9)
        self.assertEqual(screen.summarize(self.campaign(), self.baseline())["decision"], "inconclusive")

    def test_different_samples_are_rejected(self):
        directory = self.campaign(fingerprint=lambda variant: "cd" if variant == "lanes4" else "ab")
        with self.assertRaisesRegex(ValueError, "Samples differ"):
            screen.summarize(directory, self.baseline())

    def test_missing_pass_and_bad_conditions_are_rejected(self):
        directory = self.campaign()
        path = directory / "480x270-00-scalar.csv"
        complete = path.read_text()
        path.write_text("\n".join(complete.splitlines()[:-1]) + "\n")
        with self.assertRaisesRegex(ValueError, "coverage"):
            screen.load(directory, self.policy)
        path.write_text(complete)
        records = json.loads((directory / "launches.json").read_text())
        records[3]["after"] = dict(GOOD, ac_power=False)
        (directory / "launches.json").write_text(json.dumps(records))
        with self.assertRaisesRegex(ValueError, "ac_power"):
            screen.load(directory, self.policy)


if __name__ == "__main__":
    unittest.main()
