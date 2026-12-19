# Running local ONNX under load

Run the [loopback Spring Boot service](examples/reference/README.md) to exercise HTTP, SSE, overload recovery and Prometheus. See [length and service measurements](PERFORMANCE.md) for the limits of the short-message results.

Start with **one shared detector per model**. For a PT-BR service with two CPUs, test one active inference, four waiting callers and 100 ms of admission time first. In a 20-second trial this handled 50 short inputs/s with p95 of 25 ms. Longer inputs change the answer. Measure the mix, fan-out and CPU time of the complete service before sizing a deployment.

## Configure the detector

This example opts into metrics and a shorter queue than the defaults. It requires the [starter and ONNX module](STARTER.md), provisioned local weights and a `MeterRegistry` for metrics. Use `pii-distilbert-en` and the corresponding directory for English. The [guarded client](ADVISOR.md) requires its own opt-in and local review policy.

```yaml
spring:
  incognito:
    onnx:
      enabled: true
      model: pii-br
      directory: /opt/models/pii-br
      intra-op-threads: 2
      max-concurrent-inferences: 1
      max-pending-inferences: 4
      queue-timeout: 100ms
      metrics-enabled: true
```

Plain Java can use the same limits without Spring or Micrometer. Create a long-lived model and close it on shutdown.

```java
var limits = new InferenceLimits(1, 4, Duration.ofMillis(100), 2);
var model = new PtBrDetector(directory, limits);
var detector = DetectionProfile.BALANCED.detector(model);
```

Tune each control independently.

| Setting | Default | What it controls |
| --- | ---: | --- |
| `intra-op-threads` | 2 | Threads available for a single ONNX operator, including the calling thread. Must be positive. |
| `max-concurrent-inferences` | 1 | Active calls per detector, including tokenization and tensor cleanup. |
| `max-pending-inferences` | 16 | Callers allowed to wait for an active slot. |
| `queue-timeout` | 1s | Admission deadline for each caller. |

A session shares its ONNX workers across calls. With `intra-op-threads=1`, each operation uses the calling thread. Multiple admitted calls can still run concurrently. The host controls its Java executor and the CPU quota. Compare one and two intra-op threads at the same request rate, active limit, queue settings and input mix. Check throughput, tail latency, refusals and CPU throttling together.

**Upgrade note.** Existing constructors and default starter settings now allow **16 pending callers for up to one second** instead of waiting indefinitely. One active inference remains the default. Each detector bounds its own session. A waiting caller holds its input in memory. Setting either the pending limit or wait duration to zero requires immediate admission and can reject on lock contention. The deadline covers admission, including lock acquisition. Scheduling delays can postpone notification. Running native work continues until it returns.

### Handle saturation

| Boundary | What the caller sees |
| --- | --- |
| Direct detector | `InferenceRejectedException.outcome()` distinguishes `QUEUE_FULL` and `TIMEOUT`. |
| `Scope.detectAndProtect` or `Conversation.Turn.protect` | A fresh `RejectedExecutionException` with a fixed message and no original cause. |
| Reviewed Spring AI calls and streams | `DispatchRejectedException.reason()` returns `DETECTION_OVERLOADED`. The rejected input stops before the provider and the failed turn commits no history. |

Custom detectors can report overload with `RejectedExecutionException`. Update exhaustive switches on dispatch reasons. Handle the stream error at subscription. A service can return HTTP 503 before committing a response, or a generic local error once a stream has started. Do not forward the raw input, switch to a weaker profile or automatically repeat a tool action. If a retry is safe, keep it within the request deadline and go through the same protection again.

Keep blocking work off event-loop threads. Bound upstream queues and input size separately, including the web server and scheduler. The detector tracks callers admitted to its waiting queue. It cannot bound work before that point. Interruption during admission restores the interrupt flag and aborts detection. Shutdown rejects queued calls and waits for running work before releasing the session. The scope releases its monitor around detector callbacks and checks that it is still open before writing tokens.

## Read the metrics

Both metric switches default to off. The starter uses a single or primary Micrometer registry in the application context. With no eligible registry or Micrometer classes, detection still works and no meters are installed. The application owns the registry, endpoints and export policy.

### Compare detection profiles

For a starter-managed `Pseudonymizer` or guarded builder, enable the first switch below. The second switch adds the separate inference measurements when the starter manages ONNX. The last two lines are optional Spring Boot settings for comparing two deployments in Prometheus.

```properties
spring.incognito.metrics.enabled=true
spring.incognito.onnx.metrics-enabled=true
management.metrics.distribution.percentiles-histogram.incognito.detection=true
management.metrics.tags.variant=standard
```

The `incognito.detection` timer measures a single pass through the configured profile, including custom rules and any local inference. Its count gives the number of passes. Tags are `profile` (`balanced`, `strict`, `performance`) and `outcome` (`matched`, `empty`, `error`). The `incognito.detection.spans` counter adds the number of final spans after merging and has only the profile tag. Direct calls to the raw `Detector` bypass this instrumentation.

Compare deployments on the same traffic. Use a small fixed set of variant names, such as `standard` and `dual`. Spring Boot applies this common tag to all application meters. Avoid identifiers, user input, tokens, rule contents and exception messages. Check exporter and logging policies separately. Keep the [guarded client's observation boundary](ADVISOR.md) intact.

For the p95 detection time in seconds across successful passes, use this PromQL query with the histogram enabled.

```promql
histogram_quantile(0.95, sum by (le, profile, variant) (
  rate(incognito_detection_seconds_bucket{outcome=~"matched|empty"}[5m])
))
```

Check the rate of `incognito_detection_seconds_count{outcome="error"}` alongside latency. A single pass can include an ONNX attempt, so adding those counts double-counts work. The timer excludes token substitution, review, model dispatch and stream delivery. An empty result may be correct on clean text. Use [labeled evaluation](onnx/CHALLENGE.md) to measure coverage, exact spans and excess masking.

### Export through OpenTelemetry

For Spring Boot 4.2.1, the [reference application](examples/reference/pom.xml) uses Actuator. Its optional `otlp` Maven profile adds `io.micrometer:micrometer-registry-otlp` and `org.springframework.boot:spring-boot-opentelemetry` to the consumer. Use the Boot BOM for versions. Set the OTLP/HTTP endpoint to a collector you control.

```properties
management.otlp.metrics.export.enabled=true
management.otlp.metrics.export.url=http://127.0.0.1:4318/v1/metrics
management.otlp.metrics.export.step=30s
```

This exports registry metrics. You do not need to enable prompt logging, tracing or public Actuator endpoints. A registry may include other application meters. Review those before forwarding data.

### Inspect ONNX admission and execution

Enable `spring.incognito.onnx.metrics-enabled=true` for the starter's local models. An application that provides its own model owns its inference instrumentation.

| Meter | Type | Meaning |
| --- | --- | --- |
| `incognito.onnx.attempts` | Counter | Finished attempts by outcome, including rejections |
| `incognito.onnx.wait` | Timer | Admission time for every finished attempt, including immediate admission |
| `incognito.onnx.execution` | Timer | Admitted work only, including tokenization, native inference, built-in baseline rules and final filtering |
| `incognito.onnx.detections` | Counter | Number of hits returned by the local detector before outer profile rules and review |
| `incognito.onnx.active` | Gauge | Current executions |
| `incognito.onnx.pending` | Gauge | Current callers waiting for capacity inside the gate |

The ONNX meters add only `model` (`pii-br` or `pii-distilbert-en`) and, for the first three meters, `outcome`. Outcomes are `success`, `error`, `queue_full`, `timeout`, `interrupted` and `closed`. Only `success` and `error` have execution timers. A successful detection may return zero hits or fail subsequent review. The meters do not record text, tokens, entity types, principal IDs or exception messages.

Use changes in `queue_full` plus `timeout` divided by changes in all attempts over the same window for a per-model rejection fraction. Look at the wait timer alongside execution time and container throttling. Configure histogram buckets in the host registry if needed. Measure end-to-end percentiles separately. Short bursts can be missed by gauge samples, and adding two p95 values does not give an end-to-end p95.

When a detector context closes or fails to start, the starter removes the active and pending gauges it installed in a direct registry. Counters and timers remain cumulative. If two contexts share a registry and model, close the first context before starting the second. Micrometer reuses gauges by ID and cannot atomically check ownership and remove a meter. Avoid concurrent changes to those IDs during startup and shutdown.

A composite registry propagates removal to its children by meter ID, so the starter leaves its gauges in place. If a composite registry spans multiple detector lifetimes, manage the gauge bindings in the host.

For manual instrumentation the detector accepts an `InferenceObserver` as a third argument. It receives the outcome, wait and execution nanoseconds and hit count on the caller thread after the gate releases its lock. Keep callbacks fast. A callback throwing a runtime exception cannot change the detection result. With the starter's `MicrometerInferenceObserver` use one observer per registry and model, then call `observer.bindGauges(model::activeInferences, model::pendingInferences)`. Rebind it when replacing a session to avoid duplicate gauge IDs.

## What fit under a hard CPU and memory limit

The [40 container trials](onnx/container-results.csv) include one startup OOM and 39 measured runs. Across a deliberately mixed set of overload and normal workloads, 44,800 arrivals yielded 29,983 completions, 2,379 driver drops, 10,093 full-queue rejections and 2,345 admission timeouts. All completed outputs equaled their serial reference. These counts describe the stress matrix. Estimate production rejections separately.

### Message length and CPU

Selected trials used a 1 GiB limit, 32 workers and 100 ms of admission time. Short inputs are one message, averaging 78 UTF-16 units in Portuguese and 84 in English. Long inputs concatenate four messages, averaging 316 and 337 units respectively. The short trials ran for 20 seconds each and the long trials for 10 seconds. Active and pending are the two admission limits.

| Model | CPU | Active / pending | Input | Offered/s | Completed / attempts | Completed/s | p95 ms | p99 ms |
| --- | ---: | ---: | --- | ---: | ---: | ---: | ---: | ---: |
| PT-BR | 1 | 1 / 4 | Short | 20 | 400 / 400 | 20.00 | 32.0 | 36.7 |
| PT-BR | 2 | 1 / 4 | Short | 50 | 1,000 / 1,000 | 50.00 | 25.0 | 28.6 |
| PT-BR | 2 | 1 / 4 | Long | 50 | 194 / 500 | 19.14 | 161.7 | 170.4 |
| PT-BR | 2 | 1 / 4 | Long | 15 | 150 / 150 | 15.00 | 68.2 | 79.1 |
| PT-BR | 4 | 4 / 16 | Short | 90 | 1,800 / 1,800 | 89.94 | 32.8 | 39.5 |
| PT-BR | 4 | 4 / 16 | Long | 90 | 285 / 900 | 27.96 | 282.0 | 317.5 |
| English | 4 | 4 / 16 | Short | 300 | 5,998 / 6,000 | 299.85 | 13.3 | 38.4 |
| English | 4 | 4 / 16 | Long | 300 | 982 / 3,000 | 96.95 | 160.7 | 171.0 |

At four CPUs with only four pending slots the short trials completed 1,799/1,800 in Portuguese and 5,989/6,000 in English. Sixteen slots absorbed more bursts in these runs. The English p99 also increased from 14.6 to 38.4 ms. The trials had different generator lag and no repetitions at identical settings. Size for the actual message distribution and measure over a longer window. For a service doing two detections per request, 50 requests/s already means 100 detections/s before retries.

### Saturation and throttling

With PT-BR on two CPUs, 100 scheduled inputs/s for five seconds and 32 workers, changing the queue changed both rejection timing and tail latency.

| Active | Pending | Wait ms | Completed / 500 | Full | Timed out | Completed/s | p95 ms |
| ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 1 | 4 | 50 | 348 | 93 | 59 | 68.83 | 67.6 |
| 4 | 0 | 0 | 317 | 183 | 0 | 62.95 | 83.9 |
| 4 | 4 | 50 | 289 | 111 | 100 | 56.45 | 161.5 |
| 4 | 16 | 50 | 283 | 0 | 217 | 55.68 | 173.3 |

A longer queue shifted failures from immediate rejections to timeouts. It could not create CPU capacity. A 50 ms admission budget still allowed p95 above 150 ms including scheduling and actual execution. For latency-sensitive traffic, compare shorter waits or immediate rejection. Confirm the error budget as well as the latency target.

On one CPU with 16 pending slots and a one-second wait, the two-thread ONNX build completed **188/500** PT-BR attempts at one active inference versus **55/500** at four. The latter hit CPU throttling in 60 of 61 observed quota periods. With a single intra-op thread, these counts were 208 and 62. That setting also improved PT-BR from 314 to 371 completions with four active inferences on two CPUs. The short trials suggest testing one intra-op thread further under tight quotas. They do not establish a general optimum. Both models still default to two intra-op threads.

### Memory

At two CPUs and **512 MiB** the kernel killed the Portuguese JVM while loading the model. The same test completed at **768 MiB**. The English model ran at **512 MiB**. The highest container peaks in the matrix were **903.0 MiB** for PT-BR and **503.8 MiB** for English. The 4-CPU Portuguese trial at 90 short inputs/s had a 903.0 MiB cgroup peak and a 672 MiB process RSS snapshot after drain. Memory accounting includes more than the Java heap, and file cache charges varied between containers.

A successful run at a tight limit is insufficient to size a Spring pod. Measure cold start and steady state with the full application's actual heap, native buffers, off-heap model allocations and outstanding requests. Check peak memory and OOM events on restart. Re-test if enabling both detectors or rolling out a different model. Admission control cannot protect against an OOM while loading weights.

## Guarded Spring AI overload check

Two separate local exercises used Boot 3.5.14, Spring AI 1.1.8, real ONNX models, `SimpleMeterRegistry` and a recording `ChatModel`. Each exercise ran 16 clients × 24 requests per language, alternating synchronous calls and streams with one synthetic email per independent conversation. Each model also received a recovery call after drain. Limits were intentionally tight at one active, two pending and 2 ms of admission time.

| Run | Attempts | Queue full | Timeout | Sent to recording model | Spring AI aggregation error logs |
| --- | ---: | ---: | ---: | ---: | ---: |
| Initial | 770 | 659 | 92 | 19 | 748 |
| After scope and shutdown changes | 770 | 662 | 72 | 36 | 732 |

The simulation accepted only a single unique protected email token per prompt. All 1,485 rejected requests stopped locally with no committed history or mapping. Both recovery calls succeeded in each exercise. Outcome counters, detections and timer counts matched observed results. Active and pending gauges peaked at 1 and 2 and returned to zero. This tested a local registry. No real provider, Actuator endpoint or external exporter was involved.

**Logging caveat.** Spring AI's `MessageAggregator` can emit multiple error traces for one rejected stream. Neither the synthetic email strings nor the protected tokens appeared in the captured traces. Plan for log volume and use meter counts for alerts. The library leaves application logging policy unchanged.

See [admission tests](onnx/src/test/java/incognito/onnx/InferenceGateTests.java), [registry tests](starter/src/test/java/incognito/boot/MicrometerInferenceObserverTests.java), [starter wiring](starter/src/test/java/incognito/boot/OnnxAutoConfigurationTests.java) and [conversation rejections](spring-ai/src/test/java/incognito/springai/ConversationAdvisorTests.java).

## Reproduce locally

Use Java 21, a populated Maven cache, [both local models](ONNX.md) and a local Docker engine with Linux cgroup v2 and a cached Temurin JDK image. The script requires a local Unix socket, Bash in the image and the cgroup peak counter. It refuses image pulls, disables networking, verifies CPU quota, hard memory limit and zero swap, and runs a read-only container with a writable temporary filesystem for native libraries.

```sh
./mvnw -o -pl onnx -am test-compile
sh onnx/benchmark-container.sh 2 1024 pt 1 50 20 32 4 100
MESSAGES_PER_INPUT=4 sh onnx/benchmark-container.sh 2 1024 pt 1 50 10 32 4 100
sh onnx/benchmark-container.sh 4 1024 en 4 300 20 32 16 100
```

Arguments in order are whole CPUs, memory in MiB, `pt` or `en`, active limit, arrivals/s, seconds, workers and optionally pending limit and timeout in ms. `MESSAGES_PER_INPUT` accepts 1–8. `MODEL_ROOT` defaults to `../models`, `MAVEN_REPO_LOCAL` to the normal Maven cache and `JAVA_IMAGE` to `eclipse-temurin:21-jdk`. Use absolute paths for overrides. The process can be killed when trying a tight memory limit. Run each trial by itself.

The [driver](onnx/src/test/java/incognito/onnx/ArrivalBenchmark.java) rotates 102 [synthetic messages](onnx/src/test/resources/long-turns) per language from finance, healthcare, education and field services across the set. Each fresh JVM warms with all inputs and records a serial reference per input. Each scheduled detection uses `BALANCED` and one local model. The container tests exclude Spring, the identity graph, review, tools and provider latency. Equal outputs under concurrency can share detection errors. See the [quality evaluation](LONG-TURNS.md).

### Read the CSV

- The host was a 10-core Apple M4 with 16 GiB of RAM running a local OrbStack Linux ARM64 VM. Each trial used one JVM with Temurin 21.0.13.1, a pre-touched fixed 128 MiB heap, ONNX Runtime CPU 1.22.0 and one session. Cached image ID was `sha256:a23dfdaf46f0fed2a5332565fe504fc02cfe0149ca68f6a58722ab96020cf68d`.
- `load` is the exploratory matrix before lock acquisition was included in the admission deadline. The process CPU average for that stage was omitted because the clock windows differed. `threads1` changed only `setIntraOpNumThreads(2)` to `1` in an isolated build. `threads2` retained two. `confirm` exercises the bounded deadline. `length` retests short and long messages after the shutdown and scope changes. Normal trials use two intra-op threads. Each row represents a single run.
- `attempts = completed + driver_drops + queue_full + timeout` for every completed run. Driver drops happen before the detector when all prestarted workers are busy or a handoff fails. The emitter shares the CPU quota with inference. Under throttling, high `driver_max_lag_ms` can bunch arrivals. Saturated runs include this effect.
- Throughput includes drain time. Percentiles cover completed work from scheduled arrival, including generator lag and detector wait. Always read them with the rejections. The CPU average covers worker startup through completion. Throttled periods are cgroup counter differences from warmup to the end of measurement.
- `cgroup_peak_mib` is the cumulative high-water mark through process exit, including native allocations and charged page cache. RSS columns are process snapshots. The two measurements are not additive. Blank cells mark unavailable data. `exit-137` was accompanied by a kernel OOM kill before measurement.
