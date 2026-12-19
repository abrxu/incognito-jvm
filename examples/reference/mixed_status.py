"""Read-only snapshot and end-of-run checks for MixedLoad output."""

import argparse
import csv
import math
from pathlib import Path
import sys
from typing import NamedTuple

HEADER = ("language,elapsed_s,window_s,size,attempts,chat_ok,stream_ok,review_denied,"
          "attempt_p50_ms,attempt_p95_ms,attempt_p99_ms,heap_mib,rss_mib,live_threads,gc_ms,cpu_s")
SIZES = ("short", "medium", "long")
PER_CYCLE = (10, 7, 4)
DRAINED = "Both lanes finished and drained"


class InvalidRun(ValueError):
    """Diagnostic safe to display even if a different file was supplied."""


class Window(NamedTuple):
    elapsed: float
    counts: tuple
    p95: tuple
    heap: float
    rss: float
    denied_by_size: tuple


def read_window(batch, previous):
    first = batch[0]
    elapsed, interval = map(float, first[1:3])
    heap, rss = map(float, first[11:13])
    if (not all(map(math.isfinite, (elapsed, interval, heap, rss, float(first[15]))))
            or heap < 0 or (rss < 0 and rss != -1) or int(first[13]) <= 0 or int(first[14]) < 0):
        raise InvalidRun("Invalid JVM sample")
    # The driver rounds both clocks independently to milliseconds.
    if interval <= 0 or elapsed <= previous or abs(elapsed - previous - interval) > 0.002:
        raise InvalidRun("Missing or repeated window")
    counts, latencies = [], []
    for row, size in zip(batch, SIZES):
        if row[3] != size or row[1:3] != first[1:3] or row[11:] != first[11:]:
            raise InvalidRun("Missing size or inconsistent window snapshot")
        attempts, calls, streams, denied = map(int, row[4:8])
        p50, p95, p99 = map(float, row[8:11])
        if (attempts <= 0 or min(calls, streams, denied) < 0 or attempts != calls + streams + denied
                or not 0 <= p50 <= p95 <= p99 or not math.isfinite(p99)):
            raise InvalidRun("Inconsistent attempt counts or latency")
        counts.append((attempts, calls, streams, denied))
        latencies.append(p95)
    totals = tuple(map(sum, zip(*counts)))
    cycles = totals[0] // sum(PER_CYCLE)
    if any(row[0] != cycles * expected for row, expected in zip(counts, PER_CYCLE)):
        raise InvalidRun("Incomplete conversation cycle")
    return Window(elapsed, totals, tuple(latencies), heap, rss, tuple(row[3] for row in counts))


def windows(path, final):
    complete = {"pt": [], "en": []}
    pending = {"pt": [], "en": []}
    lines = path.read_text(encoding="utf-8").splitlines(keepends=True)
    if lines and not lines[-1].endswith("\n"):
        if final:
            raise InvalidRun("Truncated row")
        lines.pop()
    if not lines and not final:
        return complete
    if not lines or lines[0].rstrip("\n") != HEADER:
        raise InvalidRun("Missing or unexpected header")
    for row in csv.reader(lines[1:], strict=True):
        if len(row) != 16 or row[0] not in complete:
            raise InvalidRun("Unexpected row")
        lane, batch = complete[row[0]], pending[row[0]]
        batch.append(row)
        if len(batch) == len(SIZES):
            lane.append(read_window(batch, lane[-1].elapsed if lane else 0))
            batch.clear()
    if final and any(pending.values()):
        raise InvalidRun("Partial window")
    return complete


def report(path, seconds=None, log=None):
    data = windows(path, final=seconds is not None)
    if seconds is not None:
        if seconds <= 0 or any(not lane or lane[-1].elapsed < seconds for lane in data.values()):
            raise InvalidRun("Incomplete duration")
        messages = (log or path.with_suffix(".log")).read_text(encoding="utf-8").splitlines()
        if messages.count(DRAINED) != 1 or messages[-1] != DRAINED:
            raise InvalidRun("Expected a single final drain marker")
    output = []
    for lang, lane in data.items():
        if not lane:
            output.append(f"{lang} waiting for first complete window")
            continue
        attempts, calls, streams, denied = map(sum, zip(*(w.counts for w in lane)))
        elapsed = lane[-1].elapsed
        p95 = "/".join(f"{p:.3f}" for p in lane[-1].p95)
        output.append(f"{lang} windows={len(lane)} elapsed_s={elapsed:.3f} attempts={attempts} "
                      f"chat_ok={calls} stream_ok={streams} review_denied={denied} "
                      f"attempts_per_s={attempts / elapsed:.2f} last_p95_ms={p95}")
    snapshots = [w for lane in data.values() for w in lane]
    if snapshots:
        output.append(f"JVM max_sampled_heap_mib={max(w.heap for w in snapshots):.2f} "
                      f"max_sampled_rss_mib={max(w.rss for w in snapshots):.2f}")
    return "\n".join(output)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("csv", type=Path)
    parser.add_argument("--complete", type=int, metavar="SECONDS", help="Check duration and drain marker")
    parser.add_argument("--log", type=Path, help="Use this stderr file instead of the sibling .log")
    args = parser.parse_args()
    try:
        print(report(args.csv, args.complete, args.log))
    except InvalidRun as error:
        sys.exit(str(error))
    except (ValueError, csv.Error, OSError):
        sys.exit("Cannot read MixedLoad data. Check the CSV and stderr log.")
