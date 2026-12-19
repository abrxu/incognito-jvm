# Spring Incognito

Pseudonymize personal data inside your JVM before sending a prompt through Spring AI. Use Java on its own, or opt into a guarded `ChatClient` with Spring Boot. Local models support Brazilian Portuguese and English. Detection needs no sidecar or cloud account.

**Experimental** · Java 21 · Spring Boot 3.5.14 · Spring AI 1.1.8 · [Apache-2.0](LICENSE)

[Run the service](examples/reference/README.md) · [Use the starter](STARTER.md) · [Explore conversations](CONVERSATIONS.md) · [Read the measurements](PERFORMANCE.md)

## What reaches the model?

The [reference service](examples/reference/src/main/java/example/reference/ReferenceApplication.java) accepts only synthetic email addresses. Here is one possible exchange.

| Step | Value |
| --- | --- |
| Your application receives | `desk1234@example.org` |
| Local review checks | `<EMAIL:26b8f77b2568480b83cfc8235ea5e972>` |
| The in-process chat model receives | `<EMAIL:26b8f77b2568480b83cfc8235ea5e972>` |
| The client receives | `OK` |

Tokens vary between requests. The mapping stays local. A [conversation](CONVERSATIONS.md) can reuse references across turns, keep two people with the same name distinct and attach a shared document to both. Resolving an identity never grants permission to disclose the original.

> **Detection can miss sensitive data.** Treat every candidate as sensitive. The guarded free-text path requires an application-owned local review of the whole candidate. Dispatch stops if the detector returns zero hits, fails, rejects the load or the review denies the candidate. Calls made directly to a model, separate clients, embeddings, retrieval, external memory and application logs are outside this boundary. See [the protection boundary](ADVISOR.md) before using real data.

## Try it locally

Use a JDK 21 on Unix with `curl`, `unzip` and `sha256sum` or `shasum`. The first build fetches Maven and dependencies. The following tests use synthetic data, local stubs and loopback HTTP. They need no model files or provider credentials.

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

## Bring it to Spring AI

Already have an application? Follow the [migration example](examples/boot/README.md) to check builder injection, customizers and direct model calls.

Install the [starter from source](STARTER.md), provide a dedicated `ChatModel` and enable the guarded builder. This example uses the rules-only profile for a fixed input format.

```yaml
spring:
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
| Configure a detector or bring your own | [Spring Boot starter](STARTER.md) · [ONNX models](ONNX.md) |
| Review prompts and handle streaming | [Advisor](ADVISOR.md) · [Streaming](STREAMING.md) |
| Allow one pre-authorized lookup | [Tool calling](TOOLS.md) |
| Resolve ambiguous names and corrections | [Contextual identity](CONVERSATIONS.md) · [Long conversations](LONG-TURNS.md) |
| Size a deployment and handle overload | [Load tests](PERFORMANCE.md) · [Operations](OPERATIONS.md) · [Concurrency](CONCURRENCY.md) |

## Verify both languages

Provision each missing model once, outside the checkout. Review the [model terms](THIRD-PARTY.md) first. The installer requires Python 3.9+ and network access. The application never downloads weights on startup.

```sh
python3 onnx/setup.py ../models/pii-br
python3 onnx/setup.py ../models/pii-en pii-distilbert-en
./mvnw clean verify -Dincognito.ptbr.directory="$PWD/../models/pii-br" \
  -Dincognito.en.directory="$PWD/../models/pii-en" -Dincognito.holdout=true
```

With dependencies cached, add `-o` to Maven. Open [the offline replay](demo/README.md) at `demo/target/spring-incognito.html` after the full build. Select **Conversation** to inspect the provider JSON before and after a clarification, or **Blocked** to see a rejected dispatch.

## Contributing

Start with the [backlog](BACKLOG.md) and [test conventions](SPRING-PRACTICES.md). Include a minimal synthetic example, the expected protected spans and a regression test. Never submit real prompts, originals, token mappings, credentials, model weights or production logs.

Spring Incognito is independent and unaffiliated with the Spring team. The code is licensed under [Apache-2.0](LICENSE). Models and dependencies have [separate terms](THIRD-PARTY.md).
