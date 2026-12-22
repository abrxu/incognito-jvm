# Continuous overload with medium and long messages

This opt-in experiment offers synthetic medium and long messages to two local ONNX detectors without pausing between measurement windows. It compares the starter's default thread and concurrency settings with the adjusted pair from [the performance guide](../../PERFORMANCE.md#choosing-onnx-concurrency-for-longer-messages) at the same arrival rates, CPU quota, queue capacity and deadline. A run with measured refusals is useful evidence. The goal is to explain how queues behave, not to reach zero 503 responses.

## What the experiment adds

The `messages` Spring profile adds two endpoints to the [reference application](README.md). Without that profile the application is unchanged and both paths return 404.

| Endpoint | Meaning |
| --- | --- |
| `POST /messages/chat` | Protects a UTF-8 text body up to 16 KiB and answers `OK:<line>` |
| `POST /messages/stream` | Same input as server-sent events with data `O` and `K:<line>` |

The profile replaces the review and the in-process model of the email example. Both approve a candidate only if replacing every token type with a placeholder gives exactly the expected protected template of a [medium or long fixture](src/test/resources/mixed) (30 or more words), or one complete email token. The model answers with the number of the fixture line it matched, so the driver can reject a response that belongs to a different message. Refused requests never reach the model, and the dispatch counter lets the driver verify that. The email-only `/chat` and `/stream` endpoints keep their 64-byte limit and validation. The [workload tests](src/test/java/example/reference/MessageWorkloadTests.java) cover the profile and the [disabled test](src/test/java/example/reference/MessageWorkloadDisabledTests.java) covers its absence.

Each language fixture contains 11 messages of this size (seven medium, four long, up to about 840 bytes). The driver cycles through them and alternates chat and stream requests.

## Before starting

Use macOS or Linux with Docker on a local Unix socket, Python 3.9+ with its standard library and JDK 21 or later. The container runs a Linux cgroup v2 quota. Both [verified models](../../ONNX.md#provision-once) must be installed. This example uses the shared cache.

```sh
./mvnw -pl starter,model-setup -am package
sh examples/verify.sh reference
./setup-models
docker pull eclipse-temurin:25-jre
```

The launcher never builds or downloads anything. Keep the JAR, fixtures, weights and vocabularies unchanged until it exits. Leave other heavy work off the host while a run is in progress and record what else was running, because the container quota does not isolate the machine.

Before contacting Docker, the launcher checks that the JAR, both fixtures, `pii-br/model_int8.onnx`, `pii-distilbert-en/model_quantized.onnx` and each model's `vocab.txt` are readable, nonempty files. It mounts the four detector files individually and read-only, so the cache directories can stay private. The container user (UID and GID 65534) needs read access to all mounted files and traversal access to the fixture directory. The detectors verify the model and vocabulary digests during startup.

## Smoke test and full comparison

The first argument is a **new** output directory whose parent exists. The smoke test offers 10 seconds at 2 requests/s and 10 at 4 per language for each setting.

```sh
python3 examples/reference/run_overload.py ../overload-smoke --smoke
```

The full comparison runs the default setting, the adjusted setting, the adjusted setting and the default setting again. Each run takes 7 to 9 minutes including startup, warm-up, drain and final probes. Add `--phases 60:2,60:6,150:12,120:2` for the higher rates of the second recorded sequence.

```sh
python3 examples/reference/run_overload.py ../overload-full
python3 examples/reference/overload_report.py ../overload-full > ../overload-full/tables.md
```

Use `--models` for another model cache, `--pt-model` and `--en-model` for other directory names, `--cpus` and `--memory-mib` for the container limits, and `--phases` and `--window` for the schedule. `--order` selects the sequence of settings.

## How each run is arranged

One container per run holds a Portuguese and an English JVM, each with a fixed 256 MiB heap and pre-touch. The container has a CPU quota of two cores, a 3 GiB memory limit with no swap, a read-only root filesystem, dropped capabilities and no new privileges. Its ports are published on `127.0.0.1` only, and the Python driver runs on the host outside the quota. The services listen on all container interfaces so Docker can publish them. Do not enable body logging or expose these ports. The logger that reports each refused stream is switched off for both settings because its stack traces would add CPU cost in proportion to the number of refusals.

The launcher creates a uniquely named container and uses only the full ID returned by a successful creation for startup, port discovery, sampling and removal. Both services share a 180-second health check deadline. The launcher attempts removal even if startup or port discovery fails. If Docker fails to confirm removal, the launcher exits with an error identifying the ID. If creation times out or returns no usable ID, the launcher stops without attempting removal by name. Inspect the Docker host for a possible leftover container in that case.

| Setting | `incognito.onnx.intra-op-threads` | `incognito.onnx.max-concurrent-inferences` |
| --- | ---: | ---: |
| `default` | 2 | 1 |
| `adjusted` | 1 | 2 |

Both use 16 waiting places and a one-second deadline (`max-pending-inferences=16`, `queue-timeout=1s`), the starter's defaults.

The default schedule offers 60 seconds at 2 requests/s per language, 60 at 4, 90 at 6, 150 at 8 and 120 at 2 for recovery. These are separate schedules for each language. Arrivals are evenly spaced and **continue across every window boundary**. The English schedule starts half of the **initial** interval later (250 ms in both archives). This offset stays fixed, so arrivals can coincide at higher rates. English client windows follow that shifted schedule. Server samples and CPU windows follow the unshifted clock. Each request uses a new loopback connection. A thread pool of 128 workers starts it as soon as its scheduled time arrives. The two warm-up passes and the final probes send every fixture once to each endpoint.

## What is measured

| Measure | Definition |
| --- | --- |
| Offered, completed | Scheduled arrivals and responses with the exact expected body for the message sent |
| Client start lag | Time from the scheduled arrival to the start of the worker. `late_starts` counts requests that started at least one arrival interval late |
| Successful p95 | Completed requests only, from scheduled arrival through the last response byte, sorted and taken at one-based rank `ceil(0.95 × completed)` |
| CPU throttling | `nr_throttled` out of `nr_periods`, throttled time and CPU cores used, from the container's `cpu.stat` at each window boundary. They cover both JVMs, so both language rows of a window show the same value |
| Queue depth | `incognito.onnx.pending` and `incognito.onnx.active`, sampled every 0.5 seconds. Short bursts between samples can be missed |
| HTTP 503 | Client count of empty 503 responses, reconciled with the server's `queue_full` and `timeout` attempt counters |

Client outcomes belong to the window of the scheduled arrival. Server counters are differences between samples taken at the window boundaries, so they include work that was started in the previous window and exclude work still in flight. Only the totals over the whole load are exact.

After the last arrival the driver waits for three consecutive empty readings of active and pending work, takes a settled snapshot, then sends the final probes to both endpoints of each language.

## Checks and files

The launcher exits non-zero if any check fails. For each language the checks require that:

- every offered request produced a recorded outcome and there were no other failures (transport errors, wrong body or any status except 200 and an empty 503);
- ONNX attempts equal offered requests, admitted attempts equal completed requests, and `queue_full` plus `timeout` equal HTTP 503 responses;
- model dispatches equal completed requests, so no refused request reached the model;
- both detectors are idle after the load and again after the probes, and every probe succeeds and reaches the model exactly once;
- neither the scrapes nor the service log contain a value from the fixtures, and the container had no OOM kill.

Each run directory `run-<n>-<setting>` holds:

| File | Content |
| --- | --- |
| `windows.csv` | One row per language and window with the measures above |
| `samples.csv` | The 0.5-second gauge and counter samples |
| `requests.csv.gz` | One row per arrival: scheduled offset, lag, latency, outcome, endpoint and fixture line. No request or response bodies |
| `checks.json` | Exact totals per language and every check |
| `provenance.json` | JAR, fixture, model and vocabulary digests, image, JDK, kernel, cgroup limits, host load and settings |
| `service.log` | Both JVMs' output |

New runs keep `model_sha256` keyed by language and add `vocab_sha256` with the same keys. Linux reports the CPU model from `/proc/cpuinfo` and the fraction of elapsed CPU time spent idle from two aggregate `/proc/stat` samples one second apart. This excludes I/O wait from idle time and avoids counting guest time twice. macOS uses `sysctl` and the last of two `top` samples. If a measurement is unavailable, the launcher falls back to the machine architecture for the CPU and records `null` for idle time. Both host snapshots count only other running containers and sum their Docker CPU percentages.

Run `python3 -m unittest discover -s examples/reference -p test_run_overload.py` to test the launcher without contacting Docker or starting a workload.

## Recorded results

The [aggregate results and conclusions](../../PERFORMANCE.md#continuous-arrivals-across-window-boundaries) come from two sequences. Their complete archives are in [`runs/overload-8`](runs/overload-8/README.md) and [`runs/overload-12`](runs/overload-12/README.md).

The measured JAR in all eight runs has SHA-256 `c1920e77e2e3d1c321dc4aa4cd7eb9333c84977209fc6eff62bc945e0711754b`. Its application files and dependency contents match a clean build of [fd904d0](https://github.com/abrxu/incognito-jvm/commit/fd904d0aaba409228c58680bac2f9bd6e5836b67), including the unpacked Incognito libraries. Use that revision to rebuild the measured service. The subsequent integration of main changed both detectors. The archived measurements predate those changes. The original runs recorded no driver or vocabulary digests and included the experiment container in the final host count and CPU sum. New runs also record both Python script digests.

To verify the published tables and request counts without Docker, run `python3 -m unittest discover -s examples/reference -p test_overload_archives.py` from the repository root.

## Limits

The services use the fixed-answer model of the reference application. They do not measure remote model latency, client cancellation, conversation history or long-term memory growth. The archived runs used macOS with Docker in a Linux virtual machine, so the quota and the virtual machine's scheduling both affect throttling. Compare only runs from one host and one sequence. Repeat the sequence with the settings reversed before drawing a conclusion, as the default order does.
