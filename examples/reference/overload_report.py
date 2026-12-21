import argparse
import csv
import gzip
import io
import json
import math
import sys
from pathlib import Path

LANGUAGES = {"pt": "PT-BR", "en": "English"}
CONFIGURATIONS = ("default", "adjusted")


def percentile(values, rank):
    ordered = sorted(values)
    return ordered[math.ceil(len(ordered) * rank) - 1] if ordered else None


def load(directory):
    runs = []
    for path in sorted(Path(directory).glob("run-*-*")):
        number, configuration = path.name.split("-")[1:3]
        with gzip.open(path / "requests.csv.gz", "rt", encoding="utf-8") as stream:
            requests = list(csv.DictReader(stream))
        with open(path / "windows.csv", encoding="utf-8") as stream:
            windows = list(csv.DictReader(stream))
        runs.append({
            "number": int(number), "configuration": configuration, "requests": requests, "windows": windows,
            "checks": json.loads((path / "checks.json").read_text()),
            "provenance": json.loads((path / "provenance.json").read_text())})
    if not runs:
        raise SystemExit("No runs found")
    return runs


def table(header, rows):
    out = ["| " + " | ".join(header) + " |", "| " + " | ".join(["---"] + ["---:"] * (len(header) - 1)) + " |"]
    out += ["| " + " | ".join(str(cell) for cell in row) + " |" for row in rows]
    return "\n".join(out)


def number(value, digits=0):
    if value is None:
        return "n/a"
    return f"{value:,.{digits}f}"


def phase_list(runs):
    phases = []
    for item in runs[0]["provenance"]["phases"].split(","):
        seconds, rate = item.split(":")
        phases.append((int(seconds), int(rate)))
    return phases


def pooled(runs, configuration, language, phase):
    rows = [r for run in runs if run["configuration"] == configuration for r in run["requests"]
            if r["language"] == language and int(r["phase"]) == phase]
    good = [float(r["latency_ms"]) for r in rows if r["outcome"] == "ok"]
    return {"offered": len(rows), "completed": len(good),
            "refused": sum(r["outcome"] == "refused" for r in rows),
            "other": sum(r["outcome"] not in ("ok", "refused") for r in rows),
            "p50": percentile(good, .5), "p95": percentile(good, .95),
            "lag_max": max((float(r["lag_ms"]) for r in rows), default=None)}


def per_phase(runs):
    phases = phase_list(runs)
    rows = []
    for index, (seconds, rate) in enumerate(phases, 1):
        for language, label in LANGUAGES.items():
            cells = [f"{index}", f"{rate}", f"{seconds}", label]
            for configuration in CONFIGURATIONS:
                p = pooled(runs, configuration, language, index)
                cells += [number(p["offered"]), number(p["completed"]), number(p["refused"] + p["other"]),
                          number(p["p95"])]
            rows.append(cells)
    header = ["Phase", "Requests/s", "Seconds", "Language"]
    for configuration in CONFIGURATIONS:
        header += [f"{configuration}: offered", "completed", "not completed", "p95 (ms)"]
    return table(header, rows)


def counters(runs):
    rows = []
    for run in runs:
        for language, label in LANGUAGES.items():
            t = run["checks"]["totals"][language]
            rows.append([run["number"], run["configuration"], label, t["offered"], t["completed"], t["refused"],
                         t["queue_full"], t["timeout"], t["other_failures"], t["attempts"], t["dispatches"]])
    return table(["Run", "Setting", "Language", "Offered", "Completed", "HTTP 503", "Queue full", "Admission timeout",
                  "Other failures", "ONNX attempts", "Model dispatches"], rows)


def platform_by_phase(runs):
    phases = phase_list(runs)
    rows = []
    for index, (seconds, rate) in enumerate(phases, 1):
        cells = [index, rate]
        for configuration in CONFIGURATIONS:
            selected = [w for run in runs if run["configuration"] == configuration for w in run["windows"]
                        if w["language"] == "pt" and int(w["phase"]) == index and w["periods"]]
            if not selected:
                cells += ["n/a", "n/a"]
                continue
            throttled = sum(int(w["throttled_periods"]) for w in selected)
            periods = sum(int(w["periods"]) for w in selected)
            cores = sum(float(w["cpu_cores"]) for w in selected) / len(selected)
            cells += [f"{100 * throttled / periods:.1f}%" if periods else "n/a", f"{cores:.2f}"]
        rows.append(cells)
    header = ["Phase", "Requests/s"]
    for configuration in CONFIGURATIONS:
        header += [f"{configuration}: throttled periods", "CPU cores"]
    return table(header, rows)


def queue_by_phase(runs):
    phases = phase_list(runs)
    rows = []
    for index, (seconds, rate) in enumerate(phases, 1):
        for language, label in LANGUAGES.items():
            cells = [index, rate, label]
            for configuration in CONFIGURATIONS:
                selected = [w for run in runs if run["configuration"] == configuration for w in run["windows"]
                            if w["language"] == language and int(w["phase"]) == index]
                weight = sum(int(w["pending_samples"]) for w in selected)
                if not weight:
                    cells += ["n/a"] * 3
                    continue
                mean = sum(float(w["pending_mean"]) * int(w["pending_samples"]) for w in selected) / weight
                cells += [f"{mean:.2f}", max(int(w["pending_max"]) for w in selected),
                          max(int(w["active_max"]) for w in selected)]
            rows.append(cells)
    header = ["Phase", "Requests/s", "Language"]
    for configuration in CONFIGURATIONS:
        header += [f"{configuration}: mean waiting", "max waiting", "max active"]
    return table(header, rows)


def lag_by_phase(runs):
    phases = phase_list(runs)
    rows = []
    for index, (seconds, rate) in enumerate(phases, 1):
        cells = [index, rate]
        for configuration in CONFIGURATIONS:
            selected = [w for run in runs if run["configuration"] == configuration for w in run["windows"]
                        if int(w["phase"]) == index]
            if not selected:
                cells += ["n/a", "n/a"]
                continue
            cells += [number(max(float(w["lag_max_ms"]) for w in selected), 1),
                      sum(int(w["late_starts"]) for w in selected)]
        rows.append(cells)
    header = ["Phase", "Requests/s"]
    for configuration in CONFIGURATIONS:
        header += [f"{configuration}: max client start lag (ms)", "late starts"]
    return table(header, rows)


def window_p95(window):
    return number(float(window["success_p95_ms"])) if window["success_p95_ms"] else "n/a"


def windows(run):
    rows = []
    by_language = {language: [w for w in run["windows"] if w["language"] == language] for language in LANGUAGES}
    for index in range(len(by_language["pt"])):
        pt, en = by_language["pt"][index], by_language["en"][index]
        rows.append([pt["window"], pt["rate_per_s"],
                     pt["offered"], pt["completed"], pt["refused"], window_p95(pt), pt["pending_max"], pt["queue_full"],
                     pt["timeout"], en["offered"], en["completed"], en["refused"], window_p95(en),
                     en["pending_max"], en["queue_full"], en["timeout"],
                     pt["throttled_periods"] or "n/a", pt["periods"] or "n/a",
                     f"{float(pt['cpu_cores']):.2f}" if pt["cpu_cores"] else "n/a"])
    return table(["Window", "Req/s", "PT offered", "PT done", "PT 503", "PT p95", "PT waiting max", "PT queue full",
                  "PT timeout", "EN offered", "EN done", "EN 503", "EN p95", "EN waiting max", "EN queue full",
                  "EN timeout", "Throttled", "Periods", "CPU cores"], rows)


def render(directory):
    runs = load(directory)
    sections = [("Offered, completed and successful p95 by phase", per_phase(runs)),
                ("Admission counters by run", counters(runs)),
                ("Container CPU by phase", platform_by_phase(runs)),
                ("Queue depth by phase", queue_by_phase(runs)),
                ("Client start lag by phase", lag_by_phase(runs))]
    for run in runs:
        sections.append((f"Windows of run {run['number']} ({run['configuration']})", windows(run)))
    buffer = io.StringIO()
    for title, body in sections:
        buffer.write(f"### {title}\n\n{body}\n\n")
    return buffer.getvalue()


def main(argv=None):
    parser = argparse.ArgumentParser(description="Print markdown tables for an overload archive")
    parser.add_argument("directory", type=Path)
    sys.stdout.write(render(parser.parse_args(argv).directory))


if __name__ == "__main__":
    main()
