# One or two ONNX threads in the HTTP service?

With one thread, the whole workload used **2.60 cores on average**, down from **3.39** with two threads (23% less). The median of the 20 window p50s rose from **14.1 to 18.7 ms**. The corresponding median p95s were 25.2 and 26.1 ms. Both settings kept up with most of the offered traffic. The short runs do not establish a reliable difference in rare overloads.

Keep the two-thread default when typical response time matters. On CPU-constrained hosts, test `incognito.onnx.intra-op-threads=1` with representative message lengths. This setting controls workers within an operation. The [queue and concurrency settings](../../../../../STARTER.md#optional-local-inference) are independent.

## Measured runs

| Run | Threads | Regular OK / 9,000 | Regular 503 | Burst 503 / 32 | Median p50 (ms) | Median p95 (ms) | Highest p95 (ms) | Mean cores |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| [1](run-1.csv) | 2 | 9,000 | 0 | 27 | 13.750 | 22.950 | 35.42 | 3.385 |
| [2](run-2.csv) | 1 | 9,000 | 0 | 27 | 18.330 | 24.455 | 33.64 | 2.595 |
| [3](run-3.csv) | 1 | 8,998 | 2 | 27 | 19.040 | 26.320 | 31.94 | 2.613 |
| [4](run-4.csv) | 2 | 9,000 | 0 | 27 | 14.395 | 25.895 | 39.74 | 3.404 |

Both regular 503 responses came from a full queue. All four runs passed recovery, final probes and drain checks. No driver dropped requests or observed transport or validation errors. All 33,558 mixed attempts passed review.

| Run | HTTP launch on 2026-12-19 (UTC) | Wall time (s) | CPU time (s) | Mixed attempts | Peak sampled HTTP RSS (MiB) |
| --- | ---: | ---: | ---: | ---: | ---: |
| 1 | 10:46:08 | 310.591 | 1,051.344 | 8,148 | 866.82 |
| 2 | 10:51:18 | 309.114 | 802.028 | 8,589 | 871.42 |
| 3 | 10:56:27 | 308.985 | 807.304 | 8,421 | 872.20 |
| 4 | 11:01:36 | 309.177 | 1,052.407 | 8,400 | 904.20 |

## Measurement

These four five-minute runs used the exact application JAR, models, heap sizes, CPU placement, one active inference, four queue slots, 100 ms admission timeout and local chat stub from the [Boot 4 hour](../README.md). The service received 30 short synthetic messages per second, alternating chat and SSE. A separate JVM repeated the same 42 bilingual turns. Only the HTTP service binds Spring configuration. The [mixed driver](../../../src/test/java/example/reference/MixedLoad.java) constructs both detectors directly and keeps their defaults.

Each run started fresh JVMs. We used two threads, one, one and two in that order so each setting ran once in each half. The p50 and p95 columns are medians of the ten regular windows' individual percentiles. Each window lasts 30 seconds and excludes the separate 32-request burst and the probes. Latency covers successful responses through their final byte. The CSV links include every HTTP phase.

The CPU numerator is the change in user plus system time for completed child processes of a Python wrapper (`resource.getrusage(resource.RUSAGE_CHILDREN)`). The denominator is elapsed wall time around the launcher (`time.monotonic()`). Each measurement includes both JVMs, the HTTP driver, startup, warm-up, verification and shutdown. CPU use is for the entire workload. RSS is for the service JVM only and is sampled at the end of each steady window.

## Reproduce

Follow the [build instructions](../../../LOAD.md) with the revision and model files in the [Boot 4 run record](../README.md). That archived JAR predates the configuration migration. The command below uses its original prefix. With a current build use `-Dincognito.onnx.intra-op-threads` instead. Set `JAVA_25` and `JAVA_21` to the corresponding Java executables. From the repository root, use Bash on a Linux host with the listed logical CPUs available. Use a new output directory and an environment without other JVM overrides.

```bash
set -e
out=$(mktemp -d)
echo "$out"
for item in 1-2 2-1 3-1 4-2; do
  threads=${item#*-}
  time -p env JAVA_TOOL_OPTIONS="-Dspring.incognito.onnx.intra-op-threads=$threads" \
    python3 examples/reference/run_load.py ../models "$out/run-$item" --seconds 300 \
      --http-java "$JAVA_25" --mixed-java "$JAVA_21" \
      --http-cpus 2,3 --mixed-cpus 0,1 --mixed-nice 12
done
```

For a shell estimate of the average cores used per run, add the user and system seconds from `time -p` and divide by real seconds. To check the four archived HTTP files, run

```sh
for csv in examples/reference/runs/boot4/threads/run-*.csv; do
  python3 examples/reference/soak_status.py "$csv" --complete 300 || exit 1
done
```
