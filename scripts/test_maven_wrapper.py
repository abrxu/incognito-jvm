import hashlib
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import unittest
import zipfile


class MavenWrapperTests(unittest.TestCase):
    def setUp(self):
        workspace = tempfile.TemporaryDirectory()
        self.addCleanup(workspace.cleanup)
        self.root = Path(workspace.name)
        self.wrapper = self.root / "mvnw"
        shutil.copy(Path(__file__).resolve().parents[1] / "mvnw", self.wrapper)
        self.archive = self.root / "maven-bin.zip"
        with zipfile.ZipFile(self.archive, "w") as bundle:
            executable = zipfile.ZipInfo("maven/bin/mvn")
            executable.external_attr = 0o100755 << 16
            bundle.writestr(executable, "#!/bin/sh\necho verified-fixture\n")
        self.digest = hashlib.sha256(self.archive.read_bytes()).hexdigest()
        properties = self.root / ".mvn/wrapper/maven-wrapper.properties"
        properties.parent.mkdir(parents=True)
        properties.write_text(
            f"distributionUrl={self.root.as_uri()}/missing/maven-bin.zip\n"
            f"distributionFallbackUrl={self.archive.as_uri()}\n"
            f"distributionSha256Sum={self.digest}\n"
        )
        self.home = self.root / "home"

    def invoke(self, *args):
        return subprocess.run([self.wrapper, *args], cwd=self.root, text=True,
                              capture_output=True, timeout=15,
                              env={**os.environ, "MAVEN_USER_HOME": str(self.home)})

    def test_fallback_and_offline_restore_from_archive(self):
        self.assertNotEqual(self.invoke("--offline").returncode, 0)
        initial = self.invoke()
        self.assertEqual(initial.returncode, 0, initial.stderr)
        self.archive.unlink()
        shutil.rmtree(self.home / "wrapper/dists")
        restored = self.invoke("-o")
        self.assertEqual(restored.returncode, 0, restored.stderr)
        self.assertIn("verified-fixture", restored.stdout)

    def test_invalid_download_cannot_populate_cache(self):
        self.archive.write_bytes(b"invalid")
        self.assertNotEqual(self.invoke().returncode, 0)
        self.assertFalse((self.home / "wrapper/archives").exists())

    def test_restored_archive_is_verified_before_execution(self):
        self.assertEqual(self.invoke().returncode, 0)
        shutil.rmtree(self.home / "wrapper/dists")
        cached = self.home / "wrapper/archives" / self.digest / self.archive.name
        cached.write_bytes(self.archive.read_bytes() + b"changed")
        result = self.invoke()
        self.assertNotEqual(result.returncode, 0)
        self.assertNotIn("verified-fixture", result.stdout)
