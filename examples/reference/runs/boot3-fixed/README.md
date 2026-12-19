# One hour under load · Boot 3 with the proposed fixes

**Complete** · Both drivers exited successfully and passed their completion checks.

Build **Spring Boot 3.5.14 · Spring AI 1.1.8** · Application JAR SHA-256 `574d75c19fc33a586088e9ff6849c35cc8804428053b693a8447b952128a0c0d`

Steady HTTP served **107,991 of 108,000** requests (99.9917%) at **29.9974 successes/s**. During steady traffic the service returned 9 empty 503 responses. The mixed test logged **0 review denials** across 98,385 attempts.

![Steady HTTP p95 and 503 counts, plus English and Brazilian Portuguese attempt p95 by size](windows.png)

The line charts show the 95th percentile (p95) for each window. HTTP latency covers scheduling through the final byte of successful responses. Mixed latency includes review denials. All p95 summaries describe individual windows.

## Measured intervals

| Workload | Driver launch (UTC) | Windows | Window (s) | Elapsed (s) | Attempts/s |
| --- | ---: | ---: | ---: | ---: | ---: |
| HTTP steady | 2026-12-19 09:45:47 | 120 | 30.000–30.007 | 3,600.008 | 30.00 |
| English | 2026-12-19 09:45:47 | 60 | 59.217–61.022 | 3,600.943 | 20.91 |
| Brazilian Portuguese | 2026-12-19 09:45:47 | 60 | 57.414–63.522 | 3,601.326 | 6.41 |

HTTP elapsed time sums steady windows, excluding probes, the burst and gaps between samples. Each mixed lane reports its own latest elapsed time. The [run record](provenance.json) lists driver launch and finish times, exit codes, source revision and JAR digest.

## HTTP and server-sent events

| Phase | Seconds | Offered | Chat OK | SSE OK | 503 | Timeout | Queue full |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| Steady | 3,600.008 | 108,000 | 53,996 | 53,995 | 9 | 4 | 5 |
| Burst | 0.076 | 32 | 5 | 0 | 27 | 0 | 27 |
| Warmup | 0.400 | 2 | 1 | 1 | 0 | 0 | 0 |
| Recovery | 0.400 | 2 | 1 | 1 | 0 | 0 | 0 |
| Final | 0.400 | 2 | 1 | 1 | 0 | 0 | 0 |

Across steady windows, the median p95 was **18.66 ms**, the highest was **40.05 ms** and the last was **17.47 ms**. The highest window p99 was **183.57 ms**. The last two columns split 503 responses by cause.

The detector had no active or pending work after **124/124** HTTP measurements. All phases combined recorded 108,038 ONNX attempts, 108,002 successes, 108,002 model dispatches, 0 transport or response validation errors and 0 driver drops.

Four regular chat requests and five streams were refused. Seven of these refusals occurred in the 30 seconds starting at minute 10. That window also had the highest steady p99 (183.57 ms). The 100 ms timeout applies to admission alone. All 54,000 regular requests after the burst succeeded.

Spring AI logged ten `MessageAggregator` errors for the five rejected streams. Each trace reported local detection overload. Use the actual responses or [admission counters](../../../../OPERATIONS.md#guarded-spring-ai-overload-check) to count refusals.

## Mixed conversations

The last three columns summarize window p95 values in milliseconds.

| Lane and size | Attempts | Chat OK | Stream OK | Review denied | Median p95 | Max p95 | Last p95 |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| EN · short | 35,850 | 17,926 | 17,924 | 0 | 33.62 | 36.66 | 33.68 |
| EN · medium | 25,095 | 12,547 | 12,548 | 0 | 67.59 | 71.72 | 65.65 |
| EN · long | 14,340 | 7,170 | 7,170 | 0 | 153.63 | 161.12 | 147.10 |
| **EN total** | **75,285** | **37,643** | **37,642** | **0** | — | — | — |
| PT · short | 11,000 | 5,500 | 5,500 | 0 | 105.30 | 112.55 | 99.34 |
| PT · medium | 7,700 | 3,850 | 3,850 | 0 | 201.30 | 221.61 | 201.97 |
| PT · long | 4,400 | 2,200 | 2,200 | 0 | 438.06 | 476.70 | 450.04 |
| **PT total** | **23,100** | **11,550** | **11,550** | **0** | — | — | — |

The long Portuguese message with the labeled postal code passed in warm-up and all 1,100 timed cycles. On the [original build](../boot3/README.md) this turn failed review in all 1,093 cycles. The detector now keeps the CEP type when a model predicts an address on a fragment of that postal code. The [separate model test](../../MIXED.md) checks each template on both calls and streams.

## JVM memory (MiB)

| Sample | First | Peak | Latest | Change |
| --- | ---: | ---: | ---: | ---: |
| HTTP steady · heap | 150.25 | 174.44 | 126.63 | -23.62 |
| HTTP steady · RSS | 841.86 | 860.32 | 859.80 | +17.94 |
| Mixed JVM · heap | 59.20 | 104.22 | 25.25 | -33.95 |
| Mixed JVM · RSS | 713.85 | 726.71 | 721.89 | +8.04 |

Peaks are sampled at window boundaries. Both language lanes share the mixed JVM. Each three-size batch contributes one memory sample.

## Performance in ten-minute intervals

Each interval contains 20 consecutive 30-second windows. The latency values are medians of per-window percentiles on successful requests. RSS refers to the HTTP JVM at the last sample of each interval.

| Minutes | Successes | 503 | Median p95 (ms) | Median p99 (ms) | Last RSS (MiB) |
| --- | ---: | ---: | ---: | ---: | ---: |
| 0–10 | 18,000 | 0 | 20.05 | 28.38 | 856.18 |
| 10–20 | 17,993 | 7 | 18.69 | 24.10 | 858.91 |
| 20–30 | 17,998 | 2 | 18.38 | 24.09 | 858.00 |
| 30–40 | 18,000 | 0 | 18.58 | 24.10 | 860.25 |
| 40–50 | 18,000 | 0 | 18.52 | 23.39 | 859.98 |
| 50–60 | 18,000 | 0 | 18.32 | 23.50 | 859.80 |

## How to read this run

The [original Boot 3 run](../boot3/README.md) used the same framework versions, input, model files, CPU placement and heap sizes. This run includes the changes from [the corrected Boot 3 branch](https://github.com/abrxu/spring-incognito/tree/5426616a8b981e55de1071f65e9b4136a7f94d86). No project builds ran during either complete hour. The cloud host was shared, so these figures do not isolate the effect of any individual change.

The [application and workload sources](https://github.com/abrxu/spring-incognito/tree/a09a48120960e2225fe888a49137bde184c65d73/examples/reference) come from `a09a4812`. Both loads ran concurrently in one Linux x86-64 cloud environment, with an AMD EPYC 9V74, a shared four-CPU quota and a 16 GiB memory limit. The application used Temurin 25.0.5.1, the mixed JVM used Temurin 21.0.13.1, and both used ONNX Runtime 1.22.0 and the [pinned models](../../../../ONNX.md). The HTTP application and driver shared logical CPUs 2–3. The mixed JVM ran on 0–1 with nice level 12. Each JVM reported two available processors. Heap limits were 256 MiB for HTTP and 192 MiB for mixed.

- The HTTP service received short synthetic emails at 30 requests/s, alternating regular calls and SSE. It used the Brazilian Portuguese detector, one active inference, four waiting places and a 100 ms admission deadline. The separate burst of 32 simultaneous chat requests tested overload. Health, queue drain, successful response bodies, dispatch counters and both recovery endpoints were checked.
- The [mixed driver](../../MIXED.md) exercised the guarded client in process, using 21 turns per language and local inference in both languages. Review required the expected type and span at every substitution. Repetition measures consistency on these 42 messages. It provides no additional independent examples of detection accuracy.
- Both chat models were in-process stubs. The results exclude external provider latency. A stable RSS sample alone cannot rule out a leak. The driver checks HTTP and SSE outcomes and scans Prometheus for the synthetic email domain and email token prefix. A separate check found neither marker in application logs. These checks cannot rule out other disclosure paths.

## Verify the archive

See the [combined runner](../../LOAD.md) for current reproduction commands and resource settings. Use the linked source revision to build this particular application. The archived [HTTP windows](http.csv), [mixed windows](mixed.csv) and [warm-up outcomes and drain marker](mixed-stderr.txt) contain no requests or token mappings. From the repository root, run

```sh
d=examples/reference/runs/boot3-fixed
python3 examples/reference/soak_status.py "$d/http.csv" --complete 3600
python3 examples/reference/mixed_status.py "$d/mixed.csv" --complete 3600 --log "$d/mixed-stderr.txt"
```
