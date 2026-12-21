import argparse
import datetime
import hashlib
import json
import os
import platform
import re
import subprocess
import sys
import time
from pathlib import Path

import overload

HERE = Path(__file__).resolve().parent
JAR = HERE / "target/incognito-reference-0.1.0.jar"
FIXTURES = HERE / "src/test/resources/mixed"
DEFAULT_MODELS = Path.home() / ".cache/incognito/models"
CONFIGURATIONS = {
    "default": {"intra-op-threads": 2, "max-concurrent-inferences": 1},
    "adjusted": {"intra-op-threads": 1, "max-concurrent-inferences": 2},
}
SHARED = {"max-pending-inferences": 16, "queue-timeout": "1s"}
SERVICES = (("pt", 8081, "pii-br", "/models/pii-br"), ("en", 8082, "pii-distilbert-en", "/models/pii-en"))
JAVA_FLAGS = "-Xms256m -Xmx256m -XX:+AlwaysPreTouch"
QUIET = "--logging.level.org.springframework.ai.chat.model.MessageAggregator=OFF"


def options(argv=None):
    parser = argparse.ArgumentParser(description="Compare ONNX admission settings under continuous overload")
    parser.add_argument("output", type=Path, help="New directory with an existing parent")
    parser.add_argument("--models", type=Path, default=DEFAULT_MODELS, help="Directory with verified model folders")
    parser.add_argument("--pt-model", default="pii-br")
    parser.add_argument("--en-model", default="pii-distilbert-en")
    parser.add_argument("--image", default="eclipse-temurin:25-jre")
    parser.add_argument("--cpus", type=int, default=2)
    parser.add_argument("--memory-mib", type=int, default=3072)
    parser.add_argument("--phases", default="60:2,60:4,90:6,150:8,120:2")
    parser.add_argument("--window", type=int, default=30)
    parser.add_argument("--order", default="default,adjusted,adjusted,default")
    parser.add_argument("--smoke", action="store_true", help="Run 20 seconds per setting")
    args = parser.parse_args(argv)
    if args.smoke:
        args.phases, args.window, args.order = "10:2,10:4", 10, "default,adjusted"
    order = args.order.split(",")
    if not order or any(name not in CONFIGURATIONS for name in order) or min(args.cpus, args.memory_mib) < 1:
        parser.error("Use default and adjusted in --order and positive resource limits")
    overload.check_phases(overload.parse_phases(args.phases), args.window)
    if args.output.exists() or args.output.is_symlink() or not args.output.parent.is_dir():
        parser.error("Choose an unused output path with an existing parent")
    args.order = order
    return args


def docker(*arguments, check=True, timeout=120):
    return subprocess.run(["docker", *arguments], check=check, capture_output=True, text=True, timeout=timeout)


def digest(path):
    hasher = hashlib.sha256()
    with open(path, "rb") as stream:
        for block in iter(lambda: stream.read(1 << 20), b""):
            hasher.update(block)
    return hasher.hexdigest()


def command(configuration):
    settings = {**SHARED, **CONFIGURATIONS[configuration]}
    lines = []
    for language, port, model, _ in SERVICES:
        flags = " ".join(f"--incognito.onnx.{key}={value}" for key, value in settings.items())
        lines.append(f"java {JAVA_FLAGS} -jar /app.jar --spring.profiles.active=messages --server.port={port} "
                     f"--server.address=0.0.0.0 --reference.messages.fixture=/fixtures/{language}.txt "
                     f"--incognito.onnx.directory=/models/{language} --incognito.onnx.model={model} "
                     f"--incognito.metrics.enabled=true {flags} {QUIET} &")
    return "\n".join(lines) + "\nwait -n\nexit 1\n"


def start(args, configuration, name):
    mounts = [(JAR, "/app.jar"), (FIXTURES, "/fixtures"), (args.models / args.pt_model, "/models/pt"),
              (args.models / args.en_model, "/models/en")]
    run = ["run", "-d", "--name", name, "--pull", "never", "--read-only", "--user", "65534:65534",
           "--cap-drop", "ALL", "--security-opt", "no-new-privileges", "--pids-limit", "512",
           "--cpus", str(args.cpus), "--memory", f"{args.memory_mib}m", "--memory-swap", f"{args.memory_mib}m",
           "--tmpfs", "/tmp:rw,exec,nosuid,nodev,size=64m,mode=1777"]
    for _, port, _, _ in SERVICES:
        run += ["-p", f"127.0.0.1::{port}"]
    for source, target in mounts:
        run += ["--mount", f"type=bind,source={source},target={target},readonly"]
    docker(*run, args.image, "bash", "-c", command(configuration))
    ports = {}
    for language, port, _, _ in SERVICES:
        mapping = docker("port", name, str(port)).stdout.split()[0]
        ports[language] = int(mapping.rsplit(":", 1)[1])
    return ports


def wait_healthy(name, ports, seconds=180):
    deadline = time.monotonic() + seconds
    pending = set(ports)
    while pending and time.monotonic() < deadline:
        if docker("inspect", "--format", "{{.State.Running}}", name).stdout.strip() != "true":
            raise RuntimeError("Service container stopped during startup")
        for language in sorted(pending):
            try:
                status, _, data = overload.exchange(ports[language], "/actuator/health", timeout=3)
                if status == 200 and json.loads(data).get("status") == "UP":
                    pending.discard(language)
            except (OSError, ValueError):
                pass
        time.sleep(1)
    if pending:
        raise RuntimeError(f"Services not healthy: {sorted(pending)}")


def host_idle_percent():
    try:
        output = subprocess.run(["top", "-l", "2", "-n", "0", "-s", "1"], capture_output=True, text=True,
                                timeout=30).stdout
    except (OSError, subprocess.SubprocessError):
        return None
    found = re.findall(r"([0-9.]+)% idle", output)
    return float(found[-1]) if found else None


def host_load():
    other = docker("stats", "--no-stream", "--format", "{{.CPUPerc}}", check=False, timeout=60).stdout.split()
    percent = sum(float(value.rstrip("%")) for value in other if re.fullmatch(r"[0-9.]+%", value))
    return {"load_average": [round(value, 2) for value in os.getloadavg()], "host_idle_percent": host_idle_percent(),
            "other_containers": len(other), "other_containers_cpu_percent": round(percent, 2)}


def provenance(args, configuration, name, before, started):
    def inside(*arguments):
        return docker("exec", name, *arguments, check=False).stdout.strip()

    java = docker("exec", name, "java", "-version", check=False).stderr.splitlines()
    brand = subprocess.run(["sysctl", "-n", "machdep.cpu.brand_string"], capture_output=True, text=True).stdout.strip()
    return {
        "configuration": configuration, "settings": {**SHARED, **CONFIGURATIONS[configuration]},
        "phases": args.phases, "window_s": args.window, "cpus": args.cpus, "memory_mib": args.memory_mib,
        "started_utc": started, "finished_utc": datetime.datetime.now(datetime.timezone.utc).isoformat(),
        "jar_sha256": digest(JAR), "fixtures_sha256": {n: digest(FIXTURES / f"{n}.txt") for n in overload.LANGUAGES},
        "model_sha256": {"pt": digest(next((args.models / args.pt_model).glob("*.onnx"))),
                         "en": digest(next((args.models / args.en_model).glob("*.onnx")))},
        "image": args.image, "image_id": docker("inspect", "--format", "{{.Image}}", name).stdout.strip(),
        "java": java[:2], "container_kernel": inside("uname", "-srm"),
        "cgroup_cpu_max": inside("cat", "/sys/fs/cgroup/cpu.max"),
        "cgroup_memory_max": inside("cat", "/sys/fs/cgroup/memory.max"),
        "memory_events": inside("cat", "/sys/fs/cgroup/memory.events"),
        "host": {"platform": platform.platform(), "cpu": brand or platform.processor(), "logical_cpus": os.cpu_count()},
        "docker_server": docker("version", "--format", "{{.Server.Version}}", check=False).stdout.strip(),
        "host_before": before, "host_after": host_load(),
        "driver": {"python": platform.python_version(), "launcher_sha256": digest(Path(__file__)),
                   "overload_sha256": digest(HERE / "overload.py")},
    }


def scan_logs(log, forbidden):
    return sum(value in log for value in forbidden)


def one_run(args, number, configuration):
    directory = args.output / f"run-{number}-{configuration}"
    name = f"incognito-overload-{os.getpid()}-{number}"
    forbidden = overload.sensitive_values(FIXTURES)
    before = host_load()
    started = datetime.datetime.now(datetime.timezone.utc).isoformat()
    ports = start(args, configuration, name)
    try:
        wait_healthy(name, ports)
        experiment = overload.Experiment(ports, FIXTURES, overload.parse_phases(args.phases), args.window,
                                         directory, container=name)
        passed = experiment.run()
        log = docker("logs", name)
        text = (log.stdout + log.stderr).encode()
        leaked = scan_logs(text, forbidden)
        experiment.check("service logs contain no message content", 0, leaked)
        info = provenance(args, configuration, name, before, started)
        events = docker("exec", name, "cat", "/sys/fs/cgroup/memory.events", check=False).stdout
        oom = [line for line in events.splitlines() if line.startswith("oom_kill ")]
        experiment.check("no container OOM kill", ["oom_kill 0"], oom)
        (directory / "service.log").write_bytes(text if not leaked else b"")
        checks = json.loads((directory / "checks.json").read_text())
        checks["checks"] = experiment.checks
        checks["passed"] = all(check["passed"] for check in experiment.checks)
        (directory / "checks.json").write_text(json.dumps(checks, indent=2) + "\n")
        (directory / "provenance.json").write_text(json.dumps(info, indent=2) + "\n")
        return checks["passed"]
    finally:
        docker("rm", "-f", name, check=False)


def main(argv=None):
    args = options(argv)
    for path in (JAR, FIXTURES / "pt.txt", FIXTURES / "en.txt", args.models / args.pt_model,
                 args.models / args.en_model):
        if not path.exists():
            print(f"Missing input: {path}", file=sys.stderr)
            return 2
    args.output.mkdir()
    outcome = {}
    for number, configuration in enumerate(args.order, 1):
        passed = one_run(args, number, configuration)
        outcome[f"run-{number}-{configuration}"] = passed
        print(f"run {number} {configuration}: {'passed' if passed else 'FAILED CHECKS'}", flush=True)
    (args.output / "runs.json").write_text(json.dumps(outcome, indent=2) + "\n")
    return 0 if all(outcome.values()) else 1


if __name__ == "__main__":
    sys.exit(main())
