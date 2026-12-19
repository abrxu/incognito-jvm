import argparse
import csv
import http.client
import json
import math
import re
import subprocess
import sys
import time
from concurrent.futures import ThreadPoolExecutor
from threading import BoundedSemaphore
from typing import NamedTuple

HEADER = ("phase,seconds,offered,chat_ok,stream_ok,overload,errors,driver_drops,completed_per_s,"
          "p50_ms,p95_ms,p99_ms,onnx_attempts,onnx_success,queue_full,timeout,dispatches,"
          "active_after,pending_after,heap_mib,rss_mib,lag_p99_ms,lag_max_ms,catch_up,"
          "response_p50_ms,response_p95_ms,response_p99_ms,transport_errors")


class Sample(NamedTuple):
    outcome: str
    elapsed_ms: float
    lag_ms: float
    response_ms: float
    catch_up: bool


def exchange(port, path, body=None):
    connection = http.client.HTTPConnection("127.0.0.1", port, timeout=10)
    try:
        method = "GET" if body is None else "POST"
        connection.request(method, path, body, {"Content-Type": "text/plain"})
        response = connection.getresponse()
        return response.status, response.headers.get_content_type(), response.read()
    finally:
        connection.close()


def outcome(stream, status, media, data):
    if status == 503 and not data:
        return "overload"
    if status == 200:
        if stream and media == "text/event-stream" and re.fullmatch(rb"data: ?O\r?\n\r?\ndata: ?K\r?\n\r?\n", data):
            return "stream"
        if not stream and media == "text/plain" and data == b"OK":
            return "chat"
    return f"invalid_{status}"


def post(port, index, stream, scheduled, next_scheduled):
    started = time.monotonic()
    path = "/stream" if stream else "/chat"
    try:
        response = exchange(port, path, f"desk{1000 + index % 9000}@example.org")
    except (OSError, http.client.HTTPException):
        response = None
    end = time.monotonic()
    result = "transport_error" if response is None else outcome(stream, *response)
    # Subtracting two clock readings can round a full interval just below the threshold.
    catch_up = next_scheduled is not None and started >= next_scheduled
    return Sample(result, (end - scheduled) * 1000, (started - scheduled) * 1000,
                  (end - started) * 1000, catch_up)


def percentiles(times, ranks=(.5, .95, .99)):
    values = sorted(times)
    return [round(values[math.ceil(len(values) * p) - 1], 2) if values else "" for p in ranks]


def timing(results):
    # Every started worker contributes to lag, even when it hits overload.
    lags = [r.lag_ms for r in results]
    p99, maximum = percentiles(lags, (.99, 1))
    catch_up = sum(r.catch_up for r in results)
    response = percentiles(r.response_ms for r in results if r.outcome in ("chat", "stream"))
    return p99, maximum, catch_up, *response, sum(r.outcome == "transport_error" for r in results)


def snapshot(port):
    status, _, data = exchange(port, "/actuator/prometheus")
    if status != 200:
        raise SystemExit("Prometheus endpoint unavailable")
    if b"@example.org" in data or b"<EMAIL:" in data:
        raise SystemExit("Unexpected input or token in scrape")
    lines = data.decode().splitlines()

    def total(name, label=""):
        values = [float(line.rsplit(None, 1)[1]) for line in lines
                  if line.startswith((name + "{", name + " ")) and label in line]
        if not values:
            raise SystemExit(f"Missing metric {name} {label}")
        return int(sum(values))

    attempts = "incognito_onnx_attempts_total"
    return {
        "attempts": total(attempts),
        "success": total(attempts, 'outcome="success"'),
        "queue_full": total(attempts, 'outcome="queue_full"'),
        "timeout": total(attempts, 'outcome="timeout"'),
        "dispatches": total("reference_model_dispatches_total"),
        "active": total("incognito_onnx_active"),
        "pending": total("incognito_onnx_pending"),
        "heap_mib": round(total("jvm_memory_used_bytes", 'area="heap"') / 1048576, 2),
    }


def measure(pool, options, phase, count, rate):
    slots = BoundedSemaphore(options.workers)
    tasks = []
    start = time.monotonic()
    for index in range(count):
        scheduled = start + index / rate if rate else start
        delay = scheduled - time.monotonic()
        if delay > 0:
            time.sleep(delay)
        if slots.acquire(blocking=False):
            stream = phase != "burst" and index % 2 == 1
            next_scheduled = start + (index + 1) / rate if rate else None
            task = pool.submit(post, options.port, index, stream, scheduled, next_scheduled)
            task.add_done_callback(lambda _: slots.release())
            tasks.append(task)
    results = [task.result() for task in tasks]
    if rate:
        time.sleep(max(0, start + count / rate - time.monotonic()))
    return time.monotonic() - start, results


def phases(options):
    yield "warmup", 2, 5
    remaining = options.seconds
    burst = options.burst
    while remaining:
        duration = min(options.window, remaining)
        yield "steady", duration * options.rate, options.rate
        remaining -= duration
        if burst and remaining <= options.seconds / 2:
            yield "burst", burst, 0
            yield "recovery", 2, 5
            burst = 0
    if remaining == 0 and options.seconds > options.window:
        yield "final", 2, 5


def run(options):
    previous = snapshot(options.port)
    output = csv.writer(sys.stdout, lineterminator="\n")
    output.writerow(HEADER.split(","))
    with ThreadPoolExecutor(max_workers=options.workers) as pool:
        for phase, count, rate in phases(options):
            elapsed, results = measure(pool, options, phase, count, rate)
            outcomes = [r.outcome for r in results]
            times = [r.elapsed_ms for r in results if r.outcome in ("chat", "stream")]
            completed = len(times)
            overload = outcomes.count("overload")
            errors = set(outcomes) - {"chat", "stream", "overload"}
            current = snapshot(options.port)
            attempts, success, full, timeout, dispatches = [
                current[key] - previous[key] for key in ("attempts", "success", "queue_full", "timeout", "dispatches")]
            rss = ""
            if options.pid:
                rss = round(int(subprocess.check_output(["ps", "-o", "rss=", "-p", str(options.pid)])) / 1024, 2)
            output.writerow([phase, round(elapsed, 3), count, outcomes.count("chat"), outcomes.count("stream"),
                             overload, len(outcomes) - completed - overload, count - len(results), round(completed / elapsed, 2),
                             *percentiles(times), attempts, success, full, timeout, dispatches,
                             current["active"], current["pending"], current["heap_mib"], rss,
                             *timing(results)])
            sys.stdout.flush()
            if errors or len(results) != count:
                raise SystemExit(f"Unexpected responses {sorted(errors)} or driver drops")
            if attempts != count or success != completed or dispatches != completed or full + timeout != overload:
                raise SystemExit("HTTP, ONNX and model counters disagree")
            if current["active"] or current["pending"]:
                raise SystemExit("Detector did not drain")
            if phase == "steady" and not completed:
                raise SystemExit("No successful requests during the steady window")
            if phase in ("warmup", "recovery", "final") and completed != count:
                raise SystemExit("Check of both endpoints failed")
            status, _, data = exchange(options.port, "/actuator/health")
            if status != 200 or json.loads(data).get("status") != "UP":
                raise SystemExit("Service unhealthy")
            previous = current


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description="Exercise an otherwise idle reference application on 127.0.0.1")
    parser.add_argument("-p", "--pid", type=int, help="JVM process ID for RSS samples")
    parser.add_argument("--port", type=int, default=8080)
    parser.add_argument("--seconds", type=int, default=300)
    parser.add_argument("--rate", type=int, default=30, help="Steady arrivals per second")
    parser.add_argument("--window", type=int, default=30, help="Steady seconds between measurements")
    parser.add_argument("--burst", type=int, default=32, help="Extra chat requests together at a window boundary")
    parser.add_argument("--workers", type=int, default=32)
    args = parser.parse_args()
    if min(args.seconds, args.rate, args.workers, args.window) < 1 or not 0 <= args.burst <= args.workers:
        parser.error("Use positive settings and a burst from zero to the worker count")
    if not 1 <= args.port <= 65535 or (args.pid is not None and args.pid < 1):
        parser.error("Invalid port or process ID")
    run(args)
