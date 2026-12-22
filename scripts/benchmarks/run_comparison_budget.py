#!/usr/bin/env python3
"""Measure the comparison-mode workload: each view alone, then two views side by side on one shared budget."""
import argparse
import fcntl
import json
import os
import platform
from pathlib import Path
import sys
import tempfile

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from publication.privacy import safe_json, redact

from prepare_baseline_build import clean_environment, sha, verify_build
from run_baseline_pairs import capture, observations, run_process
from run_pipeline_latency import MACOS_ACCESS
from summarize_comparison_budget import summarize, write_csv

MAIN = "com.shangin.fractal/com.shangin.fractal.ui.ComparisonBudgetBenchmark"
VIEWS = ("mandelbrot", "julia", "deep", "mandelbrot+julia", "deep+julia")
SIZES = ("600x760", "860x960")


def low_power_mode():
    """macOS Low Power Mode lowers CPU clocks, so its timings are not a valid control."""
    settings = capture(["/usr/bin/pmset", "-g"])["stdout"]
    return any(line.split()[:2] == ["lowpowermode", "1"] for line in settings.splitlines())


def schedule(views, sizes, processes):
    """Rotates configurations between rounds so drift does not favor one of them."""
    configs = [(view, size) for size in sizes for view in views]
    rounds = [configs if i % 2 == 0 else list(reversed(configs)) for i in range(processes)]
    plan = [dict(name=f"timing-{i}-{view}-{size}", views=view, size=size, resources=False)
            for i, order in enumerate(rounds) for view, size in order]
    return plan + [dict(name=f"resources-{view}-{size}", views=view, size=size, resources=True)
                   for view, size in configs]


def command(java, build, manifest, output, launch, samples, warmups):
    module_path = os.pathsep.join([str(build / "classes")] + [str(build / p) for p in manifest["dependencies"]])
    return [str(java), "-Xmx4g", "--module-path", module_path, "--enable-native-access=javafx.graphics,org.lwjgl",
            "--add-exports=com.shangin.fractal/com.shangin.fractal.ui=javafx.graphics",
            *(MACOS_ACCESS if platform.system() == "Darwin" else ()),
            "-Djavafx.cachedir=" + str(output / "javafx-cache"), "-Dprism.verbose=true",
            "-Dfractal.gpu.enabled=false", "-Dfractal.gpu.mandelbrot.enabled=false",
            "-Dfractal.comparison.views=" + launch["views"].replace("+", ","),
            "-Dfractal.comparison.size=" + launch["size"],
            "-Dfractal.comparison.samples=" + str(samples), "-Dfractal.comparison.warmup=" + str(warmups),
            "-Dfractal.comparison.resources=" + str(launch["resources"]).lower(),
            "-Dfractal.comparison.output=" + str(output / (launch["name"] + ".csv")), "-m", MAIN]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("output", type=Path)
    parser.add_argument("--build", type=Path, required=True, help="Snapshot from prepare_baseline_build.py")
    parser.add_argument("--java", type=Path, required=True)
    parser.add_argument("--thermal", type=Path)
    parser.add_argument("--views", nargs="+", default=VIEWS)
    parser.add_argument("--sizes", nargs="+", default=SIZES)
    parser.add_argument("--processes", type=int, default=3,
                        help="Timing processes per configuration; 0 repeats only the resource runs")
    parser.add_argument("--samples", type=int, default=7)
    parser.add_argument("--warmups", type=int, default=1)
    parser.add_argument("--allow-low-power", action="store_true", help="Functional check only, never a control")
    args = parser.parse_args()
    build, java, output = args.build.resolve(), args.java.resolve(), args.output.resolve()
    manifest = verify_build(build)
    if manifest["java_sha256"] != sha(java):
        raise ValueError("Run with the JDK used to build the snapshot")
    if low_power_mode() and not args.allow_low_power:
        raise SystemExit("Low Power Mode is on: connect external power or turn it off before measuring")
    output.mkdir(parents=True, exist_ok=False)
    env = clean_environment(java)
    (output / "environment.json").write_text(safe_json(dict(
        build=dict(revision=manifest["revision"], identity=manifest["identity"], java_version=manifest["java_version"]),
        system=dict(os=platform.system(), release=platform.mac_ver()[0] or platform.release(), architecture=platform.machine()),
        hardware=capture(["/usr/sbin/sysctl", "hw.model", "hw.memsize", "hw.ncpu", "machdep.cpu.brand_string"]),
        samples=args.samples, warmups=args.warmups, processes=args.processes, low_power_mode=low_power_mode()), indent=2) + "\n")
    launches = []
    # Share the timing lease with the other baseline drivers.
    with (Path(tempfile.gettempdir()) / "fractallens-baseline-benchmark.lock").open("a+") as lock:
        fcntl.lockf(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
        for launch in schedule(args.views, args.sizes, args.processes):
            # A resource run samples threads during the workload, so it needs no timing repetitions.
            samples = min(args.samples, 2) if launch["resources"] else args.samples
            cmd = command(java, build, manifest, output, launch, samples, args.warmups)
            print("Starting " + launch["name"], flush=True)
            launch["before"] = observations(args.thermal)
            with (output / (launch["name"] + ".log")).open("x") as log:
                launch["result"] = run_process(cmd, build, env, log, 600)
            launch["after"] = observations(args.thermal)
            launches.append(launch)
            (output / "launches.json").write_text(safe_json(launches, indent=2) + "\n")
            if launch["result"]["returncode"] != 0:
                raise RuntimeError("Failed JVM: " + launch["name"])
        verify_build(build)
    rows, usage = summarize(output)
    if rows:
        write_csv(output / "latency-summary.csv", rows)
    write_csv(output / "resource-summary.csv", usage)
    print(redact(str(output)), flush=True)


if __name__ == "__main__":
    main()
