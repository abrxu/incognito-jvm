"""Summarize a live or completed single-run CSV from soak.py without querying the service."""

import argparse
import csv
import math
from pathlib import Path
import sys
from typing import NamedTuple, Optional

HEADER = ("phase,seconds,offered,chat_ok,stream_ok,overload,errors,driver_drops,completed_per_s,"
          "p50_ms,p95_ms,p99_ms,onnx_attempts,onnx_success,queue_full,timeout,dispatches,"
          "active_after,pending_after,heap_mib,rss_mib")
NEXT = {None: ("warmup",), "warmup": ("steady",), "steady": ("steady", "burst", "final"),
        "burst": ("recovery",), "recovery": ("steady",), "final": ()}


class InvalidRun(ValueError):
    """Only include fixed diagnostics and checked aggregate counters."""


class Window(NamedTuple):
    phase: str
    seconds: float
    counts: tuple
    p95: float
    p99: float
    heap: float
    rss: Optional[float]


def sample(row):
    phase = row[0]
    elapsed, rate, heap = map(float, (row[1], row[8], row[19]))
    rss = float(row[20]) if row[20] else None
    if (not all(math.isfinite(n) and n >= 0 for n in (elapsed, rate, heap, rss or 0))
            or (phase != "burst" and not elapsed)):
        raise InvalidRun("Invalid elapsed time, rate or JVM sample")
    offered, chat, stream, overload, errors, drops = map(int, row[2:8])
    attempts, success, full, timeout, dispatches, active, pending = map(int, row[12:19])
    completed = chat + stream
    if (offered < 1 or min(chat, stream, overload, errors, drops, attempts, success, full, timeout,
                           dispatches, active, pending) < 0 or offered != completed + overload + errors + drops):
        raise InvalidRun("Inconsistent HTTP counts")
    if errors or drops:
        raise InvalidRun(f"{phase} errors={errors} driver_drops={drops} overload={overload} "
                         f"queue_full={full} timeout={timeout}")
    if attempts != offered or success != completed or dispatches != completed or full + timeout != overload:
        raise InvalidRun("HTTP, ONNX and dispatch counters disagree")
    if active or pending:
        raise InvalidRun(f"{phase} did not drain active_after={active} pending_after={pending}")
    if phase in ("warmup", "recovery", "final") and (offered, chat, stream) != (2, 1, 1):
        raise InvalidRun(f"{phase} probe failed")
    if phase == "burst" and stream:
        raise InvalidRun("Unexpected stream in burst")
    if phase == "steady" and (not completed or chat > (offered + 1) // 2 or stream > offered // 2):
        raise InvalidRun("Unexpected steady endpoint counts")
    # The driver independently rounds elapsed time to 1 ms and successful requests/s to 0.01.
    if completed:
        if not (elapsed - .0005) * (rate - .005) <= completed <= (elapsed + .0005) * (rate + .005):
            raise InvalidRun("Inconsistent completion rate")
        p50, p95, p99 = map(float, row[9:12])
        if not 0 <= p50 <= p95 <= p99 or not math.isfinite(p99):
            raise InvalidRun("Invalid latency percentiles")
    else:
        if any(row[9:12]) or rate:
            raise InvalidRun("Unexpected latency or rate without successes")
        p95 = p99 = 0
    return Window(phase, elapsed, (offered, chat, stream, overload, full, timeout, errors, drops),
                  p95, p99, heap, rss)


def windows(path, final):
    lines = path.read_text(encoding="utf-8").splitlines(keepends=True)
    if lines and not lines[-1].endswith("\n"):
        if final:
            raise InvalidRun("Truncated row")
        lines.pop()
    if not lines and not final:
        return []
    if not lines or lines[0].rstrip("\n") != HEADER:
        raise InvalidRun("Missing or unexpected header")
    data = []
    phases = set()
    for row in csv.reader(lines[1:], strict=True):
        previous = data[-1].phase if data else None
        if (len(row) != 21 or row[0] not in NEXT[previous]
                or (row[0] != "steady" and row[0] in phases)):
            raise InvalidRun("Unexpected row or phase order")
        window = sample(row)
        if data and (window.rss is None) != (data[0].rss is None):
            raise InvalidRun("Inconsistent RSS sampling")
        phases.add(window.phase)
        data.append(window)
    return data


def counts(windows):
    names = "offered chat_ok stream_ok overload queue_full timeout errors driver_drops".split()
    totals = map(sum, zip(*(w.counts for w in windows)))
    return " ".join(f"{key}={value}" for key, value in zip(names, totals))


def trend(samples):
    if samples[0] is None:
        return "n/a"
    return f"{samples[0]:.2f}/{max(samples):.2f}/{samples[-1]:.2f}"


def report(path, seconds=None):
    data = windows(path, final=seconds is not None)
    steady = [w for w in data if w.phase == "steady"]
    elapsed = math.fsum(w.seconds for w in steady)
    phases = {w.phase: w for w in data}
    offered = [w.counts[0] for w in steady]
    if offered and (len(set(offered[:-1])) > 1 or offered[-1] > offered[0]):
        raise InvalidRun("Inconsistent steady window sizes")
    if "final" in phases and len(steady) < 2:
        raise InvalidRun("Unexpected final probe")
    if seconds is not None:
        if seconds <= 0 or not steady or elapsed < seconds:
            raise InvalidRun("Incomplete steady duration")
        if "burst" in phases and "recovery" not in phases:
            raise InvalidRun("Missing recovery probe")
        if len(steady) > 1 and "final" not in phases:
            raise InvalidRun("Missing final probe")
        # The optional burst follows the first window to reach half the scheduled traffic.
        if "burst" in phases and data[1 + math.ceil(sum(offered) / (2 * offered[0]))].phase != "burst":
            raise InvalidRun("Unexpected burst placement")
    if not steady:
        return "waiting for first complete steady window"
    completed = sum(w.counts[1] + w.counts[2] for w in steady)
    checks = " ".join(f"{name}={'ok' if name in phases else 'unseen'}" for name in ("warmup", "recovery", "final"))
    return "\n".join([
        f"steady windows={len(steady)} elapsed_s={elapsed:.3f} {counts(steady)} completed_per_s={completed / elapsed:.2f}",
        f"steady worst_window_p95_ms={max(w.p95 for w in steady):.2f} worst_window_p99_ms={max(w.p99 for w in steady):.2f}",
        f"steady JVM first/max/last heap_mib={trend([w.heap for w in steady])} rss_mib={trend([w.rss for w in steady])}",
        "burst " + (counts([phases["burst"]]) if "burst" in phases else "unseen"),
        f"checks {checks} drained_phases={len(data)}",
    ])


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("csv", type=Path)
    parser.add_argument("--complete", type=int, metavar="SECONDS", help="Require steady duration and completed probes")
    args = parser.parse_args()
    try:
        print(report(args.csv, args.complete))
    except InvalidRun as error:
        sys.exit(str(error))
    except (ValueError, csv.Error, OSError, OverflowError):
        sys.exit("Cannot read soak data. Check the CSV.")
