# Continuous overload up to 12 requests/s per language

Offered schedule per language: 60 seconds at 2 requests/s, 60 at 6, 150 at 12 and 120 at 2 for recovery, offered continuously to each language. The 8/s phase of the first sequence did not overload this host consistently, so this sequence raises the sustained phase to 12/s. The order of settings was default, adjusted, adjusted, default. Every run passed all 28 checks in its `checks.json`. See the [method and checks](../../OVERLOAD.md) for definitions.

```sh
python3 examples/reference/run_overload.py examples/reference/runs/overload-12 --phases 60:2,60:6,150:12,120:2
python3 examples/reference/overload_report.py examples/reference/runs/overload-12 > tables.md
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
| run-1-default | 54% → 66% | 3.8 → 4.8 | 26.6% → 2.5% |
| run-2-adjusted | 60% → 81% | 4.8 → 5.2 | 2.4% → 1.3% |
| run-3-adjusted | 76% → 80% | 5.8 → 3.5 | 1.8% → 0.9% |
| run-4-default | 79% → 78% | 3.5 → 4.8 | 3.0% → 8.3% |

## Results

"Not completed" counts every offered request without the expected response. In all runs these were HTTP 503 admission timeouts: there were no queue-full refusals and no other failures. Each p95 pools the two runs of one setting and covers completed requests from scheduled arrival through the last byte. Throttling and CPU cover the whole container. Queue depth comes from 0.5-second samples of the waiting gauge.

### Offered, completed and successful p95 by phase

| Phase | Requests/s | Seconds | Language | default: offered | completed | not completed | p95 (ms) | adjusted: offered | completed | not completed | p95 (ms) |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 1 | 2 | 60 | PT-BR | 240 | 240 | 0 | 156 | 240 | 240 | 0 | 235 |
| 1 | 2 | 60 | English | 240 | 240 | 0 | 53 | 240 | 240 | 0 | 61 |
| 2 | 6 | 60 | PT-BR | 720 | 720 | 0 | 181 | 720 | 720 | 0 | 199 |
| 2 | 6 | 60 | English | 720 | 720 | 0 | 73 | 720 | 720 | 0 | 61 |
| 3 | 12 | 150 | PT-BR | 3,600 | 2,834 | 766 | 1,178 | 3,600 | 3,600 | 0 | 642 |
| 3 | 12 | 150 | English | 3,600 | 3,600 | 0 | 122 | 3,600 | 3,600 | 0 | 103 |
| 4 | 2 | 120 | PT-BR | 480 | 480 | 0 | 151 | 480 | 480 | 0 | 236 |
| 4 | 2 | 120 | English | 480 | 480 | 0 | 51 | 480 | 480 | 0 | 64 |

### Admission counters by run

| Run | Setting | Language | Offered | Completed | HTTP 503 | Queue full | Admission timeout | Other failures | ONNX attempts | Model dispatches |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 1 | default | PT-BR | 2520 | 2123 | 397 | 0 | 397 | 0 | 2520 | 2123 |
| 1 | default | English | 2520 | 2520 | 0 | 0 | 0 | 0 | 2520 | 2520 |
| 2 | adjusted | PT-BR | 2520 | 2520 | 0 | 0 | 0 | 0 | 2520 | 2520 |
| 2 | adjusted | English | 2520 | 2520 | 0 | 0 | 0 | 0 | 2520 | 2520 |
| 3 | adjusted | PT-BR | 2520 | 2520 | 0 | 0 | 0 | 0 | 2520 | 2520 |
| 3 | adjusted | English | 2520 | 2520 | 0 | 0 | 0 | 0 | 2520 | 2520 |
| 4 | default | PT-BR | 2520 | 2151 | 369 | 0 | 369 | 0 | 2520 | 2151 |
| 4 | default | English | 2520 | 2520 | 0 | 0 | 0 | 0 | 2520 | 2520 |

### Container CPU by phase

| Phase | Requests/s | default: throttled periods | CPU cores | adjusted: throttled periods | CPU cores |
| --- | ---: | ---: | ---: | ---: | ---: |
| 1 | 2 | 2.7% | 0.59 | 0.0% | 0.44 |
| 2 | 6 | 15.1% | 1.15 | 0.1% | 0.91 |
| 3 | 12 | 100.0% | 2.00 | 76.3% | 1.88 |
| 4 | 2 | 1.1% | 0.56 | 0.1% | 0.40 |

### Queue depth by phase

| Phase | Requests/s | Language | default: mean waiting | max waiting | max active | adjusted: mean waiting | max waiting | max active |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 1 | 2 | PT-BR | 0.00 | 0 | 1 | 0.00 | 0 | 1 |
| 1 | 2 | English | 0.00 | 0 | 0 | 0.00 | 0 | 0 |
| 2 | 6 | PT-BR | 0.03 | 2 | 1 | 0.00 | 0 | 2 |
| 2 | 6 | English | 0.00 | 0 | 1 | 0.00 | 0 | 0 |
| 3 | 12 | PT-BR | 10.92 | 13 | 1 | 0.92 | 10 | 2 |
| 3 | 12 | English | 0.08 | 4 | 1 | 0.00 | 0 | 2 |
| 4 | 2 | PT-BR | 0.07 | 10 | 1 | 0.01 | 3 | 2 |
| 4 | 2 | English | 0.00 | 0 | 1 | 0.00 | 0 | 1 |

### Client start lag by phase

| Phase | Requests/s | default: max client start lag (ms) | late starts | adjusted: max client start lag (ms) | late starts |
| --- | ---: | ---: | ---: | ---: | ---: |
| 1 | 2 | 13.6 | 0 | 6.4 | 0 |
| 2 | 6 | 12.2 | 0 | 10.5 | 0 |
| 3 | 12 | 13.0 | 0 | 13.3 | 0 |
| 4 | 2 | 10.5 | 0 | 10.7 | 0 |

### Windows of run 1 (default)

| Window | Req/s | PT offered | PT done | PT 503 | PT p95 | PT waiting max | PT queue full | PT timeout | EN offered | EN done | EN 503 | EN p95 | EN waiting max | EN queue full | EN timeout | Throttled | Periods | CPU cores |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 1 | 2 | 60 | 60 | 0 | 167 | 0 | 0 | 0 | 60 | 60 | 0 | 54 | 0 | 0 | 0 | 3 | 302 | 0.59 |
| 2 | 2 | 60 | 60 | 0 | 165 | 0 | 0 | 0 | 60 | 60 | 0 | 51 | 0 | 0 | 0 | 9 | 299 | 0.62 |
| 3 | 6 | 180 | 180 | 0 | 211 | 2 | 0 | 0 | 180 | 180 | 0 | 83 | 0 | 0 | 0 | 61 | 299 | 1.21 |
| 4 | 6 | 180 | 180 | 0 | 244 | 1 | 0 | 0 | 180 | 180 | 0 | 102 | 0 | 0 | 0 | 59 | 301 | 1.20 |
| 5 | 12 | 360 | 238 | 122 | 1,282 | 13 | 0 | 117 | 360 | 360 | 0 | 270 | 3 | 0 | 0 | 300 | 300 | 2.00 |
| 6 | 12 | 360 | 285 | 75 | 1,170 | 13 | 0 | 75 | 360 | 360 | 0 | 89 | 1 | 0 | 0 | 301 | 301 | 2.00 |
| 7 | 12 | 360 | 251 | 109 | 1,200 | 13 | 0 | 106 | 360 | 360 | 0 | 200 | 4 | 0 | 0 | 300 | 300 | 2.00 |
| 8 | 12 | 360 | 312 | 48 | 1,126 | 13 | 0 | 49 | 360 | 360 | 0 | 84 | 4 | 0 | 0 | 300 | 300 | 2.00 |
| 9 | 12 | 360 | 317 | 43 | 1,128 | 12 | 0 | 50 | 360 | 360 | 0 | 97 | 1 | 0 | 0 | 298 | 298 | 2.00 |
| 10 | 2 | 60 | 60 | 0 | 150 | 10 | 0 | 0 | 60 | 60 | 0 | 47 | 0 | 0 | 0 | 7 | 300 | 0.62 |
| 11 | 2 | 60 | 60 | 0 | 146 | 0 | 0 | 0 | 60 | 60 | 0 | 49 | 0 | 0 | 0 | 0 | 300 | 0.55 |
| 12 | 2 | 60 | 60 | 0 | 146 | 0 | 0 | 0 | 60 | 60 | 0 | 48 | 0 | 0 | 0 | 0 | 298 | 0.55 |
| 13 | 2 | 60 | 60 | 0 | 144 | 0 | 0 | 0 | 60 | 60 | 0 | 49 | 0 | 0 | 0 | 0 | 300 | 0.55 |

### Windows of run 2 (adjusted)

| Window | Req/s | PT offered | PT done | PT 503 | PT p95 | PT waiting max | PT queue full | PT timeout | EN offered | EN done | EN 503 | EN p95 | EN waiting max | EN queue full | EN timeout | Throttled | Periods | CPU cores |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 1 | 2 | 60 | 60 | 0 | 232 | 0 | 0 | 0 | 60 | 60 | 0 | 62 | 0 | 0 | 0 | 0 | 301 | 0.45 |
| 2 | 2 | 60 | 60 | 0 | 236 | 0 | 0 | 0 | 60 | 60 | 0 | 60 | 0 | 0 | 0 | 0 | 299 | 0.45 |
| 3 | 6 | 180 | 180 | 0 | 198 | 0 | 0 | 0 | 180 | 180 | 0 | 61 | 0 | 0 | 0 | 0 | 301 | 0.91 |
| 4 | 6 | 180 | 180 | 0 | 198 | 0 | 0 | 0 | 180 | 180 | 0 | 62 | 0 | 0 | 0 | 1 | 300 | 0.91 |
| 5 | 12 | 360 | 360 | 0 | 321 | 2 | 0 | 0 | 360 | 360 | 0 | 104 | 0 | 0 | 0 | 216 | 300 | 1.86 |
| 6 | 12 | 360 | 360 | 0 | 319 | 1 | 0 | 0 | 360 | 360 | 0 | 99 | 0 | 0 | 0 | 211 | 300 | 1.85 |
| 7 | 12 | 360 | 360 | 0 | 340 | 2 | 0 | 0 | 360 | 360 | 0 | 105 | 0 | 0 | 0 | 225 | 299 | 1.89 |
| 8 | 12 | 360 | 360 | 0 | 373 | 3 | 0 | 0 | 360 | 360 | 0 | 107 | 0 | 0 | 0 | 245 | 300 | 1.93 |
| 9 | 12 | 360 | 360 | 0 | 968 | 10 | 0 | 0 | 360 | 360 | 0 | 109 | 0 | 0 | 0 | 301 | 301 | 2.00 |
| 10 | 2 | 60 | 60 | 0 | 236 | 3 | 0 | 0 | 60 | 60 | 0 | 64 | 0 | 0 | 0 | 0 | 300 | 0.41 |
| 11 | 2 | 60 | 60 | 0 | 235 | 0 | 0 | 0 | 60 | 60 | 0 | 62 | 0 | 0 | 0 | 0 | 299 | 0.40 |
| 12 | 2 | 60 | 60 | 0 | 234 | 0 | 0 | 0 | 60 | 60 | 0 | 64 | 0 | 0 | 0 | 0 | 301 | 0.40 |
| 13 | 2 | 60 | 60 | 0 | 230 | 0 | 0 | 0 | 60 | 60 | 0 | 60 | 0 | 0 | 0 | 0 | 299 | 0.40 |

### Windows of run 3 (adjusted)

| Window | Req/s | PT offered | PT done | PT 503 | PT p95 | PT waiting max | PT queue full | PT timeout | EN offered | EN done | EN 503 | EN p95 | EN waiting max | EN queue full | EN timeout | Throttled | Periods | CPU cores |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 1 | 2 | 60 | 60 | 0 | 233 | 0 | 0 | 0 | 60 | 60 | 0 | 60 | 0 | 0 | 0 | 0 | 270 | 0.44 |
| 2 | 2 | 60 | 60 | 0 | 234 | 0 | 0 | 0 | 60 | 60 | 0 | 61 | 0 | 0 | 0 | 0 | 273 | 0.45 |
| 3 | 6 | 180 | 180 | 0 | 206 | 0 | 0 | 0 | 180 | 180 | 0 | 62 | 0 | 0 | 0 | 0 | 301 | 0.93 |
| 4 | 6 | 180 | 180 | 0 | 197 | 0 | 0 | 0 | 180 | 180 | 0 | 60 | 0 | 0 | 0 | 0 | 298 | 0.90 |
| 5 | 12 | 360 | 360 | 0 | 309 | 2 | 0 | 0 | 360 | 360 | 0 | 101 | 0 | 0 | 0 | 211 | 300 | 1.84 |
| 6 | 12 | 360 | 360 | 0 | 302 | 2 | 0 | 0 | 360 | 360 | 0 | 97 | 0 | 0 | 0 | 198 | 300 | 1.81 |
| 7 | 12 | 360 | 360 | 0 | 306 | 2 | 0 | 0 | 360 | 360 | 0 | 95 | 0 | 0 | 0 | 207 | 300 | 1.83 |
| 8 | 12 | 360 | 360 | 0 | 324 | 2 | 0 | 0 | 360 | 360 | 0 | 97 | 0 | 0 | 0 | 213 | 300 | 1.85 |
| 9 | 12 | 360 | 360 | 0 | 385 | 3 | 0 | 0 | 360 | 360 | 0 | 108 | 0 | 0 | 0 | 263 | 302 | 1.96 |
| 10 | 2 | 60 | 60 | 0 | 236 | 2 | 0 | 0 | 60 | 60 | 0 | 62 | 0 | 0 | 0 | 2 | 268 | 0.43 |
| 11 | 2 | 60 | 60 | 0 | 233 | 0 | 0 | 0 | 60 | 60 | 0 | 64 | 0 | 0 | 0 | 1 | 268 | 0.40 |
| 12 | 2 | 60 | 60 | 0 | 237 | 0 | 0 | 0 | 60 | 60 | 0 | 64 | 0 | 0 | 0 | 0 | 274 | 0.40 |
| 13 | 2 | 60 | 60 | 0 | 242 | 0 | 0 | 0 | 60 | 60 | 0 | 64 | 0 | 0 | 0 | 0 | 280 | 0.40 |

### Windows of run 4 (default)

| Window | Req/s | PT offered | PT done | PT 503 | PT p95 | PT waiting max | PT queue full | PT timeout | EN offered | EN done | EN 503 | EN p95 | EN waiting max | EN queue full | EN timeout | Throttled | Periods | CPU cores |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 1 | 2 | 60 | 60 | 0 | 156 | 0 | 0 | 0 | 60 | 60 | 0 | 52 | 0 | 0 | 0 | 10 | 300 | 0.57 |
| 2 | 2 | 60 | 60 | 0 | 154 | 0 | 0 | 0 | 60 | 60 | 0 | 53 | 0 | 0 | 0 | 10 | 302 | 0.58 |
| 3 | 6 | 180 | 180 | 0 | 130 | 0 | 0 | 0 | 180 | 180 | 0 | 59 | 0 | 0 | 0 | 24 | 299 | 1.09 |
| 4 | 6 | 180 | 180 | 0 | 135 | 0 | 0 | 0 | 180 | 180 | 0 | 64 | 0 | 0 | 0 | 37 | 300 | 1.09 |
| 5 | 12 | 360 | 286 | 74 | 1,178 | 13 | 0 | 71 | 360 | 360 | 0 | 153 | 3 | 0 | 0 | 301 | 301 | 2.00 |
| 6 | 12 | 360 | 293 | 67 | 1,175 | 13 | 0 | 68 | 360 | 360 | 0 | 89 | 0 | 0 | 0 | 300 | 300 | 2.00 |
| 7 | 12 | 360 | 286 | 74 | 1,181 | 12 | 0 | 73 | 360 | 360 | 0 | 90 | 1 | 0 | 0 | 298 | 298 | 2.00 |
| 8 | 12 | 360 | 282 | 78 | 1,184 | 13 | 0 | 77 | 360 | 360 | 0 | 88 | 0 | 0 | 0 | 300 | 300 | 2.00 |
| 9 | 12 | 360 | 284 | 76 | 1,177 | 12 | 0 | 79 | 360 | 360 | 0 | 104 | 1 | 0 | 0 | 302 | 302 | 2.00 |
| 10 | 2 | 60 | 60 | 0 | 155 | 10 | 0 | 1 | 60 | 60 | 0 | 52 | 0 | 0 | 0 | 11 | 298 | 0.62 |
| 11 | 2 | 60 | 60 | 0 | 150 | 0 | 0 | 0 | 60 | 60 | 0 | 52 | 0 | 0 | 0 | 4 | 300 | 0.55 |
| 12 | 2 | 60 | 60 | 0 | 154 | 0 | 0 | 0 | 60 | 60 | 0 | 51 | 0 | 0 | 0 | 2 | 300 | 0.54 |
| 13 | 2 | 60 | 60 | 0 | 152 | 0 | 0 | 0 | 60 | 60 | 0 | 52 | 0 | 0 | 0 | 2 | 301 | 0.54 |

