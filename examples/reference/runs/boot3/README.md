# One hour under load · Boot 3

**Complete** · Both drivers exited successfully and passed their completion checks.

Build **Spring Boot 3.5.14 · Spring AI 1.1.8** · Application JAR SHA-256 `9db57b667351b4c64b84f19341545299e035a0a14bb1fa3bf724a9135f8b39d9`

Steady HTTP served **107,998 of 108,000** requests (99.9981%) at **29.9994 successes/s**. During steady traffic the service returned 2 empty 503 responses. The mixed test logged **1,093 review denials** across 98,217 attempts.

![Steady HTTP p95 and 503 counts, plus English and Brazilian Portuguese attempt p95 by size](windows.png)

The line charts show the 95th percentile (p95) for each window. HTTP latency covers scheduling through the final byte of successful responses. Mixed latency includes review denials. All p95 summaries describe individual windows.

## Measured intervals

| Workload | Driver launch (UTC) | Windows | Window (s) | Elapsed (s) | Attempts/s |
| --- | ---: | ---: | ---: | ---: | ---: |
| HTTP steady | 2026-12-19 07:26:24 | 120 | 30.000–30.003 | 3,600.004 | 30.00 |
| English | 2026-12-19 07:26:24 | 60 | 59.201–60.863 | 3,600.922 | 20.90 |
| Brazilian Portuguese | 2026-12-19 07:26:24 | 60 | 57.220–62.583 | 3,601.489 | 6.37 |

HTTP elapsed time sums steady windows, excluding probes, the burst and gaps between samples. Each mixed lane reports its own latest elapsed time. The [run record](provenance.json) lists driver launch and finish times, exit codes, source revision and JAR digest.

## HTTP and server-sent events

| Phase | Seconds | Offered | Chat OK | SSE OK | 503 | Timeout | Queue full |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| Steady | 3,600.004 | 108,000 | 53,999 | 53,999 | 2 | 2 | 0 |
| Burst | 0.148 | 32 | 4 | 0 | 28 | 2 | 26 |
| Warmup | 0.400 | 2 | 1 | 1 | 0 | 0 | 0 |
| Recovery | 0.400 | 2 | 1 | 1 | 0 | 0 | 0 |
| Final | 0.400 | 2 | 1 | 1 | 0 | 0 | 0 |

Across steady windows, the median p95 was **18.71 ms**, the highest was **40.42 ms** and the last was **39.52 ms**. The highest window p99 was **85.07 ms**. The last two columns split 503 responses by cause.

The detector had no active or pending work after **124/124** HTTP measurements. All phases combined recorded 108,038 ONNX attempts, 108,008 successes, 108,008 model dispatches, 0 transport or response validation errors and 0 driver drops.

One regular chat request and one stream exceeded the admission deadline. The rejected stream produced two Spring AI `MessageAggregator` error traces for a single HTTP 503. The traces reported local overload. Use the [admission counters](../../../../OPERATIONS.md#guarded-spring-ai-overload-check) to count refusals.

## Mixed conversations

The last three columns summarize window p95 values in milliseconds.

| Lane and size | Attempts | Chat OK | Stream OK | Review denied | Median p95 | Max p95 | Last p95 |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| EN · short | 35,840 | 17,920 | 17,920 | 0 | 33.50 | 38.66 | 33.08 |
| EN · medium | 25,088 | 12,544 | 12,544 | 0 | 67.16 | 73.81 | 69.37 |
| EN · long | 14,336 | 7,168 | 7,168 | 0 | 153.55 | 164.04 | 153.34 |
| **EN total** | **75,264** | **37,632** | **37,632** | **0** | — | — | — |
| PT · short | 10,930 | 5,466 | 5,464 | 0 | 104.89 | 112.82 | 108.01 |
| PT · medium | 7,651 | 3,825 | 3,826 | 0 | 202.38 | 223.59 | 201.66 |
| PT · long | 4,372 | 1,640 | 1,639 | 1,093 | 443.98 | 471.25 | 428.77 |
| **PT total** | **22,953** | **10,931** | **10,929** | **1,093** | — | — | — |

## JVM memory (MiB)

| Sample | First | Peak | Latest | Change |
| --- | ---: | ---: | ---: | ---: |
| HTTP steady · heap | 39.75 | 173.60 | 34.28 | -5.47 |
| HTTP steady · RSS | 893.54 | 909.63 | 909.63 | +16.09 |
| Mixed JVM · heap | 97.78 | 105.78 | 74.73 | -23.05 |
| Mixed JVM · RSS | 715.92 | 729.63 | 725.42 | +9.50 |

Peaks are sampled at window boundaries. Both language lanes share the mixed JVM. Each three-size batch contributes one memory sample.

## Performance in ten-minute intervals

Each interval contains 20 consecutive 30-second windows. The latency values are medians of per-window percentiles on successful requests. RSS refers to the HTTP JVM at the last sample of each interval.

| Minutes | Successes | 503 | Median p95 (ms) | Median p99 (ms) | Last RSS (MiB) |
| --- | ---: | ---: | ---: | ---: | ---: |
| 0–10 | 18,000 | 0 | 20.04 | 28.98 | 908.20 |
| 10–20 | 18,000 | 0 | 18.35 | 25.38 | 909.50 |
| 20–30 | 18,000 | 0 | 19.07 | 24.92 | 898.95 |
| 30–40 | 18,000 | 0 | 18.41 | 24.80 | 906.52 |
| 40–50 | 18,000 | 0 | 17.73 | 23.45 | 907.09 |
| 50–60 | 17,998 | 2 | 19.27 | 27.25 | 909.63 |

## How to read this run

This baseline predates the fixes in [the corrected Boot 3 branch](https://github.com/abrxu/incognito-jvm/tree/5426616a8b981e55de1071f65e9b4136a7f94d86). We used the [combined launcher](https://github.com/abrxu/incognito-jvm/blob/43e36755a904b0dbab9d478a5156b2825de3f4a4/examples/reference/run_load.py) with the original packaged app, unmodified driver and test classes. No project builds ran during this complete hour.

An earlier run on the same application ended when the cloud session restarted. It produced 73 complete steady windows in 36.5 minutes, with 390 HTTP 503s in 65,700 regular attempts. It shared resources with project builds. Those windows are excluded from all totals here. The overload counts describe separate conditions.

One long PT-BR message (line 18) failed review once per cycle, starting at warm-up. A model prediction inside a labeled postal code changed the protected type. The code was covered but the exact template failed. The review gate prevented the call and kept its history unchanged. See the [postal fragment regression](../../../../core/src/test/java/incognito/DetectionProfileTests.java).

The [application and workload sources](https://github.com/abrxu/incognito-jvm/tree/f76582b1bffd988308d87b784fa9225a653192dd/examples/reference) come from `f76582b1`. Both loads ran concurrently in one Linux x86-64 cloud environment, with an AMD EPYC 9V74, a shared four-CPU quota and a 16 GiB memory limit. The application used Temurin 25.0.5.1, the mixed JVM used Temurin 21.0.13.1, and both used ONNX Runtime 1.22.0 and the [pinned models](../../../../ONNX.md). The HTTP application and driver shared logical CPUs 2–3. The mixed JVM ran on 0–1 with nice level 12. Each JVM reported two available processors. Heap limits were 256 MiB for HTTP and 192 MiB for mixed.

- The HTTP service received short synthetic emails at 30 requests/s, alternating regular calls and SSE. It used the Brazilian Portuguese detector, one active inference, four waiting places and a 100 ms admission deadline. The separate burst of 32 simultaneous chat requests tested overload. Health, queue drain, successful response bodies, dispatch counters and both recovery endpoints were checked.
- The [mixed driver](../../MIXED.md) exercised the guarded client in process, using 21 turns per language and local inference in both languages. Review required the expected type and span at every substitution. Repetition measures consistency on these 42 messages. It provides no additional independent examples of detection accuracy.
- Both chat models were in-process stubs. The results exclude external provider latency. A stable RSS sample alone cannot rule out a leak. The driver checks HTTP and SSE outcomes and scans Prometheus for the synthetic email domain and email token prefix. A separate check found neither marker in application logs. These checks cannot rule out other disclosure paths.

## Verify the archive

See the [combined runner](../../LOAD.md) for current reproduction commands and resource settings. Use the linked source revision to build this particular application. The archived [HTTP windows](http.csv), [mixed windows](mixed.csv) and [warm-up outcomes and drain marker](mixed-stderr.txt) contain no requests or token mappings. From the repository root, run

```sh
d=examples/reference/runs/boot3
python3 examples/reference/soak_status.py "$d/http.csv" --complete 3600
python3 examples/reference/mixed_status.py "$d/mixed.csv" --complete 3600 --log "$d/mixed-stderr.txt"
```
