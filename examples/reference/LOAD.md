# Run both local load tests

[run_load.py](run_load.py) runs the [HTTP and SSE driver](README.md#exercise-overload-and-recovery) and the [bilingual conversations](MIXED.md) on the same host. The two JVMs use local ONNX detectors, synthetic input and in-process chat models. The service and its management endpoints share a port on `127.0.0.1`. Leave the service idle apart from this test.

## Before starting

Use Linux or macOS, Python 3.9+ with its standard library, `ps` and JDK 21 or later. The launcher uses `JAVA_HOME/bin/java` when set and otherwise looks for `java` on `PATH`. Run from the repository root with both [verified models](../../ONNX.md#provision-during-a-build) under `../models/pii-br` and `../models/pii-en`.

Prepare the [reference build](README.md#build-and-start) once. If Maven and the dependencies are already cached, the following offline commands package the JAR and compile the mixed driver and fixtures.

```sh
./mvnw -o -pl starter -am package
sh examples/verify.sh reference -o
```

The launcher never builds or downloads anything. Both detectors verify the local model files on startup. **Keep the JAR, test classes, fixtures and models unchanged until the run exits.** Use another checkout for rebuilds. The HTTP heap is fixed at 256 MiB and the mixed heap ranges from 160 to 192 MiB. Allow additional memory for native ONNX sessions, JVM overhead and Python.

## Smoke test and one-hour run

The first argument is the models directory and the second is a **new** output directory whose parent already exists. Choose a different path for each run. Start with the eight-second smoke test.

```sh
python3 examples/reference/run_load.py ../models ../load-smoke --seconds 8
```

The default duration is 3,600 seconds per driver. Startup, warm-up, probes and the final conversation cycles take extra time. The launcher selects a free loopback port unless you pass `--port`.

```sh
python3 examples/reference/run_load.py ../models ../load-hour
```

For separate JDKs and CPU placement on Linux, adjust the following paths and CPU lists to match your machine. Only explicit CPU lists invoke `taskset`. The HTTP list applies to both the service and its Python driver. The optional `--mixed-nice` adds a niceness increment to the mixed JVM. Each JVM uses `ActiveProcessorCount=2`, which does not enforce a CPU quota.

```sh
python3 examples/reference/run_load.py ../models ../load-pinned \
  --http-java /opt/jdk-25/bin/java --mixed-java /opt/jdk-21/bin/java \
  --http-cpus 2,3 --mixed-cpus 0,1 --mixed-nice 12
```

The launcher waits up to 90 seconds for health, then starts the drivers together. HTTP offers 30 requests/s in 30-second windows, alternating chat and SSE. A burst of 32 chat requests occurs at the first window boundary at or beyond halfway. Recovery checks both endpoints. The eight-second run has a single steady window and no final probe. The mixed JVM warms up before timing begins, so short runs can finish HTTP traffic during mixed warm-up.

Both drivers must finish within the requested duration plus the greater of three minutes or 25% of that duration, measured from driver launch. That allows 188 seconds for the smoke test and 75 minutes for an hour. On failure, timeout, Ctrl+C, SIGTERM or SIGHUP, the launcher stops the remaining children. It allows ten seconds for shutdown before forcing termination.

## Monitor and verify

Run the read-only monitors in another terminal once the corresponding CSV files exist.

```sh
python3 examples/reference/soak_status.py ../load-hour/http.csv
python3 examples/reference/mixed_status.py ../load-hour/mixed.csv
```

A zero launcher exit requires both drivers to exit successfully and both monitors to pass with `--complete` for the requested duration. The HTTP monitor checks counters and queue drain. The mixed monitor checks each language and requires the final drain marker in `mixed.log`. Inspect HTTP 503s and review denials separately. Expected refusals can occur in a successful run.

For CPU comparisons, repeat with the CPU lists swapped. Keep request rates, queue settings and model files fixed. Check [client timing](README.md#exercise-overload-and-recovery) in `http.csv` alongside refusals. A nonzero `catch_up` flags late starts even in a successful run. The driver and service share the HTTP CPU list, so a busy host can delay both.

Compare the [Boot 3 baseline](runs/boot3/README.md) with the [corrected Boot 3 build](runs/boot3-fixed/README.md). Both include numeric windows, a latency plot, launch and finish times, exit codes and the JAR digest. The baseline also describes an interrupted attempt excluded from the totals.

The [archive checks](test_hour_archives.py) verify 120 regular windows of 900 requests, a 32-request burst, recovery, the final probes and 60 windows per language. They check warm-up outcomes by line and timed denials by language and message size. The [model regression test](MIXED.md) independently requires successful review of every annotated message.

The [Boot 4 run](runs/boot4/README.md) uses the same 30/s workload and CPU placement. Its 69 steady refusals include a 90-second interval with 39 refusals. Inspect individual windows when setting a latency or availability budget.

Each started driver leaves a CSV, UTC launch and finish records (`.start` and `.finish`) and its exit status (`.rc`, encoded as 128 plus the signal number when signaled). Keep `app.log`, `http.err`, `mixed.log` and the JAR digest in `artifact.sha256` alongside the results. Record your Java versions and resource settings for comparisons. Treat interrupted output as partial.

For help or isolated supervisor tests, the following commands need no build, models or live service.

```sh
python3 examples/reference/run_load.py --help
python3 -m unittest discover -s examples/reference -p 'test_run_load.py'
```
