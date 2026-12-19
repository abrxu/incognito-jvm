"""Run the packaged loopback HTTP service and bilingual conversation test together."""

import argparse
import hashlib
import http.client
import json
import os
from pathlib import Path
import shutil
import signal
import socket
import subprocess
import sys
import time


HERE = Path(__file__).resolve().parent
JAR = HERE / "target/incognito-reference-0.1.0-SNAPSHOT.jar"
CLASSES = HERE / "target/test-classes"
FIXTURES = CLASSES / "mixed"
HOST = "127.0.0.1"


def options(argv=None):
    home = os.getenv("JAVA_HOME")
    java = str(Path(home) / "bin/java") if home else "java"
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("models", type=Path, help="Parent of verified pii-br and pii-en directories")
    parser.add_argument("output", type=Path, help="New directory for this run, with an existing parent")
    parser.add_argument("--seconds", type=int, default=3600, help="Timed seconds per driver (default 3600, smoke 8)")
    parser.add_argument("--port", type=int, default=0, help="Loopback port (default auto)")
    parser.add_argument("--http-java", default=java, help="Service Java executable (default JAVA_HOME/bin/java or java)")
    parser.add_argument("--mixed-java", default=java, help="Mixed Java executable (default JAVA_HOME/bin/java or java)")
    parser.add_argument("--http-cpus", help="Linux taskset CPU list for service and HTTP driver")
    parser.add_argument("--mixed-cpus", help="Linux taskset CPU list for mixed JVM")
    parser.add_argument("--mixed-nice", type=int, help="Increase mixed JVM niceness by 0 to 19")
    args = parser.parse_args(argv)
    if not 0 < args.seconds <= 2147483647 or not 0 <= args.port <= 65535:
        parser.error("Use positive Java integer seconds and a port from 0 to 65535")
    if args.mixed_nice is not None and not 0 <= args.mixed_nice <= 19:
        parser.error("--mixed-nice must be between 0 and 19")
    if args.output.exists() or args.output.is_symlink() or not args.output.parent.is_dir():
        parser.error("Choose an unused output path with an existing parent")
    args.models = args.models.resolve()
    return args


def prepare(args):
    for path in (HERE / "soak.py", HERE / "soak_status.py", HERE / "mixed_status.py",
                 JAR, CLASSES / "example/reference/MixedLoad.class",
                 FIXTURES / "quiet.xml", FIXTURES / "pt.txt", FIXTURES / "en.txt",
                 args.models / "pii-br/model_int8.onnx", args.models / "pii-br/vocab.txt",
                 args.models / "pii-en/model_quantized.onnx", args.models / "pii-en/vocab.txt"):
        if not path.is_file() or not os.access(path, os.R_OK) or not path.stat().st_size:
            raise RuntimeError(f"Missing, empty or unreadable input: {path}")
    for name in ("http_java", "mixed_java"):
        path = shutil.which(getattr(args, name))
        if not path:
            raise RuntimeError(f"Executable required: {getattr(args, name)}")
        setattr(args, name, Path(path).absolute())
    if not shutil.which("ps"):
        raise RuntimeError("RSS sampling requires ps")
    if args.mixed_nice is not None and not shutil.which("nice"):
        raise RuntimeError("--mixed-nice requires nice")
    for cpus in (args.http_cpus, args.mixed_cpus):
        if cpus is not None:
            if not shutil.which("taskset") or subprocess.call(["taskset", "-c", cpus, sys.executable, "-c", "pass"]):
                raise RuntimeError("CPU lists require taskset and available CPUs")
    with socket.socket() as probe:
        probe.bind((HOST, args.port))
        args.port = probe.getsockname()[1]


def healthy(port):
    conn = http.client.HTTPConnection(HOST, port, timeout=1)
    try:
        conn.request("GET", "/actuator/health")
        response = conn.getresponse()
        return response.status == 200 and json.loads(response.read(65536)).get("status") == "UP"
    except (OSError, http.client.HTTPException, ValueError, AttributeError):
        return False
    finally:
        conn.close()


def stop(processes):
    for child in processes:
        if child.poll() is None:
            child.terminate()
    deadline = time.monotonic() + 10
    for child in processes:
        try:
            child.wait(timeout=max(0, deadline - time.monotonic()))
        except subprocess.TimeoutExpired:
            child.kill()
            child.wait()


def run(args):
    out = args.output
    children = {}
    interrupted = 0

    def interrupt(number, frame):
        nonlocal interrupted
        interrupted = number

    def save(name, value):
        with (out / name).open("x") as file:
            print(value, file=file)

    def timestamp():
        return time.strftime("%a %b %d %H:%M:%S UTC %Y", time.gmtime())

    def start(name, command, log):
        if interrupted:
            raise InterruptedError("Run interrupted")
        launch = dict(cwd=out, stdin=subprocess.DEVNULL, start_new_session=True)
        with (out / log).open("x") as errors:
            if name == "app":
                children[name] = subprocess.Popen(command, stdout=errors, stderr=subprocess.STDOUT, **launch)
            else:
                save(name + ".start", timestamp())
                with (out / (name + ".csv")).open("x") as data:
                    children[name] = subprocess.Popen(command, stdout=data, stderr=errors, **launch)

    def check_service():
        if interrupted:
            raise InterruptedError("Run interrupted")
        if children["app"].poll() is not None:
            raise RuntimeError("HTTP service exited unexpectedly. Check app.log")

    # Record signals without raising in the middle of a child launch.
    for number in (signal.SIGINT, signal.SIGTERM, signal.SIGHUP):
        signal.signal(number, interrupt)
    out.mkdir(mode=0o700)
    digest = hashlib.sha256()
    with JAR.open("rb") as file:
        for block in iter(lambda: file.read(1024 * 1024), b""):
            digest.update(block)
    save("artifact.sha256", digest.hexdigest() + "  " + JAR.name)
    http = ["taskset", "-c", args.http_cpus] if args.http_cpus else []
    mixed = ["taskset", "-c", args.mixed_cpus] if args.mixed_cpus else []
    if args.mixed_nice is not None:
        mixed.extend(["nice", "-n", str(args.mixed_nice)])
    common = ["-XX:ActiveProcessorCount=2", "-XX:+ExitOnOutOfMemoryError"]
    finished = {}
    try:
        start("app", [*http, args.http_java, "-Xms256m", "-Xmx256m", "-XX:+AlwaysPreTouch", *common,
                      "-jar", JAR, f"--server.address={HOST}", f"--server.port={args.port}",
                      f"--management.server.port={args.port}", "--spring.incognito.onnx.model=pii-br",
                      f"--spring.incognito.onnx.directory={args.models / 'pii-br'}"], "app.log")
        deadline = time.monotonic() + 90
        while True:
            check_service()
            if healthy(args.port):
                break
            if time.monotonic() >= deadline:
                raise RuntimeError("HTTP service failed to become healthy in 90 seconds. Check app.log")
            time.sleep(.25)
        check_service()
        print(f"Service ready on {HOST}:{args.port}. Writing results to {out}", flush=True)
        seconds = str(args.seconds)
        deadline = time.monotonic() + args.seconds + max(180, args.seconds / 4)
        start("http", [*http, sys.executable, HERE / "soak.py", "--port", str(args.port),
                       "--pid", str(children["app"].pid), "--seconds", seconds, "--window", "30",
                       "--rate", "30", "--burst", "32"], "http.err")
        start("mixed", [*mixed, args.mixed_java, "-Xms160m", "-Xmx192m", *common,
                        f"-Dlogback.configurationFile={FIXTURES / 'quiet.xml'}",
                        f"-Dloader.path={CLASSES}/", "-Dloader.main=example.reference.MixedLoad",
                        "-cp", JAR, "org.springframework.boot.loader.launch.PropertiesLauncher",
                        args.models, FIXTURES, seconds], "mixed.log")
        while len(finished) < 2:
            check_service()
            for name in ("http", "mixed"):
                rc = children[name].poll()
                if rc is not None:
                    finished.setdefault(name, timestamp())
                    if rc:
                        raise RuntimeError(f"{name} driver failed. Check the logs in {out}")
            if len(finished) < 2:
                if time.monotonic() >= deadline:
                    raise RuntimeError("Driver deadline exceeded")
                time.sleep(.25)
    finally:
        stop(children.values())
        for name in ("http", "mixed"):
            if name in children:
                rc = children[name].returncode
                save(name + ".rc", rc if rc >= 0 else 128 - rc)
                save(name + ".finish", finished.get(name, timestamp()))
    if interrupted:
        raise InterruptedError("Run interrupted")
    failed = []
    for name, monitor in (("http", "soak_status.py"), ("mixed", "mixed_status.py")):
        if subprocess.call([sys.executable, HERE / monitor, out / (name + ".csv"), "--complete", seconds]):
            failed.append(name)
    if failed:
        raise RuntimeError("Final checks failed for " + ", ".join(failed))
    if interrupted:
        raise InterruptedError("Run interrupted")


if __name__ == "__main__":
    try:
        config = options()
        prepare(config)
        run(config)
    except (OSError, RuntimeError) as error:
        sys.exit(str(error))
