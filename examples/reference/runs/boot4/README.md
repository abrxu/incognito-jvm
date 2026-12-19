# One hour under load · Boot 4

**Complete** · Both drivers exited successfully and passed their completion checks.

Build **Spring Boot 4.2.1 · Spring AI 2.1.1** · Application JAR SHA-256 `c64c9189f0dac74defba289c77f802ab36478df435fc0c69906f4e1c5c59e7e0`

Steady HTTP served **107,931 of 108,000** requests (99.9361%) at **29.9797 successes/s**. During steady traffic the service returned 69 empty 503 responses. The mixed test logged **0 review denials** across 97,923 attempts.

![Steady HTTP p95 and 503 counts, plus English and Brazilian Portuguese attempt p95 by size](windows.png)

The line charts show the 95th percentile (p95) for each window. HTTP latency covers scheduling through the final byte of successful responses. Mixed latency includes review denials. All p95 summaries describe individual windows.

## Measured intervals

| Workload | Driver launch (UTC) | Windows | Window (s) | Elapsed (s) | Attempts/s |
| --- | ---: | ---: | ---: | ---: | ---: |
| HTTP steady | 2026-12-19 08:45:24 | 120 | 30.000–30.081 | 3,600.135 | 30.00 |
| English | 2026-12-19 08:45:24 | 60 | 58.964–60.888 | 3,600.060 | 20.84 |
| Brazilian Portuguese | 2026-12-19 08:45:24 | 60 | 56.993–62.809 | 3,600.310 | 6.36 |

HTTP elapsed time sums steady windows, excluding probes, the burst and gaps between samples. Each mixed lane reports its own latest elapsed time. The [run record](provenance.json) lists driver launch and finish times, exit codes, source revision and JAR digest.

## HTTP and server-sent events

| Phase | Seconds | Offered | Chat OK | SSE OK | 503 | Timeout | Queue full |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| Steady | 3,600.135 | 108,000 | 53,968 | 53,963 | 69 | 60 | 9 |
| Burst | 0.088 | 32 | 5 | 0 | 27 | 0 | 27 |
| Warmup | 0.400 | 2 | 1 | 1 | 0 | 0 | 0 |
| Recovery | 0.400 | 2 | 1 | 1 | 0 | 0 | 0 |
| Final | 0.400 | 2 | 1 | 1 | 0 | 0 | 0 |

Across steady windows, the median p95 was **18.90 ms**, the highest was **80.08 ms** and the last was **18.48 ms**. The highest window p99 was **172.22 ms**. The last two columns split 503 responses by cause.

The detector had no active or pending work after **124/124** HTTP measurements. All phases combined recorded 108,038 ONNX attempts, 107,942 successes, 107,942 model dispatches, 0 transport or response validation errors and 0 driver drops.

The 69 regular refusals affected 32 chat calls and 37 streams. During minutes 43–44.5, three adjacent windows recorded 9, 29 and 1 refusal. In the middle window 29/900 requests failed (3.22%) and successful requests reached the highest p95 and p99 among steady windows. All 18,000 requests in the last ten minutes succeeded.

Spring AI logged 74 `MessageAggregator` errors for the 37 refused streams. Each trace reported local detection overload. Count 503s from the responses or [admission counters](../../../../OPERATIONS.md#guarded-spring-ai-overload-check). The 100 ms deadline applies to waiting for local inference, while end-to-end latency also includes scheduling, detection, dispatch and reading the response.

## Mixed conversations

The last three columns summarize window p95 values in milliseconds.

| Lane and size | Attempts | Chat OK | Stream OK | Review denied | Median p95 | Max p95 | Last p95 |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| EN · short | 35,730 | 17,866 | 17,864 | 0 | 33.58 | 38.18 | 32.84 |
| EN · medium | 25,011 | 12,505 | 12,506 | 0 | 68.16 | 76.83 | 67.90 |
| EN · long | 14,292 | 7,146 | 7,146 | 0 | 154.13 | 174.00 | 149.80 |
| **EN total** | **75,033** | **37,517** | **37,516** | **0** | — | — | — |
| PT · short | 10,900 | 5,450 | 5,450 | 0 | 107.07 | 114.05 | 103.47 |
| PT · medium | 7,630 | 3,815 | 3,815 | 0 | 202.82 | 222.85 | 193.09 |
| PT · long | 4,360 | 2,180 | 2,180 | 0 | 444.00 | 501.97 | 445.34 |
| **PT total** | **22,890** | **11,445** | **11,445** | **0** | — | — | — |

The Portuguese postal-code turn that failed review 1,093 times in the [original Boot 3 run](../boot3/README.md) passed in warm-up and all 1,090 timed cycles here. The [separate model test](../../MIXED.md) also requires each turn to pass by both call and stream.

## JVM memory (MiB)

| Sample | First | Peak | Latest | Change |
| --- | ---: | ---: | ---: | ---: |
| HTTP steady · heap | 144.81 | 174.25 | 47.25 | -97.56 |
| HTTP steady · RSS | 848.64 | 866.41 | 854.97 | +6.33 |
| Mixed JVM · heap | 83.26 | 105.23 | 61.30 | -21.96 |
| Mixed JVM · RSS | 716.62 | 728.63 | 709.53 | -7.09 |

Peaks are sampled at window boundaries. Both language lanes share the mixed JVM. Each three-size batch contributes one memory sample.

## Performance in ten-minute intervals

Each interval contains 20 consecutive 30-second windows. The latency values are medians of per-window percentiles on successful requests. RSS refers to the HTTP JVM at the last sample of each interval.

| Minutes | Successes | 503 | Median p95 (ms) | Median p99 (ms) | Last RSS (MiB) |
| --- | ---: | ---: | ---: | ---: | ---: |
| 0–10 | 17,992 | 8 | 23.48 | 38.30 | 866.41 |
| 10–20 | 17,994 | 6 | 18.88 | 25.94 | 855.21 |
| 20–30 | 17,990 | 10 | 18.63 | 24.88 | 852.93 |
| 30–40 | 17,997 | 3 | 18.94 | 25.24 | 853.81 |
| 40–50 | 17,958 | 42 | 18.98 | 25.68 | 854.84 |
| 50–60 | 18,000 | 0 | 18.27 | 24.58 | 854.97 |

## How to read this run

We used the same workload, heap sizes and CPU placement as the [Boot 3 baseline](../boot3/README.md). No project builds ran on this cloud host during either complete hour. The framework stack and detection rules changed together. These single runs on a shared machine cannot establish what caused the difference in overload rates.

The [application and workload sources](https://github.com/abrxu/spring-incognito/tree/5eabad4168c1ac3587a6e882f07a2f2152cc69c7/examples/reference) come from `5eabad41`. Both loads ran concurrently in one Linux x86-64 cloud environment, with an AMD EPYC 9V74, a shared four-CPU quota and a 16 GiB memory limit. The application used Temurin 25.0.5.1, the mixed JVM used Temurin 21.0.13.1, and both used ONNX Runtime 1.22.0 and the [pinned models](../../../../ONNX.md). The HTTP application and driver shared logical CPUs 2–3. The mixed JVM ran on 0–1 with nice level 12. Each JVM reported two available processors. Heap limits were 256 MiB for HTTP and 192 MiB for mixed.

- The HTTP service received short synthetic emails at 30 requests/s, alternating regular calls and SSE. It used the Brazilian Portuguese detector, one active inference, four waiting places and a 100 ms admission deadline. The separate burst of 32 simultaneous chat requests tested overload. Health, queue drain, successful response bodies, dispatch counters and both recovery endpoints were checked.
- The [mixed driver](../../MIXED.md) exercised the guarded client in process, using 21 turns per language and local inference in both languages. Review required the expected type and span at every substitution. Repetition measures consistency on these 42 messages. It provides no additional independent examples of detection accuracy.
- Both chat models were in-process stubs. The results exclude external provider latency. A stable RSS sample alone cannot rule out a leak. The driver checks HTTP and SSE outcomes and scans Prometheus for the synthetic email domain and email token prefix. A separate check found neither marker in application logs. These checks cannot rule out other disclosure paths.

For a separate CPU and latency comparison on this same JAR, see [one or two ONNX threads](threads/README.md). The four short runs are excluded from the one-hour figures.

## Verify the archive

See the [combined runner](../../LOAD.md) for current reproduction commands and resource settings. Use the linked source revision to build this particular application. The archived [HTTP windows](http.csv), [mixed windows](mixed.csv) and [warm-up outcomes and drain marker](mixed-stderr.txt) contain no requests or token mappings. From the repository root, run

```sh
d=examples/reference/runs/boot4
python3 examples/reference/soak_status.py "$d/http.csv" --complete 3600
python3 examples/reference/mixed_status.py "$d/mixed.csv" --complete 3600 --log "$d/mixed-stderr.txt"
```
