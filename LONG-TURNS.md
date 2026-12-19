# Long conversations and local measurements

For general free text, start with `BALANCED` and a model matching the language of the conversation. Supply verified application IDs when a relationship matters. Use explicit bindings for known fields even if a model is present. Keep a local [dispatch policy](ADVISOR.md) for everything sent to a provider.

## What the tests cover

- Six independent [synthetic conversations](onnx/src/test/resources/long-turns), three per language, contain 40 incoming messages each. The scenarios cover diagnostic imaging, a Brazilian credit union, solar installation, a campus exchange, clinic intake and joint savings. Each conversation contains 34 positive messages and six controls. A no-detection refusal leaves history unchanged.
- Another contributor prepared [60 standalone audit messages](onnx/src/test/resources/long-audit) separately, with 20 controls. These stayed out of development until the first revised detector was ready. Both suites are now regression data. The test checks file fingerprints and uniqueness. A separate comparison found no duplicate messages against the earlier text fixtures after removing annotations and normalizing whitespace and case.
- [LongTurnTests](onnx/src/test/java/incognito/onnx/LongTurnTests.java) reconstructs masked ranges from emitted tokens, checks local restoration, and scores raw text separately from trusted bindings. No model receives annotations. Each run starts with an empty conversation per thread or audit row.
- [LongConversationTests](core/src/test/java/incognito/LongConversationTests.java) commits 100 turns in each of two isolated conversations. Each exercises 24 cancellations and retries, 24 confirmations, 48 link replacements, a shared document, aliases and rejection of turn 101. The history test covers 21 positions, two projections and four window sizes.

## Detection without trusted bindings

Coverage means every character of the labeled value was hidden. Exact means the type and both boundaries also matched. A fully hidden value can have an incorrect type. Extra predictions on positive messages also affect precision. A control alarm means at least one prediction on an unlabeled message. Coverage counts the annotated values even when the message was refused.

| Long threads | Covered | Exact | Unmatched predictions | Control alarms |
| --- | ---: | ---: | ---: | ---: |
| PT-BR balanced before | 121/130 | 118 | 15 | 0/18 |
| PT-BR balanced now | 130/130 | 130 | 0 | 0/18 |
| English balanced before | 132/136 | 131 | 18 | 2/18 |
| English balanced now | 136/136 | 135 | 9 | 0/18 |
| PT-BR strict now | 130/130 | 130 | 0 | 0/18 |
| English strict now | 136/136 | 134 | 10 | 0/18 |
| PT-BR rules only | 96/130 | 96 | 0 | 0/18 |
| English rules only | 91/136 | 91 | 0 | 0/18 |

The 13 earlier incomplete values were document references. Ten had partial coverage, three had no coverage. The revised rules recognize additional labeled forms and bounded qualifiers. They still leave unrelated product and release codes alone in the regression cases. Quote handling fixes two Portuguese person spans. Narrow checks for a queue count and a split HTTP status remove the two English control alarms.

| Independent audit, first evaluation | Covered | Exact | Unmatched predictions | Control alarms |
| --- | ---: | ---: | ---: | ---: |
| PT-BR balanced | 29/29 | 29 | 0 | 0/10 |
| English balanced | 30/30 | 30 | 3 | 3/10 |
| PT-BR strict | 29/29 | 29 | 1 | 1/10 |
| English strict | 30/30 | 30 | 5 | 4/10 |
| PT-BR rules only | 20/29 | 20 | 0 | 0/10 |
| English rules only | 20/30 | 20 | 0 | 0/10 |

The previous and revised builds tied on that audit. In English, `BALANCED` incorrectly masked a jar count, a firmware version and a seat count. These remain visible in the regression limits. Synthetic results do not estimate production recall. Use another untouched set from the intended domain before deployment.

## Identity and history

The local fixture notation `#a` and `#b` identifies application subjects. `#a+b` assigns a shared attribute, `!` replaces one subject’s previous link and `#?` leaves ownership unspecified. The tests check the entire set of active links and pending mentions after each committed bound turn. The unbound runs must create no ownership edges or candidate sets.

Across 36 replacements, none of the bound runs changed the wrong owner. All 266 labeled values were covered with trusted bindings in every profile. Three previously rejected strict turns now work because the leading words “For” and “Leave” stay outside a following full name. In this fixture the rules-only run with application bindings matched all 266 values and preserved 22 of 22 ambiguous mentions. The application supplied their context, including the available candidates through prior verified names.

With bindings, `BALANCED` created 21 of 22 pending mentions and `STRICT` created 20. In English the model covered a mixed-language phrase around “Noel” as an address. Strict also masked the verb in “Collect Morgan”. These remain protected without a guessed owner. Eight occurrences of “Dad” were additionally masked in the English balanced run.

The same word illustrates a separate risk in replay. On turn 12 of the savings thread, a new person prediction matched literal text in the preceding window. Replay correctly blocked the turn and rolled back its changes. The benchmark counts this refusal. Never retry by forwarding raw history. Review the context locally before deciding how to continue.

Use `new Conversation(100, 1024)` or `spring.incognito.conversation.max-turns=100` when that capacity is appropriate. The default limit remains 32 committed turns. Shrinking the replay window does not release stored history. The [Java and Boot consumers](examples/README.md) are runnable examples.

## Latency and process memory

These results describe the earlier synchronized implementation. For the current detector and configurable parallelism, see [ONNX load tests and capacity](CONCURRENCY.md).

Local Apple M4, 10 CPUs, 16 GiB, macOS arm64, Microsoft OpenJDK 21.0.10 and ONNX Runtime 1.22.0. The Java runs used `-Xms128m -Xmx128m -XX:+AlwaysPreTouch`. Each detector used one shared session with two intra-op threads. Measurements exclude external providers, networking and weight downloads.

The tables report the median of each statistic across three separate JVMs per configuration unless indicated otherwise. Latency includes beginning a turn, detection, protection, checking up to four recorded messages and committing or rolling back. Short inputs also check that email fragments were removed. These are workload measurements on a developer machine. No service-level target follows from them.

### Six conversations across multiple sectors

The free-text benchmark uses the 102 positive messages per language in their original thread order. It skips controls, uses no application bindings and runs three complete passes per JVM with fresh conversations after 100 warmup turns. Each language has 918 timed attempts across three JVMs. The English history refusal is the same scenario on each pass. Percentiles include the blocked attempts.

| Balanced | p50 ms | p95 ms | p99 ms | Attempts/s | Committed per JVM | Blocked per JVM |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| PT-BR | 13.175 | 18.808 | 22.828 | 75.3 | 306 | 0 |
| English | 4.109 | 5.318 | 6.457 | 240.4 | 303 | 3 |

### Short email turns and concurrency

Four short templates rotate across statements, lab results, enrollment and receipts. Each conversation introduces 100 distinct synthetic email addresses. Each of 12 JVMs warms up for 100 turns, then times eight conversations sequentially and eight across four concurrent callers. Total timed turns equal 19,200. Each caller has its own conversation. Shared neural inference is synchronized. The extra waiting at four callers explains why throughput changes little with a shared model.

| Language and profile | Callers | p50 ms | p95 ms | p99 ms | Turns/s |
| --- | ---: | ---: | ---: | ---: | ---: |
| PT-BR rules | 1 | 0.103 | 0.170 | 0.220 | 8,775 |
| PT-BR rules | 4 | 0.118 | 0.249 | 0.335 | 25,901 |
| PT-BR balanced | 1 | 9.408 | 9.772 | 10.050 | 109 |
| PT-BR balanced | 4 | 30.289 | 55.714 | 56.595 | 111 |
| English rules | 1 | 0.100 | 0.191 | 0.313 | 8,766 |
| English rules | 4 | 0.102 | 0.228 | 0.280 | 27,667 |
| English balanced | 1 | 2.453 | 2.915 | 3.210 | 405 |
| English balanced | 4 | 7.297 | 14.370 | 14.964 | 432 |

Resident set size (RSS) includes the touched heap, VM, native runtime and resident model pages. Snapshots use `ps`. Peak is the largest macOS `/usr/bin/time -l` maximum resident set across three runs, converted from bytes to MiB. Model setup starts inside a running JVM and includes file verification. The startup snapshot was 182 MiB for all four configurations.

| Short-turn process | Setup ms | Loaded MiB | After four callers MiB | Highest peak MiB |
| --- | ---: | ---: | ---: | ---: |
| PT-BR rules | 0.2 | 184 | 202 | 204.9 |
| PT-BR balanced | 878.9 | 621 | 643 | 644.4 |
| English rules | 0.2 | 184 | 212 | 227.6 |
| English balanced | 736.3 | 354 | 375 | 376.7 |

### Spring Boot consumer

A separate smoke measurement used Boot 3.5.14, Spring AI 1.1.8, a guarded `ChatClient` and a fake in-process `ChatModel`. No web server was started. One JVM per mode sent the same synthetic email alone 100 times with one previous message. All 400 requests were checked. The table samples the entire process before Spring, after startup and after 100 calls. Latencies use the last 80 calls. The two-model case uses the [combined detector configuration](STARTER.md). The [packaged examples](examples/README.md) exercise the integration separately with calls and streams.

| Mode | Before MiB | Started MiB | Warm MiB | Start ms | p50 ms | p95 ms |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| Rules | 177 | 238 | 240 | 496 | 0.212 | 0.404 |
| PT-BR | 177 | 667 | 670 | 1,336 | 5.083 | 5.414 |
| English | 177 | 403 | 406 | 1,172 | 2.104 | 2.366 |
| Both | 178 | 779 | 783 | 1,367 | 6.842 | 7.263 |

These snapshots cannot size a container. Budget for JVM heap, native memory, concurrency and the rest of the application. Recheck under the intended CPU and memory limits. The shorter input here explains part of the difference from the thread benchmark. During a separate language mismatch check the English model labeled the Portuguese verb “Envie” as a person. The local policy rejected the unexpected shape before dispatch.

### Replay allocation

The revised check builds the known-value set once per selected window. It keeps no cross-turn cache. In an isolated replay with 100 prior messages and 100 distinct addresses, median latency over four messages went from 27.3 to 15.8 µs, and over twenty from 134.6 to 40.0 µs. Thread allocations per twenty-message replay fell from 524,136 to 42,584 bytes. The test used three interleaved JVMs per version, 1,500 warmups and 2,000 samples per condition. The same address repeated throughout gave an inconclusive timing result for twenty messages, from 18.1 to 22.2 µs. Allocation counters measure bytes allocated per operation, distinct from retained memory.

## Reproduce locally

Run at the repository root with Java 21, the Maven distribution and dependencies cached, and [both pinned models](ONNX.md) already on disk. Tests use loopback only. Independent consumer tests require packaged JARs. The scripts do not download model weights.

```sh
./mvnw -o clean verify -Dincognito.ptbr.directory="$PWD/../models/pii-br" \
  -Dincognito.en.directory="$PWD/../models/pii-en" -Dincognito.holdout=true
sh examples/verify.sh
java -Xms128m -Xmx128m -cp core/target/test-classes:core/target/classes incognito.ReplayBenchmark
```

For each standalone measurement, repeat this block three times. The last argument selects the directory of positive conversation fixtures. Omit it for the concurrent short-email test. Omit the model argument as well for rules-only short turns. Replace `/usr/bin/time -l` with your platform’s memory profiler outside macOS. The benchmark expects a Unix classpath.

```sh
cp="onnx/target/test-classes:onnx/target/classes:core/target/classes"
cp="$cp:$HOME/.m2/repository/com/microsoft/onnxruntime/onnxruntime/1.22.0/onnxruntime-1.22.0.jar"
measure_chat() {
    /usr/bin/time -l java -Xms128m -Xmx128m -XX:+AlwaysPreTouch \
        -cp "$cp" incognito.onnx.ConversationBenchmark "$@"
}
measure_chat pt
measure_chat pt ../models/pii-br
measure_chat en
measure_chat en ../models/pii-en
measure_chat pt ../models/pii-br onnx/src/test/resources/long-turns/pt
measure_chat en ../models/pii-en onnx/src/test/resources/long-turns/en
```
