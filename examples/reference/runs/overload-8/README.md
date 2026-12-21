# Continuous overload up to 8 requests/s per language

Offered schedule per language: 60 seconds at 2 requests/s, 60 at 4, 90 at 6, 150 at 8 and 120 at 2 for recovery, offered continuously to each language (`--phases 60:2,60:4,90:6,150:8,120:2`, the default). These are the rates of the [one-hour comparison](../../../../PERFORMANCE.md#choosing-onnx-concurrency-for-longer-messages) that drained queues between windows. The order of settings was default, adjusted, adjusted, default. Every run passed all 28 checks in its `checks.json`. See the [method and checks](../../OVERLOAD.md) for definitions.

```sh
python3 examples/reference/run_overload.py examples/reference/runs/overload-8
python3 examples/reference/overload_report.py examples/reference/runs/overload-8 > tables.md
```

## Environment

| Item | Value |
| --- | --- |
| Host | Apple M4, 10 logical CPUs, macOS-26.4-arm64-arm-64bit |
| Container | Docker 29.8.2, Linux 7.2.12-orbstack-00394-gbecdd6130068 aarch64, `--cpus 2` (`cpu.max` 200000 100000), 3072 MiB with no swap |
| JVM | OpenJDK Runtime Environment Temurin-25.0.5.1+2 (build 25.0.5.1+2-LTS), `-Xms256m -Xmx256m -XX:+AlwaysPreTouch` per service |
| Application | Spring Boot 4.2.1 reference service with the `messages` profile, JAR SHA-256 `c1920e77e2e3d1c321dc4aa4cd7eb9333c84977209fc6eff62bc945e0711754b` |
| Settings | default: `intra-op-threads=2`, `max-concurrent-inferences=1`. adjusted: `1` and `2`. Both: `max-pending-inferences=16`, `queue-timeout=1s` |
| Fixtures | 11 medium or long synthetic messages per language, SHA-256 `2c93146f28ad43c2…` (PT-BR) and `a2a4c2843deb520d…` (English) |

The Mac was shared with other work. Each run recorded the host's idle CPU share, one-minute load average and the CPU use of other containers before and after the run (`top` and `docker stats`). Both ends of each run are shown.

| Run | Host idle | Load average (1 min) | Other containers CPU |
| --- | ---: | ---: | ---: |
| run-1-default | 77% → 79% | 5.9 → 5.2 | 1.7% → 1.3% |
| run-2-adjusted | 82% → 79% | 5.1 → 3.6 | 1.2% → 1.1% |
| run-3-adjusted | 91% → 78% | 3.6 → 5.1 | 12.2% → 8.8% |
| run-4-default | 78% → 83% | 5.5 → 3.8 | 3.7% → 1.1% |

## Results

"Not completed" counts every offered request without the expected response. In all runs these were HTTP 503 admission timeouts: there were no queue-full refusals and no other failures. Each p95 pools the two runs of one setting and covers completed requests from scheduled arrival through the last byte. Throttling and CPU cover the whole container. Queue depth comes from 0.5-second samples of the waiting gauge.

### Offered, completed and successful p95 by phase

| Phase | Requests/s | Seconds | Language | default: offered | completed | not completed | p95 (ms) | adjusted: offered | completed | not completed | p95 (ms) |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 1 | 2 | 60 | PT-BR | 240 | 240 | 0 | 170 | 240 | 240 | 0 | 263 |
| 1 | 2 | 60 | English | 240 | 240 | 0 | 58 | 240 | 240 | 0 | 70 |
| 2 | 4 | 60 | PT-BR | 480 | 480 | 0 | 670 | 480 | 480 | 0 | 582 |
| 2 | 4 | 60 | English | 480 | 480 | 0 | 177 | 480 | 480 | 0 | 197 |
| 3 | 6 | 90 | PT-BR | 1,080 | 1,078 | 2 | 574 | 1,080 | 1,080 | 0 | 346 |
| 3 | 6 | 90 | English | 1,080 | 1,080 | 0 | 117 | 1,080 | 1,080 | 0 | 106 |
| 4 | 8 | 150 | PT-BR | 2,400 | 2,337 | 63 | 936 | 2,400 | 2,072 | 328 | 1,467 |
| 4 | 8 | 150 | English | 2,400 | 2,400 | 0 | 141 | 2,400 | 2,400 | 0 | 371 |
| 5 | 2 | 120 | PT-BR | 480 | 480 | 0 | 207 | 480 | 480 | 0 | 262 |
| 5 | 2 | 120 | English | 480 | 480 | 0 | 67 | 480 | 480 | 0 | 74 |

### Admission counters by run

| Run | Setting | Language | Offered | Completed | HTTP 503 | Queue full | Admission timeout | Other failures | ONNX attempts | Model dispatches |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 1 | default | PT-BR | 2340 | 2281 | 59 | 0 | 59 | 0 | 2340 | 2281 |
| 1 | default | English | 2340 | 2340 | 0 | 0 | 0 | 0 | 2340 | 2340 |
| 2 | adjusted | PT-BR | 2340 | 2340 | 0 | 0 | 0 | 0 | 2340 | 2340 |
| 2 | adjusted | English | 2340 | 2340 | 0 | 0 | 0 | 0 | 2340 | 2340 |
| 3 | adjusted | PT-BR | 2340 | 2012 | 328 | 0 | 328 | 0 | 2340 | 2012 |
| 3 | adjusted | English | 2340 | 2340 | 0 | 0 | 0 | 0 | 2340 | 2340 |
| 4 | default | PT-BR | 2340 | 2334 | 6 | 0 | 6 | 0 | 2340 | 2334 |
| 4 | default | English | 2340 | 2340 | 0 | 0 | 0 | 0 | 2340 | 2340 |

### Container CPU by phase

| Phase | Requests/s | default: throttled periods | CPU cores | adjusted: throttled periods | CPU cores |
| --- | ---: | ---: | ---: | ---: | ---: |
| 1 | 2 | 7.1% | 0.60 | 0.2% | 0.48 |
| 2 | 4 | 37.2% | 1.31 | 13.2% | 0.98 |
| 3 | 6 | 26.9% | 1.27 | 8.5% | 1.08 |
| 4 | 8 | 53.1% | 1.65 | 61.0% | 1.68 |
| 5 | 2 | 4.0% | 0.58 | 0.0% | 0.42 |

### Queue depth by phase

| Phase | Requests/s | Language | default: mean waiting | max waiting | max active | adjusted: mean waiting | max waiting | max active |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 1 | 2 | PT-BR | 0.00 | 0 | 1 | 0.00 | 0 | 1 |
| 1 | 2 | English | 0.00 | 0 | 0 | 0.00 | 0 | 0 |
| 2 | 4 | PT-BR | 0.19 | 3 | 1 | 0.04 | 2 | 2 |
| 2 | 4 | English | 0.00 | 1 | 1 | 0.00 | 0 | 2 |
| 3 | 6 | PT-BR | 0.26 | 6 | 1 | 0.04 | 2 | 2 |
| 3 | 6 | English | 0.01 | 1 | 1 | 0.00 | 0 | 1 |
| 4 | 8 | PT-BR | 1.10 | 9 | 1 | 3.11 | 9 | 2 |
| 4 | 8 | English | 0.07 | 4 | 1 | 0.17 | 7 | 2 |
| 5 | 2 | PT-BR | 0.01 | 3 | 1 | 0.00 | 1 | 2 |
| 5 | 2 | English | 0.00 | 0 | 1 | 0.00 | 0 | 1 |

### Client start lag by phase

| Phase | Requests/s | default: max client start lag (ms) | late starts | adjusted: max client start lag (ms) | late starts |
| --- | ---: | ---: | ---: | ---: | ---: |
| 1 | 2 | 23.6 | 0 | 7.3 | 0 |
| 2 | 4 | 14.6 | 0 | 26.9 | 0 |
| 3 | 6 | 23.7 | 0 | 15.6 | 0 |
| 4 | 8 | 94.3 | 0 | 74.9 | 0 |
| 5 | 2 | 16.2 | 0 | 18.1 | 0 |

### Windows of run 1 (default)

| Window | Req/s | PT offered | PT done | PT 503 | PT p95 | PT waiting max | PT queue full | PT timeout | EN offered | EN done | EN 503 | EN p95 | EN waiting max | EN queue full | EN timeout | Throttled | Periods | CPU cores |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 1 | 2 | 60 | 60 | 0 | 176 | 0 | 0 | 0 | 60 | 60 | 0 | 63 | 0 | 0 | 0 | 21 | 266 | 0.58 |
| 2 | 2 | 60 | 60 | 0 | 166 | 0 | 0 | 0 | 60 | 60 | 0 | 52 | 0 | 0 | 0 | 26 | 255 | 0.60 |
| 3 | 4 | 120 | 120 | 0 | 204 | 0 | 0 | 0 | 120 | 120 | 0 | 117 | 0 | 0 | 0 | 66 | 297 | 1.10 |
| 4 | 4 | 120 | 120 | 0 | 628 | 2 | 0 | 0 | 120 | 120 | 0 | 148 | 1 | 0 | 0 | 90 | 299 | 1.19 |
| 5 | 6 | 180 | 180 | 0 | 225 | 1 | 0 | 0 | 180 | 180 | 0 | 95 | 0 | 0 | 0 | 55 | 299 | 1.20 |
| 6 | 6 | 180 | 180 | 0 | 656 | 4 | 0 | 0 | 180 | 180 | 0 | 236 | 1 | 0 | 0 | 128 | 301 | 1.43 |
| 7 | 6 | 180 | 180 | 0 | 370 | 2 | 0 | 0 | 180 | 180 | 0 | 91 | 0 | 0 | 0 | 74 | 301 | 1.25 |
| 8 | 8 | 240 | 190 | 50 | 1,288 | 9 | 0 | 50 | 240 | 240 | 0 | 270 | 3 | 0 | 0 | 269 | 299 | 1.92 |
| 9 | 8 | 240 | 231 | 9 | 1,064 | 8 | 0 | 9 | 240 | 240 | 0 | 241 | 4 | 0 | 0 | 197 | 300 | 1.76 |
| 10 | 8 | 240 | 240 | 0 | 311 | 4 | 0 | 0 | 240 | 240 | 0 | 77 | 1 | 0 | 0 | 102 | 300 | 1.50 |
| 11 | 8 | 240 | 240 | 0 | 135 | 0 | 0 | 0 | 240 | 240 | 0 | 59 | 0 | 0 | 0 | 71 | 300 | 1.43 |
| 12 | 8 | 240 | 240 | 0 | 280 | 2 | 0 | 0 | 240 | 240 | 0 | 92 | 1 | 0 | 0 | 171 | 300 | 1.68 |
| 13 | 2 | 60 | 60 | 0 | 161 | 0 | 0 | 0 | 60 | 60 | 0 | 56 | 0 | 0 | 0 | 10 | 269 | 0.56 |
| 14 | 2 | 60 | 60 | 0 | 150 | 0 | 0 | 0 | 60 | 60 | 0 | 47 | 0 | 0 | 0 | 16 | 263 | 0.55 |
| 15 | 2 | 60 | 60 | 0 | 211 | 0 | 0 | 0 | 60 | 60 | 0 | 65 | 0 | 0 | 0 | 12 | 273 | 0.56 |
| 16 | 2 | 60 | 60 | 0 | 228 | 0 | 0 | 0 | 60 | 60 | 0 | 61 | 0 | 0 | 0 | 14 | 283 | 0.59 |

### Windows of run 2 (adjusted)

| Window | Req/s | PT offered | PT done | PT 503 | PT p95 | PT waiting max | PT queue full | PT timeout | EN offered | EN done | EN 503 | EN p95 | EN waiting max | EN queue full | EN timeout | Throttled | Periods | CPU cores |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 1 | 2 | 60 | 60 | 0 | 270 | 0 | 0 | 0 | 60 | 60 | 0 | 71 | 0 | 0 | 0 | 0 | 301 | 0.47 |
| 2 | 2 | 60 | 60 | 0 | 249 | 0 | 0 | 0 | 60 | 60 | 0 | 63 | 0 | 0 | 0 | 0 | 301 | 0.46 |
| 3 | 4 | 120 | 120 | 0 | 224 | 0 | 0 | 0 | 120 | 120 | 0 | 65 | 0 | 0 | 0 | 0 | 299 | 0.74 |
| 4 | 4 | 120 | 120 | 0 | 805 | 2 | 0 | 0 | 120 | 120 | 0 | 242 | 0 | 0 | 0 | 85 | 304 | 1.20 |
| 5 | 6 | 180 | 180 | 0 | 236 | 0 | 0 | 0 | 180 | 180 | 0 | 75 | 0 | 0 | 0 | 9 | 296 | 1.00 |
| 6 | 6 | 180 | 180 | 0 | 226 | 0 | 0 | 0 | 180 | 180 | 0 | 65 | 0 | 0 | 0 | 8 | 300 | 0.98 |
| 7 | 6 | 180 | 180 | 0 | 219 | 0 | 0 | 0 | 180 | 180 | 0 | 64 | 0 | 0 | 0 | 6 | 301 | 1.01 |
| 8 | 8 | 240 | 240 | 0 | 221 | 0 | 0 | 0 | 240 | 240 | 0 | 65 | 0 | 0 | 0 | 30 | 300 | 1.24 |
| 9 | 8 | 240 | 240 | 0 | 285 | 1 | 0 | 0 | 240 | 240 | 0 | 94 | 0 | 0 | 0 | 46 | 299 | 1.31 |
| 10 | 8 | 240 | 240 | 0 | 382 | 2 | 0 | 0 | 240 | 240 | 0 | 114 | 0 | 0 | 0 | 92 | 300 | 1.46 |
| 11 | 8 | 240 | 240 | 0 | 479 | 3 | 0 | 0 | 240 | 240 | 0 | 145 | 0 | 0 | 0 | 132 | 301 | 1.55 |
| 12 | 8 | 240 | 240 | 0 | 413 | 3 | 0 | 0 | 240 | 240 | 0 | 113 | 0 | 0 | 0 | 114 | 299 | 1.50 |
| 13 | 2 | 60 | 60 | 0 | 255 | 1 | 0 | 0 | 60 | 60 | 0 | 72 | 0 | 0 | 0 | 0 | 300 | 0.41 |
| 14 | 2 | 60 | 60 | 0 | 253 | 0 | 0 | 0 | 60 | 60 | 0 | 74 | 0 | 0 | 0 | 0 | 301 | 0.41 |
| 15 | 2 | 60 | 60 | 0 | 273 | 0 | 0 | 0 | 60 | 60 | 0 | 70 | 0 | 0 | 0 | 0 | 299 | 0.42 |
| 16 | 2 | 60 | 60 | 0 | 256 | 0 | 0 | 0 | 60 | 60 | 0 | 70 | 0 | 0 | 0 | 0 | 300 | 0.42 |

### Windows of run 3 (adjusted)

| Window | Req/s | PT offered | PT done | PT 503 | PT p95 | PT waiting max | PT queue full | PT timeout | EN offered | EN done | EN 503 | EN p95 | EN waiting max | EN queue full | EN timeout | Throttled | Periods | CPU cores |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 1 | 2 | 60 | 60 | 0 | 238 | 0 | 0 | 0 | 60 | 60 | 0 | 63 | 0 | 0 | 0 | 0 | 289 | 0.45 |
| 2 | 2 | 60 | 60 | 0 | 339 | 0 | 0 | 0 | 60 | 60 | 0 | 123 | 0 | 0 | 0 | 2 | 286 | 0.53 |
| 3 | 4 | 120 | 120 | 0 | 465 | 1 | 0 | 0 | 120 | 120 | 0 | 159 | 0 | 0 | 0 | 21 | 297 | 0.92 |
| 4 | 4 | 120 | 120 | 0 | 655 | 1 | 0 | 0 | 120 | 120 | 0 | 220 | 0 | 0 | 0 | 52 | 298 | 1.07 |
| 5 | 6 | 180 | 180 | 0 | 221 | 0 | 0 | 0 | 180 | 180 | 0 | 66 | 0 | 0 | 0 | 2 | 300 | 0.98 |
| 6 | 6 | 180 | 180 | 0 | 409 | 1 | 0 | 0 | 180 | 180 | 0 | 104 | 0 | 0 | 0 | 27 | 301 | 1.06 |
| 7 | 6 | 180 | 180 | 0 | 561 | 2 | 0 | 0 | 180 | 180 | 0 | 176 | 0 | 0 | 0 | 101 | 301 | 1.43 |
| 8 | 8 | 240 | 192 | 48 | 1,581 | 9 | 0 | 44 | 240 | 240 | 0 | 445 | 3 | 0 | 0 | 299 | 302 | 2.00 |
| 9 | 8 | 240 | 182 | 58 | 1,567 | 9 | 0 | 56 | 240 | 240 | 0 | 282 | 1 | 0 | 0 | 301 | 301 | 2.00 |
| 10 | 8 | 240 | 134 | 106 | 2,174 | 9 | 0 | 112 | 240 | 240 | 0 | 825 | 7 | 0 | 0 | 296 | 296 | 2.00 |
| 11 | 8 | 240 | 133 | 107 | 1,977 | 9 | 0 | 107 | 240 | 240 | 0 | 546 | 3 | 0 | 0 | 300 | 300 | 2.00 |
| 12 | 8 | 240 | 231 | 9 | 1,250 | 9 | 0 | 9 | 240 | 240 | 0 | 196 | 1 | 0 | 0 | 218 | 301 | 1.79 |
| 13 | 2 | 60 | 60 | 0 | 245 | 1 | 0 | 0 | 60 | 60 | 0 | 63 | 0 | 0 | 0 | 1 | 279 | 0.41 |
| 14 | 2 | 60 | 60 | 0 | 292 | 0 | 0 | 0 | 60 | 60 | 0 | 78 | 0 | 0 | 0 | 0 | 280 | 0.45 |
| 15 | 2 | 60 | 60 | 0 | 258 | 0 | 0 | 0 | 60 | 60 | 0 | 81 | 0 | 0 | 0 | 0 | 276 | 0.43 |
| 16 | 2 | 60 | 60 | 0 | 266 | 0 | 0 | 0 | 60 | 60 | 0 | 63 | 0 | 0 | 0 | 0 | 273 | 0.42 |

### Windows of run 4 (default)

| Window | Req/s | PT offered | PT done | PT 503 | PT p95 | PT waiting max | PT queue full | PT timeout | EN offered | EN done | EN 503 | EN p95 | EN waiting max | EN queue full | EN timeout | Throttled | Periods | CPU cores |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 1 | 2 | 60 | 60 | 0 | 163 | 0 | 0 | 0 | 60 | 60 | 0 | 51 | 0 | 0 | 0 | 13 | 272 | 0.57 |
| 2 | 2 | 60 | 60 | 0 | 174 | 0 | 0 | 0 | 60 | 60 | 0 | 61 | 0 | 0 | 0 | 18 | 305 | 0.63 |
| 3 | 4 | 120 | 120 | 0 | 684 | 2 | 0 | 0 | 120 | 120 | 0 | 216 | 0 | 0 | 0 | 167 | 295 | 1.57 |
| 4 | 4 | 120 | 120 | 0 | 922 | 3 | 0 | 0 | 120 | 120 | 0 | 177 | 0 | 0 | 0 | 120 | 301 | 1.36 |
| 5 | 6 | 180 | 178 | 2 | 997 | 6 | 0 | 2 | 180 | 180 | 0 | 131 | 0 | 0 | 0 | 111 | 299 | 1.38 |
| 6 | 6 | 180 | 180 | 0 | 266 | 2 | 0 | 0 | 180 | 180 | 0 | 105 | 0 | 0 | 0 | 84 | 300 | 1.29 |
| 7 | 6 | 180 | 180 | 0 | 124 | 0 | 0 | 0 | 180 | 180 | 0 | 52 | 0 | 0 | 0 | 31 | 298 | 1.07 |
| 8 | 8 | 240 | 236 | 4 | 967 | 8 | 0 | 4 | 240 | 240 | 0 | 163 | 1 | 0 | 0 | 210 | 302 | 1.79 |
| 9 | 8 | 240 | 240 | 0 | 535 | 4 | 0 | 0 | 240 | 240 | 0 | 97 | 1 | 0 | 0 | 144 | 300 | 1.61 |
| 10 | 8 | 240 | 240 | 0 | 293 | 3 | 0 | 0 | 240 | 240 | 0 | 88 | 1 | 0 | 0 | 106 | 298 | 1.51 |
| 11 | 8 | 240 | 240 | 0 | 498 | 4 | 0 | 0 | 240 | 240 | 0 | 102 | 1 | 0 | 0 | 142 | 301 | 1.61 |
| 12 | 8 | 240 | 240 | 0 | 590 | 5 | 0 | 0 | 240 | 240 | 0 | 125 | 1 | 0 | 0 | 182 | 300 | 1.72 |
| 13 | 2 | 60 | 60 | 0 | 182 | 3 | 0 | 0 | 60 | 60 | 0 | 56 | 0 | 0 | 0 | 6 | 300 | 0.56 |
| 14 | 2 | 60 | 60 | 0 | 270 | 0 | 0 | 0 | 60 | 60 | 0 | 108 | 0 | 0 | 0 | 22 | 301 | 0.73 |
| 15 | 2 | 60 | 60 | 0 | 168 | 0 | 0 | 0 | 60 | 60 | 0 | 58 | 0 | 0 | 0 | 9 | 298 | 0.58 |
| 16 | 2 | 60 | 60 | 0 | 153 | 0 | 0 | 0 | 60 | 60 | 0 | 51 | 0 | 0 | 0 | 3 | 301 | 0.53 |

