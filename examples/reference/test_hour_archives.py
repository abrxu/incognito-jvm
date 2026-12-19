"""Keep the published hour-long workloads verifiable without starting a service."""

from collections import Counter
from datetime import datetime
import json
from pathlib import Path
import unittest

import mixed_status
import soak_status

# Each expected rejection identifies the fixture language, line and message size.
EXPECTED_DENIALS = {
    "boot3": {("pt", 18): "long"},
    "boot3-fixed": {},
    "boot4": {},
}


class HourArchiveTests(unittest.TestCase):
    def test_steady_load_recovery_and_review_denials(self):
        for name, denied in EXPECTED_DENIALS.items():
            with self.subTest(archive=name):
                archive = Path(__file__).with_name("runs") / name
                self.check_archive(archive, denied)
                self.check_provenance(archive)

    def check_archive(self, archive, denied):
        http = archive / "http.csv"
        mixed = archive / "mixed.csv"
        log = archive / "mixed-stderr.txt"
        report = soak_status.report(http, 3600)
        steady = [w for w in soak_status.windows(http, final=True) if w.phase == "steady"]
        self.assertEqual(len(steady), 120)
        for window in steady:
            self.assertEqual(window.counts[0], 900)
            self.assertGreaterEqual(window.seconds, 30)
        self.assertIn("burst offered=32 ", report)
        self.assertIn("warmup=ok recovery=ok final=ok", report)
        mixed_status.report(mixed, 3600, log)
        warmup = []
        for language in ("pt", "en"):
            for line in range(1, 22):
                outcome = "review_denied" if (language, line) in denied else "accepted"
                warmup.append(f"warmup {language} line={line} outcome={outcome}")
        self.assertCountEqual(log.read_text(encoding="utf-8").splitlines()[:-1], warmup)
        per_cycle = Counter((lang, size) for (lang, _), size in denied.items())
        for language, windows in mixed_status.windows(mixed, final=True).items():
            self.assertEqual(len(windows), 60)
            for minute, window in enumerate(windows, 1):
                self.assertGreaterEqual(window.elapsed, minute * 60)
                cycles = window.counts[0] // 21
                expected = tuple(cycles * per_cycle[language, size] for size in mixed_status.SIZES)
                self.assertEqual(window.denied_by_size, expected, (language, minute))

    def check_provenance(self, archive):
        record = json.loads((archive / "provenance.json").read_text(encoding="utf-8"))
        report = (archive / "README.md").read_text(encoding="utf-8")
        self.assertRegex(record["revision"], r"^[0-9a-f]{40}$")
        self.assertRegex(record["jar_sha256"], r"^[0-9a-f]{64}$")
        self.assertIn(f"/tree/{record['revision']}/examples/reference", report)
        self.assertIn(f"Application JAR SHA-256 `{record['jar_sha256']}`", report)
        for driver, labels in (("http", ("HTTP steady",)), ("mixed", ("English", "Brazilian Portuguese"))):
            entry = record[driver]
            self.assertEqual(entry["exit_code"], 0)
            start = datetime.fromisoformat(entry["start_utc"])
            finish = datetime.fromisoformat(entry["finish_utc"])
            self.assertGreaterEqual((finish - start).total_seconds(), 3600)
            for label in labels:
                self.assertIn(f"| {label} | {start} |", report)
