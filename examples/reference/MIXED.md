# Bilingual conversation stability

## What ran

The [driver](src/test/java/example/reference/MixedLoad.java) runs two workers in one JVM. One uses the PT-BR detector and one uses the English detector. Each waits for a response or a local refusal before starting another turn. Both use the `balanced` profile, one ONNX session per language, one active inference per session and two intra-op threads per session. The faster worker completes more cycles.

Each worker repeats seven independent three-turn conversations. The [Portuguese](src/test/resources/mixed/pt.txt) and [English](src/test/resources/mixed/en.txt) files contain 42 unique synthetic messages with 91 labeled spans across both languages. They cover appointments, payments, school records, shared contact details, deliveries and corrections. Six messages form two email-only control conversations. Each language has 10 short messages (under 30 whitespace-separated words), 7 medium (30–99) and 4 long (100 or more). Observed lengths span 11–139 words.

A real Spring AI `ChatClient` and `IncognitoAdvisor` alternate synchronous calls and Reactor streams. Each message switches modes on the next cycle. A local `ChatModel` returns `OK` in one response or two chunks. The driver replays at most one previously approved user turn in the same conversation. It checks the exact content and order of the protected messages, the completed response and the committed history. A review denial must leave the history unchanged and the model untouched.

The local reviewer knows the expected answer in advance. It removes the synthetic annotations from the input, then requires the protected output to match the complete expected template after replacing random token IDs with their types. A missed span, extra masking, a wrong boundary or an incorrect type can all trigger a denial. Two tokens of the same type normalize to the same placeholder. This check cannot establish who owns either token. The reviewer is a test oracle and cannot be used as a general free-text policy.

Before timing, one cycle per language establishes the expected outcome for every line. All six control turns must pass. A denial on any other line during warm-up becomes an expected denial on every subsequent pass and contributes to `review_denied`. A change in any outcome, an unexpected failure or an inference still active or queued after the run fails the test. This checks repeatability. Repeating the same 42 messages adds no independent evidence about detection accuracy, identity linking or performance on new data.

The separate [model regression test](src/test/java/example/reference/MixedLoadTests.java) runs when both `incognito.ptbr.directory` and `incognito.en.directory` are set for the reference tests. It checks each of the 42 turns twice, once by call and once by stream. Every protected message must match the complete annotated template. A consistent denial fails this check even if the load test finishes successfully.

## Reproduce

Use JDK 21 and provision both [pinned models](../../ONNX.md) under `../models/pii-br` and `../models/pii-en`. Follow the [reference build instructions](README.md) from the repository root. The workload itself requires no network access.

```sh
./mvnw -pl starter -am package
sh examples/verify.sh reference
target="$PWD/examples/reference/target"
fixtures="$target/test-classes/mixed"
java -Xms160m -Xmx192m -XX:ActiveProcessorCount=2 -XX:+ExitOnOutOfMemoryError \
  -Dlogback.configurationFile="$fixtures/quiet.xml" \
  -Dloader.path="$target/test-classes/" \
  -Dloader.main=example.reference.MixedLoad \
  -cp "$target/incognito-reference-0.1.0-SNAPSHOT.jar" \
  org.springframework.boot.loader.launch.PropertiesLauncher \
  "$PWD/../models" "$fixtures" 3600 > "$target/mixed.csv" 2> "$target/mixed.log"
```

Use `8` in place of `3600` for a smoke test. Check the exit status and the final `Both lanes finished and drained` line on stderr. The benchmark-only [logging configuration](src/test/resources/mixed/quiet.xml) keeps framework logs out of the CSV. It suppresses expected aggregation errors for denied streams. Warm-up outcomes and uncaught failures still go to stderr. Never use the benchmark logging configuration in the application.

The recorded run used Linux x86-64, OpenJDK 21.0.13.1 and ONNX Runtime 1.22.0. A separate cgroup capped the benchmark at 1.5 CPUs and 2 GiB of memory with swap disabled for that group. CPU weight was 25 and nice level was 10 on a shared four-vCPU host. The JVM ran as an unprivileged user with isolated networking. Apply equivalent resource controls externally when comparing runs. `ActiveProcessorCount` alone does not enforce a CPU quota.

## Monitor a run

The read-only Python 3 helper can inspect a local copy or run on the test host. Use separate output files per run and keep the driver's exit status. A live snapshot ignores any unfinished window in each language, including a partially written final line. The first sample may take a minute after warm-up.

```sh
python3 examples/reference/mixed_status.py "$target/mixed.csv"
```

After the Java process exits successfully, verify the requested duration and stderr drain marker. Supply the actual seconds argument, such as `8` for the smoke test. The default log path replaces `.csv` with `.log`. Pass `--log PATH` for a separate stderr file.

```sh
python3 examples/reference/mixed_status.py "$target/mixed.csv" --complete 3600
```

The helper checks per-size counters, complete 10/7/4 cycles, monotone percentiles and consecutive windows. Final verification also requires both languages to reach the requested time and exactly one final drain marker. A failure exits nonzero. Check the process exit status independently since cleanup can still fail after the marker.

Each lane's `attempts_per_s` includes review denials. `last_p95_ms` lists the latest short, medium and long p95s in that order. JVM maxima use sampled values across both lanes and can miss peaks. A live snapshot cannot establish whether a worker is still running. For the helper's regression checks, run `python3 -m unittest discover -s examples/reference -p 'test_*.py'`.

## Reading the CSV

- A window closes at the end of the first complete 21-turn cycle at or beyond its minute boundary. `elapsed_s` counts from the common start and `window_s` measures the actual interval. The final cycle can run past 3,600 seconds.
- Each window contains three rows for each language, one per size. Check `attempts = chat_ok + stream_ok + review_denied`. The rows from the two workers can interleave. Use one copy of `window_s` per language and window.
- Latency uses nearest-rank percentiles per window and size. It includes local review, rejected attempts, history checks and consumption of the entire reply. It excludes conversation construction and disposal. The CSV cannot provide a pooled p95, success-only latency or time to first token.
- `heap_mib`, `rss_mib` and `live_threads` are JVM-wide snapshots repeated on all three rows at each sampling instant. `cpu_s` and `gc_ms` are cumulative process CPU time and reported collector time including startup and warm-up. Never sum these values across rows. RSS uses Linux `/proc/self/status` and is reported as `-1` where unavailable.

The [HTTP and SSE tests](../../PERFORMANCE.md) use a separate Spring Boot service with short synthetic addresses. This hour exercises Java calls, streaming and conversation state inside a single process. It excludes sockets, real provider latency, tool calls, production logging, client cancellations and open-loop arrival bursts. Measure those costs under the target deployment before setting a traffic budget.
