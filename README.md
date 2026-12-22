# Incognito JVM

[![Java 21+](https://img.shields.io/badge/Java-21%2B-2463a6)](#compatibility)
[![CI matrix on JDK 21 and 25](https://img.shields.io/badge/CI-JDK_21_%26_25-7351b1)](.github/workflows/verify.yml)
[![Apache License 2.0](https://img.shields.io/badge/License-Apache_2.0-096b5c)](LICENSE)

**Replace sensitive values with typed tokens before sending a prompt to an AI model.** Incognito JVM keeps the mapping in your application. Use plain Java, Spring Boot, Spring AI or Quarkus. Optional local models detect personal data in Brazilian Portuguese and English. [Spanish rules](SPANISH.md) work without model files. For additional names, use the [optional Spanish NER adapter](SPANISH.md#recognize-spanish-names-locally).

[Try it locally](#try-it-locally) · [Spring Boot quickstart](QUICKSTART.md) · [Integrations](#compatibility) · [Offline demo](demo/README.md) · [PT-BR and English results](#verify-both-languages)

## What does the provider see?

![Before, the application has a reminder for Ana Solmar at Oficina Aurora with an email, CNPJ and contract number. After, the same instruction contains PERSON, EMAIL, ORGANIZATION, CNPJ and DOCUMENT tokens.](demo/before-after.svg)

In this [invoice test](spring-ai/src/test/java/incognito/springai/InvoicePromptTests.java), `Ana Solmar (ana@example.org)` becomes `<PERSON:77a9…> (<EMAIL:4fb8…>)`. The application labels five fields directly, so it needs no detection model. The test checks that Spring AI receives five distinct tokens and none of the original values. The data is synthetic and the illustration shortens token IDs.

<details>
<summary>Show the Spring AI record and call</summary>

```java
@ProtectedPrompt("Draft an invoice reminder for {contact} ({email}) at {company}, CNPJ {taxId}, contract {contract}.")
public record BillingRequest(
        @Sensitive("PERSON") String contact,
        @Sensitive("EMAIL") String email,
        @Sensitive("ORGANIZATION") String company,
        @Sensitive("CNPJ") String taxId,
        @Sensitive("DOCUMENT") String contract) {}
```

Pass a populated `BillingRequest` and a dedicated, tool-free `ChatModel` to the [structured adapter](USAGE.md#structured-spring-ai-calls).

```java
try (var scope = new Scope()) {
    var response = new ProtectedChat(model).call(scope, request);
    return response.getResult().getOutput().getText();
}
```

The application assigns the `ORGANIZATION` label explicitly. The adapter leaves the response pseudonymized. Trusted application code can restore selected values locally while the scope is open.

</details>

## Try it locally

The Java core needs only `java.base` at runtime. The [plain Java example](examples/plain/src/test/java/example/TryItLocallyTests.java) compares five synthetic cases using an in-memory provider. It needs no models, API keys or AI service.

Use JDK 21 or 25 on Unix with `curl`, `unzip` and either `sha256sum` or `shasum`. Run both commands from the repository root. The wrapper downloads Maven and dependencies on first use.

```sh
./mvnw -q -pl core -am package -DskipTests
sh examples/verify.sh plain
```

Compare **ES off** and **ES on**. By default the email becomes a token but the DNI stays visible, so local review blocks the message. With [Spanish rules](SPANISH.md) enabled, the same DNI becomes `<DOCUMENT>` and the message passes review. The local reply restores only the email. [See how to read the table](examples/README.md#plain-java-in-two-commands), including the PT-BR and English OCR cases and a DNI/RG conflict.

<details>
<summary>Try a single email in JShell</summary>

After building the core above, run

```sh
jshell --class-path core/target/incognito-core-0.1.0.jar
```

Paste this synthetic example into JShell.

```java
import incognito.Detector;
import incognito.Scope;

try (var scope = new Scope()) {
    var message = scope.detectAndProtect("Send to ana@example.org.", Detector.baseline());
    System.out.println(message.text());
}
```

Expect `Send to <EMAIL:…>.` with a fresh 32-digit hexadecimal ID. Closing the scope drops the mapping. The baseline recognizes only email and CPF patterns. It leaves unmatched text unchanged. Keep real prompts, candidates and mappings out of logs.

</details>

## Compatibility

**Build 0.1.0 from source.** The artifacts are not yet on Maven Central. See the [release checklist](RELEASE.md). Run `./mvnw install` from the repository root to install the Java and Spring modules locally. The [Quarkus extension](QUARKUS.md) has a separate install command. Use Maven group `io.github.abrxu` and version `0.1.0`. When switching to Central, [check for local overrides](RELEASE.md#verify-the-published-version).

| Integration | Maven artifact | Tested with |
| --- | --- | --- |
| [Java core](USAGE.md) | `incognito-core` | JDK 21 and 25 |
| [Spring Boot](STARTER.md) | `incognito-spring-boot-starter` | Spring Boot 4.2.1 |
| [Spring AI](ADVISOR.md) | `incognito-spring-ai` | Spring AI 2.1.1 |
| [Quarkus](QUARKUS.md) | `incognito-quarkus` | Quarkus 3.40.2.1 on the JVM (experimental) |

<details>
<summary>Add the locally installed Java core to Maven or Gradle</summary>

In Maven, add this dependency to your application's [POM](examples/plain/pom.xml).

```xml
<dependency>
    <groupId>io.github.abrxu</groupId>
    <artifactId>incognito-core</artifactId>
    <version>0.1.0</version>
</dependency>
```

In Gradle Kotlin DSL, use `implementation("io.github.abrxu:incognito-core:0.1.0")` with [local repository resolution](examples/gradle/README.md#add-to-an-existing-application).

</details>

The Spring Boot starter includes the Spring AI adapter. See the [Maven](examples/README.md), [Gradle](examples/gradle/README.md) and [Kotlin](examples/kotlin/README.md) examples. The JARs target Java 21. [CI](.github/workflows/verify.yml) runs the JVM tests and packaged examples on JDK 21 and 25.

For Boot 3 and Spring AI 1.1, use the [previous integration](https://github.com/abrxu/incognito-jvm/tree/5426616a8b981e55de1071f65e9b4136a7f94d86) in a separate checkout. When upgrading, check the [configuration prefix](STARTER.md#configuration-prefix) and [migration guide](SPRING-PRACTICES.md#upgrading-a-host-application).

## What if users type the message?

Local rules and optional ONNX models find sensitive spans in free text. The [guarded Spring AI client](ADVISOR.md) requires your application to review the **entire candidate** locally. It stops dispatch on zero matches, detection failure, overload or denied review.

> **Detection can miss sensitive data.** An email can become a token while a name stays visible. The remaining context can still identify someone. Treat prompts and responses as sensitive even after pseudonymization.

Direct model calls, independently built clients, embeddings, retrieval, external memory and logs are outside this guard. Check the [migration tests](examples/boot/README.md) for each route in an existing service. For multi-turn chat, a [conversation](CONVERSATIONS.md) can reuse references and distinguish two people with the same name. Resolving an identity never authorizes disclosure.

### Use Spring Boot without a chat model

Add the [starter](STARTER.md) and enable local rules in `application.properties`. The [minimal Boot example](examples/local/README.md) also shows how to exclude Spring AI.

```properties
incognito.pseudonymization.enabled=true
incognito.profile=performance
```

Inject `incognito.boot.Pseudonymizer` and open a scope per request.

```java
try (var scope = new Scope()) {
    var candidate = pseudonymizer.protect(scope, "Email demo@example.org.");
    // candidate.text() contains "Email <EMAIL:…>."
}
```

The local bean never sends a request. Review the result before using it. See [YAML, custom rules and bean overrides](STARTER.md#local-pseudonymization).

### Bring it to Spring AI

Add the [starter](STARTER.md), provide a dedicated `ChatModel` and enable the guarded builder. This example uses the rules-only profile for one fixed input format.

```properties
incognito.advisor.enabled=true
incognito.profile=performance
```

Declare a local `incognito.springai.DispatchReview` bean. This policy accepts exactly one email token and rejects any extra text.

```java
@Bean
DispatchReview review() {
    return candidate -> candidate.matches("<EMAIL:[0-9a-f]{32}>");
}
```

Inject the Boot-managed `ChatClient.Builder` for both calls and streams.

```java
var client = builder.build();
var reply = client.prompt().user("desk1234@example.org").call().content();
var events = client.prompt().user("desk1234@example.org").stream().content();
```

The stream starts on subscription. Return `events` from a streaming endpoint or subscribe once. The [runnable service](examples/reference/README.md) includes a [controller](examples/reference/src/main/java/example/reference/ChatController.java), local ONNX inference, a bounded queue and Prometheus.

### Add Spanish fields

For [selected Spanish names, identifiers and contact details](SPANISH.md), enable `incognito.spanish.enabled=true` in Spring Boot or `quarkus.incognito.spanish.enabled=true` in Quarkus. In plain Java use `Detector.combine(profile.detector(local), Detector.spanish())`. These rules are off by default. They add to the chosen profile and do not activate a client or select a language automatically.

On [96 independent messages from eight Spanish-speaking settings](onnx/evaluation/spanish/README.md), the first opt-in rules increased coverage from 16 to 36 of 90 labeled values. Most names in conversation still escaped detection. Review the full candidate before sending it.

### Choose a local model

Add `io.github.abrxu:incognito-onnx:0.1.0`. After reviewing the [model terms](THIRD-PARTY.md), run `./setup-models` from the checkout as the application user to cache both models. For PT-BR only, run `./setup-models pii-br`.

Use the following settings in `application.properties` for PT-BR. For English, add `onnx.model=pii-distilbert-en` under your framework's prefix.

| Framework | Local pseudonymizer settings |
| --- | --- |
| [Spring Boot](STARTER.md#optional-local-inference) | `incognito.pseudonymization.enabled=true`<br>`incognito.profile=balanced`<br>`incognito.onnx.enabled=true` |
| [Quarkus](QUARKUS.md#enable-a-local-model) | `quarkus.incognito.profile=balanced`<br>`quarkus.incognito.onnx.enabled=true` |

The `balanced` profile combines rules with a local detector. The `strict` profile adds broader rules. Evaluate [coverage and false positives](onnx/CHALLENGE.md) on representative inputs before choosing a profile.

Startup reads local files by default. You can also [install a model at startup](ONNX.md#install-at-startup) or [provision it during a Maven or Gradle build](ONNX.md#provision-during-a-build). To use another model format, register a [ModelProvider](core/src/main/java/incognito/ModelProvider.java) and select it in [Spring Boot](STARTER.md#select-a-named-model) or [Quarkus](QUARKUS.md#select-a-named-model).

## Verify both languages

The [intake benchmark](onnx/evaluation/intake/README.md) used 80 synthetic messages, with 30 positive examples and 10 controls per language. These results use `balanced` with the pinned local models. **Covered** means every character of a labeled value was masked. **Exact** also requires matching the annotated boundaries and type.

| Evaluation | PT-BR covered | PT-BR exact | English covered | English exact |
| --- | ---: | ---: | ---: | ---: |
| First run on unseen inputs | 40/40 | 35/40 | 35/36 | 31/36 |
| Regression on the same inputs | 40/40 | 35/40 | 36/36 | 32/36 |

The first run missed an uppercase English name. These examples informed later rule changes, so only the first run tested unseen inputs. Models wrote and reviewed the labels without human adjudication. The sample uses invalid tax IDs and no Brazilian phone numbers. It cannot predict production coverage.

The [OCR sample](onnx/evaluation/ocr/README.md) adds 96 synthetic rows with broken labels, dropped spaces and letter-digit confusions. On the [first run](onnx/evaluation/ocr/README.md#first-measurement), `balanced` fully covered 43/60 PT-BR and 30/44 English values. After tuning numeric field rules on these rows, [regression tests](onnx/evaluation/ocr/README.md#regression-after-adding-labeled-numeric-fields) show 54/60 and 36/44 fully covered. Both runs flagged 7/14 and 9/14 controls respectively.

On [160 independent OCR forms](onnx/evaluation/ocr-holdout/README.md), `balanced` improved from 67 to 71 fully covered PT-BR values out of 102, and from 70 to 73 English values out of 85. No form had more excess masking. The profile still left some sensitive text visible on 25/56 positive PT-BR forms and 12/56 English forms. Review every message before dispatch.

On [144 lines rendered and read by Tesseract](onnx/evaluation/scans/README.md), those gains
were smaller. One additional PT-BR birth date was covered by the rules. Model-backed coverage
stayed unchanged across core revisions. With reduced print size, `balanced` covered 27/32
PT-BR and 28/32 English values. All four incomplete English lines still had detections.

### Run the tests and offline demo

Check the JVM modules and [packaged Java and Boot examples](examples/README.md) with local stubs and synthetic data. No model files or provider credentials are needed.

```sh
./mvnw clean verify
sh examples/verify.sh
```

To run the model suites and generate the [offline replay](demo/README.md), use the default model cache.

```sh
./setup-models
./mvnw clean verify -Dincognito.ptbr.directory="$HOME/.cache/incognito/models/pii-br" \
  -Dincognito.en.directory="$HOME/.cache/incognito/models/pii-distilbert-en" -Dincognito.holdout=true
```

Open `demo/target/incognito-jvm.html`. Select **Conversation** to compare request JSON before and after a clarification. Select **Blocked** to see a local rejection with zero requests. The replay records a loopback server with scripted replies.

With dependencies cached, add `-o` to Maven. See [model qualification](CONTRIBUTING.md#add-or-review-detection-evidence) for a command that checks for skipped suites and [conversation tests](onnx/TURNS.md#coverage-of-every-explicit-name-mention) for name coverage across turns.

## Choose an integration

| Goal | Start here |
| --- | --- |
| Protect known fields without inference | [Java core and annotated records](USAGE.md) |
| Inject a local pseudonymizer with CDI | [Quarkus extension](QUARKUS.md) · [Quarkus with just the Java core](examples/quarkus/README.md) |
| Configure a detector or bring your own | [Spring Boot starter](STARTER.md) · [ONNX models](ONNX.md) |
| Review prompts and handle streaming | [Advisor](ADVISOR.md) · [Streaming](STREAMING.md) |
| Allow one pre-authorized lookup | [Tool calling](TOOLS.md) |
| Resolve ambiguous names and corrections | [Contextual identity](CONVERSATIONS.md) · [Long conversations](LONG-TURNS.md) |
| Size a deployment and handle overload | [Load tests](PERFORMANCE.md) · [Bilingual soak](examples/reference/MIXED.md) · [Operations](OPERATIONS.md) · [Concurrency](CONCURRENCY.md) |

## Contributing

For security issues, [request a private channel](SECURITY.md) before sharing details.

See [Contributing](CONTRIBUTING.md) for focused tests and a minimal report. Try [adding a language rule](examples/plain/LANGUAGES.md) or start with the [backlog](BACKLOG.md) and [test conventions](SPRING-PRACTICES.md). Include a synthetic example, expected protected spans and a regression test. Never submit real prompts, originals, token mappings, credentials, model weights or production logs.

Incognito JVM is independent of the Spring and Quarkus teams. The code is licensed under [Apache-2.0](LICENSE). Models and dependencies have [separate terms](THIRD-PARTY.md).
