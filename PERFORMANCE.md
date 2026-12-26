# Input length and service stability

## Choosing ONNX concurrency for longer messages

Keep two intra-op threads and one active inference for latency-sensitive services with light traffic. On a busy CPU, try these existing settings together and measure both languages at the expected arrival rate.

```properties
incognito.onnx.intra-op-threads=1
incognito.onnx.max-concurrent-inferences=2
```

We compared the two settings over one hour using four Boot 4.2.1 services on JDK 25. Each configuration had a Portuguese and an English JVM sharing two logical CPUs. We reversed the CPU pairs after 30 minutes. Each half offered 10 minutes at 2 requests/s per JVM, 10 at 4, 5 at 6, 2 at 8 and 3 more at 2 for recovery. Both settings used the starter's 16 waiting places and one-second deadline.

| Requests/s per language | PT-BR p95 (ms), default → adjusted | English p95 (ms), default → adjusted | PT-BR 503, default → adjusted |
| ---: | ---: | ---: | ---: |
| 2 | 159 → 228 | 55 → 66 | 0 → 0 |
| 4 | 223 → 244 | 119 → 84 | 0 → 0 |
| 6 | 744 → 273 | 159 → 99 | 1 → 0 |
| 8 | 1,287 → 305 | 152 → 110 | 654 → 0 |

Each p95 pools successful responses from scheduled start through the final byte. Recovery is separate. All 2,880 recovery calls succeeded. All 655 refusals were admission timeouts in Portuguese. No worker started a full arrival interval late. At 8/s, Portuguese had 300 timeouts in the first half and 354 in the second. Across 26,880 offers per setting, service CPU fell from 3,935 to 2,282 CPU-seconds with the adjustment.

The test used a loopback fixture controller with the [medium and long messages](examples/reference/src/test/resources/mixed) from the bilingual workload, alternating HTTP chat and SSE. Each guarded client checked the expected protected template before an in-process model responded. Calls were independent and queues drained between one-minute windows. The [continuous-arrival comparison](#continuous-arrivals-across-window-boundaries) below removes that pause. The [standard reference endpoint](examples/reference/README.md) accepts short emails and uses a shorter deadline. The crossover depends on input length, CPU contention and the model.

### Continuous arrivals across window boundaries

That comparison drained queues between one-minute windows, so it could not show how a backlog builds or clears when arrivals do not stop. We repeated it with arrivals that continue through every boundary, on an Apple M4 running Docker on macOS (Linux 7.2 guest, Temurin 25.0.5, Boot 4.2.1). One container per run held a PT-BR and an English service under a two-CPU quota. Both settings used 16 waiting places and a one-second deadline. A driver outside the quota offered 11 synthetic medium and long messages per language, alternating HTTP chat and SSE to an in-process model. Each setting ran twice in the order default, adjusted, adjusted, default. The [method and checks](examples/reference/OVERLOAD.md) describe the opt-in profile and driver, and the archives hold every window for the sequences [up to 8/s](examples/reference/runs/overload-8/README.md) and [up to 12/s](examples/reference/runs/overload-12/README.md).

The 12/s sequence offered 2/s for 60 seconds, 6/s for 60, 12/s for 150 and 2/s for 120 more. Each p95 pools successful requests from both runs of a setting, from scheduled arrival through the final byte. The last column counts PT-BR requests that did not complete in the two runs combined. The [measured revision](examples/reference/OVERLOAD.md#recorded-results) predates later detector changes.

| Requests/s per language | PT-BR p95 (ms), default → adjusted | English p95 (ms), default → adjusted | PT-BR not completed, default → adjusted |
| ---: | ---: | ---: | ---: |
| 2 | 156 → 235 | 53 → 61 | 0 → 0 |
| 6 | 181 → 199 | 73 → 61 | 0 → 0 |
| 12 | 1,178 → 642 | 122 → 103 | 766 → 0 |
| 2 (recovery) | 151 → 236 | 51 → 64 | 0 → 0 |

At 12/s the default setting kept the container at its two-CPU quota (every CFS period throttled, 2.00 cores) and timed out 397 and 369 of 1,800 PT-BR arrivals per run, 766 of 3,600 in total. The adjusted setting completed all 3,600 and was throttled in 76% of periods at 1.88 cores. English completed every request in all eight runs. All 766 refusals were admission timeouts and the queue never filled: the waiting gauge peaked at 13 places of 16 in the default runs, and median PT-BR latency during the phase was about one second, the deadline. Queue capacity did not limit admission here. The deadline did.

The 8/s sequence reproduced the rates of the earlier comparison. It did not rank the settings.

| Requests/s per language | PT-BR p95 (ms), default → adjusted | English p95 (ms), default → adjusted | PT-BR not completed, default → adjusted |
| ---: | ---: | ---: | ---: |
| 2 | 170 → 263 | 58 → 70 | 0 → 0 |
| 4 | 670 → 582 | 177 → 197 | 0 → 0 |
| 6 | 574 → 346 | 117 → 106 | 2 → 0 |
| 8 | 936 → 1,467 | 141 → 371 | 63 → 328 |
| 2 (recovery) | 207 → 262 | 67 → 74 | 0 → 0 |

At 8/s the default runs timed out 59 and 4 PT-BR requests, and the adjusted runs 0 and 328. The 328 came from one run in which the container sat at its quota for four consecutive 30-second windows (2.00 cores, nearly every period throttled). The other adjusted run peaked at 1.55 cores in the same phase and completed everything. We did not find the reason. The host was shared (the host idle share before each run ranged from 77% to 91%) and the same setting used different amounts of CPU for the same offers. Of 2,400 PT-BR arrivals per setting at 8/s, 63 timed out with the default and 328 with the adjusted setting. The adjusted runs alone ranged from 0 to 328 timeouts per 1,200 offers. With two runs per setting we cannot isolate the effect of concurrency from that variation. They do not contradict the 12/s result. They also do not reproduce the 654 timeouts of the earlier machine. The adjusted setting again had the higher p95 at light load (263 against 170 ms at 2/s).

Every run passed the same checks. The driver started no request a full arrival interval late, and the largest start lag was 94 ms. Every refusal was an HTTP 503 matched one for one by the server's queue-full and admission-timeout counters, with no other failure. Model dispatches equalled completed requests in all 16 service runs, so no refused request reached the model. Three consecutive idle readings took 0.53–0.56 seconds to confirm after the last response. The first 2/s window after the 12/s phase held a backlog of up to 10 waiting requests in the default runs but completed all 60 requests and later windows showed no waiting requests at sample times. The final probes of both endpoints, with all 11 messages per language, succeeded in every run. Both languages stayed healthy and recovered without a restart.

These runs use a fixed-answer local model, one host and two runs per setting. The recorded arrivals and counts hold for this machine, quota and message mix. Repeat the [procedure](examples/reference/OVERLOAD.md) with your own CPU limit and message lengths before choosing a setting.

## One hour of HTTP traffic alongside bilingual conversations

Each build received 108,000 regular requests at 30/s, alternating HTTP chat
and SSE on JDK 25. The app used a local PT-BR detector with a 100 ms queue
deadline. A second JVM on JDK 21 exercised 42 synthetic messages in Portuguese
and English. Both used in-process chat models. Each build ran once on a shared
cloud host with a four-CPU quota. The figures cannot isolate the effect of any
individual change.

| Application | Regular successes | Regular 503 | Median p95 (ms) | Highest p95 (ms) | Burst 503 / 32 | Mixed denials / attempts |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| [Boot 3.5.14 · original](examples/reference/runs/boot3/README.md) | 107,998 | 2 | 18.71 | 40.42 | 28 | 1,093 / 98,217 |
| [Boot 3.5.14 · corrected](examples/reference/runs/boot3-fixed/README.md) | 107,991 | 9 | 18.66 | 40.05 | 27 | 0 / 98,385 |
| [Boot 4.2.1 · migration](examples/reference/runs/boot4/README.md) | 107,931 | 69 | 18.90 | 80.08 | 27 | 0 / 97,923 |

The p95 columns summarize successful responses in each regular 30-second
window. The burst was separate. Both endpoints passed their next probes after
each burst. Every measured phase ended with an empty queue.

Of the 69 refusals on Boot 4, 60 hit the admission deadline and 9 found the
queue full. Three consecutive windows accounted for 39 of them. The worst
window had 29 refusals in 900 requests. All 18,000 regular requests in the
last ten minutes succeeded. The two corrected builds use the same detector
rules. The runs took place at different times and cannot establish the cost
of the framework upgrade.

The original detector assigned the wrong type to a Portuguese postal code,
causing all 1,093 review denials. The fix kept the CEP type on all 1,100 repeats
of that turn on the corrected Boot 3 build and 1,090 on Boot 4. A repeatable
denial can pass the stability test, so [model qualification](CONTRIBUTING.md#add-or-review-detection-evidence)
also checks every template on calls and streams.

In a separate [Boot 4 comparison of one and two ONNX threads](examples/reference/runs/boot4/threads/README.md),
using one thread in the service reduced mean CPU use across the two JVMs
and drivers from 3.39 to 2.60 cores. The median window p50 rose from 14.1 to
18.7 ms. Each setting ran twice for five minutes on the same short HTTP inputs.

For one hour of concurrent PT-BR and English conversations under Linux CPU and memory limits, see the [bilingual stability test](examples/reference/MIXED.md).

To run both a packaged HTTP service and those conversations concurrently, use the [combined load test](examples/reference/LOAD.md). It includes a short smoke test and completion checks for both drivers.

The older long-input and short HTTP experiments below ran on a different machine. The first measures how local detection changes with message length. The second drives a packaged Spring Boot application over loopback HTTP with short synthetic messages. Both use the [pinned model files](ONNX.md), the `balanced` profile and a local CPU on an Apple M4 with 10 cores, 16 GiB of RAM, macOS arm64, Microsoft JDK 21.0.10 and ONNX Runtime 1.22.0. No container quota was applied. See [container measurements](OPERATIONS.md) for constrained environments.

## Measure protection and restoration separately

[ScopeBenchmark](core/src/test/java/incognito/ScopeBenchmark.java) times `Scope.detectAndProtect` and `Scope.restore` on the same synthetic messages. Run it from the repository root with a full JDK.

```sh
./mvnw -pl core test-compile
java -XX:ActiveProcessorCount=1 -XX:+UseSerialGC -Xms128m -Xmx128m \
  -cp core/target/classes:core/target/test-classes incognito.ScopeBenchmark \
  examples/reference/src/test/resources/mixed 200
```

Each sample uses a fresh scope. Detector construction, scope creation and closing, creating the explicit allowlist and checking the restored text are outside the timed operations. Every warm-up and measured round trip must reproduce the original and issue one distinct token per hit. The driver stops on any refusal or mismatch.

- `plain`, `single` and `dense` use the baseline detector with zero, one and 32 hits. At 200 cycles they run 10,000, 10,000 and 2,000 warm-ups followed by 50,000, 50,000 and 5,000 samples respectively.
- `mixed` and `performance` run the baseline and performance profiles over the same 21 PT-BR and 21 English messages. `precomputed` uses the same performance hits to isolate substitution and token issuance. Each runs 100 warm-up cycles followed by 8,400 measured samples at 200 cycles.

Compare multiple fresh JVMs in alternating order using identical drivers and fixtures. The driver reports nearest-rank latency in nanoseconds, operations per second from summed operation times, and bytes allocated on the calling thread. Short operations can approach the clock resolution. These are serial in-memory costs. They exclude ONNX inference, network calls and service queues. Check detection accuracy separately.

## How much memory do the rules allocate?

For the 42 [synthetic bilingual turns](examples/reference/MIXED.md), collecting offsets directly from regex matchers and reusing a compiled label check reduced allocated bytes per call by **75% for `Detector.baseline()`** and **34% for `DetectionProfile.PERFORMANCE`**. The latter still spent about 0.49 ms at the median. These results isolate rule evaluation before any changes to the rules themselves.

| Detector | Revision | Allocated bytes/call | p50 (µs) | p95 (µs) |
| --- | --- | ---: | ---: | ---: |
| Baseline | `f76582b` | 3,861 | 14.24 | 39.01 |
| Baseline | `367aaf7` | 952 | 11.30 | 35.01 |
| Performance | `f76582b` | 83,345 | 490.88 | 1,522.87 |
| Performance | `367aaf7` | 55,239 | 492.04 | 1,546.11 |

Each cell reports the median across three fresh JVMs on shared Linux x86-64 (AMD EPYC 9V74, Temurin 21.0.13.1, Serial GC, one logical CPU). Scheduling affected tail latency. For example, the three performance-profile p95s at `367aaf7` ranged from 1.49 to 2.23 ms. Use this microbenchmark to investigate allocation changes. It does not establish a latency budget for a Spring application.

[RulesBenchmark](core/src/test/java/incognito/RulesBenchmark.java) strips annotations, runs 100 warm-up cycles and then times 200 cycles of 21 PT-BR and 21 English messages each (8,400 samples per JVM). Nearest-rank latency covers `detect` only. The Java thread allocation counter covers the entire measured loop including equality checks against each input's first output. This checks repeatability. Use [labeled evaluation](onnx/CHALLENGE.md) for accuracy. No ONNX, token creation or provider calls run here.

From the repository root with JDK 21 and both commits available, use the same driver and fixtures for both builds. To measure a current build, substitute `HEAD` for the candidate revision in the first loop and adjust the run order accordingly.

```sh
bench=core/target/rules
mkdir -p "$bench"
git archive 367aaf7 core/src/test/java/incognito/RulesBenchmark.java examples/reference/src/test/resources/mixed |
  tar -x -C "$bench"
for rev in f76582b 367aaf7; do
  mkdir -p "$bench/$rev/classes"
  git archive "$rev" core/src/main/java | tar -x -C "$bench/$rev"
  javac --release 21 -d "$bench/$rev/classes" "$bench/$rev"/core/src/main/java/incognito/*.java \
    "$bench/core/src/test/java/incognito/RulesBenchmark.java"
done
for rev in f76582b 367aaf7 367aaf7 f76582b f76582b 367aaf7; do
  echo "$rev"
  for profile in baseline performance; do
    java -XX:ActiveProcessorCount=1 -XX:+UseSerialGC -Xms128m -Xmx128m -cp "$bench/$rev/classes" \
      incognito.RulesBenchmark "$bench/examples/reference/src/test/resources/mixed" "$profile" 200
  done
done
```

The recorded run also used `nice -n 10 taskset -c 4` before each Java command. Choose an available logical CPU on your host if using Linux affinity. Allocation counters require a compatible JDK.

### Compare the optional Spanish rules

With the current driver and core, use the same 96 [Spanish service messages](onnx/evaluation/spanish/README.md)
for all three configurations. Run the following on a benchmark host from the repository root.

```sh
./mvnw -pl core test-compile
for profile in performance spanish performance+spanish; do
  java -XX:ActiveProcessorCount=1 -XX:+UseSerialGC -cp core/target/classes:core/target/test-classes \
    incognito.RulesBenchmark onnx/evaluation/spanish/spanish.txt "$profile" 200
done
```

The driver removes the labels before warm-up. Each run reports 19,200 timed calls.
Keep the input path with the output since the bilingual directory contains only 42 messages.
The standalone Spanish detector is an additional set of rules. Use `performance+spanish`
to measure the combination used by the opt-in Performance profile.

### Cost of checking personal name fields

After adding more field and record patterns, we compared `9ec83bf` with `ad6c07b`.
The latter skips two pattern scans if the normalized text lacks a required name cue.
All 4,820 outputs matched on 1,205 synthetic inputs across the baseline and the
three profiles with an empty local model. That comparison checks equivalence on
these inputs. It does not measure model accuracy.

Using the same 42 turns and 8,400 measured calls per JVM, we ran the performance
profile before, after, after and before the change on one logical CPU with JDK 21,
Serial GC, a fixed 128 MiB heap and nice level 12. The HTTP and mixed workloads
shared the same host. The mean of the two p50s fell by 9.8%. The p95s show
no reliable improvement.

| Revision | Allocated bytes/call | p50 (µs) | p95 (µs) |
| --- | ---: | ---: | ---: |
| `9ec83bf` | 56,404 | 573.20 | 1,773.84 |
| `ad6c07b` | 55,507 | 521.42 | 1,801.35 |
| `ad6c07b` | 55,591 | 514.77 | 1,771.10 |
| `9ec83bf` | 56,425 | 575.12 | 1,775.40 |

## How much does a long prompt cost?

At 510 content tokens, serial detection averaged **3.37 calls/s in PT-BR** and **10.63 calls/s in English**. For PT-BR, increasing length from 32 to 510 tokens raised median latency by about 17 times. Size by the distribution of input lengths, including the longest messages you intend to admit.

| Content WordPieces | PT-BR p50 / p95 (ms) | PT-BR calls/s | English p50 / p95 (ms) | English calls/s |
| ---: | ---: | ---: | ---: | ---: |
| 32 | 17.26 / 18.12 | 57.63 | 5.58 / 5.91 | 178.72 |
| 128 | 64.32 / 66.02 | 15.66 | 19.64 / 20.05 | 50.86 |
| 256 | 131.43 / 136.31 | 7.55 | 40.49 / 41.03 | 24.68 |
| 384 | 209.49 / 220.45 | 4.75 | 66.25 / 71.94 | 14.97 |
| 510 | 295.36 / 306.64 | 3.37 | 93.75 / 95.78 | 10.63 |

The table uses the default code path, one active inference and two intra-op threads per session. In an isolated one-thread build the medians at 510 tokens were 555.18 ms and 178.45 ms respectively. Keep two threads on this host. The tokenizer alone took 0.101 ms and 0.110 ms at the median. Changing it would address very little of the measured cost. Re-evaluate under your actual CPU quota.

The 510-token inputs averaged 1,809 UTF-16 units in Portuguese and 1,976 in English. WordPiece counts depend on vocabulary and content. The detector refused all 12 over-limit probes at 511 tokens across both thread settings and languages. Each immediate 510-token retry reproduced its reference hits. Do not truncate a prompt and forward the unscanned suffix. Reject it or use an application-specific splitting and review policy.

### Method and reproduction

The [driver](onnx/src/test/java/incognito/onnx/LongInputBenchmark.java) takes whole-word prefixes of [three synthetic conversations per language](onnx/src/test/resources/long-turns), pads the remaining space with periods and ends each input with an email. It checks the exact content token count, coverage of that final email and repeatability against a per-input reference. See [detection quality](LONG-TURNS.md) for separately labeled examples. Reproducing a result cannot establish its accuracy.

The [20 measurements](onnx/long-input-results.csv) cover four fresh JVMs in order PT-BR with two threads, English with one, English with two and PT-BR with one. Length increases within each process. At each length the driver rotates three inputs, warms the tokenizer 120 times and times 300 calls. It warms detection 12 times at 32 tokens and three times at each later length, then times 30 calls. Totals are 6,000 timed tokenizations and 600 timed detections. Percentiles use nearest rank. Serial calls/s equals the reciprocal mean of timed operations, excluding the reference comparisons. The experiment includes rules and model inference, without HTTP, conversation state or provider work.

`rss_mib` and `heap_used_mib` are snapshots after each length. `run_peak_rss_mib` is the high-water mark of the whole JVM repeated for each row in that run. With two threads it was 687.8 MiB for PT-BR and 396.0 MiB for English. This includes a second tokenizer for isolated measurements. Memory at larger sizes may include allocations retained from earlier sizes.

From the repository root after [running `./setup-models`](ONNX.md#provision-once), run the default configuration with a fresh JVM per language. Prefix each Java command with `/usr/bin/time -l` on macOS to record maximum resident set size.

```sh
./mvnw -pl onnx -am test-compile
models="$HOME/.cache/incognito/models"
ort="$HOME/.m2/repository/com/microsoft/onnxruntime/onnxruntime/1.22.0/onnxruntime-1.22.0.jar"
cp="onnx/target/test-classes:onnx/target/classes:core/target/classes:$ort"
java -Xms128m -Xmx128m -XX:+AlwaysPreTouch -cp "$cp" incognito.onnx.LongInputBenchmark pt "$models/pii-br" 30
java -Xms128m -Xmx128m -XX:+AlwaysPreTouch -cp "$cp" incognito.onnx.LongInputBenchmark en "$models/pii-distilbert-en" 30
```

For the one-thread control, append the intra-op thread count. Omitting the last argument keeps the default of two. Both runs use one active inference per session.

```sh
java -Xms128m -Xmx128m -XX:+AlwaysPreTouch -cp "$cp" incognito.onnx.LongInputBenchmark pt "$models/pii-br" 30 1
java -Xms128m -Xmx128m -XX:+AlwaysPreTouch -cp "$cp" incognito.onnx.LongInputBenchmark en "$models/pii-distilbert-en" 30 1
```

## Does the service recover?

The [reference application](examples/reference/README.md) completed both steady runs without a dropped request, an unexpected response or a rejection. A separate burst intentionally filled the queue in each JVM. Both endpoints succeeded immediately afterwards and at the end of each run. Admission limits apply at any instant. New calls could enter as prior inferences finished during the burst. Each measured phase finished with zero active and zero pending inferences. Actuator health was UP at the phase boundaries.

| Steady traffic | PT-BR | English |
| --- | ---: | ---: |
| Scheduled rate | 30/s | 75/s |
| Steady duration | 300 s | 120 s |
| Windows | 10 × 30 s | 6 × 20 s |
| HTTP / SSE completions | 4,500 / 4,500 | 4,500 / 4,500 |
| p95 across windows (ms) | 20.49–21.48 | 9.19–9.43 |
| p99 across windows (ms) | 21.05–22.42 | 9.80–10.36 |
| First / last window p95 (ms) | 21.48 / 20.49 | 9.43 / 9.23 |
| Largest window-end RSS (MiB) | 894.98 | 628.48 |
| Largest window-end heap used (MiB) | 163.69 | 163.04 |

### Burst and recovery

| Additional synchronous arrivals | Model dispatches | Queue full (503) | Admission timeout (503) | Recovery HTTP / SSE |
| --- | ---: | ---: | ---: | ---: |
| PT-BR, 32 together | 5 | 27 | 0 | 200 / 200 |
| English, 32 together | 8 | 24 | 0 | 200 / 200 |

Across both full runs including warm-up, bursts, recovery and final checks, the driver offered 18,076 requests. The model recorded 18,025 dispatches. All 51 refusals were accounted for by admission counters. The service logs and Prometheus samples contained neither the test email domain nor an email token prefix. These checks cover the tested configuration only.

Both JVMs had a fixed 256 MiB Java heap with pre-touch enabled. Process CPU time divided by uptime during the run averaged about 0.64 CPU cores for each process. Prometheus recorded seven GC pauses per JVM, totaling 15 ms for PT-BR and 13 ms for English. These totals include the bursts and checks. Process RSS includes native memory. End-of-window readings are snapshots and can miss peaks.

### What the numbers measure

Run [the documented commands](examples/reference/README.md) against one isolated instance per language. The [driver](examples/reference/soak.py) opens a fresh loopback connection for each request with up to 32 workers. It alternates plain HTTP and SSE for synthetic `deskNNNN@example.org` addresses. Each window starts a new arrival schedule. A single burst at the halfway window boundary uses no pacing. Recovery probes run before the next window. The example admits one active ONNX inference and four waiters with a 100 ms wait budget.

The [raw CSV](examples/reference/soak-results.csv) includes all phases in execution order. The language column identifies the selected detector. Timings for successful requests include scheduling delay through the last response byte. A streaming response must contain both complete events. Each p95 or p99 range above shows the smallest and largest window percentiles. No pooled percentile or time to first event is inferred. The driver reconciles HTTP outcomes with changes in ONNX and model counters. Extra Prometheus scrapes sampled the JVM approximately every ten seconds.

These are minutes of steady traffic using short addresses, a real local detector and a fixed in-process response. They do not establish sustained capacity with long inputs, production logging, remote inference, multi-turn state or client cancellations. To evaluate long-term memory growth, repeat for hours under the target CPU and memory limits and track post-GC heap, native memory and queue pressure. Do not size a service from the short-request rate alone.
