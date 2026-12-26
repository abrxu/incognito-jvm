import csv
import gzip
import json
import re
import shutil
import tempfile
import threading
import unittest
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

import overload
import overload_report

FIXTURES = Path(__file__).resolve().parent / "src/test/resources/mixed"


class FakeService:
    def __init__(self, language, misreport=False):
        self.messages = {m.text: m for m in overload.load_messages(FIXTURES / f"{language}.txt")}
        self.refusing = False
        self.misreport = misreport
        self.lock = threading.Lock()
        self.counts = {"success": 0, "queue_full": 0, "timeout": 0}
        self.dispatches = 0
        self.requests = 0
        service = self

        class Handler(BaseHTTPRequestHandler):
            def log_message(self, *arguments):
                pass

            def reply(self, status, media, data):
                self.send_response(status)
                self.send_header("Content-Type", media)
                self.send_header("Content-Length", str(len(data)))
                self.end_headers()
                self.wfile.write(data)

            def do_GET(self):
                self.reply(200, "text/plain", service.scrape())

            def do_POST(self):
                body = self.rfile.read(int(self.headers["Content-Length"])).decode()
                status, media, data = service.handle(self.path, body)
                self.reply(status, media, data)

        self.server = ThreadingHTTPServer(("127.0.0.1", 0), Handler)
        self.port = self.server.server_address[1]
        threading.Thread(target=self.server.serve_forever, kwargs={"poll_interval": 0.05}, daemon=True).start()

    def handle(self, path, body):
        message = self.messages[body]
        with self.lock:
            self.requests += 1
            refuse = self.refusing and self.requests % 3 == 0
            if refuse:
                outcome = "queue_full" if self.requests % 2 else "timeout"
                self.counts[outcome] += 1
                if self.misreport:
                    self.dispatches += 1
                return 503, "text/plain", b""
            self.counts["success"] += 1
            self.dispatches += 1
        if path.endswith("stream"):
            return 200, "text/event-stream", f"data: O\n\ndata: K:{message.line}\n\n".encode()
        return 200, "text/plain", f"OK:{message.line}".encode()

    def scrape(self):
        with self.lock:
            lines = ['incognito_onnx_active{model="m"} 0.0', 'incognito_onnx_pending{model="m"} 0.0']
            lines += [f'incognito_onnx_attempts_total{{model="m",outcome="{k}"}} {v}.0' for k, v in self.counts.items()]
            lines.append(f"reference_model_dispatches_total {self.dispatches}.0")
        return ("\n".join(lines) + "\n").encode()

    def close(self):
        self.server.shutdown()
        self.server.server_close()


def run_experiment(directory, misreport=False):
    services = {language: FakeService(language, misreport) for language in overload.LANGUAGES}
    try:
        experiment = overload.Experiment({k: v.port for k, v in services.items()}, FIXTURES, [(2, 5), (1, 3)], 1,
                                         directory)
        warm = experiment.warm
        drain = experiment.await_drain

        def refuse_during_load():
            warm()
            for service in services.values():
                service.refusing = True

        def recover():
            for service in services.values():
                service.refusing = False
            return drain()

        experiment.warm = refuse_during_load
        experiment.await_drain = recover
        return experiment, experiment.run()
    finally:
        for service in services.values():
            service.close()


class FunctionTests(unittest.TestCase):
    def test_phases_are_seconds_and_rates_in_whole_windows(self):
        self.assertEqual(overload.parse_phases("60:2,90:6"), [(60, 2), (90, 6)])
        for text in ("", "60", "0:2", "60:0", "a:b", "60:2,"):
            with self.subTest(text=text), self.assertRaises(ValueError):
                overload.parse_phases(text)
        overload.check_phases([(60, 2), (90, 6)], 30)
        with self.assertRaises(ValueError):
            overload.check_phases([(45, 2)], 30)

    def test_arrivals_are_continuous_across_phases(self):
        schedule = list(overload.arrivals([(2, 2), (2, 4)], 1))
        self.assertEqual(len(schedule), 12)
        self.assertEqual([a.at for a in schedule[:4]], [0.0, 0.5, 1.0, 1.5])
        self.assertEqual([a.at for a in schedule[4:6]], [2.0, 2.25])
        self.assertEqual([a.window for a in schedule], [0, 0, 1, 1, 2, 2, 2, 2, 3, 3, 3, 3])
        self.assertEqual([a.phase for a in schedule], [1] * 4 + [2] * 8)
        self.assertEqual([a.index for a in schedule], list(range(12)))
        shifted = list(overload.arrivals([(1, 2)], 1, 0.25))
        self.assertEqual([a.at for a in shifted], [0.25, 0.75])
        self.assertEqual([a.window for a in shifted], [0, 0])

    def test_fixtures_keep_only_medium_and_long_messages(self):
        for language in overload.LANGUAGES:
            messages = overload.load_messages(FIXTURES / f"{language}.txt")
            self.assertEqual({m.size for m in messages}, {"medium", "long"})
            self.assertTrue(all(len(m.text.split()) >= overload.MEDIUM_WORDS for m in messages))
            self.assertTrue(all("⟦" not in m.text and "⟧" not in m.text for m in messages))
            self.assertEqual(len({m.line for m in messages}), len(messages))
        self.assertGreater(len(overload.sensitive_values(FIXTURES)), 50)

    def test_responses_must_name_the_message_that_was_sent(self):
        self.assertEqual(overload.classify(False, 7, 200, "text/plain", b"OK:7"), "ok")
        self.assertEqual(overload.classify(False, 7, 200, "text/plain", b"OK:8"), "invalid_200")
        self.assertEqual(overload.classify(True, 7, 200, "text/event-stream", b"data: O\n\ndata: K:7\n\n"), "ok")
        self.assertEqual(overload.classify(True, 7, 200, "text/event-stream", b"data: O\r\n\r\ndata: K:7\r\n\r\n"), "ok")
        self.assertEqual(overload.classify(True, 7, 200, "text/event-stream", b"data: O\n\n"), "invalid_200")
        self.assertEqual(overload.classify(False, 7, 503, "text/plain", b""), "refused")
        self.assertEqual(overload.classify(False, 7, 503, "text/plain", b"x"), "invalid_503")
        self.assertEqual(overload.classify(False, 7, 422, "text/plain", b""), "invalid_422")

    def test_percentiles_use_nearest_rank(self):
        values = list(range(1, 101))
        self.assertEqual(overload.percentile(values, .95), 95)
        self.assertEqual(overload.percentile([3, 1, 2], .5), 2)
        self.assertIsNone(overload.percentile([], .95))

    def test_scrape_sums_models_and_separates_outcomes(self):
        service = FakeService("pt")
        try:
            service.counts.update(success=5, queue_full=2, timeout=1)
            service.dispatches = 5
            snapshot = overload.scrape(service.port)
            self.assertEqual((snapshot.success, snapshot.queue_full, snapshot.timeout, snapshot.dispatches),
                             (5, 2, 1, 5))
            self.assertEqual(snapshot.attempts, 8)
            with self.assertRaises(RuntimeError):
                overload.scrape(service.port, forbidden=[b"incognito_onnx_active"])
        finally:
            service.close()


class ExperimentTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.temporary = tempfile.TemporaryDirectory()
        cls.root = Path(cls.temporary.name)
        cls.experiment, cls.passed = run_experiment(cls.root / "run-1-default")

    @classmethod
    def tearDownClass(cls):
        cls.temporary.cleanup()

    def test_refusals_reconcile_with_server_counters_and_the_model(self):
        failed = [c for c in self.experiment.checks if not c["passed"]]
        self.assertEqual(failed, [])
        self.assertTrue(self.passed)
        totals = json.loads((self.root / "run-1-default/checks.json").read_text())["totals"]
        for language in overload.LANGUAGES:
            t = totals[language]
            self.assertEqual(t["offered"], 13)
            self.assertGreater(t["refused"], 0)
            self.assertEqual(t["refused"], t["queue_full"] + t["timeout"])
            self.assertEqual(t["completed"], t["dispatches"])
            self.assertEqual(t["offered"], t["completed"] + t["refused"])
            self.assertEqual(t["probe_requests"], 2 * len(self.experiment.messages[language]))

    def test_windows_hold_every_offered_request_once(self):
        with open(self.root / "run-1-default/windows.csv", encoding="utf-8") as stream:
            rows = list(csv.DictReader(stream))
        self.assertEqual(list(rows[0]), overload.WINDOW_HEADER)
        self.assertEqual(len(rows), 6)
        for language in overload.LANGUAGES:
            mine = [r for r in rows if r["language"] == language]
            self.assertEqual([int(r["offered"]) for r in mine], [5, 5, 3])
            self.assertEqual(sum(int(r["completed"]) + int(r["refused"]) for r in mine), 13)
            self.assertTrue(all(int(r["other_failures"]) == 0 for r in mine))
            self.assertEqual({r["throttled_periods"] for r in mine}, {""})

    def test_published_files_contain_no_message_text(self):
        forbidden = overload.sensitive_values(FIXTURES)
        texts = [m.text.encode() for language in overload.LANGUAGES for m in self.experiment.messages[language]]
        for path in (self.root / "run-1-default").iterdir():
            data = gzip.open(path).read() if path.suffix == ".gz" else path.read_bytes()
            self.assertFalse(any(value in data for value in forbidden), path.name)
            self.assertFalse(any(text[:40] in data for text in texts), path.name)

    def test_requests_file_has_one_row_per_arrival(self):
        with gzip.open(self.root / "run-1-default/requests.csv.gz", "rt", encoding="utf-8") as stream:
            rows = list(csv.DictReader(stream))
        self.assertEqual(list(rows[0]), overload.REQUEST_HEADER)
        self.assertEqual(len(rows), 26)
        self.assertEqual({r["endpoint"] for r in rows}, {"chat", "stream"})
        self.assertTrue(all(float(r["latency_ms"]) >= float(r["response_ms"]) - 0.001 for r in rows))

    def test_a_server_that_dispatches_refused_requests_fails_the_run(self):
        with tempfile.TemporaryDirectory() as directory:
            experiment, passed = run_experiment(Path(directory) / "run", misreport=True)
        self.assertFalse(passed)
        failed = {c["name"] for c in experiment.checks if not c["passed"]}
        self.assertEqual(failed, {"pt model dispatches equal completed requests",
                                  "en model dispatches equal completed requests"})

    def test_report_pools_runs_by_setting_and_phase(self):
        # Exercise pooling with known counts, without waiting for another timed load run.
        with tempfile.TemporaryDirectory() as root:
            for name in ("run-1-default", "run-2-adjusted", "run-3-default"):
                directory = shutil.copytree(self.root / "run-1-default", Path(root) / name)
                (directory / "provenance.json").write_text(json.dumps({"phases": "2:5,1:3"}))
            text = overload_report.render(root)
        self.assertIn("### Offered, completed and successful p95 by phase", text)
        self.assertIn("### Admission counters by run", text)
        self.assertIn("### Windows of run 2 (adjusted)", text)
        counters = [line for line in text.splitlines() if re.match(r"\| [123] \| (default|adjusted) \| PT-BR", line)]
        self.assertEqual(len(counters), 3)
        self.assertTrue(all("| 13 |" in line for line in counters))
        self.assertRegex(text, r"\| 1 \| 5 \| 2 \| PT-BR \| 20 \| .*? \| 10 \|")
        self.assertRegex(text, r"\| 2 \| 3 \| 1 \| English \| 6 \| .*? \| 3 \|")


if __name__ == "__main__":
    unittest.main()
