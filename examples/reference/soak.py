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


def exchange(port, path, body=None):
    connection = http.client.HTTPConnection("127.0.0.1", port, timeout=10)
    try:
        method = "GET" if body is None else "POST"
        connection.request(method, path, body, {"Content-Type": "text/plain"})
        response = connection.getresponse()
        return response.status, response.headers.get_content_type(), response.read()
    finally:
        connection.close()


def post(port, index, stream, scheduled):
    path = "/stream" if stream else "/chat"
    try:
        status, media, data = exchange(port, path, f"desk{1000 + index % 9000}@example.org")
    except (OSError, http.client.HTTPException):
        return "transport_error", 0
    elapsed = (time.monotonic() - scheduled) * 1000
    if status == 503 and not data:
        return "overload", 0
    if status == 200:
        if stream and media == "text/event-stream" and re.fullmatch(rb"data: ?O\r?\n\r?\ndata: ?K\r?\n\r?\n", data):
            return "stream", elapsed
        if not stream and media == "text/plain" and data == b"OK":
            return "chat", elapsed
    return f"invalid_{status}", 0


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
            task = pool.submit(post, options.port, index, stream, scheduled)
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
    output.writerow("phase,seconds,offered,chat_ok,stream_ok,overload,errors,driver_drops,completed_per_s,"
                    "p50_ms,p95_ms,p99_ms,onnx_attempts,onnx_success,queue_full,timeout,dispatches,"
                    "active_after,pending_after,heap_mib,rss_mib".split(","))
    with ThreadPoolExecutor(max_workers=options.workers) as pool:
        for phase, count, rate in phases(options):
            elapsed, results = measure(pool, options, phase, count, rate)
            outcomes = [result for result, _ in results]
            times = sorted(ms for result, ms in results if result in ("chat", "stream"))
            completed = len(times)
            overload = outcomes.count("overload")
            errors = set(outcomes) - {"chat", "stream", "overload"}
            percentiles = [round(times[math.ceil(completed * p) - 1], 2) if times else "" for p in (.5, .95, .99)]
            current = snapshot(options.port)
            attempts, success, full, timeout, dispatches = [
                current[key] - previous[key] for key in ("attempts", "success", "queue_full", "timeout", "dispatches")]
            rss = ""
            if options.pid:
                rss = round(int(subprocess.check_output(["ps", "-o", "rss=", "-p", str(options.pid)])) / 1024, 2)
            output.writerow([phase, round(elapsed, 3), count, outcomes.count("chat"), outcomes.count("stream"),
                             overload, len(outcomes) - completed - overload, count - len(results), round(completed / elapsed, 2),
                             *percentiles, attempts, success, full, timeout, dispatches,
                             current["active"], current["pending"], current["heap_mib"], rss])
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
