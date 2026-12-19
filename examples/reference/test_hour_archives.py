"""Keep the published hour-long workloads verifiable without starting a service."""

from pathlib import Path
import re
import unittest

import mixed_status
import soak_status


class HourArchiveTests(unittest.TestCase):
    def test_steady_load_recovery_and_review_denials(self):
        for name in ("boot3",):
            with self.subTest(archive=name):
                self.check_archive(Path(__file__).with_name("runs") / name)

    def check_archive(self, archive):
        http = archive / "http.csv"
        mixed = archive / "mixed.csv"
        log = archive / "mixed-stderr.txt"
        steady = soak_status.report(http, 3600)
        self.assertIn("steady windows=120", steady)
        self.assertIn("offered=108000 ", steady)
        self.assertIn("burst offered=32 ", steady)
        self.assertIn("warmup=ok recovery=ok final=ok", steady)
        mixed_status.report(mixed, 3600, log)
        outcomes = {}
        for line in log.read_text(encoding="utf-8").splitlines()[:-1]:
            match = re.fullmatch(r"warmup (pt|en) line=(\d+) outcome=(accepted|review_denied)", line)
            self.assertIsNotNone(match)
            language, number, outcome = match.groups()
            key = language, int(number)
            self.assertNotIn(key, outcomes)
            outcomes[key] = outcome
        self.assertEqual(set(outcomes), {(lang, i) for lang in ("pt", "en") for i in range(1, 22)})
        for language, windows in mixed_status.windows(mixed, final=True).items():
            self.assertEqual(len(windows), 60)
            denied = sum(value == "review_denied" for (lang, _), value in outcomes.items() if lang == language)
            for window in windows:
                attempts, _, _, rejected = window.counts
                self.assertEqual(rejected, denied * (attempts // 21))
