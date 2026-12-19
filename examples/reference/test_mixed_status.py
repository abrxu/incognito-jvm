from pathlib import Path
from subprocess import run
import sys
from tempfile import TemporaryDirectory
import unittest

import mixed_status


def sample(lang, elapsed, interval, rss):
    return [f"{lang},{elapsed},{interval},{size},{counts},1.0,{p95},99,120,{rss},24,15,80.0\n"
            for size, counts, p95 in [("short", "10,4,5,1", 2), ("medium", "7,3,3,1", 6),
                                      ("long", "4,1,2,1", 10)]]


class MixedStatusTests(unittest.TestCase):
    def setUp(self):
        temporary = TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        self.csv = Path(temporary.name) / "mixed.csv"
        self.log = self.csv.with_suffix(".log")
        self.log.write_text(mixed_status.DRAINED + "\n", encoding="utf-8")
        self.pt = sample("pt", 60.1, 60.1, 800)
        self.en = sample("en", 60.2, 60.2, -1)
        self.rows = "".join(a + b for a, b in zip(self.pt, self.en))

    def write(self, rows):
        self.csv.write_text(mixed_status.HEADER + "\n" + rows, encoding="utf-8")

    def test_interleaved_windows_do_not_triple_count_time_or_memory(self):
        self.write(self.rows + "".join(sample("en", 120.1, 59.901, 787))
                   + "".join(sample("pt", 120.0, 59.9, 780)))
        result = mixed_status.report(self.csv, 120)
        self.assertIn("pt windows=2 elapsed_s=120.000 attempts=42 chat_ok=16 stream_ok=20 review_denied=6 "
                      "attempts_per_s=0.35 last_p95_ms=2.000/6.000/10.000", result)
        self.assertIn("en windows=2 elapsed_s=120.100 attempts=42", result)
        self.assertIn("JVM max_sampled_heap_mib=120.00 max_sampled_rss_mib=800.00", result)

    def test_live_snapshot_ignores_unfinished_window_and_truncated_line(self):
        self.write("".join(self.pt) + self.en[0] + self.en[1][:12])
        result = mixed_status.report(self.csv)
        self.assertIn("pt windows=1", result)
        self.assertIn("en waiting", result)
        with self.assertRaisesRegex(mixed_status.InvalidRun, "Truncated"):
            mixed_status.report(self.csv, 60)

    def test_completion_checks_both_workers_time_and_drain(self):
        for rows in ["", "".join(self.en), self.rows + self.pt[0]]:
            self.write(rows)
            with self.assertRaises(mixed_status.InvalidRun):
                mixed_status.report(self.csv, 60)
        self.write(self.rows)
        with self.assertRaisesRegex(mixed_status.InvalidRun, "duration"):
            mixed_status.report(self.csv, 120)
        for text in ["warmup\n", mixed_status.DRAINED + "\nfailed\n", (mixed_status.DRAINED + "\n") * 2]:
            self.log.write_text(text, encoding="utf-8")
            with self.assertRaisesRegex(mixed_status.InvalidRun, "drain"):
                mixed_status.report(self.csv, 60)

    def test_rejects_corrupt_or_duplicated_windows(self):
        for rows in [self.rows.replace("10,4,5,1", "10,5,5,1"), self.rows.replace("medium", "long"),
                     self.rows.replace("1.0,2,99", "1.0,nan,99"), self.rows.replace("60.1,60.1", "60.1,1.1"),
                     self.rows.replace("10,4,5,1", "11,5,5,1"), self.rows + self.rows]:
            self.write(rows)
            with self.assertRaises(mixed_status.InvalidRun):
                mixed_status.report(self.csv, 60)

    def test_cli_never_echoes_invalid_input(self):
        self.write(self.rows.replace("10,4,5,1", "private@example.org,4,5,1"))
        result = run([sys.executable, mixed_status.__file__, self.csv], capture_output=True, text=True)
        self.assertNotEqual(result.returncode, 0)
        self.assertNotIn("private@example.org", result.stdout + result.stderr)
