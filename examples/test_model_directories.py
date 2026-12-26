"""Check model arguments without building examples or fetching weights."""
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import unittest


class ModelDirectories(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name).resolve()
        self.examples = self.root / 'examples'
        self.examples.mkdir()
        self.models = self.root / 'model cache'
        for script in ('verify-quarkus.sh', 'verify-models.sh'):
            shutil.copy(Path(__file__).with_name(script), self.examples)
        # Skip JAR staging and report checks. Print each Maven argument on its own line.
        (self.examples / 'verify.sh').touch()
        for command, body in [('mvnw', 'printf "%s\\n" "$@"'), ('python3', 'exit 0')]:
            stub = self.root / command
            stub.write_text('#!/bin/sh\n' + body + '\n')
            stub.chmod(0o755)

    def verify(self, script, *args, status=0):
        result = subprocess.run(['sh', script, *args], cwd=self.examples,
                                env=dict(os.environ, PATH=f"{self.root}:{os.environ['PATH']}"),
                                capture_output=True, text=True)
        self.assertEqual(result.returncode, status, result.stderr)
        return result

    def test_without_models(self):
        args = self.verify('verify-quarkus.sh').stdout
        self.assertIn('examples/quarkus-extension/pom.xml', args)
        self.assertNotIn('quarkus-onnx', args)
        self.verify('verify-models.sh', status=2)

    def test_only_upstream_packaging_skips_tests_in_ci(self):
        args = self.verify('verify-quarkus.sh', '--skip-upstream-tests').stdout.splitlines()
        self.assertEqual(args.count('-Dmaven.test.skip=true'), 1)
        self.assertLess(args.index('-Dmaven.test.skip=true'), args.index('install'))
        self.assertIn('quarkus/pom.xml', args)
        self.assertIn('examples/quarkus/pom.xml', args)
        self.assertIn('examples/quarkus-extension/pom.xml', args)
        self.assertNotIn('-Dmaven.test.skip=true', self.verify('verify-quarkus.sh').stdout)

    def test_missing_directories_stop_before_maven(self):
        for existing in ('pii-br', 'pii-distilbert-en'):
            path = self.models / existing
            path.mkdir(parents=True)
            result = self.verify('verify-quarkus.sh', self.models, status=2)
            self.assertEqual(result.stdout, '')
            self.assertIn(str(self.models), result.stderr)
            self.assertIn('./setup-models', result.stderr)
            self.assertIn('pii-distilbert-en' if existing == 'pii-br' else 'pii-br', result.stderr)
            path.rmdir()

    def check_setup(self, english):
        args = self.verify('verify-models.sh', self.models.name).stdout.splitlines()
        self.assertIn(f'-Dincognito.setup.directory={self.models}/pii-br', args)
        self.assertIn(f'-Dincognito.setup.directory={self.models}/{english}', args)
        self.assertEqual(args.count(f'-Dincognito.en.directory={self.models}/{english}'), 2)

    def test_fresh_root(self):
        self.check_setup('pii-en')
        args = self.verify('verify-models.sh', self.models.name).stdout.splitlines()
        self.assertIn('-DexcludedGroups=spanish-model', args)

    def test_optional_spanish_model_is_exercised_only_when_provisioned(self):
        (self.models / 'ner-es').mkdir(parents=True)
        args = self.verify('verify-models.sh', self.models.name).stdout.splitlines()
        self.assertNotIn('-DexcludedGroups=spanish-model', args)
        self.assertIn(f'-Dincognito.es.directory={self.models}/ner-es', args)

    def test_cache_and_legacy_precedence(self):
        (self.models / 'pii-br').mkdir(parents=True)
        for english in ('pii-distilbert-en', 'pii-en'):
            (self.models / english).mkdir()
            with self.subTest(script='verify-quarkus', english=english):
                args = self.verify('verify-quarkus.sh', '../model cache').stdout.splitlines()
                self.assertIn(f'-Dquarkus.incognito.onnx.directory={self.models}/pii-br', args)
                self.assertIn(f'-Dquarkus.incognito.onnx.directory={self.models}/{english}', args)
                self.assertIn('-Dquarkus.incognito.onnx.model=pii-distilbert-en', args)
            with self.subTest(script='verify-models', english=english):
                self.check_setup(english)
