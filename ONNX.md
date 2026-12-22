# Local detection in Brazilian Portuguese, English and Spanish

The optional `incognito-onnx` module runs a CPU token classifier through Microsoft ONNX Runtime Java 1.22.0. Select the model for the language of the **input**. Spring Boot and Quarkus default to Brazilian Portuguese. Neither detects the language automatically.

| Model key | Class | Upstream | Files | Weight bytes |
|---|---|---|---|---:|
| `pii-br` | `incognito.onnx.PtBrDetector` | [PII-BR](https://huggingface.co/brennocm/PII-BR/tree/42f9202e1431c0daf8f1a8e7ab98db9097a3c280) | `model_int8.onnx` and `vocab.txt` | 194,075,589 |
| `pii-distilbert-en` | `incognito.onnx.EnglishDetector` | [PII DistilBERT v5](https://huggingface.co/ChadTollison/pii-distilbert-v5/tree/65dff25ab51fd09349796ef93223d0f88e9a8951) | `model_quantized.onnx` and `vocab.txt` | 65,848,774 |
| `ner-es` (Java API) | `incognito.onnx.SpanishDetector` | [Spanish name recognition](SPANISH.md#recognize-spanish-names-locally) | `model_quantized.onnx` and `vocab.txt` | 178,451,275 |

In an independent Spring Boot application using `balanced`, each of the two recommended models masked only the email in the [example for its language](#java-usage). When given `Envie para demo@example.org.`, the English model also masked the verb `Envie` as `PERSON`. [Combining both detectors](STARTER.md#both-local-models) runs both on every input and can retain that false positive. The [cross-language diagnostic](onnx/evaluation/cross-language/README.md) measures this on invented PT-BR, English and mixed messages.

## Compare profiles on your messages

[Evaluate labeled examples](onnx/LOCAL-EVALUATION.md) separately for each language. Include messages with no sensitive values and ones with several. Compare `performance` (rules only), `balanced` (rules and a model) and `strict` (adds broader patterns).

- **Coverage** counts labeled spans with every UTF-16 unit masked. Check `exposedUnits` for how much labeled text remains visible.
- **Exact matches** require the right boundaries and type. On the [first synthetic intake run](onnx/evaluation/intake/README.md#first-measurement), `balanced` covered 40/40 PT-BR spans with 35 exact matches and 35/36 English spans with 31 exact matches. Later runs used those cases for regression testing.
- **Excess masking** (`excessUnits`) counts text hidden outside the labels, including words like `Envie` next to a correctly masked email. The `falseAlarms` count only includes unlabeled messages with a detection.

The [first-name evaluation](onnx/FIRST-NAMES.md) measures ambiguous names in both languages, including colors, places and modal verbs.

Measure latency at your expected input lengths and concurrency. The [32–510 token benchmark](PERFORMANCE.md#how-much-does-a-long-prompt-cost) measures serial detection. The [reference application](examples/reference/README.md) exercises HTTP and streaming requests.

## Provision once

Review the [model terms](THIRD-PARTY.md) before downloading. From a checkout with JDK 21 or 25, run one of these commands.

```sh
./setup-models                        # Install the recommended PT-BR and English models
./setup-models pii-br                 # Only Brazilian Portuguese
./setup-models pii-distilbert-en      # Only English
./setup-models ner-es                  # Optional Spanish person recognition
./setup-models --offline              # Verify both cached models without a network request
```

The [setup tool](model-setup/src/main/java/incognito/setup/ModelSetup.java) and both frameworks share `~/.cache/incognito/models/<model>` under the JVM user's home. Setup verifies the weights and vocabulary, including on cache hits. The first online run also caches the Maven distribution and build dependencies required by the offline command. Installing the recommended models takes about 248 MiB for weights. Each managed detector opens **one** model. Installing both does not select a language automatically.

## Install at startup

Version `0.1.0` is unpublished. Run `./mvnw -pl onnx -am install` from the repository root and add `io.github.abrxu:incognito-onnx:0.1.0` alongside your [Spring Boot starter](STARTER.md#optional-local-inference) or [Quarkus extension](QUARKUS.md#enable-a-local-model). The dependency includes the runtime and installer. Model files stay outside the JAR.

| Setting under `incognito` or `quarkus.incognito` | Behavior |
| --- | --- |
| `onnx.enabled=true` | Open the selected local model. Use the `balanced` or `strict` profile for inference. |
| `onnx.model=pii-br` (default) | Select Brazilian Portuguese. Set `onnx.model=pii-distilbert-en` for English. |
| `onnx.download-mode=offline` (default) | Read the cache or the configured directory. A missing model stops initialization. |
| `onnx.download-mode=auto` | On first use of a missing or empty directory, fetch just the selected model from Hugging Face. |
| `onnx.directory=/data/models/pii-br` | Use this exact directory instead of the home cache. Use a separate directory per model. |

The installer downloads the pinned weights and either the PT-BR `tokenizer.json` or the English `vocab.txt`. It derives the PT-BR `vocab.txt` locally. No application text goes to the download host. Allow up to ten minutes per file. Automatic installation needs a writable parent directory and atomic directory moves. A failed download stops initialization. The detector verifies both SHA-256 digests before inference. A partial or corrupt cache stops startup and is left untouched. Check the directory and provision a fresh one if needed.

An explicit offline `onnx.directory` can point to a trusted read-only deployment such as `/data/models/current` with a symlink to a versioned directory. Keep the target stable during startup. The detector still checks both files. For setup, automatic downloads and the default cache, use a real directory and regular files.

For containers and multiple replicas, provision once during the build and keep startup offline. Concurrent cold starts can each transfer the same files. The installer creates private directories on Unix. If the runtime user differs from the build user, grant it read access to the two files and traversal access to parent directories before mounting read-only. For example, use `COPY --chown` with the runtime UID and GID in a container build. Set `onnx.directory` to the deployed model directory.

## Provision during a build

When upgrading build scripts or CI, replace `incognito.model` with `incognito.setup.model` and `incognito.modelDirectory` with `incognito.setup.directory`. Use `-P` for Gradle and `-D` for Maven. The old flags no longer trigger model installation.

At runtime, use `incognito.onnx.model` for a recommended model or `incognito.model.provider` and `incognito.model.name` for a [custom provider](STARTER.md#select-a-named-model).

From the repository root, use JDK 21 or 25 to stage the `0.1.0` artifacts in `examples/target/repository`. These commands skip installation in your global Maven repository.

```sh
./mvnw -pl starter,model-setup -am package
sh examples/verify.sh models
```

**Gradle Kotlin DSL**. Pick a language in the [Gradle example](examples/gradle/build.gradle.kts). The `test` task provisions the model, adds ONNX Runtime and starts Boot with the selected local detector. Use `processResources` to provision only.

```sh
gradle -p examples/gradle -Pincognito.setup.model=pii-br -Pincognito.setup.directory="$PWD/../models/pii-br" test
```

**Maven**. The [reference POM](examples/reference/pom.xml) activates the `incognito-model` profile when you set `incognito.setup.model`. The setup tool runs as a plugin dependency during `generate-resources`. Use `package` instead to build the service too.

```sh
./mvnw -f examples/reference/pom.xml "-Dmaven.repo.local=$PWD/examples/target/repository" \
  "-Dmaven.repo.local.tail=$HOME/.m2/repository" -Dincognito.setup.model=pii-distilbert-en \
  "-Dincognito.setup.directory=$PWD/../models/pii-en" generate-resources
```

Both builds support both model keys. Without a directory override they use `models/<model key>` relative to the consumer project. Without a model key they skip provisioning. Once build dependencies and model files are cached, use `--offline` with Gradle or `-o` with Maven. A missing model fails offline before any download. The PT-BR vocabulary is derived from tokenizer.json in token-ID order. English uses the upstream vocabulary directly.

For external projects install the artifacts with `./mvnw install` and use the [Maven](examples/reference/pom.xml) or [Gradle](examples/gradle/build.gradle.kts) configuration. In Gradle, point the repository for `io.github.abrxu` at `mavenLocal()` after installation. Set the runtime `onnx.directory` to the deployed path. Enable the guarded builder and provide a review policy separately.

To run the detector tests after provisioning both directories above, use

```sh
./mvnw -pl onnx -am test -Dincognito.holdout=true \
  -Dincognito.ptbr.directory="$PWD/../models/pii-br" \
  -Dincognito.en.directory="$PWD/../models/pii-en"
```

## Java usage

After `./setup-models`, use the block for the input language. The two examples run independently.

```java
import incognito.DetectionProfile;
import incognito.Scope;
import incognito.onnx.EnglishDetector;
import incognito.onnx.PtBrDetector;
import java.nio.file.Path;

var models = Path.of(System.getProperty("user.home"), ".cache", "incognito", "models");

try (var local = new PtBrDetector(models.resolve("pii-br"));
     var scope = new Scope()) {
    var detector = DetectionProfile.BALANCED.detector(local);
    var candidate = scope.detectAndProtect("Envie para demo@example.org.", detector);
    // Envie para <EMAIL:…>.
}

try (var local = new EnglishDetector(models.resolve("pii-distilbert-en"));
     var scope = new Scope()) {
    var detector = DetectionProfile.BALANCED.detector(local);
    var candidate = scope.detectAndProtect("Send to demo@example.org.", detector);
    // Send to <EMAIL:…>.
}
```

In a service, reuse a detector until shutdown. Each detector owns one CPU session. The defaults are two intra-op threads and one active inference at a time. Use a separate scope or authorized conversation for each security context. A failure stops processing. The local candidate still requires review. Choose a [guarded client](ADVISOR.md) for reviewed dispatch.

Both detectors enable ONNX Runtime's [`session.x64quantprecision`](https://github.com/microsoft/onnxruntime/blob/v1.22.0/include/onnxruntime/core/session/onnxruntime_session_options_config_keys.h#L122-L126).
On x64 CPUs with AVX2 or AVX-512 and no VNNI, [integer saturation](https://onnxruntime.ai/docs/performance/model-optimizations/quantization.html#when-and-why-do-i-need-to-try-u8u8) can cause the PT-BR model to miss entire names.
ONNX Runtime selects a slower multiplication path on affected CPUs. Check detection quality and latency on the deployment CPU.
Even with the same model hashes, predictions can differ across architectures. In the [OCR sample](onnx/evaluation/ocr/README.md), Linux x64 with AVX2 masked seven more public UTF-16 units in PT-BR Balanced and five more in English Balanced and Strict than macOS Arm64. Both runs covered the same labeled units.

## Parallel calls

The second constructor argument caps simultaneous calls on that session. Both detector classes accept a positive integer. The existing one-argument constructors keep the limit at one.

```java
var model = new PtBrDetector(directory, 4);
var detector = DetectionProfile.BALANCED.detector(model);
```

Reuse the detector for the life of the service. Call `model.close()` at shutdown. Spring manages this when using [the starter](STARTER.md). Keep the scope or conversation separate for each authorized context. The same conversation still permits only one active turn.

Both detector classes accept `incognito.onnx.InferenceLimits` in place of the integer. To try a single CPU thread per ONNX operation with the default queue, use `new InferenceLimits(1).withIntraOpThreads(1)`. To also tune admission, pass the active limit, waiting limit, timeout and positive thread count to the four-argument constructor.

The default queue allows 16 pending callers and one second per admission. Interrupting a waiting caller restores its interrupt status and aborts detection. A native call already in progress can still run to completion. Closing wakes queued callers, rejects new work and waits for active calls before releasing native resources. Repeated close is safe.

The service must still bound outstanding requests and enforce deadlines. See [overload handling and metrics](OPERATIONS.md) for plain Java examples, Spring Boot settings and container load tests.

## Model and rule boundaries

Both detectors combine a cased WordPiece classifier with the original email and CPF baseline. The Brazilian graph uses segment IDs and predicts PERSON, CPF, CNPJ, RG, PHONE, EMAIL, ADDRESS, CEP and DATE_OF_BIRTH. The English graph uses input IDs and attention mask. Its 15 categories include SSN, PASSPORT, DRIVER_LICENSE, CREDIT_CARD, IBAN, IP_ADDRESS, API_KEY, USERNAME and PASSWORD. Its ID_NUMBER label is exposed as DOCUMENT.

The Java tokenizer targets ordinary prose. Spans use Java UTF-16 offsets and expand predictions to whole lexical units. Inputs above 510 WordPieces or lexical units above 100 code points throw. There is no automatic chunking. Tokenization can differ from upstream normalization for unusual formatting, unknown words, special tokens and mixed scripts.

`BALANCED` combines local inference with deterministic rules. `STRICT` adds broader patterns. `PERFORMANCE` only uses the rules. They include common street layouts, labeled documents and birth dates, phone numbers, some separated digits, spoken email separators and obfuscated names. Character views map back to the original UTF-16 spans for restoration. The rules use bounded patterns, contextual cues and short lists of common names. An unknown name or novel spelling can pass through. Numbers can match without checksum validation. A complete structured phone or identifier can override a numeric or `SENSITIVE` guess wholly inside its span. Crossing spans with different types and conflicting structured labels merge into `SENSITIVE`. The general `Detector.combine` behavior is unchanged. A compact 11-digit value can still default to `CPF` without a phone cue. Always distinguish full character coverage from exact span and type accuracy.

The bundled English detector ignores a lone one-to-three-digit `ADDRESS` prediction in selected quantity and HTTP status contexts. It can also ignore a complete status such as `HTTP 503` at a sentence boundary when the model labels it as one or two `ADDRESS` spans. An address cue anywhere in the input or a detection outside the status or count preserves the prediction. Review [the regression examples](onnx/CHALLENGE.md) before relying on any profile.

The [bilingual challenge](onnx/CHALLENGE.md) covers additional attacks on names, addresses, birth dates, grouped identifiers, spoken numbers, IPv4 and IPv6. Structured and spoken-number detectors check invisible separators both as gaps and as interruptions inside a value. Rules recognize common PT-BR and English cues, including some JSON and XML field names. They do not parse arbitrary schemas. An unfamiliar key or a mixed-language transcription can still expose a value.

### Check the 510 WordPiece boundary on guarded calls and streams

[ReviewedStreamingTests](starter/src/test/java/incognito/boot/ReviewedStreamingTests.java) builds a synthetic message of exactly 510 content WordPieces and another of 511 for each pinned vocabulary. Both end in an email address. A [test counter](starter/src/test/java/incognito/boot/WordPieceCounter.java) reads each `vocab.txt` and pads with periods, so the count does not depend on character or word totals. [LongInputBenchmark](onnx/src/test/java/incognito/onnx/LongInputBenchmark.java) separately checks rejection and recovery at the detector.

For a call and for a subscribed stream, the 511-piece message fails with `DETECTION_FAILED`. The review and the recording chat model receive nothing, and the conversation history, mappings and graph stay unchanged. A retry with 510 pieces in the same conversation sends only the approved text with the trailing email protected. Input is never truncated, split or sent to a fallback.

```sh
./setup-models
models="$HOME/.cache/incognito/models"
./mvnw -pl starter -am test -Dtest=ReviewedStreamingTests -Dsurefire.failIfNoSpecifiedTests=false \
  -Dincognito.ptbr.directory="$models/pii-br" \
  -Dincognito.en.directory="$models/pii-distilbert-en"
```

Each directory enables its own test, so one model can be checked alone. Check the Surefire report for `brazilianModelRejectsFiveHundredElevenPiecesAndAcceptsFiveHundredTenOnCallsAndStreams` and `englishModelRejectsFiveHundredElevenPiecesAndAcceptsFiveHundredTenOnCallsAndStreams`. Without the properties they are skipped.

## JVM memory and latency

Model file size is not a RAM budget. The Java process also holds a native runtime, inference buffers and the heap. Native allocations count toward the container memory limit even when `-Xmx` is unchanged. Measure under the intended workload and limit. The following observations are from separate local processes, without a Spring web server or a container limit. RSS snapshots are neither peak usage nor incremental memory requirements.

| Process and workload | Initial RSS | RSS after loading | RSS after benchmark | One worker p50 / p95 | Four workers p50 / p95 |
|---|---:|---:|---:|---:|---:|
| PT-BR, Portuguese development messages | 46 MiB | 490 MiB | 546 MiB | 17.92 / 28.73 ms | 75.69 / 142.83 ms |
| English, 52 English examples | 44 MiB | 227 MiB | 248 MiB | 4.05 / 5.02 ms | 14.58 / 24.29 ms |
| Both on the same English examples, PT-BR added to the warm English process | 44 MiB | 645 MiB | 649 MiB | 18.68 / 24.90 ms | 63.92 / 106.62 ms |

These earlier timings are per detection with `BALANCED` and include waiting for serialized model use. See [current load tests](CONCURRENCY.md) for configurable parallelism. Each English workload runs 20 warmups and 104 measured detections per worker-count setting. The combined configuration runs both models for each input. Its timing gives no evidence of improved accuracy. Select one model when the language is already known.

After [provisioning both models](#provision-once), reproduce the English and combined measurements from the repository root. The RSS probe requires local access to `ps`. See [Portuguese evaluation](onnx/EVALUATION.md) for its separate benchmark, [bilingual comparisons](onnx/BILINGUAL.md) and [English conversations](onnx/ENGLISH-CONVERSATIONS.md) for coverage and failure cases.

```sh
./mvnw -pl onnx -am test-compile
models="$HOME/.cache/incognito/models"
ORT="$HOME/.m2/repository/com/microsoft/onnxruntime/onnxruntime/1.22.0/onnxruntime-1.22.0.jar"
java -Xms64m -Xmx512m \
  -cp "onnx/target/test-classes:onnx/target/classes:core/target/classes:$ORT" \
  incognito.onnx.ModelFootprint "$models/pii-distilbert-en" "$models/pii-br"
```
