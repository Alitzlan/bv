"""Collect BV scroll metrics only, without saving page content or device identifiers."""
import argparse
import csv
import re
import subprocess
import sys
import time

PACKAGE = "dev.aaa1115910.bv.debug"
MAIN = f"{PACKAGE}/dev.aaa1115910.bv.tv.activities.MainActivity"


def metric(data, pattern):
    match = re.search(pattern, data, flags=re.MULTILINE)
    if not match:
        raise ValueError(f"Missing metric: {pattern}")
    return int(match[1])


def metrics(label, run, direction, frames, memory):
    total = metric(frames, r"^Total frames rendered: (\d+)")
    if not total:
        raise ValueError("No frames captured. Check the TV and foreground app.")
    # gfxinfo buckets are rounded. Keep this count separate from Android's
    # "Janky frames" classification, which can include much shorter delays.
    histogram = re.search(r"^HISTOGRAM:.*", frames, flags=re.MULTILINE)
    bins = re.findall(r"(\d+)ms=(\d+)", histogram[0]) if histogram else []
    slow = sum(int(count) for ms, count in bins if int(ms) > 50)
    return {
        "build": label,
        "run": run,
        "direction": direction,
        "frames": total,
        "janky": metric(frames, r"^Janky frames: (\d+)"),
        "over_50ms_bins": slow if sum(int(n) for _, n in bins) == total else "",
        "p50_ms": metric(frames, r"^50th percentile: (\d+)ms"),
        "p95_ms": metric(frames, r"^95th percentile: (\d+)ms"),
        "p99_ms": metric(frames, r"^99th percentile: (\d+)ms"),
        "pss_kib": metric(memory, r"^\s*TOTAL(?: PSS)?:\s+(\d+)"),
        "java_kib": metric(memory, r"^\s*Java Heap:\s+(\d+)"),
        "native_kib": metric(memory, r"^\s*Native Heap:\s+(\d+)"),
        "code_kib": metric(memory, r"^\s*Code:\s+(\d+)"),
        "graphics_kib": metric(memory, r"^\s*Graphics:\s+(\d+)"),
    }


def measure(serial, label):
    def shell(*args):
        return subprocess.check_output(
            ["adb", "-s", serial, "shell", *args], encoding="utf-8", errors="replace", timeout=45
        )

    def check_foreground():
        activities = shell("dumpsys", "activity", "activities")
        if not any(MAIN in line and "ResumedActivity" in line for line in activities.splitlines()):
            raise RuntimeError("Open BV and focus the Recommendations tab first.")

    steps = " ".join(str(i) for i in range(12))
    for run in range(1, 4):
        for direction, key in [("down", 20), ("up", 19)]:
            check_foreground()
            shell("dumpsys", "gfxinfo", PACKAGE, "reset")
            shell(f"for i in {steps}; do input keyevent {key}; sleep 0.20; done")
            time.sleep(0.9)
            frames = shell("dumpsys", "gfxinfo", PACKAGE, "framestats")
            memory = shell("dumpsys", "meminfo", PACKAGE)
            check_foreground()
            yield metrics(label, run, direction, frames, memory)
        time.sleep(3)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("serial", help="ADB serial of the dedicated TV")
    parser.add_argument("label", help="Build label, for example r929")
    args = parser.parse_args()
    writer = None
    for row in measure(args.serial, args.label):
        if writer is None:
            writer = csv.DictWriter(sys.stdout, fieldnames=row.keys(), lineterminator="\n")
            writer.writeheader()
        writer.writerow(row)
        sys.stdout.flush()
