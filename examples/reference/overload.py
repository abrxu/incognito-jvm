import argparse
import csv
import gzip
import http.client
import json
import math
import re
import subprocess
import sys
import threading
import time
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
from typing import NamedTuple

LANGUAGES = ("pt", "en")
MARK = re.compile("⟦([A-Z][A-Z0-9_]{0,47}):([^⟦⟧]+)⟧")
MEDIUM_WORDS = 30
LONG_WORDS = 100
SAMPLE_INTERVAL = 0.5
REQUEST_TIMEOUT = 10
DRAIN_TIMEOUT = 60
STREAM_BODY = re.compile(rb"data: ?O\r?\n\r?\ndata: ?K:(\d+)\r?\n\r?\n")
METRICS = ("incognito_onnx_active,incognito_onnx_pending,incognito_onnx_attempts,reference_model_dispatches")
METRIC_LINE = re.compile(rb"^([A-Za-z_:][A-Za-z0-9_:]*)(?:\{([^}]*)\})?\s+(\S+)\s*$", re.MULTILINE)
OUTCOME_LABEL = re.compile(rb'outcome="([a-z_]+)"')
REQUEST_HEADER = ("language,index,window,phase,rate_per_s,scheduled_s,lag_ms,latency_ms,response_ms,"
                  "outcome,endpoint,line").split(",")
WINDOW_HEADER = ("language,window,start_s,end_s,phase,rate_per_s,offered,completed,chat_ok,stream_ok,refused,"
                 "other_failures,success_p50_ms,success_p95_ms,lag_p99_ms,lag_max_ms,late_starts,pending_mean,"
                 "pending_max,active_max,pending_samples,attempts,queue_full,timeout,dispatches,throttled_periods,"
                 "periods,throttled_ms,cpu_cores").split(",")
SAMPLE_HEADER = "language,offset_s,active,pending,attempts,success,queue_full,timeout,other,dispatches".split(",")


class Message(NamedTuple):
    line: int
    text: str
    size: str


class Arrival(NamedTuple):
    index: int
    phase: int
    rate: int
    window: int
    at: float


class Result(NamedTuple):
    language: str
    arrival: Arrival
    scheduled: float
    lag_ms: float
    latency_ms: float
    response_ms: float
    outcome: str
    stream: bool
    line: int


class Snapshot(NamedTuple):
    active: int
    pending: int
    success: int
    queue_full: int
    timeout: int
    other: int
    dispatches: int

    @property
    def attempts(self):
        return self.success + self.queue_full + self.timeout + self.other


class CgroupSnapshot(NamedTuple):
    uptime: float
    usage_usec: int
    periods: int
    throttled: int
    throttled_usec: int


def parse_phases(text):
    phases = []
    for item in text.split(","):
        seconds, _, rate = item.partition(":")
        if not seconds.isdigit() or not rate.isdigit() or int(seconds) < 1 or int(rate) < 1:
            raise ValueError(f"Expected seconds:rate pairs, found {item!r}")
        phases.append((int(seconds), int(rate)))
    return phases


def check_phases(phases, window):
    if window < 1 or any(seconds % window for seconds, _ in phases):
        raise ValueError("Every phase must be a whole number of windows")


def load_messages(path):
    messages = []
    for number, line in enumerate(Path(path).read_text(encoding="utf-8").splitlines(), 1):
        text = MARK.sub(r"\2", line)
        words = len(text.split())
        if words >= MEDIUM_WORDS:
            messages.append(Message(number, text, "long" if words >= LONG_WORDS else "medium"))
    if not messages:
        raise ValueError(f"No medium or long messages in {path}")
    return messages


def sensitive_values(fixtures):
    values = set()
    for language in LANGUAGES:
        for line in (Path(fixtures) / f"{language}.txt").read_text(encoding="utf-8").splitlines():
            values.update(value.encode() for _, value in MARK.findall(line))
    return values


def arrivals(phases, window, shift=0.0):
    offset = 0
    index = 0
    for number, (seconds, rate) in enumerate(phases, 1):
        for step in range(seconds * rate):
            base = offset + step / rate
            yield Arrival(index, number, rate, int(base // window), base + shift)
            index += 1
        offset += seconds


def percentile(values, rank):
    ordered = sorted(values)
    return ordered[math.ceil(len(ordered) * rank) - 1] if ordered else None


def exchange(port, path, body=None, timeout=REQUEST_TIMEOUT):
    connection = http.client.HTTPConnection("127.0.0.1", port, timeout=timeout)
    try:
        connection.request("GET" if body is None else "POST", path, body, {"Content-Type": "text/plain; charset=UTF-8"})
        response = connection.getresponse()
        return response.status, response.headers.get_content_type(), response.read()
    finally:
        connection.close()


def classify(stream, line, status, media, data):
    if status == 503 and not data:
        return "refused"
    if status == 200:
        if stream and media == "text/event-stream":
            match = STREAM_BODY.fullmatch(data)
            if match and int(match.group(1)) == line:
                return "ok"
        if not stream and media == "text/plain" and data == f"OK:{line}".encode():
            return "ok"
    return f"invalid_{status}"


def send(port, message, stream, scheduled):
    started = time.monotonic()
    try:
        response = exchange(port, "/messages/stream" if stream else "/messages/chat", message.text.encode())
        outcome = classify(stream, message.line, *response)
    except (OSError, http.client.HTTPException):
        outcome = "transport_error"
    ended = time.monotonic()
    return outcome, (started - scheduled) * 1000, (ended - scheduled) * 1000, (ended - started) * 1000


def scrape(port, forbidden=()):
    status, _, data = exchange(port, "/actuator/prometheus?includedNames=" + METRICS, timeout=5)
    if status != 200:
        raise OSError("Prometheus endpoint unavailable")
    if any(value in data for value in forbidden):
        raise RuntimeError("Scrape contains message content")
    totals = {"active": 0, "pending": 0, "success": 0, "queue_full": 0, "timeout": 0, "other": 0, "dispatches": 0}
    for name, labels, value in METRIC_LINE.findall(data):
        number = int(float(value))
        if name == b"incognito_onnx_active":
            totals["active"] += number
        elif name == b"incognito_onnx_pending":
            totals["pending"] += number
        elif name == b"reference_model_dispatches_total":
            totals["dispatches"] += number
        elif name == b"incognito_onnx_attempts_total":
            outcome = OUTCOME_LABEL.search(labels).group(1).decode()
            totals[outcome if outcome in totals else "other"] += number
    return Snapshot(**totals)


def read_cgroup(container):
    command = ["docker", "exec", container, "sh", "-c", "cat /proc/uptime /sys/fs/cgroup/cpu.stat"]
    lines = subprocess.run(command, check=True, capture_output=True, text=True, timeout=30).stdout.split("\n")
    stat = dict(line.split() for line in lines[1:] if line.strip())
    return CgroupSnapshot(float(lines[0].split()[0]), int(stat["usage_usec"]), int(stat["nr_periods"]),
                          int(stat["nr_throttled"]), int(stat["throttled_usec"]))


def probe(port, messages):
    outcomes = []
    for message in messages:
        for stream in (False, True):
            outcomes.append(send(port, message, stream, time.monotonic())[0])
    return outcomes


def delta(after, before):
    return Snapshot(*(a - b for a, b in zip(after, before)))


def window_rows(language, phases, window, results, samples, boundaries, cgroups):
    total = sum(seconds for seconds, _ in phases)
    rows = []
    for number in range(total // window):
        start, end = number * window, (number + 1) * window
        mine = [r for r in results if r.arrival.window == number]
        good = [r for r in mine if r.outcome == "ok"]
        refused = [r for r in mine if r.outcome == "refused"]
        lags = [r.lag_ms for r in mine]
        interval = 1 / mine[0].arrival.rate * 1000 if mine else 0
        depth = [pending for offset, active, pending in samples if start <= offset < end]
        busy = [active for offset, active, pending in samples if start <= offset < end]
        server = delta(boundaries[number + 1], boundaries[number]) if boundaries else None
        platform = [None] * 4
        if cgroups:
            first, last = cgroups[number], cgroups[number + 1]
            elapsed = last.uptime - first.uptime
            platform = [last.throttled - first.throttled, last.periods - first.periods,
                        (last.throttled_usec - first.throttled_usec) / 1000,
                        (last.usage_usec - first.usage_usec) / 1e6 / elapsed]
        rows.append({
            "language": language, "window": number + 1, "start_s": start, "end_s": end,
            "phase": mine[0].arrival.phase if mine else "", "rate_per_s": mine[0].arrival.rate if mine else "",
            "offered": len(mine), "completed": len(good),
            "chat_ok": sum(not r.stream for r in good), "stream_ok": sum(r.stream for r in good),
            "refused": len(refused), "other_failures": len(mine) - len(good) - len(refused),
            "success_p50_ms": percentile([r.latency_ms for r in good], .5),
            "success_p95_ms": percentile([r.latency_ms for r in good], .95),
            "lag_p99_ms": percentile(lags, .99), "lag_max_ms": max(lags, default=None),
            "late_starts": sum(r.lag_ms >= interval for r in mine),
            "pending_mean": sum(depth) / len(depth) if depth else None, "pending_max": max(depth, default=None),
            "active_max": max(busy, default=None), "pending_samples": len(depth),
            "attempts": server.attempts if server else None, "queue_full": server.queue_full if server else None,
            "timeout": server.timeout if server else None, "dispatches": server.dispatches if server else None,
            "throttled_periods": platform[0], "periods": platform[1], "throttled_ms": platform[2],
            "cpu_cores": platform[3],
        })
    return rows


def format_cell(value):
    if isinstance(value, float):
        return f"{value:.3f}"
    return "" if value is None else value


def write_csv(path, header, rows):
    with open(path, "w", newline="", encoding="utf-8") as stream:
        writer = csv.writer(stream, lineterminator="\n")
        writer.writerow(header)
        for row in rows:
            writer.writerow([format_cell(row[name]) if isinstance(row, dict) else format_cell(row[index])
                             for index, name in enumerate(header)])


def write_requests(path, results):
    with gzip.GzipFile(path, "wb", mtime=0) as raw:
        lines = [",".join(REQUEST_HEADER)]
        for r in results:
            lines.append(",".join(str(value) for value in (
                r.language, r.arrival.index, r.arrival.window + 1, r.arrival.phase, r.arrival.rate,
                f"{r.scheduled:.3f}", f"{r.lag_ms:.3f}", f"{r.latency_ms:.3f}", f"{r.response_ms:.3f}",
                r.outcome, "stream" if r.stream else "chat", r.line)))
        raw.write(("\n".join(lines) + "\n").encode())


class Experiment:
    def __init__(self, ports, fixtures, phases, window, output, container=None, workers=128,
                 interval=SAMPLE_INTERVAL):
        check_phases(phases, window)
        self.ports = ports
        self.messages = {language: load_messages(Path(fixtures) / f"{language}.txt") for language in LANGUAGES}
        self.forbidden = sensitive_values(fixtures)
        self.phases = phases
        self.window = window
        self.output = Path(output)
        self.container = container
        self.workers = workers
        self.interval = interval
        self.samples = {language: {} for language in LANGUAGES}
        self.sample_failures = 0
        self.stop = threading.Event()
        self.cgroups = {}
        self.checks = []
        self.totals = {}
        self.total = sum(seconds for seconds, _ in phases)

    def check(self, name, expected, actual):
        self.checks.append({"name": name, "expected": expected, "actual": actual, "passed": expected == actual})

    def warm(self, passes=2):
        for language in LANGUAGES:
            for _ in range(passes):
                outcomes = probe(self.ports[language], self.messages[language])
                self.check(f"warm-up {language} succeeds", [], [o for o in outcomes if o != "ok"])

    def sampler(self, origin):
        tick = 0
        while not self.stop.is_set():
            wait = origin + tick * self.interval - time.monotonic()
            if wait > 0 and self.stop.wait(wait):
                break
            for language in LANGUAGES:
                try:
                    self.samples[language][tick] = scrape(self.ports[language], self.forbidden)
                except (OSError, http.client.HTTPException, RuntimeError, ValueError, AttributeError):
                    self.sample_failures += 1
            tick += 1

    def cgroup_sampler(self, origin):
        for number in range(self.total // self.window + 1):
            wait = origin + number * self.window - time.monotonic()
            if wait > 0 and self.stop.wait(wait):
                return
            try:
                self.cgroups[number] = read_cgroup(self.container)
            except (subprocess.SubprocessError, OSError, ValueError, KeyError):
                self.sample_failures += 1

    def drive(self, language, origin, pool, shift):
        futures = []
        messages = self.messages[language]
        for arrival in arrivals(self.phases, self.window, shift):
            scheduled = origin + arrival.at
            wait = scheduled - time.monotonic()
            if wait > 0:
                time.sleep(wait)
            message = messages[arrival.index % len(messages)]
            stream = arrival.index % 2 == 1
            futures.append((arrival, message, stream, scheduled,
                            pool.submit(send, self.ports[language], message, stream, scheduled)))
        return futures

    def await_drain(self):
        started = time.monotonic()
        quiet = 0
        while time.monotonic() - started < DRAIN_TIMEOUT:
            snapshots = [scrape(self.ports[language], self.forbidden) for language in LANGUAGES]
            quiet = quiet + 1 if all(s.active == 0 and s.pending == 0 for s in snapshots) else 0
            if quiet >= 3:
                return time.monotonic() - started
            time.sleep(0.25)
        return None

    def run(self):
        self.output.mkdir(parents=True, exist_ok=True)
        self.warm()
        baseline = {language: scrape(self.ports[language], self.forbidden) for language in LANGUAGES}
        origin = time.monotonic() + 1.5
        threads = [threading.Thread(target=self.sampler, args=(origin,), daemon=True)]
        if self.container:
            read_cgroup(self.container)
            threads.append(threading.Thread(target=self.cgroup_sampler, args=(origin,), daemon=True))
        for thread in threads:
            thread.start()
        collected = []
        with ThreadPoolExecutor(max_workers=self.workers) as pool:
            starters = []
            for position, language in enumerate(LANGUAGES):
                shift = position * 0.5 / self.phases[0][1]
                starters.append((language, pool.submit(self.drive, language, origin, pool, shift)))
            for language, starter in starters:
                for arrival, message, stream, scheduled, future in starter.result():
                    outcome, lag, latency, response = future.result()
                    collected.append(Result(language, arrival, scheduled - origin, lag, latency, response, outcome,
                                            stream, message.line))
        finished = time.monotonic() - origin
        drain = self.await_drain()
        settled = {language: scrape(self.ports[language], self.forbidden) for language in LANGUAGES}
        remaining = origin + self.total + 1 - time.monotonic()
        if remaining > 0:
            time.sleep(remaining)
        self.stop.set()
        for thread in threads:
            thread.join(timeout=60)
        if self.container:
            self.cgroups[self.total // self.window] = self.cgroups.get(self.total // self.window) or read_cgroup(
                self.container)
        final = {}
        probes = {}
        for language in LANGUAGES:
            probes[language] = probe(self.ports[language], self.messages[language])
            final[language] = scrape(self.ports[language], self.forbidden)
        self.report(collected, baseline, settled, final, probes, drain, finished)
        return all(check["passed"] for check in self.checks)

    def boundaries(self, language):
        grid = {}
        count = self.total // self.window
        ticks = sorted(self.samples[language])
        for number in range(count + 1):
            wanted = round(number * self.window / self.interval)
            usable = [tick for tick in ticks if tick <= wanted]
            if not usable:
                return None
            grid[number] = self.samples[language][usable[-1]]
        return grid

    def report(self, collected, baseline, settled, final, probes, drain, finished):
        windows = []
        sample_rows = []
        for language in LANGUAGES:
            mine = sorted((r for r in collected if r.language == language), key=lambda r: r.arrival.index)
            ticks = self.samples[language]
            gauges = [(tick * self.interval, s.active, s.pending) for tick, s in sorted(ticks.items())]
            boundaries = self.boundaries(language)
            cgroups = [self.cgroups[n] for n in range(self.total // self.window + 1) if n in self.cgroups]
            usable = cgroups if len(cgroups) == self.total // self.window + 1 else None
            windows.extend(window_rows(language, self.phases, self.window, mine, gauges, boundaries, usable))
            for tick, s in sorted(ticks.items()):
                sample_rows.append([language, tick * self.interval, s.active, s.pending, s.attempts, s.success,
                                    s.queue_full, s.timeout, s.other, s.dispatches])
            self.reconcile(language, mine, baseline[language], settled[language], final[language], probes[language])
        offered_expected = {language: sum(seconds * rate for seconds, rate in self.phases) for language in LANGUAGES}
        for language in LANGUAGES:
            count = sum(r.language == language for r in collected)
            self.check(f"{language} every offered request completed or failed explicitly", offered_expected[language],
                       count)
        self.check("every scrape and window boundary sampled", 0, self.sample_failures)
        self.check("both detectors drained", True, drain is not None)
        write_csv(self.output / "windows.csv", WINDOW_HEADER, windows)
        write_csv(self.output / "samples.csv", SAMPLE_HEADER, sample_rows)
        write_requests(self.output / "requests.csv.gz", sorted(collected, key=lambda r: (r.language, r.arrival.index)))
        (self.output / "checks.json").write_text(json.dumps({
            "passed": all(c["passed"] for c in self.checks), "drain_s": drain,
            "arrivals_finished_s": round(finished, 3), "totals": self.totals, "checks": self.checks}, indent=2) + "\n")

    def reconcile(self, language, results, baseline, settled, final, probe_outcomes):
        offered = len(results)
        ok = sum(r.outcome == "ok" for r in results)
        refused = sum(r.outcome == "refused" for r in results)
        other = offered - ok - refused
        load = delta(settled, baseline)
        self.totals[language] = {
            "offered": offered, "completed": ok, "refused": refused, "other_failures": other,
            "attempts": load.attempts, "admitted": load.success, "queue_full": load.queue_full,
            "timeout": load.timeout, "dispatches": load.dispatches, "probe_requests": len(probe_outcomes)}
        self.check(f"{language} server attempts equal offered requests", offered, load.attempts)
        self.check(f"{language} HTTP 503 equal queue-full plus admission timeouts", refused,
                   load.queue_full + load.timeout)
        self.check(f"{language} model dispatches equal completed requests", ok, load.dispatches)
        self.check(f"{language} successful admissions equal completed requests plus other failures", ok + other,
                   load.success)
        self.check(f"{language} no other failures", 0, other)
        self.check(f"{language} queue empty after the load", (0, 0), (settled.active, settled.pending))
        self.check(f"{language} recovery probes succeed", [], [o for o in probe_outcomes if o != "ok"])
        self.check(f"{language} probes reach the model once each", len(probe_outcomes),
                   final.dispatches - settled.dispatches)
        self.check(f"{language} queue empty after the probes", (0, 0), (final.active, final.pending))


def options(argv=None):
    parser = argparse.ArgumentParser(description="Offer continuous medium and long messages to two running services")
    parser.add_argument("output", type=Path)
    parser.add_argument("--pt-port", type=int, required=True)
    parser.add_argument("--en-port", type=int, required=True)
    parser.add_argument("--fixtures", type=Path, required=True)
    parser.add_argument("--phases", default="60:2,60:4,90:6,150:8,120:2",
                        help="Comma-separated seconds:rate pairs offered continuously per language")
    parser.add_argument("--window", type=int, default=30)
    parser.add_argument("--container", help="Docker container whose cgroup to sample")
    return parser.parse_args(argv)


def main(argv=None):
    args = options(argv)
    experiment = Experiment({"pt": args.pt_port, "en": args.en_port}, args.fixtures, parse_phases(args.phases),
                            args.window, args.output, args.container)
    passed = experiment.run()
    for check in experiment.checks:
        if not check["passed"]:
            print(f"FAILED {check['name']}: expected {check['expected']} found {check['actual']}", file=sys.stderr)
    return 0 if passed else 1


if __name__ == "__main__":
    sys.exit(main())
