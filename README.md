# Incognito JVM

Incognito JVM **replaces sensitive details about people and companies with typed tokens before a prompt reaches an external AI provider**. Keep names, email addresses, tax IDs and contract numbers in your application while the model works with the rest of the request.

Run the Java core on its own, use [Incognito for Spring](STARTER.md) with Spring Boot and Spring AI, or inject a pseudonymizer with [Incognito for Quarkus](QUARKUS.md). Detection runs in the same JVM. Optional local models support Brazilian Portuguese and English without a separate inference service.

**Pre-release · Local snapshots only** · Java 21 bytecode · Tested on JDK 21 and 25 · [Apache-2.0](LICENSE)

[Início rápido em português](INICIO.md) · [Kotlin](examples/kotlin/README.md) · [Gradle](examples/gradle/README.md) · [Maven](STARTER.md) · [Quarkus JVM](QUARKUS.md) · [Migrate a client](examples/boot/README.md) · [Run the service](examples/reference/README.md) · [Explore conversations](CONVERSATIONS.md) · [Read the measurements](PERFORMANCE.md)

## What does the provider see?

Suppose a billing team wants an AI assistant to draft a reminder. The application already knows which fields identify the contact, company and contract. It can label those fields directly, without a detection model.

**Inside the application** · Synthetic values

```text
Draft an invoice reminder for Ana Solmar (ana@example.org) at Oficina Aurora,
CNPJ 00.000.000/0000-47, contract CT-48217.
```

**At the Spring AI model boundary** · Token IDs shortened for readability

```text
Draft an invoice reminder for <PERSON:77a9…> (<EMAIL:4fb8…>) at <ORGANIZATION:bc01…>,
CNPJ <CNPJ:d92e…>, contract <DOCUMENT:182f…>.
```

The model sees the task, field types and relationships implied by the sentence. The mapping stays in a local scope. Only trusted application code can restore selected values. Treat the reply and the remaining context as sensitive. Pseudonymization does not guarantee anonymity.

```java
@ProtectedPrompt("Draft an invoice reminder for {contact} ({email}) at {company}, CNPJ {taxId}, contract {contract}.")
public record BillingRequest(
        @Sensitive("PERSON") String contact,
        @Sensitive("EMAIL") String email,
        @Sensitive("ORGANIZATION") String company,
        @Sensitive("CNPJ") String taxId,
        @Sensitive("DOCUMENT") String contract) {}
```

Call the [structured adapter](USAGE.md#structured-spring-ai-calls) with a dedicated `ChatModel` and the populated record.

```java
try (var scope = new Scope()) {
    var response = new ProtectedChat(model).call(scope, request);
    return response.getResult().getOutput().getText();
}
```

The [executable example](spring-ai/src/test/java/incognito/springai/InvoicePromptTests.java) verifies that the model receives one message with five distinct tokens and none of the original field values. `ORGANIZATION` is an application-defined label here. Automatic detection of arbitrary company names in free text is outside this example.

## What if users type the message?

Use the [guarded client](ADVISOR.md) for free text. Local rules and optional ONNX inference identify candidate spans. Your application reviews the **entire** protected message before dispatch. A [conversation](CONVERSATIONS.md) can reuse references across turns, keep two people with the same name distinct and attach a shared document to both. Resolving an identity never grants permission to disclose the original.

> **Detection can miss sensitive data.** A successful match on an email can still leave a name exposed. Dispatch stops on zero matches, detection failure, overload or denied review. Direct model calls, independently built clients, embeddings, retrieval, external memory and application logs are outside this guard. Check the [migration tests](examples/boot/README.md) before enabling it on an existing service.

## Compatibility

All modules use Maven group `dev.incognito` and version `0.1.0-SNAPSHOT`. Build the snapshots locally before adding them to an application.

| Integration | Maven artifact | Tested with |
| --- | --- | --- |
| [Incognito Core](#try-it-locally) | `incognito-core` | JDK 21 and 25 |
| [Incognito for Spring Boot](STARTER.md) | `incognito-spring-boot-starter` | Spring Boot 4.2.1 |
| [Incognito for Spring AI](ADVISOR.md) | `incognito-spring-ai` | Spring AI 2.1.1 |
| [Incognito for Quarkus](QUARKUS.md) | `incognito-quarkus` | Quarkus 3.40.2.1 on the JVM (experimental) |

The Spring Boot starter includes the Spring AI adapter. For local processing without a chat model, see the [minimal Boot example](examples/local/README.md).

The library targets Java 21 so applications on either JDK can use the same JARs. [CI](.github/workflows/verify.yml) runs the JVM tests and packaged examples on both JDKs without model weights. This branch targets Boot 4.2 and Spring AI 2.1. Applications using Boot 3 and Spring AI 1.1 should keep the [previous integration](https://github.com/abrxu/incognito-jvm/tree/5426616a8b981e55de1071f65e9b4136a7f94d86) in a separate checkout. The snapshots share coordinates, so stage each checkout independently. See the [migration checks](SPRING-PRACTICES.md#upgrading-a-host-application) before enabling the guard.

## Try it locally

Use JDK 21 or 25 on Unix with `curl`, `unzip` and `sha256sum` or `shasum`. The first build fetches Maven and dependencies. The following tests use synthetic data, local stubs and loopback HTTP. They need no model files or provider credentials.

```sh
./mvnw clean verify
sh examples/verify.sh
```

The [Java and Boot consumers](examples/README.md) each exercise 100 turns against packaged JARs. To inspect a single substitution, start `jshell --class-path core/target/incognito-core-0.1.0-SNAPSHOT.jar` and paste this example.

```java
import incognito.Detector;
import incognito.Scope;

try (var scope = new Scope()) {
    var candidate = scope.detectAndProtect("desk1234@example.org", Detector.baseline());
    System.out.println(candidate.text());
}
```

The baseline recognizes a small set of patterns. It preserves unmatched text. Use this printout only with the synthetic input above.

## Use Spring Boot without a chat model

Upgrading a local snapshot? [Migrate the configuration prefix](STARTER.md#configuration-prefix) first.

Install the [starter](STARTER.md) and add two lines to `application.properties` for local rules. No service or model download is needed. The [minimal Boot example](examples/local/README.md) also shows how to exclude Spring AI from the classpath.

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

Review the entire result locally. A missed value remains in the text. Closing the scope discards its mappings. See [YAML, custom rules and bean overrides](STARTER.md#local-pseudonymization) or the [Kotlin example](examples/kotlin/README.md).

## Choose a local model

Add `dev.incognito:incognito-onnx` at the same version as your starter or extension. After reviewing the [model terms](THIRD-PARTY.md), run `./setup-models` from the library checkout as the application user to cache both recommended models. For PT-BR only, run `./setup-models pii-br`.

Use these settings in `application.properties` to load the PT-BR model. For English, add `onnx.model=pii-distilbert-en` under the same prefix.

| Framework | Local pseudonymizer settings |
| --- | --- |
| [Spring Boot](STARTER.md#optional-local-inference) | `incognito.pseudonymization.enabled=true`<br>`incognito.profile=balanced`<br>`incognito.onnx.enabled=true` |
| [Quarkus](QUARKUS.md#enable-a-local-model) | `quarkus.incognito.profile=balanced`<br>`quarkus.incognito.onnx.enabled=true` |

Startup reads local files by default. You can also [install one model at startup](ONNX.md#install-at-startup) with `onnx.download-mode=auto` under your framework's prefix. For another model format, register a [ModelProvider](core/src/main/java/incognito/ModelProvider.java) and select it by name in [Spring Boot](STARTER.md#select-a-named-model) or [Quarkus](QUARKUS.md#select-a-named-model).

## Bring it to Spring AI

Already have an application? Follow the [migration example](examples/boot/README.md) to check builder injection, customizers and direct model calls.

Install the [starter from source](STARTER.md), provide a dedicated `ChatModel` and enable the guarded builder. This example uses the rules-only profile for a fixed input format.

```yaml
incognito:
  advisor:
    enabled: true
  profile: performance
```

Declare a local `incognito.springai.DispatchReview` bean in your configuration. This policy accepts exactly one email token and rejects any extra text.

```java
@Bean
DispatchReview review() {
    return candidate -> candidate.matches("<EMAIL:[0-9a-f]{32}>");
}
```

Inject `ChatClient.Builder` and use the standard Spring AI APIs.

```java
var client = builder.build();
var reply = client.prompt().user("desk1234@example.org").call().content();
var events = client.prompt().user("desk1234@example.org").stream().content();
```

The stream starts on subscription. Return `events` from a streaming endpoint or subscribe once to consume it. See the [controller](examples/reference/src/main/java/example/reference/ChatController.java) for a complete example.

The [runnable service](examples/reference/README.md) uses the default `balanced` profile with ONNX, a bounded queue and Prometheus. `strict` adds broader rules. Both require a local detector. Evaluate [coverage and false positives](onnx/CHALLENGE.md) on representative data before selecting a profile.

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

## Verify both languages

The [80-message intake evaluation](onnx/evaluation/intake/README.md) distinguishes character coverage from exact types. On the first run, the balanced profile covered all 40 PT-BR spans but assigned the expected type to only 35. The [conversation tests](onnx/TURNS.md#coverage-of-every-explicit-name-mention) also check whether every explicitly attributed name was masked across turns.

For one command that provisions both pinned models and checks for skipped suites, see [model qualification](CONTRIBUTING.md#add-or-review-detection-evidence).

[Select the model during the build](ONNX.md#provision-during-a-build) with `-Pincognito.setup.model=pii-br` in Gradle or `-Dincognito.setup.model=pii-distilbert-en` in Maven. Both examples support both languages. To run the full evaluation with the default setup cache, use the following commands.

```sh
./setup-models
./mvnw clean verify -Dincognito.ptbr.directory="$HOME/.cache/incognito/models/pii-br" \
  -Dincognito.en.directory="$HOME/.cache/incognito/models/pii-distilbert-en" -Dincognito.holdout=true
```

With dependencies cached, add `-o` to Maven. Open [the offline replay](demo/README.md) at `demo/target/incognito-jvm.html` after the full build. Select **Conversation** to inspect the provider JSON before and after a clarification, or **Blocked** to see a rejected dispatch.

## Contributing

For security issues, [request a private channel](SECURITY.md) before sharing details.

See [Contributing](CONTRIBUTING.md) for focused tests and a minimal report. Try [adding a language rule](examples/plain/LANGUAGES.md) or start with the [backlog](BACKLOG.md) and [test conventions](SPRING-PRACTICES.md). Include a minimal synthetic example, the expected protected spans and a regression test. Never submit real prompts, originals, token mappings, credentials, model weights or production logs.

Incognito JVM is an independent project with no affiliation with the Spring or Quarkus teams. The code is licensed under [Apache-2.0](LICENSE). Models and dependencies have [separate terms](THIRD-PARTY.md).
