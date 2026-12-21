import csv
import gzip
import unittest
from pathlib import Path

import overload
import overload_report
import run_overload

ROOT = Path(__file__).resolve().parent


class ArchiveTests(unittest.TestCase):
    def test_log_check_does_not_return_fixture_values(self):
        self.assertEqual(run_overload.scan_logs(b"private data", {b"private", b"absent"}), 1)

    def test_report_handles_one_setting_and_no_cpu_periods(self):
        run = overload_report.load(ROOT / "runs/overload-8")[0]
        for window in run["windows"]:
            window.update(periods="0", throttled_periods="0")
        self.assertIn("| n/a |", overload_report.platform_by_phase([run]))
        self.assertIn("| n/a |", overload_report.queue_by_phase([run]))
        self.assertIn("| n/a |", overload_report.lag_by_phase([run]))

    def test_archives(self):
        forbidden = overload.sensitive_values(run_overload.FIXTURES)
        for peak in (8, 12):
            directory = ROOT / f"runs/overload-{peak}"
            self.assertIn(overload_report.render(directory).strip(), (directory / "README.md").read_text())
            runs = overload_report.load(directory)
            self.assertEqual([r["configuration"] for r in runs], ["default", "adjusted", "adjusted", "default"])
            for run in runs:
                path = directory / f"run-{run['number']}-{run['configuration']}"
                for file in path.iterdir():
                    data = gzip.decompress(file.read_bytes()) if file.suffix == ".gz" else file.read_bytes()
                    self.assertFalse(any(value in data for value in forbidden), file)
                self.assertTrue(run["checks"]["passed"])
                for check in run["checks"]["checks"]:
                    self.assertEqual(check["actual"], check["expected"], check["name"])
                with (path / "samples.csv").open() as stream:
                    samples = list(csv.DictReader(stream))
                for language in ("pt", "en"):
                    with self.subTest(path=path, language=language):
                        self.verify_language(run, language, samples)

    def verify_language(self, run, language, samples):
        requests = [r for r in run["requests"] if r["language"] == language]
        windows = [w for w in run["windows"] if w["language"] == language]
        gauges = {float(s["offset_s"]): s for s in samples if s["language"] == language}
        totals = run["checks"]["totals"][language]
        offset = 0.25 if language == "en" else 0
        phases = overload.parse_phases(run["provenance"]["phases"])
        self.assertEqual(len(requests), sum(seconds * rate for seconds, rate in phases))
        self.assertEqual(len(windows) * 30, sum(seconds for seconds, rate in phases))
        for window in windows:
            start = int(window["start_s"])
            rate = int(window["rate_per_s"])
            rows = [r for r in requests if r["window"] == window["window"]]
            self.assertEqual(len(rows), 30 * rate)
            self.assertEqual(len(rows), int(window["offered"]))
            for index, row in enumerate(rows):
                self.assertAlmostEqual(float(row["scheduled_s"]), start + offset + index / rate, delta=0.00051)
                self.assertLess(float(row["lag_ms"]), 1000 / rate)
            good = sorted(float(r["latency_ms"]) for r in rows if r["outcome"] == "ok")
            refused = sum(r["outcome"] == "refused" for r in rows)
            self.assertEqual(len(good) + refused, len(rows))
            self.assertEqual(len(good), int(window["completed"]))
            self.assertEqual(refused, int(window["refused"]))
            self.assertEqual(good[(95 * len(good) - 1) // 100], float(window["success_p95_ms"]))
            depth = [int(gauges[start + i / 2]["pending"]) for i in range(60)]
            self.assertEqual(max(depth), int(window["pending_max"]))
            self.assertAlmostEqual(sum(depth) / 60, float(window["pending_mean"]), delta=0.00051)
            for key in ("attempts", "queue_full", "timeout", "dispatches"):
                self.assertEqual(int(gauges[start + 30][key]) - int(gauges[start][key]), int(window[key]))
        for key in ("offered", "completed", "refused", "other_failures"):
            self.assertEqual(sum(int(w[key]) for w in windows), totals[key])
        self.assertEqual(totals["attempts"], len(requests))
        self.assertEqual(totals["dispatches"], totals["completed"])
        self.assertEqual(totals["admitted"], totals["completed"])
        self.assertEqual(totals["queue_full"] + totals["timeout"], totals["refused"])
        self.assertEqual(totals["probe_requests"], 22)
        self.assertEqual(windows[-1]["pending_max"], "0")
        self.assertEqual(windows[-1]["refused"], "0")
