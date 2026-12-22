import contextlib
import hashlib
import io
import subprocess
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

import run_overload as launcher

CONTAINER = "abcd" * 16


class LauncherTests(unittest.TestCase):
    def setUp(self):
        temporary = tempfile.TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        self.root = Path(temporary.name)
        self.output = self.root / "output"
        jar = self.root / "app.jar"
        jar.write_bytes(b"jar")
        self.pt = self.root / "pt"
        self.en = self.root / "en"
        for folder, weights in ((self.pt, "model_int8.onnx"), (self.en, "model_quantized.onnx")):
            folder.mkdir()
            (folder / weights).write_bytes(folder.name.encode())
            (folder / "vocab.txt").write_bytes(b"vocabulary")
        self.argv = [str(self.output), "--models", str(self.root), "--pt-model", "pt", "--en-model", "en"]
        self.commands = []
        self.responses = {"create": CONTAINER, "port": subprocess.TimeoutExpired("docker port", 120)}
        for target, value in (("run_overload.JAR", jar), ("subprocess.run", self.run_command),
                              ("platform.platform", lambda: "test platform"), ("platform.system", lambda: "Darwin")):
            mock = patch(target, value)
            mock.start()
            self.addCleanup(mock.stop)
        network = patch("socket.create_connection", side_effect=AssertionError("Unexpected network request"))
        network.start()
        self.addCleanup(network.stop)

    def run_command(self, command, **kwargs):
        self.assertGreater(kwargs["timeout"], 0)
        if command[0] == "docker":
            self.commands.append(command[1:])
            if command[1] in ("create", "rm"):
                self.assertTrue(kwargs["check"])
        response = self.responses.get(command[1], "")
        if isinstance(response, Exception):
            raise response
        return subprocess.CompletedProcess(command, 0, response + "\n", "")

    def test_port_timeout_removes_only_the_created_container(self):
        with self.assertRaises(subprocess.TimeoutExpired):
            launcher.main(self.argv)
        self.assertEqual(self.commands[-3:], [["start", CONTAINER], ["port", CONTAINER, "8081"],
                                              ["rm", "-f", CONTAINER]])

    def test_missing_or_ambiguous_creation_id_never_authorizes_cleanup(self):
        names = []
        for result in ("", CONTAINER[:12], "a-container-name", CONTAINER + "\n" + CONTAINER):
            self.responses["create"] = result
            with self.assertRaisesRegex(RuntimeError, "ID"):
                launcher.main([str(self.root / str(len(names))), *self.argv[1:]])
            create = self.commands[-1]
            self.assertEqual(create[0], "create")
            names.append(create[create.index("--name") + 1])
        self.assertEqual(len(set(names)), len(names))
        self.assertFalse(any(command[0] == "rm" for command in self.commands))

    def test_failed_create_does_not_remove_an_existing_container(self):
        self.responses["create"] = subprocess.CalledProcessError(125, "docker create", output=CONTAINER)
        with self.assertRaises(subprocess.CalledProcessError):
            launcher.main(self.argv)
        self.assertEqual([cmd[0] for cmd in self.commands], ["stats", "create"])

    def test_cleanup_failure_after_failed_start_reports_the_container(self):
        self.responses["start"] = subprocess.CalledProcessError(1, "docker start")
        self.responses["rm"] = subprocess.TimeoutExpired("docker rm", 120)
        with self.assertRaisesRegex(RuntimeError, CONTAINER):
            launcher.main(self.argv)
        self.assertEqual(self.commands[-1], ["rm", "-f", CONTAINER])

    def test_missing_weights_or_vocabulary_fail_before_docker_or_output_creation(self):
        for path in (self.pt / "model_int8.onnx", self.en / "vocab.txt"):
            with self.subTest(path=path), contextlib.redirect_stderr(io.StringIO()) as errors:
                path.unlink()
                path.mkdir()
                self.assertEqual(launcher.main(self.argv), 2)
                self.assertIn(str(path), errors.getvalue())
                self.assertEqual(self.commands, [])
                self.assertFalse(self.output.exists())
                path.rmdir()
                path.write_bytes(b"restored")

    def test_provenance_hashes_detector_files_even_with_other_models_present(self):
        for folder in (self.pt, self.en):
            (folder / "another.onnx").write_bytes(b"ignored")
        self.responses["-n"] = "Mac CPU"
        info = launcher.provenance(launcher.options(self.argv), "default", CONTAINER, {}, "start")
        self.assertEqual(info["host"]["cpu"], "Mac CPU")
        self.assertEqual(info["model_sha256"], {"pt": hashlib.sha256(b"pt").hexdigest(),
                                                "en": hashlib.sha256(b"en").hexdigest()})
        self.assertEqual(info["vocab_sha256"], {"pt": hashlib.sha256(b"vocabulary").hexdigest(),
                                                "en": hashlib.sha256(b"vocabulary").hexdigest()})

    def test_host_after_excludes_own_cpu_and_uses_the_last_mac_sample(self):
        self.responses["-n"] = "Mac CPU"
        self.responses["-l"] = "CPU usage: 99% idle\nCPU usage: 86.25% idle"
        self.responses["stats"] = f"{CONTAINER} 197.3%\n{'e' * 64} 2.10%\n{'f' * 64} 3.15%"
        info = launcher.provenance(launcher.options(self.argv), "default", CONTAINER, {}, "start")
        after = info["host_after"]
        self.assertEqual(after["other_containers"], 2)
        self.assertEqual(after["other_containers_cpu_percent"], 5.25)
        self.assertEqual(after["host_idle_percent"], 86.25)

    @patch("platform.system", return_value="Linux")
    @patch("time.sleep")
    def test_linux_cpu_uses_proc_deltas_without_counting_guest_time_twice(self, sleep, system):
        samples = iter(("cpu  100 0 50 300 5 0 0 0 40 0", "cpu 110 0 55 375 10 1 2 2 45 0"))
        files = {"cpuinfo": "processor : 0\nmodel name  : Linux CPU\n"}

        def proc(path, *args, **kwargs):
            return io.StringIO(next(samples) if path.name == "stat" else files[path.name])

        with patch.object(Path, "open", proc):
            info = launcher.provenance(launcher.options(self.argv), "default", CONTAINER, {}, "start")
        self.assertEqual(info["host"]["cpu"], "Linux CPU")
        self.assertEqual(info["host_after"]["host_idle_percent"], 75.0)

    @patch("time.monotonic")
    @patch("time.sleep")
    @patch("overload.exchange")
    def test_health_checks_share_one_deadline(self, exchange, sleep, monotonic):
        now = 0.0

        def advance(seconds):
            nonlocal now
            now += seconds

        def request(port, path, timeout):
            advance(timeout)
            raise TimeoutError

        monotonic.side_effect = lambda: now
        sleep.side_effect = advance
        exchange.side_effect = request
        self.responses["inspect"] = "true"
        with self.assertRaisesRegex(RuntimeError, "not healthy"):
            launcher.wait_healthy(CONTAINER, {"pt": 1234, "en": 1235}, seconds=0.5)
        self.assertEqual(now, 0.5)

    @patch("time.monotonic")
    @patch("overload.exchange")
    def test_does_not_start_load_after_a_late_healthy_response(self, exchange, monotonic):
        monotonic.return_value = 4.0

        def late_response(port, path, timeout):
            monotonic.return_value = 5.1
            return 200, {}, b'{"status":"UP"}'

        exchange.side_effect = late_response
        self.responses["inspect"] = "true"
        with self.assertRaisesRegex(RuntimeError, "not healthy"):
            launcher.wait_healthy(CONTAINER, {"en": 1235}, seconds=1)

    def test_rejects_non_loopback_or_ambiguous_ports_before_contacting_services(self):
        for index, result in enumerate(("0.0.0.0:1234", "", "127.0.0.1:1234\n127.0.0.1:5678", "127.0.0.1:65536")):
            self.responses["port"] = result
            with self.subTest(result=result), self.assertRaisesRegex(RuntimeError, "port"):
                launcher.main([str(self.root / str(index)), *self.argv[1:]])
            self.assertEqual(self.commands[-1], ["rm", "-f", CONTAINER])

    def test_binds_only_detector_files_from_private_cache_directories(self):
        self.responses["start"] = subprocess.CalledProcessError(1, "docker start")
        with self.assertRaises(subprocess.CalledProcessError):
            launcher.main(self.argv)
        create = next(command for command in self.commands if command[0] == "create")
        bindings = {arg for arg in create if "target=/models/" in arg}
        self.assertEqual(bindings, {
            f"type=bind,source={folder.resolve()}/{file},target=/models/{folder.name}/{file},readonly"
            for folder, weights in ((self.pt, "model_int8.onnx"), (self.en, "model_quantized.onnx"))
            for file in (weights, "vocab.txt")
        })
