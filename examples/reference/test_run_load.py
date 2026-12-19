from contextlib import redirect_stderr, redirect_stdout
from io import StringIO
from pathlib import Path
import signal
import subprocess
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import Mock, patch

import run_load


def child():
    process = Mock(pid=123, returncode=None)
    process.poll.side_effect = lambda: process.returncode
    process.terminate.side_effect = lambda: setattr(process, "returncode", -signal.SIGTERM)
    process.kill.side_effect = lambda: setattr(process, "returncode", -signal.SIGKILL)
    return process


class RunLoadTests(unittest.TestCase):
    def setUp(self):
        temporary = TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        self.out = Path(temporary.name) / "load test"
        self.args = run_load.options(["models", str(self.out), "--seconds", "8"])
        self.app, self.http, self.mixed = child(), child(), child()
        self.handlers = {}

    def simulate(self, *, healthy=True, sleep=None, checks=(0, 0)):
        self.launch = Mock(side_effect=[self.app, self.http, self.mixed])
        self.monitor = Mock(side_effect=checks)
        jar = self.out.parent / "sample.jar"
        jar.write_bytes(b"sample")
        with patch.object(run_load, "JAR", jar), patch.object(run_load, "healthy", return_value=healthy), \
                patch.object(signal, "signal", self.handlers.__setitem__), patch("time.sleep", sleep), \
                patch.object(subprocess, "Popen", self.launch), patch.object(subprocess, "call", self.monitor), \
                redirect_stdout(StringIO()):
            run_load.run(self.args)

    def test_arguments_need_no_models_or_build(self):
        with redirect_stdout(StringIO()) as usage, self.assertRaises(SystemExit) as help_exit:
            run_load.options(["--help"])
        self.assertEqual(help_exit.exception.code, 0)
        self.assertIn("--seconds", usage.getvalue())
        self.assertEqual(run_load.options(["models", str(self.out)]).seconds, 3600)
        for option, value in [("--seconds", "0"), ("--port", "65536"), ("--mixed-nice", "-1")]:
            with self.subTest(option=option), redirect_stderr(StringIO()), self.assertRaises(SystemExit):
                run_load.options(["models", str(self.out), option, value])
        self.out.mkdir()
        with redirect_stderr(StringIO()), self.assertRaises(SystemExit):
            run_load.options(["models", str(self.out)])
        with self.assertRaises(FileExistsError):
            self.simulate()
        self.launch.assert_not_called()

    def test_both_monitors_must_pass_even_with_successful_drivers(self):
        self.http.returncode = self.mixed.returncode = 0
        with self.assertRaisesRegex(RuntimeError, "checks failed for http"):
            self.simulate(checks=(1, 0))
        self.app.terminate.assert_called_once()
        self.assertIn("--server.address=127.0.0.1", self.launch.call_args_list[0].args[0])
        commands = [call.args[0] for call in self.monitor.call_args_list]
        self.assertEqual([cmd[1].name for cmd in commands], ["soak_status.py", "mixed_status.py"])
        self.assertEqual([cmd[-2:] for cmd in commands], [["--complete", "8"]] * 2)
        self.assertEqual((self.out / "http.rc").read_text(), "0\n")
        self.assertEqual((self.out / "mixed.rc").read_text(), "0\n")

    def test_optional_cpu_lists_and_nice_apply_only_to_their_workloads(self):
        self.args.http_cpus, self.args.mixed_cpus, self.args.mixed_nice = "2,3", "0,1", 12
        self.http.returncode = self.mixed.returncode = 0
        self.simulate()
        service, driver, mixed = [call.args[0] for call in self.launch.call_args_list]
        self.assertEqual(service[:3], ["taskset", "-c", "2,3"])
        self.assertEqual(driver[:3], service[:3])
        self.assertEqual(mixed[:6], ["taskset", "-c", "0,1", "nice", "-n", "12"])

    def test_driver_failure_stops_peer_and_preserves_both_exit_codes(self):
        self.mixed.returncode = 42
        with self.assertRaisesRegex(RuntimeError, "mixed driver failed"):
            self.simulate()
        self.assertEqual((self.out / "http.rc").read_text(), "143\n")
        self.assertEqual((self.out / "mixed.rc").read_text(), "42\n")
        self.monitor.assert_not_called()

    def test_signal_during_run_reaps_children_and_escalates_if_needed(self):
        self.http.wait.side_effect = [subprocess.TimeoutExpired("soak", 10), None]
        with self.assertRaises(InterruptedError):
            self.simulate(sleep=lambda _: self.handlers[signal.SIGINT](signal.SIGINT, None))
        for process in (self.app, self.http, self.mixed):
            process.terminate.assert_called_once()
            process.wait.assert_called()
        self.http.kill.assert_called_once()
        self.assertEqual((self.out / "http.rc").read_text(), "137\n")

    def test_unhealthy_service_times_out_before_drivers_start(self):
        with patch("time.monotonic", side_effect=[0, 91, 92, 93]), self.assertRaisesRegex(RuntimeError, "90 seconds"):
            self.simulate(healthy=False)
        self.launch.assert_called_once()
        self.app.terminate.assert_called_once()

    def test_smoke_deadline_includes_three_minutes_of_grace(self):
        now = [0]

        def advance(_):
            now[0] += 94

        with patch("time.monotonic", side_effect=lambda: now[0]), self.assertRaisesRegex(RuntimeError, "deadline"):
            self.simulate(sleep=advance)
        self.assertEqual(now[0], 188)
        self.http.terminate.assert_called_once()
        self.mixed.terminate.assert_called_once()


if __name__ == "__main__":
    unittest.main()
