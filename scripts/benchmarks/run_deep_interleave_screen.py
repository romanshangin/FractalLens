#!/usr/bin/env python3
"""Run and judge the interleaved deep-orbit screen on one frozen build; never promote code."""
import argparse
from collections import defaultdict
import csv
import fcntl
import json
import os
from pathlib import Path
import re
import shutil
import statistics

from prepare_baseline_build import clean_environment, sha, verify_build
from run_baseline_pairs import capture, observations, run_process
from summarize_baseline_pairs import paired_statistics, require

VERSION = "9.3-deep-interleave-screen-v1"
VARIANTS = ["scalar", "repeat", "lanes2", "lanes4"]
# Every variant takes every position once and follows every other variant once.
ORDERS = [(0, 1, 2, 3), (1, 3, 0, 2), (3, 2, 1, 0), (2, 0, 3, 1)]
MAIN = "com.shangin.fractal.render.DeepInterleavedOrbitBenchmark"
TARGET = "glitch-aa"
ROLES = {"target", "affected", "unaffected", "scope"}
TRIGGERS = ("cancel_first", "cancel_half")
CLASS = Path("test-classes") / (MAIN.replace(".", "/") + ".class")


def validate_policy(policy):
    require(policy["version"] == VERSION and policy["purpose"] == "screen", "Unknown screen policy")
    require(policy["variants"] == VARIANTS, "Unexpected variants")
    require(0 < policy["target_max_ratio"] <= 0.90 and policy["control_max_ratio"] <= 1.05, "Relaxed limits")
    require(len({c["size"] for c in policy["campaigns"]}) == len(policy["campaigns"]) > 0, "Invalid campaigns")
    for campaign in policy["campaigns"]:
        groups, samples = campaign["process_groups"], campaign["samples"]
        require(groups % len(ORDERS) == 0 and groups * samples >= 30, "Unbalanced or insufficient groups")
        require(campaign["warmups"] >= 1 and campaign["cancel_trials"] >= 0, "Invalid warmups or trials")
        require(campaign["workloads"].get(TARGET) == "target" and set(campaign["workloads"].values()) <= ROLES,
                "Invalid workload roles")
    require(policy["campaigns"][0]["cancel_trials"] > 0, "Cancellation trials required")


def launches(policy, build, manifest, java, output):
    classpath = os.pathsep.join([str(build / "test-classes"), str(build / "classes"),
                                 *(str(build / path) for path in manifest["dependencies"])])
    result = []
    for campaign in policy["campaigns"]:
        for group in range(campaign["process_groups"]):
            for position in ORDERS[group % len(ORDERS)]:
                variant = VARIANTS[position]
                name = f"{campaign['size']}-{group:02d}-{variant}"
                result.append(dict(size=campaign["size"], group=group, variant=variant, name=name, command=[
                    str(java), "-Xmx4g", "-Djava.io.tmpdir=" + str(output / "tmp"), "-Dfractal.gpu.enabled=false",
                    "-DdeepInterleave.size=" + campaign["size"], "-DdeepInterleave.variant=" + variant,
                    "-DdeepInterleave.workloads=" + ",".join(campaign["workloads"]),
                    "-DdeepInterleave.warmups=" + str(campaign["warmups"]),
                    "-DdeepInterleave.samples=" + str(campaign["samples"]),
                    "-DdeepInterleave.cancelTrials=" + str(campaign["cancel_trials"]),
                    "-DdeepInterleave.output=" + str(output / (name + ".csv")), "-cp", classpath, MAIN]))
    return result


def sleep_inhibited():
    """Only the two assertion states; the full report names other processes."""
    text = capture(["/usr/bin/pmset", "-g", "assertions"])["stdout"]
    return all(re.search(rf"^\s*{name}\s+1$", text, re.M) for name in
               ("PreventUserIdleDisplaySleep", "PreventUserIdleSystemSleep"))


def conditions(thermal):
    observed = observations(thermal)
    return dict(time=observed["time"], ac_power="Now drawing from 'AC Power'" in observed["power"]["stdout"],
                nominal_thermal=observed["thermal"]["stdout"].strip() == "nominal", sleep_inhibited=sleep_inhibited())


def require_conditions(observed):
    for name in ("ac_power", "nominal_thermal", "sleep_inhibited"):
        require(observed[name] is True, "Condition not confirmed: " + name)


def run(policy_path, output, build, java, thermal):
    policy = json.loads(policy_path.read_text())
    validate_policy(policy)
    build, output = build.resolve(), output.resolve()
    manifest = verify_build(build)
    require(manifest["java_sha256"] == sha(java), "Use the JDK recorded in the frozen build")
    require((build / CLASS).is_file(), "Frozen build does not contain the screen")
    output.mkdir(parents=True, exist_ok=False)
    (output / "tmp").mkdir()
    shutil.copyfile(policy_path, output / "policy.json")
    environment = clean_environment(java)
    settings = capture([java, "-XshowSettings:properties", "-version"], environment)
    require(settings["returncode"] == 0, "Cannot inspect selected JDK")
    tmp = next(line.split("=", 1)[1].strip() for line in settings["stderr"].splitlines() if "java.io.tmpdir =" in line)
    records = []
    # The lock of the ordinary benchmark drivers; children use a private tmpdir.
    with (Path(tmp) / "fractallens-baseline-benchmark.lock").open("a+") as lock:
        fcntl.lockf(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
        for record in launches(policy, build, manifest, java, output):
            record["before"] = conditions(thermal)
            require_conditions(record["before"])
            with (output / (record["name"] + ".log")).open("x") as log:
                record["result"] = run_process(record["command"], build, environment, log, policy["timeout_seconds"])
            record["after"] = conditions(thermal)
            records.append(record)
            (output / "launches.json").write_text(json.dumps(records, indent=2) + "\n")
            require(record["result"]["returncode"] == 0, "Unsuccessful JVM: " + record["name"])
            require_conditions(record["after"])
    require(verify_build(build) == manifest, "Frozen build changed")
    require(sha(output / "policy.json") == sha(policy_path), "Policy changed during campaign")
    (output / "build.json").write_text(json.dumps(manifest, indent=2) + "\n")
    (output / "CAMPAIGN_COMPLETE").write_text("All declared JVMs finished; analysis pending.\n")


def read_rows(path):
    with path.open(newline="") as stream:
        return list(csv.DictReader(stream))


def load(directory, policy):
    """Returns rows by (size, workload, phase, group, run, variant) after strict coverage checks."""
    require((directory / "CAMPAIGN_COMPLETE").is_file(), "Incomplete campaign")
    records = json.loads((directory / "launches.json").read_text())
    expected = [(c["size"], g, VARIANTS[p]) for c in policy["campaigns"] for g in range(c["process_groups"])
                for p in ORDERS[g % len(ORDERS)]]
    require([(r["size"], r["group"], r["variant"]) for r in records] == expected, "Missing or reordered JVMs")
    rows, fingerprints = {}, defaultdict(set)
    campaigns = {c["size"]: c for c in policy["campaigns"]}
    for record in records:
        require(record["result"]["returncode"] == 0, "Unsuccessful JVM")
        require_conditions(record["before"])
        require_conditions(record["after"])
        campaign = campaigns[record["size"]]
        actual = {}
        for row in read_rows(directory / (record["name"] + ".csv")):
            require(row["variant"] == record["variant"], "Wrong variant")
            key = (row["workload"], row["phase"], int(row["run"]))
            require(key not in actual, "Duplicate row")
            actual[key] = row
            if row["phase"] not in TRIGGERS:
                require(row["completed_tiles"] == row["tiles"] and float(row["pass_ms"]) > 0, "Incomplete pass")
                fingerprints[record["size"], row["workload"]].add((row["samples"], row["fingerprint"]))
        warmups = campaign["warmups"]
        phases = [("cold", -warmups - 1), *(("warmup", -n) for n in range(1, warmups + 1)),
                  *(("sample", n) for n in range(campaign["samples"]))]
        wanted = {(w, *phase) for w in campaign["workloads"] for phase in phases}
        wanted |= {(TARGET, trigger, n) for trigger in TRIGGERS for n in range(campaign["cancel_trials"])}
        require(set(actual) == wanted, "Unexpected pass coverage: " + record["name"])
        for key, row in actual.items():
            rows[(record["size"], key[0], key[1], record["group"], key[2], record["variant"])] = row
    require(all(len(values) == 1 for values in fingerprints.values()), "Samples differ between passes or variants")
    return rows, fingerprints


def compare(rows, size, workload, metric, variant, limit, floor_ms=None):
    pairs = []
    for (row_size, row_workload, phase, group, run_index, row_variant), row in sorted(rows.items()):
        if (row_size, row_workload, phase, row_variant) != (size, workload, "sample", variant):
            continue
        a = float(rows[(size, workload, phase, group, run_index, "scalar")][metric])
        b = float(row[metric])
        pairs.append(dict(process_pair=group, a_ms=a, b_ms=b, ratio=b / a))
    stats = paired_statistics(pairs)
    if floor_ms is not None:
        limit = max(limit, 1 + floor_ms / stats["median_a_ms"])
    low, high = stats["ratio_ci95_low"], stats["ratio_ci95_high"]
    return dict(size=size, workload=workload, metric=metric, variant=variant, limit=limit, pairs=stats["pairs"],
                scalar_ms=stats["median_a_ms"], variant_ms=stats["median_b_ms"], ratio=stats["median_paired_ratio"],
                low=low, high=high, verdict="pass" if high <= limit else "fail" if low > limit else "inconclusive")


def cancellation(rows, size, variant, policy):
    result = []
    for trigger in TRIGGERS:
        tails = {v: [float(row["cancel_tail_ms"]) for key, row in rows.items()
                     if key[0] == size and key[2] == trigger and key[5] == v] for v in ("scalar", variant)}
        require(all(values and min(values) >= 0 for values in tails.values()), "Missing cancellation tail")
        a, b = tails["scalar"], tails[variant]
        passed = (statistics.median(b) <= statistics.median(a) + policy["cancel_median_extra_ms"]
                  and max(b) <= max(a) + policy["cancel_maximum_extra_ms"])
        result.append(dict(size=size, trigger=trigger, variant=variant, trials=len(b),
                           scalar_median_ms=statistics.median(a), scalar_max_ms=max(a),
                           variant_median_ms=statistics.median(b), variant_max_ms=max(b),
                           verdict="pass" if passed else "fail"))
    return result


def decide(policy, valid, variants):
    """variants maps a lane count to its target ratio and its list of (role, verdict)."""
    if not valid:
        return "inconclusive", None
    eligible = [v for v, data in variants.items()
                if all(verdict == "pass" or (role == "unaffected" and verdict == "inconclusive") or role == "scope"
                       for role, verdict in data["checks"])]
    if eligible:
        if len(eligible) == 2 and variants["lanes2"]["ratio"] <= variants["lanes4"]["ratio"] + 0.02:
            return "justified", "lanes2"
        return "justified", min(eligible, key=lambda v: variants[v]["ratio"])
    if all(any(verdict == "fail" and role != "scope" for role, verdict in data["checks"]) for data in variants.values()):
        return "not_justified", None
    return "inconclusive", None


def summarize(directory, baselines):
    policy = json.loads((directory / "policy.json").read_text())
    validate_policy(policy)
    rows, fingerprints = load(directory, policy)
    limit, floor = policy["control_max_ratio"], policy["control_floor_ms"]
    first = policy["campaigns"][0]["size"]
    comparisons, cancels, variants = [], [], {}
    for variant in ("repeat", "lanes2", "lanes4"):
        checks = []
        for campaign in policy["campaigns"]:
            size = campaign["size"]
            for workload, role in campaign["workloads"].items():
                maximum = {"target": policy["target_max_ratio"], "scope": policy["scope_max_ratio"]}.get(role)
                comparison = compare(rows, size, workload, "pass_ms", variant, maximum or limit,
                                     None if maximum else floor)
                comparisons.append(dict(comparison, role=role))
                checks.append((role, comparison["verdict"]))
            comparison = compare(rows, size, TARGET, "first_tile_ms", variant, limit, floor)
            comparisons.append(dict(comparison, role="affected"))
            checks.append(("affected", comparison["verdict"]))
        trials = cancellation(rows, first, variant, policy)
        cancels.extend(trials)
        checks.extend(("affected", trial["verdict"]) for trial in trials)
        ratio = next(c["ratio"] for c in comparisons if (c["size"], c["workload"], c["metric"], c["variant"])
                     == (first, TARGET, "pass_ms", variant))
        variants[variant] = dict(ratio=ratio, checks=checks)
    variants.pop("repeat")
    aa = defaultdict(list)
    for baseline in baselines:
        for row in read_rows(baseline / "samples.csv"):
            if row["fixture"] == "deep-glitch-aa" and row["phase"] == "sample":
                aa[row["width"] + "x" + row["height"]].append(float(row["aa_ms"]))
    validity = []
    for comparison in comparisons:
        if (comparison["workload"], comparison["metric"], comparison["variant"]) == (TARGET, "pass_ms", "repeat"):
            size = comparison["size"]
            require(aa[size], "Missing 9.1 baseline for " + size)
            share = comparison["scalar_ms"] / statistics.median(aa[size])
            low, high = policy["repeat_interval"]
            validity.append(dict(size=size, baseline_aa_ms=statistics.median(aa[size]), pass_share=share,
                                 valid=low <= comparison["low"] and comparison["high"] <= high and 0.80 <= share <= 1.05))
    decision, selected = decide(policy, all(v["valid"] for v in validity), variants)
    cold = []
    for campaign in policy["campaigns"]:
        for variant in VARIANTS:
            values = [row for key, row in rows.items()
                      if key[:3] == (campaign["size"], TARGET, "cold") and key[5] == variant]
            cold.append(dict(size=campaign["size"], variant=variant,
                             pass_ms=statistics.median(float(r["pass_ms"]) for r in values),
                             first_tile_ms=statistics.median(float(r["first_tile_ms"]) for r in values)))
    memory = []
    for variant in VARIANTS:
        values = [row for key, row in rows.items() if key[:3] == (first, TARGET, "sample") and key[5] == variant]
        memory.append(dict(size=first, variant=variant, gc_ms=statistics.median(int(r["gc_ms"]) for r in values),
                           allocated_bytes=statistics.median(int(r["allocated_bytes"]) for r in values)))
    return dict(decision=decision, selected=selected, production_promotion="not_evaluated",
                policy_sha256=sha(directory / "policy.json"), validity=validity, comparisons=comparisons,
                cancellation=cancels, cold=cold, memory=memory,
                fingerprints={" ".join(key): sorted(values)[0] for key, values in fingerprints.items()})


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    commands = parser.add_subparsers(dest="command", required=True)
    campaign = commands.add_parser("run")
    campaign.add_argument("policy", type=Path)
    campaign.add_argument("output", type=Path)
    for name in ("--build", "--java", "--thermal"):
        campaign.add_argument(name, type=Path, required=True)
    analysis = commands.add_parser("summarize")
    analysis.add_argument("directory", type=Path)
    analysis.add_argument("--baseline", type=Path, action="append", required=True,
                          help="BaselineBenchmark output with deep-glitch-aa; repeat for each process")
    args = parser.parse_args()
    if args.command == "run":
        run(args.policy, args.output, args.build, args.java, args.thermal)
        print("Campaign complete; run the analyzer")
        return
    result = summarize(args.directory, args.baseline)
    with (args.directory / "analysis.json").open("x") as stream:
        json.dump(result, stream, indent=2)
        stream.write("\n")
    print(result["decision"] + (": " + result["selected"] if result["selected"] else ""))


if __name__ == "__main__":
    main()
