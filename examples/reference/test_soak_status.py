import csv
from pathlib import Path
from subprocess import run
import sys
from tempfile import TemporaryDirectory
import unittest

import soak
import soak_status

WARMUP = "warmup,0.4,2,1,1,0,0,0,5,1,2,3,2,2,0,0,2,0,0,50,500"
STEADY = "steady,3,6,2,2,2,0,0,1.33,10,20,35,6,4,1,1,4,0,0,100,550"
BURST = "burst,0.1,4,0,0,4,0,0,0,,,,4,0,3,1,0,0,0,180,590"
RECOVERY = WARMUP.replace("warmup", "recovery")
SHORT = "steady,2,4,2,2,0,0,0,2,15,25,28,4,4,0,0,4,0,0,90,570"
FINAL = WARMUP.replace("warmup", "final")

PROBE = WARMUP + ",0.1,0.1,0,1,2,3,0"
REGULAR = STEADY + ",1,1,0,9,19,34,0"
DELAYED = STEADY + ",550,550,2,10,20,35,0"
REFUSED = BURST.replace("burst,0.1,", "burst,0.8,") + ",700,700,0,,,,0"


def change(row, **updates):
    fields = dict(zip(soak_status.HEADER.split(","), row.split(",")))
    fields.update(updates)
    return ",".join(map(str, fields.values()))


class SoakStatusTests(unittest.TestCase):
    def setUp(self):
        temporary = TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        self.path = Path(temporary.name) / "soak.csv"

    def write(self, *rows, tail="", header=soak_status.LEGACY_HEADER):
        text = "\n".join((header, *rows)) + "\n" + tail
        self.path.write_text(text, encoding="utf-8")

    def test_reports_driver_lag_and_successful_response_time_separately_from_the_burst(self):
        self.assertEqual(soak.HEADER, soak_status.HEADER)
        self.write(PROBE, REGULAR, REFUSED, PROBE.replace("warmup", "recovery"),
                   DELAYED, PROBE.replace("warmup", "final"), header=soak_status.HEADER)
        report = soak_status.report(self.path, 6)
        self.assertIn("worst_window_lag_p99_ms=550.00 lag_max_ms=550.00 catch_up=2", report)
        self.assertIn("catch_up_windows=1 first_catch_up_window=2", report)
        self.assertIn("worst_window_response_p95_ms=20.00 worst_window_response_p99_ms=35.00", report)
        self.assertIn("burst offered=4 chat_ok=0 stream_ok=0 overload=4 queue_full=3 timeout=1", report)

    def test_no_catch_up_and_different_percentiles_for_client_and_response_time(self):
        self.write(PROBE, REGULAR, header=soak_status.HEADER)
        report = soak_status.report(self.path, 3)
        self.assertIn("catch_up_windows=0 first_catch_up_window=none", report)
        self.assertIn("worst_window_p95_ms=20.00", report)
        self.assertIn("worst_window_response_p95_ms=19.00", report)

    def test_rejects_impossible_lag_response_percentiles_and_mixed_schemas(self):
        for updates in [dict(lag_p99_ms=-1), dict(lag_max_ms="nan"), dict(lag_max_ms="inf"),
                        dict(lag_max_ms=3001), dict(lag_max_ms=.5), dict(catch_up=-1), dict(catch_up=7),
                        dict(lag_max_ms=2), dict(catch_up=1), dict(lag_p99_ms=550, lag_max_ms=550),
                        dict(p99_ms=4001, response_p99_ms=4000),
                        dict(response_p50_ms=11), dict(response_p95_ms=8), dict(response_p99_ms="nan"),
                        dict(response_p95_ms=15),
                        dict(transport_errors=1), dict(transport_errors=-1)]:
            self.write(PROBE, change(REGULAR, **updates), header=soak_status.HEADER)
            with self.subTest(updates=updates), self.assertRaises(soak_status.InvalidRun):
                soak_status.report(self.path)
        for burst in [change(REFUSED, catch_up=1), change(REFUSED, response_p95_ms=0)]:
            self.write(PROBE, REGULAR, burst, header=soak_status.HEADER)
            with self.assertRaises(soak_status.InvalidRun):
                soak_status.report(self.path)
        for header in (soak_status.HEADER, soak_status.LEGACY_HEADER):
            self.write(PROBE, STEADY, header=header)
            with self.assertRaises(soak_status.InvalidRun):
                soak_status.report(self.path)

    def test_long_drain_does_not_change_the_scheduled_interval(self):
        # Six offers at 2/s, then one additional second draining responses.
        self.write(PROBE, change(DELAYED, seconds=4, completed_per_s=1), header=soak_status.HEADER)
        self.assertIn("catch_up=2", soak_status.report(self.path, 3))

    def test_lag_p99_can_miss_one_late_worker_in_a_hundred(self):
        row = change(REGULAR, offered=100, chat_ok=49, stream_ok=49, onnx_attempts=100,
                     onnx_success=98, dispatches=98, seconds=1, completed_per_s=98,
                     lag_max_ms=15, catch_up=1)
        self.write(PROBE, row, header=soak_status.HEADER)
        self.assertIn("catch_up=1", soak_status.report(self.path, 1))
        self.write(PROBE, change(row, catch_up=2), header=soak_status.HEADER)
        with self.assertRaises(soak_status.InvalidRun):
            soak_status.report(self.path)

    def test_counts_transport_errors_separately_from_invalid_responses_drops_and_refusals(self):
        failed = change(REGULAR, chat_ok=0, stream_ok=1, errors=2, driver_drops=1, transport_errors=1)
        self.write(PROBE, failed, header=soak_status.HEADER)
        with self.assertRaisesRegex(soak_status.InvalidRun, "errors=2 driver_drops=1 overload=2 "
                                    "queue_full=1 timeout=1 transport_errors=1 invalid_responses=1"):
            soak_status.report(self.path)

    def test_distinguishes_steady_windows_from_burst_probes_and_memory_samples(self):
        self.write(WARMUP, STEADY, BURST, RECOVERY, SHORT, FINAL)
        before = self.path.read_bytes()
        report = soak_status.report(self.path, 5)
        self.assertEqual(self.path.read_bytes(), before)
        self.assertIn("steady windows=2 elapsed_s=5.000 offered=10 chat_ok=4 stream_ok=4 overload=2 "
                      "queue_full=1 timeout=1 errors=0 driver_drops=0 completed_per_s=1.60", report)
        self.assertIn("worst_window_p95_ms=25.00 worst_window_p99_ms=35.00", report)
        self.assertIn("heap_mib=100.00/100.00/90.00 rss_mib=550.00/570.00/570.00", report)
        self.assertIn("burst offered=4 chat_ok=0 stream_ok=0 overload=4 queue_full=3 timeout=1", report)
        self.assertIn("warmup=ok recovery=ok final=ok drained_phases=6", report)

    def test_historical_measurements_match_the_reported_per_language_counts(self):
        with Path(__file__).with_name("soak-results.csv").open(encoding="utf-8") as source:
            header, *rows = csv.reader(source)
        self.assertEqual(",".join(header[1:]), soak_status.LEGACY_HEADER)
        for language, seconds, refused in [("pt", 300, 27), ("en", 120, 24)]:
            self.write(*(",".join(row[1:]) for row in rows if row[0] == language))
            report = soak_status.report(self.path, seconds)
            self.assertIn("driver_timing=unavailable", report)
            self.assertIn("offered=9000 chat_ok=4500 stream_ok=4500 overload=0", report)
            self.assertIn(f"overload={refused} queue_full={refused} timeout=0", report)

    def test_optional_rss_burst_and_single_window_without_final_probe(self):
        for phases in [(WARMUP, STEADY), (WARMUP, STEADY, BURST, RECOVERY), (WARMUP, STEADY, SHORT, FINAL)]:
            self.write(*(change(row, rss_mib="") for row in phases))
            report = soak_status.report(self.path, 3 if SHORT not in phases else 5)
            self.assertIn("rss_mib=n/a", report)
            if BURST not in phases:
                self.assertIn("burst unseen", report)

    def test_live_snapshot_waits_for_complete_rows_but_final_check_rejects_truncation(self):
        for prefix in ("", "phase,seconds", soak_status.HEADER + "\n"):
            self.path.write_text(prefix, encoding="utf-8")
            self.assertIn("waiting", soak_status.report(self.path))
            with self.assertRaises(soak_status.InvalidRun):
                soak_status.report(self.path, 3)
        self.write(WARMUP, STEADY, BURST, tail=RECOVERY[:8])
        self.assertIn("recovery=unseen", soak_status.report(self.path))
        with self.assertRaisesRegex(soak_status.InvalidRun, "Truncated"):
            soak_status.report(self.path, 3)

    def test_rejects_short_runs_missing_probes_and_impossible_phase_sequences(self):
        self.write(WARMUP, STEADY)
        with self.assertRaisesRegex(soak_status.InvalidRun, "duration"):
            soak_status.report(self.path, 4)
        for rows in [(STEADY,), (WARMUP, BURST), (WARMUP, STEADY, BURST), (WARMUP, STEADY, SHORT),
                     (WARMUP, STEADY, STEADY, FINAL, STEADY), (WARMUP, STEADY, RECOVERY),
                     (WARMUP, SHORT, STEADY, FINAL), (WARMUP, STEADY, SHORT, BURST, RECOVERY, FINAL),
                     (WARMUP, STEADY, BURST, RECOVERY, STEADY, BURST, RECOVERY, STEADY, FINAL)]:
            self.write(*rows)
            with self.assertRaises(soak_status.InvalidRun):
                soak_status.report(self.path, 3)

    def test_rejects_inconsistent_counters_latency_samples_and_undrained_queues(self):
        for updates in [dict(offered=5), dict(chat_ok=4, stream_ok=0), dict(onnx_attempts=5),
                        dict(onnx_success=3), dict(dispatches=6), dict(queue_full=0),
                        dict(active_after=1), dict(pending_after=1), dict(timeout=-1),
                        dict(completed_per_s=2), dict(heap_mib="inf"), dict(rss_mib=""),
                        dict(p95_ms=5), dict(p99_ms="nan"), dict(seconds=-1)]:
            self.write(WARMUP, change(STEADY, **updates))
            with self.subTest(updates=updates), self.assertRaises(soak_status.InvalidRun):
                soak_status.report(self.path)

    def test_errors_and_driver_drops_are_distinct_from_overload(self):
        self.write(WARMUP, change(STEADY, chat_ok=1, stream_ok=1, errors=1, driver_drops=1))
        with self.assertRaisesRegex(soak_status.InvalidRun, "errors=1 driver_drops=1 overload=2"):
            soak_status.report(self.path)

    def test_cli_never_echoes_unknown_phases_or_invalid_input(self):
        for field in ["phase", "chat_ok", "p99_ms", "lag_max_ms", "catch_up", "transport_errors"]:
            self.write(PROBE, change(REGULAR, **{field: "private@example.org"}), header=soak_status.HEADER)
            result = run([sys.executable, soak_status.__file__, self.path], capture_output=True, text=True)
            self.assertNotEqual(result.returncode, 0)
            self.assertNotIn("private@example.org", result.stdout + result.stderr)
