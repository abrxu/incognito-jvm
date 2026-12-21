# Spring Boot reference application

Run a guarded Spring AI request over HTTP or server-sent events (SSE). The service binds to `127.0.0.1`. It uses a real local ONNX detector and an in-process `ChatModel` that returns a fixed answer. No provider key, database, Prometheus server or separate inference service is required.

For a sustained test, the [combined launcher](LOAD.md) starts and stops the service, sends HTTP requests and runs bilingual conversations in a second JVM. Choose an eight-second smoke test or a full hour.

## Build and start

Run these commands from the repository root with JDK 21. The first build needs Maven Central for the wrapper, plugins and dependencies. Skip the first command if you already packaged the current library.

```sh
./mvnw -pl starter -am package
sh examples/verify.sh reference
```

The [build script](../verify.sh) stages the local library JARs and POMs in `examples/target/repository`. The service has its [own POM](pom.xml) outside the main build. Its three [HTTP tests](src/test/java/example/reference/ReferenceHttpTests.java) use a synthetic detector for deterministic failures. Three more [workload checks](src/test/java/example/reference/MixedLoadTests.java) exercise the bilingual fixtures without ONNX. A fourth workload check requires both models and runs through [model verification](../../CONTRIBUTING.md#add-or-review-detection-evidence). The default commands skip it. Once dependencies are cached, use `./mvnw -o -pl starter -am package` and `sh examples/verify.sh reference -o`.

### First startup with an empty cache

After reviewing the [model terms](../../THIRD-PARTY.md), run the packaged service from the library checkout. This installs the PT-BR model in the [shared cache](../../ONNX.md#install-at-startup) and opens it. Restart without the flag to run offline.

```sh
java -jar examples/reference/target/incognito-reference-0.1.0.jar \
  --incognito.onnx.download-mode=auto
```

### Brazilian Portuguese

If you have no model files, review [the terms](../../THIRD-PARTY.md) and follow the [Gradle or Maven setup](../../ONNX.md#provision-during-a-build) for `pii-br` in `../models/pii-br`. Skip this step for an existing model directory. Start the service in the foreground.

```sh
java -Xms256m -Xmx256m -XX:+AlwaysPreTouch \
  -jar examples/reference/target/incognito-reference-0.1.0.jar \
  --incognito.metrics.enabled=true \
  --incognito.onnx.directory="$PWD/../models/pii-br"
```

### English

Stop the previous process with Ctrl+C. If needed, provision the English model once with the [Maven or Gradle setup](../../ONNX.md#provision-during-a-build) for `pii-distilbert-en` in `../models/pii-en`.

```sh
java -Xms256m -Xmx256m -XX:+AlwaysPreTouch \
  -jar examples/reference/target/incognito-reference-0.1.0.jar \
  --incognito.metrics.enabled=true \
  --incognito.onnx.model=pii-distilbert-en \
  --incognito.onnx.directory="$PWD/../models/pii-en"
```

The heap size above reproduces the [local measurements](../../PERFORMANCE.md). Plan for native memory, thread stacks and the rest of the JVM when setting a container limit.

## Send two synthetic requests

From a second terminal, run the following commands. The first response is `OK`. The second has two SSE events with data `O` and `K`.

```sh
base=http://127.0.0.1:8080
curl -i -H 'Content-Type: text/plain' --data-binary 'desk1234@example.org' "$base/chat"
curl -iN -H 'Content-Type: text/plain' --data-binary 'desk5678@example.org' "$base/stream"
curl -fsS "$base/actuator/health"
curl -fsS "$base/actuator/prometheus" | grep -E '^(incognito_(detection|onnx)_|reference_model_dispatches_total)'
```

1. [ChatController](src/main/java/example/reference/ChatController.java) accepts only `desk` followed by one to four ASCII digits and `@example.org`. Omit the trailing newline. Larger bodies are rejected after reading at most 65 bytes.
2. The guarded builder runs local detection. The [review bean](src/main/java/example/reference/ReferenceApplication.java) requires the entire candidate to match one email token. The local model checks the message again and increments a dispatch counter on entry.
3. The [configuration](src/main/resources/application.yml) admits one inference and up to four waiters, each with a 100 ms admission budget. The remaining requests fail locally. See [the starter defaults](../../STARTER.md) before copying these example settings.

| HTTP response | Meaning |
| --- | --- |
| 200 | The model received a single protected message. |
| 413 | The input exceeds 64 bytes. |
| 422 | Input validation, missing detections or local review blocked the request. |
| 503 | Overload or a detection or review failure prevented dispatch. |

A refusal before the first event can still set the HTTP status. A committed stream cannot change that status. Keep this unauthenticated example on loopback. Do not enable body logging or pass real personal data to it.

## Try OTLP metrics locally

After the reference build above, package the optional OTLP registry. The example disables export until you explicitly enable it. Start a local OpenTelemetry Collector with an OTLP/HTTP receiver before running this command.

```sh
./mvnw -f examples/reference/pom.xml -Potlp \
  "-Dmaven.repo.local=$PWD/examples/target/repository" \
  "-Dmaven.repo.local.tail=$HOME/.m2/repository" clean package
java -jar examples/reference/target/incognito-reference-0.1.0.jar \
  --incognito.onnx.directory="$PWD/../models/pii-br" \
  --incognito.metrics.enabled=true \
  --management.otlp.metrics.export.enabled=true \
  --management.otlp.metrics.export.url=http://127.0.0.1:4318/v1/metrics \
  --management.otlp.metrics.export.step=10s
```

Send the two synthetic requests above. After an export interval, look for the detection timer, two detected spans and two successful ONNX attempts. See the [meter definitions and comparison queries](../../OPERATIONS.md#compare-detection-profiles).

## Test both languages in one JVM

The [one-hour workload](MIXED.md) alternates synchronous requests and streams, replays protected history and checks each message against synthetic annotations. Both detectors run concurrently. This driver calls the advisor in process. The HTTP endpoints above keep their narrow email policy.

## Offer medium and long messages under continuous overload

The email endpoints above stay narrow. For the [continuous-overload comparison](OVERLOAD.md), start the service with `--spring.profiles.active=messages` and `--reference.messages.fixture=<pt.txt or en.txt>` to add `/messages/chat` and `/messages/stream`. They accept the synthetic [medium and long messages](src/test/resources/mixed) and check each protected template before the in-process model answers. The [launcher](run_overload.py) runs the whole comparison under a Docker CPU quota and writes aggregate CSV files without request bodies. Its [recorded results](../../PERFORMANCE.md#continuous-arrivals-across-window-boundaries) include the refusals and recovery.

## Exercise overload and recovery

Run against one idle instance with Python 3.9+ from the repository root. No third-party Python packages are required. For RSS samples on macOS or Linux, identify the JVM with `jps -l` and pass `--pid` followed by its numeric process ID. With no PID the RSS column stays empty.

```sh
python3 examples/reference/soak.py --seconds 300 --window 30 --rate 30 --burst 32 > examples/reference/target/soak.csv
```

For the English run use `--seconds 120 --window 20 --rate 75 --burst 32`. To run for an hour, use `--seconds 3600`. Keep each run in a separate CSV file. Check the driver's exit status and stop the application when finished.

The [driver](soak.py) alternates HTTP and SSE, adds a burst of synchronous calls near the halfway mark, then probes both endpoints again. It checks the response bodies, health, queue drain and aggregate ONNX and model counters after each phase. Concurrent clients can invalidate these checks. A 503 counts as expected overload only when the aggregate queue rejection and timeout counters explain it. A steady window with no successes fails the run. Check the **overload** column separately if your target requires zero rejections.

The CSV keeps the offered schedule even when the client falls behind. Compare these aggregates within each row.

| Columns | What they measure |
| --- | --- |
| `p50_ms`, `p95_ms`, `p99_ms` | Successful calls from scheduled time through the last byte, including any late start. |
| `response_p50_ms`, `response_p95_ms`, `response_p99_ms` | The same successes from client worker start through the last byte, including connection setup and reading the response. |
| `lag_p99_ms`, `lag_max_ms` | Delay from schedule to worker start across all started requests, including refusals and errors. |
| `catch_up` | Requests starting at least one scheduled interval late, about 33.3 ms at 30/s. The intentional burst schedules all calls together and always reports zero here. |
| `errors`, `transport_errors`, `driver_drops` | Errors include transport failures and invalid responses. Drops count requests the driver could not start because all workers were busy. Either errors or drops fail the run. |

A delayed worker can start close to the next one, briefly concentrating traffic. Check `catch_up` alongside `queue_full` and `timeout` before attributing a spike to the detector. Worker start times cannot establish arrival times at the server. The percentiles are computed separately, so use the recorded lag instead of subtracting percentiles.

Compare your output with the [recorded windows](soak-results.csv) and [methodology](../../PERFORMANCE.md). This narrow workload demonstrates admission and recovery. Test your own prompt lengths, detector policy, provider latency and client cancellation behavior before choosing a service capacity.

### Inspect a running test

In another terminal, run the first command to read the latest complete rows. Run the second after the driver exits successfully. Pass the steady duration you selected, in seconds.

```sh
python3 examples/reference/soak_status.py examples/reference/target/soak.csv
python3 examples/reference/soak_status.py examples/reference/target/soak.csv --complete 300
```

The [summary](soak_status.py) separates steady windows from the burst and endpoint probes. It shows offered requests, HTTP and SSE successes, overloads by cause and completions per elapsed second. The worst p95 and p99 are maxima of individual steady window percentiles for successful requests. Heap and RSS are the first, largest and last samples at steady window boundaries. RSS shows `n/a` without `--pid`.

The summary counts steady windows with at least one late start of a full interval (`catch_up_windows`) and identifies the first by its one-based steady window index (`first_catch_up_window`). Check the rows with `catch_up > 0` in the CSV. The original 21-column archives still load and show `driver_timing=unavailable`.

The live check ignores a trailing incomplete line. Both modes reject inconsistent counters, errors, driver drops and undrained queues. `--complete` also requires at least the requested steady duration, complete rows, a recovery probe after any burst and a final probe for multi-window runs. A single-window run has no final probe. The driver checks health after writing each row, so confirm its exit status separately.

Run the summary tests without a service or model using `python3 -m unittest discover -s examples/reference -p test_soak_status.py`.
