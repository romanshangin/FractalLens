#!/usr/bin/env python3
"""Summarize comparison-budget recordings per configuration, view and gesture step."""
import argparse
import csv
import json
import math
from collections import defaultdict
from pathlib import Path
import re
import statistics

METRICS = ("first_visible_ms", "target_ms", "complete_ms")
FIRST_VISIBLE = tuple(s + "_post_layout" for s in ("preview_publish", "base_publish", "aa_publish", "complete"))
TARGET = ("base_publish_post_layout", "aa_publish_post_layout", "complete_post_layout")
INTERRUPTED = "zoom-then-drag"


def p95(values):
    """Nearest-rank 95th percentile."""
    return sorted(values)[math.ceil(.95 * len(values)) - 1]


def read_recording(path):
    """Returns measured trials as {(view, step, trial): metrics} and the resource readings."""
    lines = path.read_text().splitlines()
    if any(line.startswith("# FAILED") for line in lines):
        raise ValueError("Failed recording: " + path.name)
    resources = {}
    for line in lines:
        if line.startswith(("# resource_samples=", "# live_heap_bytes=", "# workers_exited_after_close_nanos=")):
            resources.update({key: int(value) for key, value in re.findall(r"(\w+)=(\d+)", line)})
    if "workers_exited_after_close_nanos" not in resources:
        raise ValueError("Recording does not confirm that workers exited: " + path.name)
    trials = defaultdict(list)
    for row in csv.DictReader(line for line in lines if not line.startswith("#")):
        if row["phase"] == "sample":
            trials[row["view"], row["step"], int(row["trial"])].append(
                (int(row["input"]), int(row["render"]), row["stage"], int(row["nanos"])))
    if not trials:
        raise ValueError("Recording has no measured trials: " + path.name)
    return {key: trial_metrics(key, events) for key, events in trials.items()}, resources


def trial_metrics(key, events):
    inputs = [(number, nanos) for number, _, stage, nanos in events if stage.startswith("input_")]
    if not inputs:
        raise ValueError(f"Trial has no input: {key}")
    first, (last_input, last) = min(nanos for _, nanos in inputs), max(inputs)
    renders = {render for number, render, stage, _ in events if stage == "render_start"}
    completed = {render for number, render, stage, _ in events if stage == "complete"}
    if not renders or max(renders) not in completed:
        raise ValueError(f"Final render did not complete: {key}")
    final = max(renders)
    if not any(render == final and number == last_input for number, render, stage, _ in events if stage == "render_start"):
        raise ValueError(f"Final render does not belong to the last input: {key}")

    def earliest(stages, origin, render=None):
        times = [nanos for _, r, stage, nanos in events if stage in stages and (render is None or r == render)]
        if not times:
            raise ValueError(f"Trial never published {stages[0]}: {key}")
        return (min(times) - origin) / 1e6

    return {"first_visible_ms": earliest(FIRST_VISIBLE, first),
            "target_ms": earliest(TARGET, last, final),
            "complete_ms": earliest(("complete_post_layout",), last, final),
            "superseded": len(renders - completed)}


def summarize(campaign):
    """Pools timing processes of each configuration; resource processes never contribute timings."""
    launches = json.loads((campaign / "launches.json").read_text())
    pooled, resources = defaultdict(list), defaultdict(list)
    for launch in launches:
        if launch["result"]["returncode"] != 0:
            raise ValueError("Failed JVM: " + launch["name"])
        trials, readings = read_recording(campaign / (launch["name"] + ".csv"))
        config = launch["views"], launch["size"]
        views = {view for view, _, _ in trials}
        if views != set(launch["views"].split("+")):
            raise ValueError("Recorded views differ from the launch: " + launch["name"])
        resources[config].append(dict(readings, resource_run=launch["resources"],
                                      max_rss_bytes=launch["result"]["max_rss_bytes"]))
        if launch["resources"]:
            continue
        for (view, step, _), metrics in trials.items():
            pooled[(*config, view, step)].append(metrics)
            pooled[(*config, view, "all")].append(metrics)
    rows = []
    for (views, size, view, step), trials in sorted(pooled.items()):
        row = dict(views=views, size=size, view=view, step=step, samples=len(trials),
                   superseded_trials=sum(t["superseded"] > 0 for t in trials))
        if step == INTERRUPTED and not row["superseded_trials"]:
            raise ValueError(f"No {INTERRUPTED} trial superseded a render: {views} {size} {view}")
        for metric in METRICS:
            values = [t[metric] for t in trials]
            row[metric + "_median"] = round(statistics.median(values), 2)
            row[metric + "_p95"] = round(p95(values), 2)
        rows.append(row)
    usage = []
    for (views, size), readings in sorted(resources.items()):
        measured = [r for r in readings if r["resource_run"]]
        if not measured:
            raise ValueError(f"No resource run: {views} {size}")
        usage.append(dict(views=views, size=size, processes=len(readings),
                          max_rss_bytes=max(r["max_rss_bytes"] for r in readings),
                          max_worker_exit_ms=round(max(r["workers_exited_after_close_nanos"] for r in readings) / 1e6, 2),
                          **{key: max(r[key] for r in measured) for key in (
                              "peak_runnable_workers", "peak_live_workers", "peak_heap_bytes", "live_heap_bytes")}))
    return rows, usage


def write_csv(path, rows):
    with path.open("w", newline="") as stream:
        writer = csv.DictWriter(stream, rows[0], lineterminator="\n")
        writer.writeheader()
        writer.writerows(rows)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("campaign", type=Path)
    args = parser.parse_args()
    rows, usage = summarize(args.campaign)
    if rows:
        write_csv(args.campaign / "latency-summary.csv", rows)
    write_csv(args.campaign / "resource-summary.csv", usage)
    for row in rows:
        if row["step"] == "all":
            print(row)
    for row in usage:
        print(row)


if __name__ == "__main__":
    main()
