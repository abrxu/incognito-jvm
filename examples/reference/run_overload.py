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
import uuid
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
SERVICES = (("pt", 8081, "pii-br", "model_int8.onnx"),
            ("en", 8082, "pii-distilbert-en", "model_quantized.onnx"))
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


def model_files(args):
    folders = {"pt": args.models / args.pt_model, "en": args.models / args.en_model}
    return {language: (folders[language] / weights, folders[language] / "vocab.txt")
            for language, _, _, weights in SERVICES}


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


def create(args, configuration, name):
    mounts = [(JAR, "/app.jar"), (FIXTURES, "/fixtures")]
    # The setup tool creates private cache directories. Bind the files directly for the unprivileged JVMs.
    for language, files in model_files(args).items():
        mounts.extend((path.resolve(), f"/models/{language}/{path.name}") for path in files)
    run = ["create", "--name", name, "--pull", "never", "--read-only", "--user", "65534:65534",
           "--cap-drop", "ALL", "--security-opt", "no-new-privileges", "--pids-limit", "512",
           "--cpus", str(args.cpus), "--memory", f"{args.memory_mib}m", "--memory-swap", f"{args.memory_mib}m",
           "--tmpfs", "/tmp:rw,exec,nosuid,nodev,size=64m,mode=1777"]
    for _, port, _, _ in SERVICES:
        run += ["-p", f"127.0.0.1::{port}"]
    for source, target in mounts:
        run += ["--mount", f"type=bind,source={source},target={target},readonly"]
    container = docker(*run, args.image, "bash", "-c", command(configuration)).stdout.strip()
    if not re.fullmatch(r"[0-9a-f]{64}", container):
        raise RuntimeError(f"Docker returned no valid container ID for {name}")
    return container


def start(container):
    docker("start", container)
    ports = {}
    for language, port, _, _ in SERVICES:
        mapping = docker("port", container, str(port)).stdout.strip()
        match = re.fullmatch(r"127\.0\.0\.1:([0-9]{1,5})", mapping)
        if not match or not 1 <= int(match[1]) <= 65535:
            raise RuntimeError(f"Expected a single loopback mapping for port {port}")
        ports[language] = int(match[1])
    return ports


def wait_healthy(container, ports, seconds=180):
    deadline = time.monotonic() + seconds
    pending = set(ports)

    def remaining(limit):
        budget = deadline - time.monotonic()
        if budget <= 0:
            raise RuntimeError(f"Services not healthy: {sorted(pending)}")
        return min(limit, budget)

    while pending:
        state = docker("inspect", "--format", "{{.State.Running}}", container, timeout=remaining(120))
        if state.stdout.strip() != "true":
            raise RuntimeError("Service container stopped during startup")
        for language in sorted(pending):
            try:
                status, _, data = overload.exchange(ports[language], "/actuator/health", timeout=remaining(3))
                # A socket timeout bounds individual operations, not the full HTTP exchange.
                if status == 200 and json.loads(data).get("status") == "UP" and time.monotonic() < deadline:
                    pending.discard(language)
            except (OSError, ValueError):
                pass
        if pending:
            time.sleep(remaining(1))


def linux_cpu_times():
    with Path("/proc/stat").open() as stream:
        fields = stream.readline().split()
    if len(fields) < 5 or fields[0] != "cpu":
        raise ValueError("Missing aggregate CPU counters")
    # The guest counters are already included in user and nice.
    return int(fields[4]), sum(map(int, fields[1:9]))


def host_idle_percent():
    try:
        if platform.system() == "Linux":
            idle, total = linux_cpu_times()
            time.sleep(1)
            end_idle, end_total = linux_cpu_times()
            elapsed = end_total - total
            if elapsed > 0 and 0 <= end_idle - idle <= elapsed:
                return round(100 * (end_idle - idle) / elapsed, 2)
            return None
        output = subprocess.run(["top", "-l", "2", "-n", "0", "-s", "1"], capture_output=True, text=True,
                                timeout=30).stdout
        found = re.findall(r"([0-9.]+)% idle", output)
        return float(found[-1]) if found else None
    except (OSError, ValueError, subprocess.SubprocessError):
        return None


def host_cpu():
    try:
        if platform.system() == "Linux":
            with Path("/proc/cpuinfo").open() as stream:
                for line in stream:
                    key, _, value = line.partition(":")
                    if key.strip() in ("model name", "Hardware", "cpu model") and value.strip():
                        return value.strip()
        else:
            brand = subprocess.run(["sysctl", "-n", "machdep.cpu.brand_string"], capture_output=True,
                                   text=True, timeout=5).stdout.strip()
            if brand:
                return brand
    except (OSError, ValueError, subprocess.SubprocessError):
        pass
    return platform.machine()


def host_load(exclude=None):
    stats = docker("stats", "--no-stream", "--no-trunc", "--format", "{{.ID}} {{.CPUPerc}}", timeout=60)
    other = []
    for line in stats.stdout.splitlines():
        if line.strip():
            container, cpu = line.split()
            if container != exclude:
                other.append(float(cpu.rstrip("%")))
    return {"load_average": [round(value, 2) for value in os.getloadavg()], "host_idle_percent": host_idle_percent(),
            "other_containers": len(other), "other_containers_cpu_percent": round(sum(other), 2)}


def provenance(args, configuration, container, before, started):
    def inside(*arguments):
        return docker("exec", container, *arguments, check=False).stdout.strip()

    models = model_files(args)
    java = docker("exec", container, "java", "-version", check=False).stderr.splitlines()
    return {
        "configuration": configuration, "settings": {**SHARED, **CONFIGURATIONS[configuration]},
        "phases": args.phases, "window_s": args.window, "cpus": args.cpus, "memory_mib": args.memory_mib,
        "started_utc": started, "finished_utc": datetime.datetime.now(datetime.timezone.utc).isoformat(),
        "jar_sha256": digest(JAR), "fixtures_sha256": {n: digest(FIXTURES / f"{n}.txt") for n in overload.LANGUAGES},
        "model_sha256": {language: digest(weights) for language, (weights, _) in models.items()},
        "vocab_sha256": {language: digest(vocab) for language, (_, vocab) in models.items()},
        "image": args.image, "image_id": docker("inspect", "--format", "{{.Image}}", container).stdout.strip(),
        "java": java[:2], "container_kernel": inside("uname", "-srm"),
        "cgroup_cpu_max": inside("cat", "/sys/fs/cgroup/cpu.max"),
        "cgroup_memory_max": inside("cat", "/sys/fs/cgroup/memory.max"),
        "memory_events": inside("cat", "/sys/fs/cgroup/memory.events"),
        "host": {"platform": platform.platform(), "cpu": host_cpu(), "logical_cpus": os.cpu_count()},
        "docker_server": docker("version", "--format", "{{.Server.Version}}", check=False).stdout.strip(),
        "host_before": before, "host_after": host_load(container),
        "driver": {"python": platform.python_version(), "launcher_sha256": digest(Path(__file__)),
                   "overload_sha256": digest(HERE / "overload.py")},
    }


def scan_logs(log, forbidden):
    return sum(value in log for value in forbidden)


def one_run(args, number, configuration):
    directory = args.output / f"run-{number}-{configuration}"
    name = f"incognito-overload-{uuid.uuid4().hex}-{number}"
    forbidden = overload.sensitive_values(FIXTURES)
    before = host_load()
    started = datetime.datetime.now(datetime.timezone.utc).isoformat()
    container = create(args, configuration, name)
    try:
        ports = start(container)
        wait_healthy(container, ports)
        experiment = overload.Experiment(ports, FIXTURES, overload.parse_phases(args.phases), args.window,
                                         directory, container=container)
        experiment.run()
        log = docker("logs", container)
        text = (log.stdout + log.stderr).encode()
        leaked = scan_logs(text, forbidden)
        experiment.check("service logs contain no message content", 0, leaked)
        info = provenance(args, configuration, container, before, started)
        events = docker("exec", container, "cat", "/sys/fs/cgroup/memory.events", check=False).stdout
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
        try:
            docker("rm", "-f", container)
        except (OSError, subprocess.SubprocessError) as error:
            raise RuntimeError(f"Could not confirm removal of container {container}") from error


def main(argv=None):
    args = options(argv)
    inputs = [JAR]
    for language, files in model_files(args).items():
        inputs.extend([FIXTURES / f"{language}.txt", *files])
    for path in inputs:
        if not path.is_file() or not os.access(path, os.R_OK) or path.stat().st_size == 0:
            print(f"Missing, unreadable or empty input: {path}", file=sys.stderr)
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
