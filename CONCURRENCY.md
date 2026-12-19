# Local ONNX concurrency and capacity

These are historical macOS measurements from before the bounded queue. See [the current admission policy and Linux CPU and memory trials](OPERATIONS.md) for deployment guidance. The commands below use the current implementation when run from this tree.

Use **one shared detector per loaded model**. Start at one active inference and compare two and four under the actual traffic mix. Eight had the highest throughput on the test machine. The best limit depends on CPU quota, message length and how much time the rest of the application needs. Pick the smallest limit that meets your latency and rejection targets.

With the [starter](STARTER.md) and the optional ONNX module installed, a four-way trial looks like this.

```yaml
spring:
  incognito:
    onnx:
      enabled: true
      model: pii-br
      directory: /opt/models/pii-br
      max-concurrent-inferences: 4
```

[Plain Java](ONNX.md) accepts `new PtBrDetector(directory, 4)` or `new EnglishDetector(directory, 4)`. The one-argument constructors and omitted property keep the limit at one. Each detector has one CPU session. The separate `spring.incognito.onnx.intra-op-threads` setting defaults to two threads per ONNX operation. Tokenization and tensor cleanup are inside the active limit. Additional callers now have a bounded wait. Closing aborts queued work and waits for active calls.

## What fits in a service

- Count detector invocations per request, including tool results, retries and any history the application scans again. For example, 100 requests/s with two scans each produce 200 detections/s. That already exceeds every PT-BR single-session result in the eight-client table. Route to one language model when the application knows the language. Keep previously protected history protected.
- Bound outstanding requests at the service boundary and enforce deadlines. The detector queue cannot bound work waiting upstream. Handle overload before dispatch, for example with HTTP 503. Never send unprotected text on timeout or overload. Keep blocking inference off event-loop threads.
- Reuse the model across independent requests. Keep authorization and mapping state separate. Each [conversation](CONVERSATIONS.md) still allows one active turn. A custom detector bean owns its own concurrency policy.
- Track arrivals, completions, rejections, p95 and p99 including wait time, CPU throttling and process or container memory. Use aggregate metrics with no input text or identifiers. Test with the deployment CPU quota, long inputs, bursts, real request fan-out and the rest of the application running. Leave capacity for other work and for losing a replica.

## One session or multiple copies

Eight callers immediately submit another input after a completion. Each fresh JVM warms each session with all 102 messages and measures two passes, 204 detections in total. The table gives medians of per-run metrics and the highest process RSS peak. Three trials rotated the order of the old synchronized implementation, the new limit of one, four and eight. Two permits and four independent sessions were single exploratory runs. In the latter each caller was assigned to a fixed session, two callers per copy.

| Language | Sessions × limit | Trials | Detections/s | p50 ms | p95 ms | p99 ms | Peak MiB |
| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: |
| PT-BR | Previous synchronized | 3 | 75.67 | 102.13 | 189.78 | 197.82 | 630.6 |
| PT-BR | 1 × 1 | 3 | 76.79 | 104.94 | 115.95 | 119.13 | 630.3 |
| PT-BR | 1 × 2 | 1 | 106.11 | 75.56 | 85.28 | 88.22 | 630.7 |
| PT-BR | 1 × 4 | 3 | 134.46 | 58.58 | 72.08 | 79.70 | 632.0 |
| PT-BR | 4 × 1 | 1 | 151.76 | 51.84 | 68.13 | 73.36 | 1397.2 |
| PT-BR | 1 × 8 | 3 | 187.20 | 41.26 | 58.30 | 66.88 | 632.9 |
| English | Previous synchronized | 3 | 250.97 | 30.73 | 56.45 | 59.45 | 364.1 |
| English | 1 × 1 | 3 | 250.99 | 30.85 | 36.21 | 37.09 | 364.3 |
| English | 1 × 2 | 1 | 372.76 | 20.79 | 24.31 | 24.85 | 365.7 |
| English | 1 × 4 | 3 | 471.66 | 16.38 | 20.91 | 23.57 | 366.5 |
| English | 4 × 1 | 1 | 499.84 | 16.23 | 20.37 | 22.73 | 703.6 |
| English | 1 × 8 | 3 | 653.84 | 11.65 | 16.95 | 18.92 | 367.2 |

At equal total parallelism of four, the separate copies improved throughput by about 13% for Portuguese and 6% for English in one run. Their peak RSS grew by 765 and 337 MiB respectively. This evidence favors keeping a single session. A separate preliminary comparison on a prototype at four concurrent calls gave 136 vs 145 PT-BR detections/s and 474 vs 492 English detections/s for one vs two intra-op threads. We kept two. These short trials cannot establish an optimal thread count.

## Fixed arrival rate and overload

The driver schedules work independently of completions. A simulated service admits up to 16 outstanding requests, including calls waiting for the detector. It hands them directly to prestarted workers. A failed handoff counts as a rejection. Two additional runs use eight workers. **Rejections in these older tables came from the simulation.** The current benchmark also separates rejections by the detector from driver handoff failures.

Each row below covers five seconds in its own JVM. Completed/s includes the time to drain outstanding work. Percentiles include delay from the scheduled arrival, including generator lag and permit waiting, for completed requests only. Read latency alongside rejections. During saturation, even the mix of texts accepted may change.

| Language | Offered/s | Inferences | Admission | Completed/s | Rejected / offered | p95 ms | p99 ms |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| PT-BR | 60 | 1 | 16 | 60.00 | 0/300 | 25.58 | 28.90 |
| PT-BR | 60 | 4 | 16 | 59.99 | 0/300 | 25.29 | 29.65 |
| PT-BR | 100 | 1 | 16 | 77.21 | 99/500 | 218.90 | 224.44 |
| PT-BR | 100 | 4 | 16 | 99.80 | 0/500 | 28.98 | 37.71 |
| PT-BR | 175 | 1 | 16 | 75.12 | 485/875 | 235.09 | 241.96 |
| PT-BR | 175 | 4 | 16 | 132.98 | 196/875 | 133.76 | 143.42 |
| PT-BR | 175 | 4 | 8 | 125.29 | 241/875 | 76.54 | 85.12 |
| PT-BR | 175 | 8 | 16 | 173.76 | 0/875 | 62.14 | 78.19 |
| English | 200 | 1 | 16 | 199.99 | 0/1000 | 7.22 | 8.41 |
| English | 200 | 4 | 16 | 199.99 | 0/1000 | 7.91 | 48.69 |
| English | 350 | 1 | 16 | 258.96 | 440/1750 | 66.33 | 68.09 |
| English | 350 | 4 | 16 | 349.75 | 0/1750 | 8.55 | 10.19 |
| English | 600 | 1 | 16 | 254.89 | 1707/3000 | 67.64 | 77.17 |
| English | 600 | 4 | 16 | 462.81 | 671/3000 | 38.77 | 43.42 |
| English | 600 | 4 | 8 | 451.76 | 735/3000 | 20.82 | 22.85 |
| English | 600 | 8 | 16 | 598.91 | 0/3000 | 18.38 | 22.92 |

At 175 PT-BR arrivals/s with four permits, reducing admission from 16 to 8 cut p95 from 134 to 77 ms while increasing rejections from 196 to 241. At lighter loads a higher limit offered little benefit. The English 200/s case had an unusually high p99 at four permits. The generator lag reached 14.1 ms during that run. Repeating both 200/s trials in reverse order gave p99 of 8.47 ms at four and 11.81 ms at one, with zero rejections. Short-run tail measurements vary.

## One-minute runs

With four permits, one session and a cap of 16 outstanding requests, the first two runs repeat the middle arrival rate for each language. A third run reduces English traffic to 300/s after observing rejections at 350/s. Each runs the same 102 short inputs in rotation.

| Language | Offered/s | Completed | Rejected | Completed/s | p50 ms | p95 ms | p99 ms | CPU ms/completion | Mean CPU cores | Peak MiB |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| PT-BR | 100 | 6000 | 0 | 99.96 | 25.39 | 38.76 | 52.75 | 33.35 | 3.33 | 647.8 |
| English | 350 | 20990 | 10 | 349.81 | 7.67 | 10.94 | 14.47 | 9.92 | 3.47 | 379.3 |
| English | 300 | 17994 | 6 | 299.88 | 6.40 | 8.82 | 10.54 | 8.86 | 2.66 | 380.1 |

For a first capacity estimate, multiply detections per second by measured CPU milliseconds per detection and divide by 1,000. For example, 100 × 33.35 / 1,000 gives about 3.34 busy cores. Remeasure when changing the hardware, concurrency or input mix. This estimate cannot predict tail latency or throttling.

Process CPU time comes from `ProcessHandle` around worker startup, scheduling, inference and drain. Dividing it by the measured interval estimates average busy cores including the load generator, rules, GC and native work. It excludes model loading and warmup. In Portuguese, the average CPU demand alone exceeded the capacity of two full cores on this host. A service limited to two CPUs would need its own test at a lower arrival rate or additional replicas.

The English 350/s run rejected 10 of 21,000 attempts after the five-second test had rejected none. Reducing the rate to 300/s still left 6 rejections in 18,000. These are direct handoff failures. The probe cannot isolate model saturation from transient pauses in the JVM, scheduler or load generator. A zero-rejection target needs further validation under deployment conditions.

The PT-BR p95 rose from 29 ms over five seconds to 39 ms over a minute. Even a minute provides limited evidence about thermal throttling, native memory growth, production bursts and long-term capacity. Treat all these observations as local measurements.

## Sensitivity to input length

For a length stress test, each input concatenates four successive positive messages with spaces, wrapping within the same conversation. This produces 102 overlapping windows. It simulates longer inputs without any automatic history replay by the detector. Each row is one 102-call run after warmup, eight clients, one session.

| Language | Mean UTF-16 units | Limit | Detections/s | p95 ms | Peak MiB |
| --- | ---: | ---: | ---: | ---: | ---: |
| PT-BR | 315.5 | 1 | 21.35 | 415.16 | 628.5 |
| PT-BR | 315.5 | 4 | 35.39 | 252.54 | 629.1 |
| English | 337.4 | 1 | 75.20 | 120.37 | 362.2 |
| English | 337.4 | 4 | 129.30 | 70.95 | 368.4 |

At four permits the corresponding short-message rates were 134.46 and 471.66/s. A service with prompts of several hundred characters should test those lengths directly. The per-input limit of 510 WordPiece tokens still applies.

## Spring Boot and Spring AI cross-check

A separate local probe used the starter, guarded `ChatClient` and a recording in-process `ChatModel`. Eight clients each had a distinct conversation, replaying at most one prior protected message. Each request contained just one unique synthetic email. A fresh process per language and limit ran 32 warmups and then 320 synchronous calls, 320 streams and 320 mixed calls. Streaming timing includes completion. The response was a local acknowledgement. The process RSS peak covers all three routes.

| Language | Limit | Calls/s | Streams/s | Mixed/s | Mixed p95 ms | Mixed p99 ms | Peak MiB |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| PT-BR | 1 | 140.7 | 141.2 | 140.0 | 60.08 | 71.58 | 682.5 |
| PT-BR | 4 | 264.2 | 261.7 | 252.4 | 35.79 | 38.48 | 686.8 |
| English | 1 | 522.9 | 515.7 | 549.0 | 15.47 | 15.83 | 421.0 |
| English | 4 | 1025.2 | 948.9 | 979.0 | 10.20 | 10.91 | 427.3 |

Across 3,840 timed requests the recorded prompts contained the expected protected references, with no raw email or cross-conversation substitution observed. The short email inputs explain why these rates can exceed the standalone figures. The probe excludes HTTP, an external provider, tool execution, production logging and network latency. The permanent [starter integration test](starter/src/test/java/incognito/boot/ReviewedStreamingTests.java) exercises a concurrent call and stream with the real Portuguese detector and independent histories. Both benchmark programs below run the standalone detector.

## How to reproduce

The standalone measurements used a 10-core Apple M4, 16 GiB RAM, macOS on ARM64, Microsoft OpenJDK 21.0.10, ONNX Runtime CPU 1.22.0 and a pre-touched fixed 128 MiB heap. JVMs ran one at a time. RSS is the process high-water mark from macOS `time -l` in bytes divided by 1,048,576. The Spring probe used the equivalent child-process counter. It includes heap, native allocations, model and JVM. No cgroup limits were applied.

Each language uses 102 [synthetic positive messages](onnx/src/test/resources/long-turns) from three conversations covering finance, healthcare, education and field services across the set. Individual messages have 39–124 UTF-16 units in Portuguese (mean 78.1), 47–137 in English (mean 83.6). Each timed standalone input runs `DetectionProfile.BALANCED` with one matching model. No graph, conversation replay, provider or dispatch review is timed in those runs. Every completed result was checked against its serial reference for the same input. Identical results can share detection errors. A separate local check matched all 1,152 outcomes across 2, 4 and 8 callers with a four-permit detector, including invalid inputs. [ConcurrentDetectorTests](onnx/src/test/java/incognito/onnx/ConcurrentDetectorTests.java) also exercises interruption, failure and concurrent shutdown. See [independent quality checks](LONG-TURNS.md).

Run from the source root with [local weights](ONNX.md), Java 21 and a populated Maven cache. Adjust the classpath and RSS command on other platforms.

```sh
./mvnw -o -pl onnx -am test-compile
cp="onnx/target/test-classes:onnx/target/classes:core/target/classes:$HOME/.m2/repository/com/microsoft/onnxruntime/onnxruntime/1.22.0/onnxruntime-1.22.0.jar"
/usr/bin/time -l java -Xms128m -Xmx128m -XX:+AlwaysPreTouch -cp "$cp" \
  incognito.onnx.ConcurrencyBenchmark pt ../models/pii-br 4 8 2 1
/usr/bin/time -l java -Xms128m -Xmx128m -XX:+AlwaysPreTouch -cp "$cp" \
  incognito.onnx.ArrivalBenchmark pt ../models/pii-br 4 100 60 16
/usr/bin/time -l java -Xms128m -Xmx128m -XX:+AlwaysPreTouch -Dincognito.benchmark.messages=4 -cp "$cp" \
  incognito.onnx.ConcurrencyBenchmark en ../models/pii-en 4 8 1 1
```

- [ConcurrencyBenchmark](onnx/src/test/java/incognito/onnx/ConcurrencyBenchmark.java) takes language, model directory, per-session limit, clients, passes and session count. To compare four copies set the final four arguments to `1 8 2 4`. The historical synchronized rows loaded a previous local build ahead of the current classes. That build is not bundled.
- [ArrivalBenchmark](onnx/src/test/java/incognito/onnx/ArrivalBenchmark.java) takes language, model directory, per-session limit, scheduled arrivals/s, duration in seconds and maximum outstanding requests. An optional final pair sets the pending limit and admission timeout in milliseconds. A run with rejections can exit successfully. Errors or serial mismatches fail the run.
- [Per-run results](onnx/concurrency-results.csv) include individual JVM trials, the longer inputs, the five-second repeat, one-minute trials and the three routes per Spring process. Blank fields indicate unavailable or inapplicable metrics. Run these benchmarks separately from other tests. CPU and timing noise can be significant, especially for short trials.
