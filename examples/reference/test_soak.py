from concurrent.futures import Future
from contextlib import redirect_stdout
import csv
from io import StringIO
from types import SimpleNamespace
import unittest
from unittest.mock import patch

import soak


class Clock:
    """Run workers inline, optionally stalling the first one before it starts."""

    def __init__(self, stall=0):
        self.now = 0
        self.stall = stall

    def monotonic(self):
        return self.now

    def sleep(self, delay):
        self.now += delay

    def submit(self, function, *args):
        self.sleep(self.stall)
        self.stall = 0
        task = Future()
        task.set_result(function(*args))
        return task


class SoakTests(unittest.TestCase):
    def measure(self, stall=0, rate=8, reject=False, start=0):
        clock = Clock(stall)
        clock.now = start

        def exchange(port, path, body):
            clock.sleep(.005)
            if reject and path == "/chat":
                return 503, "text/plain", b""
            if path == "/stream":
                return 200, "text/event-stream", b"data: O\n\ndata: K\n\n"
            return 200, "text/plain", b"OK"

        with patch.object(soak, "time", clock), patch.object(soak, "exchange", exchange):
            options = SimpleNamespace(workers=1, port=8080)
            _, results = soak.measure(clock, options, "steady" if rate else "burst", 4, rate)
            return results

    def test_regular_arrivals_have_the_same_scheduled_and_worker_latency(self):
        results = self.measure()
        self.assertEqual([r.outcome for r in results], ["chat", "stream", "chat", "stream"])
        self.assertEqual(soak.percentiles(r.elapsed_ms for r in results), [5, 5, 5])
        self.assertEqual(soak.timing(results), (0, 0, 0, 5, 5, 5, 0))

    def test_stall_preserves_the_schedule_and_counts_late_rejections(self):
        results = self.measure(stall=.250, reject=True)
        self.assertEqual([r.outcome for r in results], ["overload", "stream", "overload", "stream"])
        self.assertEqual([round(r.lag_ms) for r in results], [250, 130, 10, 0])
        self.assertEqual(soak.percentiles(r.elapsed_ms for r in results if r.outcome == "stream"), [5, 135, 135])
        self.assertEqual(soak.timing(results), (250, 250, 2, 5, 5, 5, 0))

    def test_one_full_interval_counts_even_when_the_p99_misses_the_maximum(self):
        results = self.measure(stall=.125)
        results.extend([results[-1]] * 96)
        self.assertEqual(soak.timing(results), (5, 125, 1, 5, 5, 5, 0))

    def test_catch_up_uses_the_next_scheduled_start_before_rounding_lag(self):
        for shift, expected in [(-.000001, 0), (0, 1), (.000001, 1)]:
            with self.subTest(shift=shift):
                results = self.measure(stall=1 / 30 + shift, rate=30, start=10)
                self.assertEqual(soak.timing(results)[1:3], (33.33, expected))

    def test_intentional_burst_has_no_catch_up_or_success_latency_for_rejections(self):
        results = self.measure(stall=.250, rate=0, reject=True)
        self.assertEqual(soak.timing(results), (265, 265, 0, "", "", "", 0))

    def test_transport_error_and_missing_worker_are_counted_before_abort(self):
        options = SimpleNamespace(port=8080, pid=None, workers=1)
        snapshot = dict.fromkeys(("attempts", "success", "queue_full", "timeout", "dispatches",
                                  "active", "pending", "heap_mib"), 0)
        output = StringIO()
        clock = Clock(.250)
        with patch.object(soak, "time", clock), patch.object(soak, "exchange", side_effect=OSError), \
                patch.object(soak, "snapshot", return_value=snapshot), patch.object(soak, "BoundedSemaphore") as slots, \
                patch.object(soak, "ThreadPoolExecutor") as executor, redirect_stdout(output):
            executor.return_value.__enter__.return_value = clock
            slots.return_value.acquire.side_effect = [True, False]
            with self.assertRaisesRegex(SystemExit, "transport_error"):
                soak.run(options)
        row, = csv.DictReader(StringIO(output.getvalue()))
        self.assertEqual([row[k] for k in ("offered", "errors", "transport_errors", "driver_drops", "overload")],
                         ["2", "1", "1", "1", "0"])
        self.assertEqual((row["lag_max_ms"], row["catch_up"], row["response_p95_ms"]), ("250.0", "1", ""))
        self.assertNotIn("@example.org", output.getvalue())
