"""Release regressions. No credentials or uploads, including for the tag tests."""
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import unittest
from unittest.mock import patch
from urllib.error import HTTPError

import release


class VersionTests(unittest.TestCase):
    def test_public_versions_only(self):
        for tag in ("v1.0.0", "01.0.0", "1.0", "1.0.0-rc1", "0.1.0-SNAPSHOT", "1.0.0+build"):
            self.assertIsNone(release.VERSION.fullmatch(tag))

    def test_highest_impact(self):
        for new, expected in (("0.1.0", "unchanged"), ("0.1.1", "patch"),
                              ("0.2.0", "minor"), ("1.0.0", "major")):
            self.assertEqual(release.bump("0.1.0", new), expected)
        with self.assertRaises(SystemExit):
            release.bump("0.2.0", "0.1.9")

    def test_registry_selects_latest_stable_numerically(self):
        xml = b"""<metadata><versioning><versions>
          <version>1.10.0</version><version>1.9.0</version><version>2.0.0-rc1</version>
        </versions></versioning></metadata>"""
        with patch.object(release, "download", return_value=xml):
            self.assertEqual(release.published_version("1.10.1"), "1.10.0")

    def test_only_first_release_can_have_no_published_parent(self):
        with patch.object(release, "download", side_effect=HTTPError("", 404, "", {}, None)):
            self.assertIsNone(release.published_version("0.1.0"))
            with self.assertRaises(HTTPError):
                release.published_version("0.1.1")
        with patch.object(release, "download", side_effect=HTTPError("", 503, "", {}, None)):
            with self.assertRaises(HTTPError):
                release.published_version("0.1.0")

    def test_tag_must_match_pom(self):
        with self.assertRaisesRegex(SystemExit, "Expected tag"):
            release.check_tag("v0.2.0", "0.1.0")


class PortalTests(unittest.TestCase):
    def run_upload(self, states, event="push"):
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder)
            bundle = root / "target/central-publishing/central-bundle.zip"
            bundle.parent.mkdir(parents=True)
            bundle.write_bytes(b"fixture")
            (root / "states").write_text(states)
            fake = root / "curl"
            fake.write_text(r"""#!/usr/bin/env bash
set -eu
read -r auth
[[ "$auth" == "Authorization: Bearer dTpw" ]]
id=00000000-0000-0000-0000-000000000001
case "${!#}" in
  */upload?publishingType=AUTOMATIC\&name=incognito-jvm-v0.1.0)
    echo upload >>log
    echo "$id" ;;
  */status?id="$id")
    state=$(head -1 states)
    sed '1d' states >remaining && mv remaining states
    printf '{"deploymentId":"%s","deploymentState":"%s"}' "$id" "$state" ;;
  *) exit 1 ;;
esac
""")
            fake.chmod(0o700)
            (root / "sleep").symlink_to(shutil.which("true"))
            result = subprocess.run(["bash", release.ROOT / "scripts/publish-central.sh"], cwd=root,
                                    capture_output=True, text=True, env={
                                        "PATH": f"{folder}:{os.environ['PATH']}",
                                        "GITHUB_EVENT_NAME": event, "GITHUB_REF": "refs/tags/v0.1.0",
                                        "GITHUB_REPOSITORY": "abrxu/incognito-jvm",
                                        "CENTRAL_USERNAME": "u", "CENTRAL_PASSWORD": "p"})
            log = root / "log"
            self.assertEqual(log.read_text() if log.exists() else "", "upload\n" if event == "push" else "")
            return result

    def test_waits_past_validation_until_published(self):
        result = self.run_upload("VALIDATING\nVALIDATED\nPUBLISHING\nPUBLISHED\n")
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn("PUBLISHED", result.stdout)

    def test_failed_deployment_stops_without_upload_retry(self):
        self.assertNotEqual(self.run_upload("FAILED\n").returncode, 0)

    def test_manual_run_cannot_upload(self):
        self.assertNotEqual(self.run_upload("PUBLISHED\n", event="workflow_dispatch").returncode, 0)
