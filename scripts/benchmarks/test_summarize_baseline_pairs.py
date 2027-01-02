import csv
import hashlib
import json
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch
import subprocess

from summarize_baseline_pairs import HEADLESS_SCOPES, judge, validate_policy, validate_campaign, paired_statistics, summarize
from prepare_baseline_build import native_menu_scripts, verify_build


def write_json(path, data):
    path.write_text(json.dumps(data, indent=2) + "\n")


def write_rows(path, rows):
    with path.open("w", newline="") as f:
        writer = csv.DictWriter(f, fieldnames=rows[0], lineterminator="\n")
        writer.writeheader(); writer.writerows(rows)


class PairValidationTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        self.policy = dict(version="9.1-pairs-v1", purpose="calibration", runner="headless", sizes="480x270", fixtures="case",
                           process_pairs=3, samples=10, warmups=1, timeout_seconds=100,
                           metrics=[dict(fixture="case", step="render", metric="backend_ms", role="target", max_ratio=.9),
                                    dict(fixture="case", step="render", metric="returned_argb_ms", role="control", max_ratio=1.05)])
        write_json(self.root / "policy.json", self.policy)
        self.policy_hash = hashlib.sha256((self.root / "policy.json").read_bytes()).hexdigest()
        for label in "AB":
            write_json(self.root / ("build-" + label + ".json"), dict(identity="same", revision="revision"))
        self.launches = []
        for pair in range(3):
            order = "AB" if pair % 2 == 0 else "BA"
            for label in order:
                name = f"pair-{pair:02d}-{label}"
                d = self.root / name; d.mkdir()
                self.launches.append(dict(process_pair=pair, order=order, label=label, directory=name, policy_sha256=self.policy_hash,
                                          command=["java"], result=dict(returncode=0)))
                write_rows(d / "manifest.csv", [dict(matrix="9.1-v1", fixture="case", step="render", width="480", height="270", actual_cap="300", cancel_trigger="none")])
                (d / "environment.txt").write_text("matrix=9.1-v1\njava=26\nvm=HotSpot\nos=macOS\narch=aarch64\nprocessors=12\nworkers_per_pool=11\nmax_heap_bytes=4294967296\naa_profile=false\nvm_arguments=[-Xmx4g]\nsamples=10\nwarmups=1\nrevision=revision\nlabel=" + label + "\n")
                rows = []
                for phase, run in [("cold_fixture", -2), ("warmup", -1)] + [("sample", i) for i in range(10)]:
                    rows.append(dict(fixture="case", step="render", width="480", height="270", phase=phase, run=str(run), backend="CPU", cap="300",
                                     reused_pixels="0", reuse_source="none", complete="true", sample_hash="42", argb_hash="43", backend_ms="10", returned_argb_ms="20"))
                write_rows(d / "samples.csv", rows)
        write_json(self.root / "launches.json", self.launches)
        (self.root / "CAMPAIGN_COMPLETE").write_text("complete\n")

    def change_rows(self, directory, change):
        p = self.root / directory / "samples.csv"
        with p.open() as f:
            rows = list(csv.DictReader(f))
        change(rows)
        write_rows(p, rows)

    def test_complete_calibration_never_claims_speedup(self):
        result = summarize(self.root)
        self.assertEqual("calibration_only", result["timing_verdict"])
        self.assertEqual("not_evaluated", result["production_promotion"])
        self.assertEqual(30, result["metrics"][0]["pairs"])
        self.assertEqual(3, result["metrics"][0]["process_pairs"])
        with self.assertRaisesRegex(ValueError, "already exists"):
            summarize(self.root)

    def set_matrix(self, matrix, directories=None):
        for launch in self.launches:
            if directories is not None and launch["directory"] not in directories:
                continue
            d = self.root / launch["directory"]
            p = d / "manifest.csv"
            p.write_text(p.read_text().replace("9.1-v1", matrix))
            p = d / "environment.txt"
            p.write_text(p.read_text().replace("matrix=9.1-v1", "matrix=" + matrix))

    def test_accepts_current_matrix_without_jitter_fixtures(self):
        self.set_matrix("9.1-v2")
        validate_campaign(self.root)

    def test_accepts_matrix_with_shortened_derived_coordinates(self):
        self.set_matrix("9.1-v3")
        validate_campaign(self.root)

    def test_accepts_matrix_with_antenna_fixture(self):
        self.set_matrix("9.1-v4")
        validate_campaign(self.root)

    def test_rejects_unknown_matrix(self):
        self.set_matrix("9.1-v5")
        with self.assertRaisesRegex(ValueError, "Unknown fixture matrix"):
            validate_campaign(self.root)

    def test_rejects_builds_from_different_matrices(self):
        self.set_matrix("9.1-v2", {"pair-00-B", "pair-01-B", "pair-02-B"})
        with self.assertRaisesRegex(ValueError, "contract mismatch"):
            validate_campaign(self.root)

    def test_rejects_changed_order(self):
        self.launches[0], self.launches[1] = self.launches[1], self.launches[0]
        write_json(self.root / "launches.json", self.launches)
        with self.assertRaisesRegex(ValueError, "reordered"):
            validate_campaign(self.root)

    def test_rejects_missing_cold_row(self):
        self.change_rows("pair-00-A", lambda rows: rows.pop(0))
        with self.assertRaisesRegex(ValueError, "Missing cold"):
            validate_campaign(self.root)

    def test_rejects_missing_measured_pair(self):
        self.change_rows("pair-00-B", lambda rows: rows.pop())
        with self.assertRaisesRegex(ValueError, "Missing cold"):
            validate_campaign(self.root)

    def test_rejects_instrumentation_in_actual_jvm_arguments(self):
        p = self.root / "pair-00-A/environment.txt"
        p.write_text(p.read_text().replace("[-Xmx4g]", "[-Xmx4g, -XX:StartFlightRecording=settings=profile]"))
        with self.assertRaisesRegex(ValueError, "Instrumented"):
            validate_campaign(self.root)

    def test_rejects_interval_diagnostics_enabled_after_jvm_launch(self):
        p = self.root / "pair-00-A/environment.txt"
        p.write_text(p.read_text() + "interval_jfr=true\n")
        with self.assertRaisesRegex(ValueError, "Instrumented"):
            validate_campaign(self.root)

    def test_rejects_experimental_frame_preparation_in_a_standard_campaign(self):
        p = self.root / "pair-00-A/environment.txt"
        p.write_text(p.read_text() + "frame_preparation=worker\n")
        with self.assertRaisesRegex(ValueError, "own policy"):
            validate_campaign(self.root)

    def test_rejects_changed_heap(self):
        p = self.root / "pair-00-A/environment.txt"
        p.write_text(p.read_text().replace("4294967296", "2147483648"))
        with self.assertRaisesRegex(ValueError, "heap mismatch"):
            validate_campaign(self.root)

    def test_rejects_changed_runtime(self):
        p = self.root / "pair-01-B/environment.txt"
        p.write_text(p.read_text().replace("java=26", "java=27"))
        with self.assertRaisesRegex(ValueError, "Runtime/hardware/heap mismatch"):
            validate_campaign(self.root)

    def test_rejects_unsuccessful_process_even_with_complete_rows(self):
        self.launches[-1]["result"]["returncode"] = 1
        write_json(self.root / "launches.json", self.launches)
        with self.assertRaisesRegex(ValueError, "Unsuccessful JVM"):
            validate_campaign(self.root)

    def test_rejects_nan_metric(self):
        self.change_rows("pair-02-B", lambda rows: rows[-1].update(backend_ms="NaN"))
        with self.assertRaisesRegex(ValueError, "Invalid timing"):
            validate_campaign(self.root)

    def test_rejects_stable_but_different_candidate_fingerprint(self):
        for pair in range(3):
            self.change_rows(f"pair-{pair:02d}-B", lambda rows: [r.update(sample_hash="99") for r in rows])
        with self.assertRaisesRegex(ValueError, "fingerprint mismatch"):
            validate_campaign(self.root)

    def test_rejects_retroactive_policy_change(self):
        self.policy["metrics"][0]["max_ratio"] = .8
        write_json(self.root / "policy.json", self.policy)
        with self.assertRaisesRegex(ValueError, "Policy changed"):
            validate_campaign(self.root)

    def test_rejects_missing_metric(self):
        self.change_rows("pair-00-B", lambda rows: rows[-1].update(backend_ms="-1"))
        with self.assertRaisesRegex(ValueError, "metric missing"):
            validate_campaign(self.root)

    def test_rejects_short_confirmation(self):
        self.policy["samples"] = 9
        with self.assertRaisesRegex(ValueError, "30 measured pairs"):
            validate_policy(self.policy)

    def test_candidate_timing_pass_still_requires_production_validation(self):
        self.policy["purpose"] = "candidate"
        write_json(self.root / "policy.json", self.policy)
        digest = hashlib.sha256((self.root / "policy.json").read_bytes()).hexdigest()
        for r in self.launches:
            r["policy_sha256"] = digest
        write_json(self.root / "launches.json", self.launches)
        write_json(self.root / "build-B.json", dict(identity="candidate", revision="revision"))
        for pair in range(3):
            self.change_rows(f"pair-{pair:02d}-B", lambda rows: [r.update(backend_ms="8", returned_argb_ms="18") for r in rows])
        result = summarize(self.root)
        self.assertEqual("pass", result["timing_verdict"])
        self.assertEqual("not_evaluated", result["production_promotion"])

    def make_non_inferiority(self, candidate_identity="candidate"):
        self.policy.update(purpose="non_inferiority",
                           metrics=[dict(fixture="case", step="render", metric="backend_ms", role="control", max_ratio=1.05)])
        write_json(self.root / "policy.json", self.policy)
        digest = hashlib.sha256((self.root / "policy.json").read_bytes()).hexdigest()
        for r in self.launches:
            r["policy_sha256"] = digest
        write_json(self.root / "launches.json", self.launches)
        write_json(self.root / "build-B.json", dict(identity=candidate_identity, revision="revision"))

    def test_non_inferiority_compares_different_builds_on_controls_only(self):
        self.make_non_inferiority()
        for pair in range(3):
            self.change_rows(f"pair-{pair:02d}-B", lambda rows: [r.update(backend_ms="10.2") for r in rows])
        result = summarize(self.root)
        self.assertEqual("non_inferiority", result["purpose"])
        self.assertEqual("pass", result["timing_verdict"])
        self.assertEqual("not_evaluated", result["production_promotion"])

    def test_non_inferiority_fails_a_regression_beyond_its_control_limit(self):
        self.make_non_inferiority()
        for pair in range(3):
            self.change_rows(f"pair-{pair:02d}-B", lambda rows: [r.update(backend_ms="11") for r in rows])
        self.assertEqual("fail", summarize(self.root)["timing_verdict"])

    def test_non_inferiority_rejects_targets_and_identical_builds(self):
        self.policy.update(purpose="non_inferiority")
        with self.assertRaisesRegex(ValueError, "control metrics only"):
            validate_policy(self.policy)
        self.make_non_inferiority(candidate_identity="same")
        with self.assertRaisesRegex(ValueError, "Build identity"):
            validate_campaign(self.root)

    def make_optimization(self, optimization_class="local", affected=True):
        """Turns the three recorded process pairs into a 30-pair optimization campaign of one sample each."""
        self.policy.update(version="9.1-pairs-v2", purpose="candidate", optimization_class=optimization_class, process_pairs=30, samples=1)
        self.policy["metrics"][0]["max_ratio"] = .95 if optimization_class == "local" else .9
        self.policy["metrics"][1]["affected"] = affected
        write_json(self.root / "policy.json", self.policy)
        digest = hashlib.sha256((self.root / "policy.json").read_bytes()).hexdigest()
        write_json(self.root / "build-B.json", dict(identity="candidate", revision="revision"))
        manifest = (self.root / "pair-00-A/manifest.csv").read_text()
        environment = (self.root / "pair-00-A/environment.txt").read_text().replace("samples=10", "samples=1")
        with (self.root / "pair-00-A/samples.csv").open() as f:
            rows = [r for r in csv.DictReader(f) if r["phase"] != "sample" or r["run"] == "0"]
        self.launches = []
        for pair in range(30):
            order = "AB" if pair % 2 == 0 else "BA"
            for label in order:
                name = f"pair-{pair:02d}-{label}"
                d = self.root / name
                d.mkdir(exist_ok=True)
                (d / "manifest.csv").write_text(manifest)
                (d / "environment.txt").write_text(environment.replace("label=A", "label=" + label))
                write_rows(d / "samples.csv", rows)
                self.launches.append(dict(process_pair=pair, order=order, label=label, directory=name, policy_sha256=digest,
                                          command=["java"], result=dict(returncode=0)))
        write_json(self.root / "launches.json", self.launches)

    def set_timings(self, a, b):
        """a and b map a process pair to (backend_ms, returned_argb_ms)."""
        for pair in range(30):
            for label, timing in (("A", a), ("B", b)):
                backend, returned = timing(pair)
                self.change_rows(f"pair-{pair:02d}-{label}",
                                 lambda rows: [r.update(backend_ms=str(backend), returned_argb_ms=str(returned)) for r in rows])

    def test_local_optimization_passes_with_a_confirmed_gain_between_five_and_ten_percent(self):
        self.make_optimization()
        self.set_timings(lambda pair: (400, 500), lambda pair: (372, 480))
        result = summarize(self.root)
        self.assertEqual("pass", result["timing_verdict"])
        self.assertEqual("local", result["optimization_class"])
        self.assertEqual("not_evaluated", result["production_promotion"])
        self.assertEqual(28, result["metrics"][0]["median_saving_ms"])

    def test_complex_optimization_still_needs_ten_percent(self):
        self.make_optimization("complex")
        self.set_timings(lambda pair: (400, 500), lambda pair: (372, 480))
        self.assertEqual("fail", summarize(self.root)["timing_verdict"])

    def test_local_optimization_needs_an_eight_millisecond_saving(self):
        self.make_optimization()
        self.set_timings(lambda pair: (40, 500), lambda pair: (32.5, 500))
        result = summarize(self.root)
        self.assertEqual("fail", result["timing_verdict"])
        self.assertLessEqual(result["metrics"][0]["ratio_ci95_high"], .95)

    def noisy_control(self, pair):
        return 400, 100 if pair % 2 else 150

    def test_unaffected_control_noise_does_not_block_a_local_optimization(self):
        self.make_optimization(affected=False)
        self.set_timings(self.noisy_control, lambda pair: (372, 120))
        result = summarize(self.root)
        self.assertEqual("pass", result["timing_verdict"])
        self.assertEqual(["returned_argb_ms"], [m["metric"] for m in result["non_blocking_inconclusive"]])
        self.assertEqual("inconclusive", result["metrics"][1]["timing_verdict"])

    def test_affected_control_noise_blocks_a_local_optimization(self):
        self.make_optimization(affected=True)
        self.set_timings(self.noisy_control, lambda pair: (372, 120))
        result = summarize(self.root)
        self.assertEqual("inconclusive", result["timing_verdict"])
        self.assertEqual([], result["non_blocking_inconclusive"])

    def test_unaffected_control_noise_blocks_a_complex_optimization(self):
        self.make_optimization("complex", affected=False)
        self.set_timings(self.noisy_control, lambda pair: (340, 120))
        self.assertEqual("inconclusive", summarize(self.root)["timing_verdict"])

    def test_confirmed_regression_of_an_unaffected_control_fails(self):
        self.make_optimization(affected=False)
        self.set_timings(lambda pair: (400, 100), lambda pair: (372, 110))
        self.assertEqual("fail", summarize(self.root)["timing_verdict"])

    def test_control_floor_is_one_millisecond_and_only_for_the_tiered_policy(self):
        stats = dict(median_a_ms=10, ratio_ci95_low=1.06, ratio_ci95_high=1.1)
        rows = [dict(a_ms=10, b_ms=10.8)]
        tiered = dict(version="9.1-pairs-v2", optimization_class="complex")
        self.assertEqual("pass", judge(tiered, "control", 1.05, stats, rows)[0])
        self.assertEqual("inconclusive", judge(tiered, "control", 1.05, stats | dict(ratio_ci95_high=1.11), rows)[0])
        self.assertEqual(("fail", {}), judge(dict(version="9.1-pairs-v1"), "control", 1.05, stats, rows))
        # Above 20 ms the relative limit is the larger one.
        self.assertEqual(1.05, judge(tiered, "control", 1.05, stats | dict(median_a_ms=100), rows)[1]["effective_max_ratio"])

    def test_tiered_limits_include_their_exact_boundary_but_not_one_nanosecond_more(self):
        def verdict(role, limit, a_ms, b_ms, version="9.1-pairs-v2"):
            rows = [dict(process_pair=pair, a_ms=a_ms, b_ms=b_ms, ratio=b_ms / a_ms) for pair in range(30)]
            policy = dict(version=version, optimization_class="local")
            return judge(policy, role, limit, paired_statistics(rows, resamples=100), rows)[0]

        # Binary rounding puts each exact boundary just outside its limit.
        for name, role, limit, a_ms, b_ms in (("saving", "target", .95, 130.2, 122.2),
                                              ("target ratio", "target", .95, 160.1, 152.095),
                                              ("control floor", "control", 1.05, 1.5, 2.5)):
            with self.subTest(name):
                self.assertEqual("pass", verdict(role, limit, a_ms, b_ms))
                self.assertEqual("fail", verdict(role, limit, a_ms, b_ms + 1e-6))
        # Recorded campaigns keep the original comparison.
        self.assertEqual("fail", verdict("target", .95, 160.1, 152.095, version="9.1-pairs-v1"))

    def test_tiered_policy_rejects_incomplete_or_relaxed_declarations(self):
        self.make_optimization()
        validate_policy(self.policy)
        target, control = self.policy["metrics"]
        for change, message in (
                (dict(optimization_class="small"), "optimization class"),
                (dict(process_pairs=29, samples=2), "30 fresh process pairs"),
                (dict(purpose="non_inferiority"), "only accepts optimization candidates"),
                (dict(optimization_class="complex"), "relaxed performance threshold"),
                (dict(metrics=[target | dict(max_ratio=.96), control]), "relaxed performance threshold"),
                (dict(metrics=[target, control | dict(max_ratio=1.06)]), "relaxed performance threshold"),
                (dict(metrics=[target, {k: v for k, v in control.items() if k != "affected"}]), "affects its code path"),
                (dict(metrics=[target | dict(affected=False), control]), "affects its code path"),
                (dict(version="9.1-pairs-v1"), "require 9.1-pairs-v2")):
            with self.subTest(change=change), self.assertRaisesRegex(ValueError, message):
                validate_policy(self.policy | change)

    def make_switched(self):
        """A complex candidate enabled by its own switch, with a cold first AA tile control."""
        self.make_optimization("complex")
        self.policy["jvm_options"] = dict(A=[], B=["-Dfractal.aa.interleaved=true"])
        cold = dict(self.policy["metrics"][1], metric="first_aa_tile_ms", phase="cold_fixture", allowance_ms=25)
        self.policy["metrics"] = self.policy["metrics"][:2] + [cold]
        write_json(self.root / "policy.json", self.policy)
        digest = hashlib.sha256((self.root / "policy.json").read_bytes()).hexdigest()
        for launch in self.launches:
            launch.update(policy_sha256=digest, command=["java"] + self.policy["jvm_options"][launch["label"]])
            self.change_rows(launch["directory"], lambda rows: [r.update(first_aa_tile_ms="20") for r in rows])
        write_json(self.root / "launches.json", self.launches)

    def set_cold(self, label, first_tile):
        for pair in range(30):
            self.change_rows(f"pair-{pair:02d}-{label}",
                             lambda rows: [r.update(first_aa_tile_ms=str(first_tile)) for r in rows if r["phase"] == "cold_fixture"])

    def test_cold_control_uses_only_cold_rows_and_its_absolute_allowance(self):
        for cold, verdict in ((224, "pass"), (226, "fail")):
            with self.subTest(cold=cold):
                self.make_switched()
                self.set_timings(lambda pair: (400, 100), lambda pair: (340, 100))
                self.set_cold("A", 200)
                self.set_cold("B", cold)
                for output in ("pairs.csv", "analysis.json"):
                    (self.root / output).unlink(missing_ok=True)
                result = summarize(self.root)
                self.assertEqual(verdict, result["timing_verdict"])
                self.assertEqual(self.policy["jvm_options"], result["jvm_options"])
                warm, = [m for m in result["metrics"] if m["metric"] == "returned_argb_ms"]
                first, = [m for m in result["metrics"] if m.get("phase") == "cold_fixture"]
                self.assertEqual((1, 1.05), (warm["median_paired_ratio"], warm["effective_max_ratio"]))
                self.assertEqual((30, 1.125), (first["pairs"], first["effective_max_ratio"]))

    def test_only_the_cold_first_aa_tile_may_declare_an_allowance(self):
        self.make_switched()
        target, control, cold = self.policy["metrics"]
        validate_policy(self.policy)
        others = set(HEADLESS_SCOPES) - {"first_aa_tile_ms"}
        self.assertLessEqual({"cancel_tail_ms", "first_new_region_ms", "returned_argb_ms", "aa_ms"}, others)
        for metric in sorted(others):
            # A cold control of any other metric stays valid with the 1 ms floor only.
            plain = {k: v for k, v in cold.items() if k != "allowance_ms"} | dict(metric=metric)
            validate_policy(self.policy | dict(metrics=[target, control, plain]))
            for allowance in (.5, 1, 25):
                with self.subTest(metric=metric, allowance=allowance), self.assertRaisesRegex(ValueError, "Only the cold first AA tile"):
                    validate_policy(self.policy | dict(metrics=[target, control, plain | dict(allowance_ms=allowance)]))

    def test_candidate_switch_must_match_every_launch(self):
        self.make_switched()
        validate_campaign(self.root)
        for label, command in (("A", ["java", "-Dfractal.aa.interleaved=true"]), ("B", ["java"]),
                               ("B", ["java", "-Dfractal.aa.interleaved=false"])):
            launch = next(r for r in self.launches if r["label"] == label)
            recorded = launch["command"]
            launch["command"] = command
            write_json(self.root / "launches.json", self.launches)
            with self.subTest(command=command), self.assertRaisesRegex(ValueError, "declared JVM options"):
                validate_campaign(self.root)
            launch["command"] = recorded

    def test_switch_and_cold_declarations_cannot_relax_the_policy(self):
        self.make_switched()
        target, control, cold = self.policy["metrics"]
        switch = ["-Dfractal.aa.interleaved=true"]
        for change, message in (
                (dict(jvm_options=dict(A=switch, B=[])), "own switch on B"),
                (dict(jvm_options=dict(A=[], B=switch + ["-XX:+UseSerialGC"])), "own switch on B"),
                (dict(jvm_options=dict(A=[], B=["-Dfractal.aa.profile=true"])), "own switch on B"),
                (dict(metrics=[target, control, cold | dict(allowance_ms=25.1)]), "cold allowance"),
                (dict(metrics=[target, control, cold | dict(phase="warmup")]), "cold phase"),
                (dict(metrics=[target, control | dict(allowance_ms=5)]), "cold phase"),
                (dict(metrics=[target | dict(phase="cold_fixture"), control]), "cold phase"),
                (dict(metrics=[target, control, cold, cold]), "Duplicate metric")):
            with self.subTest(change=change), self.assertRaisesRegex(ValueError, message):
                validate_policy(self.policy | change)

    def make_configuration(self, pipelines=("es2", "mtl")):
        self.policy.update(purpose="configuration", runner="fx", modes="FAST",
                           jvm_options=dict(A=["-Dprism.order=es2"], B=["-Dprism.order=mtl"]),
                           expected_pipeline=dict(A="es2", B="mtl"),
                           metrics=[dict(fixture="case", step="render", metric="full_publish_ms", role="control", max_ratio=1.05)])
        write_json(self.root / "policy.json", self.policy)
        digest = hashlib.sha256((self.root / "policy.json").read_bytes()).hexdigest()
        actual = dict(zip("AB", pipelines))
        for launch in self.launches:
            label = launch["label"]
            launch.update(policy_sha256=digest, command=["java"] + self.policy["jvm_options"][label])
            prefix = "com.sun.prism." + actual[label] + "." + actual[label].upper()
            (self.root / (launch["directory"] + ".log")).write_text(
                "Prism pipeline name = " + prefix + "Pipeline\nInitialized prism pipeline: " + prefix + "Pipeline\n")
            d = self.root / launch["directory"]
            (d / "environment.txt").write_text((d / "environment.txt").read_text() + "modes=FAST\njavafx=26\noutput_scale=2.0\n")
            self.change_rows(launch["directory"], lambda rows: [r.update(requested_mode="FAST", effective_mode="FAST", full_publish_ms="20") for r in rows])
        write_json(self.root / "launches.json", self.launches)

    @patch("summarize_baseline_pairs.validate_fx")
    def test_configuration_compares_declared_pipelines_of_one_build(self, _):
        self.make_configuration()
        result = summarize(self.root)
        self.assertEqual("pass", result["timing_verdict"])
        self.assertEqual(dict(A=["-Dprism.order=es2"], B=["-Dprism.order=mtl"]), result["jvm_options"])

    @patch("summarize_baseline_pairs.validate_fx")
    def test_configuration_rejects_fallback_to_another_pipeline(self, _):
        self.make_configuration(pipelines=("es2", "sw"))
        with self.assertRaisesRegex(ValueError, "Actual Prism pipeline"):
            validate_campaign(self.root)

    @patch("summarize_baseline_pairs.validate_fx")
    def test_configuration_rejects_launch_without_declared_option(self, _):
        self.make_configuration()
        self.launches[1]["command"] = ["java"]
        write_json(self.root / "launches.json", self.launches)
        with self.assertRaisesRegex(ValueError, "declared JVM options"):
            validate_campaign(self.root)

    @patch("summarize_baseline_pairs.validate_fx")
    def test_configuration_requires_one_compiled_snapshot(self, _):
        self.make_configuration()
        write_json(self.root / "build-B.json", dict(identity="candidate", revision="revision"))
        with self.assertRaisesRegex(ValueError, "Build identity"):
            validate_campaign(self.root)

    def test_configuration_policy_rejects_unsupported_or_mismatched_options(self):
        self.policy.update(purpose="configuration", runner="fx", modes="FAST",
                           jvm_options=dict(A=["-Dprism.order=es2"], B=["-XX:+UseSerialGC"]), expected_pipeline=dict(A="es2", B="mtl"),
                           metrics=[dict(fixture="case", step="render", metric="full_publish_ms", role="control", max_ratio=1.05)])
        with self.assertRaisesRegex(ValueError, "Unsupported configuration option"):
            validate_policy(self.policy)
        self.policy["jvm_options"]["B"] = ["-Dprism.order=mtl"]
        self.policy["expected_pipeline"]["B"] = "es2"
        with self.assertRaisesRegex(ValueError, "Expected pipelines"):
            validate_policy(self.policy)
        self.policy.update(purpose="candidate")
        with self.assertRaisesRegex(ValueError, "Only configuration"):
            validate_policy(self.policy)

    def test_process_clusters_contribute_to_uncertainty(self):
        rows = [dict(process_pair=p, a_ms=10, b_ms=10 * ratio, ratio=ratio) for p, ratio in enumerate((.5, 1, 2)) for _ in range(10)]
        result = paired_statistics(rows, resamples=1000)
        self.assertLessEqual(result["ratio_ci95_low"], .5)
        self.assertGreaterEqual(result["ratio_ci95_high"], 2)


class SnapshotTest(unittest.TestCase):
    def test_native_helper_selection_preserves_old_and_new_revision_layouts(self):
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            hooks = root / "empty-hooks"
            hooks.mkdir()
            def git(*arguments):
                return subprocess.check_output(["git", "-c", f"core.hooksPath={hooks}", "-c", "commit.gpgsign=false", *arguments], cwd=root, text=True).strip()
            git("init", "-b", "main")
            git("config", "user.name", "Synthetic Author")
            git("config", "user.email", "noreply@example.org")
            legacy = root / "scripts/build-macos-menu"
            legacy.parent.mkdir()
            legacy.write_text("legacy native helper\n")
            git("add", ".")
            git("commit", "-m", "Synthetic legacy layout")
            previous = git("rev-parse", "HEAD")
            current = root / "scripts/macos/build-macos-menu"
            current.parent.mkdir()
            legacy.rename(current)
            with patch("prepare_baseline_build.ROOT", root):
                # Working-tree snapshots must include a moved, not-yet-staged helper.
                self.assertEqual(["scripts/macos/build-macos-menu"], native_menu_scripts())
                self.assertEqual(["scripts/build-macos-menu"], native_menu_scripts(previous))
                git("add", "--all")
                git("commit", "-m", "Synthetic current layout")
                self.assertEqual(["scripts/macos/build-macos-menu"], native_menu_scripts("HEAD"))

    def test_changed_compiled_file_is_rejected(self):
        with tempfile.TemporaryDirectory() as temp:
            p = Path(temp)
            for folder in ("classes", "test-classes", "lib"):
                (p / folder).mkdir()
            (p / "classes/test.class").write_bytes(b"before")
            files = {"classes/test.class": hashlib.sha256(b"before").hexdigest()}
            write_json(p / "build.json", dict(version="9.1-build-v1", files=files, dependencies=[], identity=hashlib.sha256(json.dumps(files, sort_keys=True).encode()).hexdigest()))
            verify_build(p)
            (p / "classes/test.class").write_bytes(b"after")
            with self.assertRaisesRegex(ValueError, "snapshot changed"):
                verify_build(p)


if __name__ == "__main__":
    unittest.main()
