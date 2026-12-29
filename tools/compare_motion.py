#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Compare repeated motion.sql CSV exports without uploading device traces."""
import argparse
import csv
import math
from pathlib import Path
from statistics import median


def read_run(path, process, kind):
    with path.open(encoding="utf-8-sig", newline="") as stream:
        rows = csv.DictReader(stream)
        required = {"process_name", "kind", "classified", "frames_seen",
                    "janky_frames", "p95_span_ms"}
        if not required.issubset(rows.fieldnames or []):
            raise ValueError(f"{path} needs the CSV exported from tools/motion.sql")
        matches = [r for r in rows if r["process_name"] == process and r["kind"] == kind]
    if not matches:
        raise ValueError(f"{path} has no {kind} frames for {process}")
    if len(matches) != 1:
        raise ValueError(f"{path} has multiple instances of {process}. Repeat the run.")
    row = matches[0]
    try:
        total = int(row["frames_seen"])
        classified = int(row["classified"])
        janky = int(row["janky_frames"])
        span = float(row["p95_span_ms"])
    except (ValueError, TypeError) as exc:
        raise ValueError(f"{path} contains incomplete frame measurements") from exc
    if not (0 <= janky <= classified == total and total > 0):
        raise ValueError(f"{path} needs valid, fully classified frames")
    if not math.isfinite(span) or span <= 0:
        raise ValueError(f"{path} has no valid p95 frame span")
    return 100 * janky / classified, span, total


def compare(before, after, process, kind):
    if len(before) != len(after) or len(before) < 3:
        raise ValueError("Provide an equal number of runs per build, at least three each")
    paths = before + after
    if len(set(p.resolve() for p in paths)) != len(paths):
        raise ValueError("Use a different capture for each run")
    groups = [[read_run(path, process, kind) for path in files] for files in (before, after)]
    lines = [f"{process} ({kind})    {len(before)} runs per build",
             "Metric            Baseline   Candidate      Change"]
    for idx, label, unit in [(0, "Jank (%)", "pp"), (1, "P95 span (ms)", "ms")]:
        a, b = [median(row[idx] for row in group) for group in groups]
        lines.append(f"{label:<16} {a:9.2f}   {b:9.2f}   {b-a:+8.2f} {unit}")
    for name, group in zip(("Baseline", "Candidate"), groups):
        counts = [row[2] for row in group]
        rates = [row[0] for row in group]
        lines.append(f"{name} runs ranged from {min(counts)} to {max(counts)} frames "
                     f"and {min(rates):.2f}% to {max(rates):.2f}% jank.")
    lines.append("Medians across runs. Negative changes mean lower values. "
                 "pp means percentage points.")
    return "\n".join(lines)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--baseline", nargs="+", type=Path, required=True)
    parser.add_argument("--candidate", nargs="+", type=Path, required=True)
    parser.add_argument("--process", default="com.android.launcher3")
    parser.add_argument("--kind", choices=("app", "display"), default="app")
    args = parser.parse_args()
    try:
        print(compare(args.baseline, args.candidate, args.process, args.kind))
    except (ValueError, OSError, csv.Error) as exc:
        parser.error(str(exc))


if __name__ == "__main__":
    main()
