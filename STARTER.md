# Incognito for Spring Boot

The starter targets Java 21, Spring Boot 4.2.1 and Spring AI 2.1.1. Try the [isolated Boot consumer](examples/README.md) without changing your local Maven repository. Until the [first release](RELEASE.md) reaches Maven Central, run `./mvnw -pl starter -am install` from the library root. Add the following dependency to your Boot application.

```xml
<dependency>
    <groupId>io.github.abrxu</groupId>
    <artifactId>incognito-spring-boot-starter</artifactId>
    <version>0.1.0</version>
</dependency>
```

## Configuration prefix

The starter reads `incognito.*`. In YAML, put `incognito:` at the root, alongside `spring:`. For environment variables use names such as `INCOGNITO_ADVISOR_ENABLED` and `INCOGNITO_PROFILE`.

When upgrading an older snapshot, replace `spring.incognito.*` with `incognito.*` and `SPRING_INCOGNITO_*` with `INCOGNITO_*` in every active configuration source. Keep Spring AI's own `spring.ai.*` settings and Quarkus's `quarkus.incognito.*` keys unchanged.

At startup the starter rejects old keys in configuration files, system properties and environment variables. For custom property sources that cannot list their keys, it checks the old advisor switch directly. This prevents a stale opt-in from leaving the ordinary Spring AI builder in use.

## Feature switches

Use `true` or `false` (case-insensitive) for `incognito.enabled` and the `enabled` switches for `advisor`, `pseudonymization`, `spanish`, `conversation`, `metrics` and `onnx`. The global switch defaults to `true`. Each feature defaults to `false`. When ONNX is enabled, the same rule applies to `incognito.onnx.metrics-enabled`, which defaults to `false`.

An invalid value on a recognized switch stops startup, even with lazy initialization. In a properties file, aliases such as `1`, `on` or `yes` are invalid. Setting `incognito.enabled=false` leaves application beans untouched and skips validation of subordinate switches.

Using `.enable` in place of `.enabled` on the global or feature switches stops startup. When ONNX is active, the starter also rejects `incognito.onnx.metrics-enable` and suggests `incognito.onnx.metrics-enabled`. For example, use `incognito.advisor.enabled=true` in a properties file or `INCOGNITO_SPANISH_ENABLED=true` in the environment. The error names the incorrect key and its replacement without printing the value. Other spelling errors can still leave a feature at its default.

## Local pseudonymization

For local text processing, enable the `Pseudonymizer` bean and select a profile. The first two settings below are enough for built-in rules without a `ChatModel`, ONNX files or any additional beans. The remaining settings add optional Spanish rules and two domain patterns.

For a local-only application, the [minimal consumer POM](examples/local/pom.xml) excludes both `incognito-spring-ai` and `org.springframework.ai:*` on the starter. The [consumer tests](examples/local/README.md) check the resulting classpath and use the packaged bean. With the adapter excluded, local protection also works when another dependency supplies a `ChatModel`. Enabling the advisor in that setup fails startup with a missing dependency error.

**application.properties**

```properties
incognito.pseudonymization.enabled=true
incognito.profile=performance
incognito.spanish.enabled=true
incognito.rules[0].type=BADGE
incognito.rules[0].pattern=\\bEMP-[0-9]{4}\\b
incognito.rules[1].type=LOT
incognito.rules[1].pattern=\\bLOT-[A-Z]{3}\\b
```

**application.yml**

```yaml
incognito:
  pseudonymization:
    enabled: true
  profile: performance
  spanish:
    enabled: true
  rules:
    - type: BADGE
      pattern: '\bEMP-[0-9]{4}\b'
    - type: LOT
      pattern: '\bLOT-[A-Z]{3}\b'
```

Inject `incognito.boot.Pseudonymizer` and create a fresh `incognito.Scope` for each request. The service retains the detection policy. Only the scope keeps the mappings. A successful local call adds them immediately, before any application review. Close the scope to discard them.

```java
try (var scope = new Scope()) {
    var candidate = pseudonymizer.protect(scope, "ID EMP-1234, demo@example.org, LOT-ABC.");
    // ID <BADGE:…>, <EMAIL:…>, <LOT:…>.
    // Review candidate.text() locally before using it.
}
```

`protect` returns a `Scope.ProtectedText` with the candidate text and the issued tokens. It never sends data or authorizes disclosure. **Unmatched text stays visible.** If nothing matches, the candidate contains the entire original input and an empty token list. Check the complete candidate even when a rule matched. Keep originals, candidates and mappings out of logs. Closing the scope discards the mappings.

| Profile | Detection policy |
| --- | --- |
| `performance` | Built-in rules and any additional rules. Skips local model inference. |
| `balanced` (default) | Also runs a named model provider or a local `Detector` bean supplied by ONNX or the application. |
| `strict` | Adds broader heuristics to `balanced`. Measure false positives on representative inputs. |

The local bean is opt-in. An application-provided `Pseudonymizer` takes over local calls and owns its own policy. The guarded builder always uses the configured profile and rules independently of any custom `Pseudonymizer`. Setting `incognito.enabled=false` disables all starter auto-configuration.

### Add Spanish rules

Set `incognito.spanish.enabled=true` (or `INCOGNITO_SPANISH_ENABLED=true`) to add [`Detector.spanish()`](SPANISH.md) to any profile. The default is `false`. The rules run locally on every input, without language detection or a Spanish model. The `balanced` and `strict` profiles still require a local detector or provider.

The switch applies to the starter's `Pseudonymizer` and [guarded builder](#guarded-builder). Enable each one separately. For example, with the settings above, `Me llamo Luz Niebla. DNI: 00000000Z. EMP-1234.` becomes `Me llamo <PERSON:…>. DNI: <DOCUMENT:…>. <BADGE:…>.` The [Spring AI test](starter/src/test/java/incognito/boot/IncognitoAdvisorAutoConfigurationTests.java) checks this template before dispatch on calls and streams. The advisor leaves tokens in model replies. For local restoration, authorize only the specific tokens needed in the issuing scope.

### Configure rules

Each `incognito.rules` item requires a `type` matching `[A-Z][A-Z0-9_]{0,47}` and a Java regular expression in `pattern`. The entire match is protected. Double backslashes in properties files and use single-quoted YAML strings, as in the [tested properties](starter/src/test/resources/local/application.properties) and [YAML](starter/src/test/resources/local/application.yml) examples. Keep the list complete in each Spring profile that overrides it. Spring Boot replaces lists across configuration sources.

Rules are additive and apply when the starter creates the local bean or the guarded builder. Bad labels, missing values, invalid syntax and expressions matching empty input fail startup. A zero-length match at runtime fails detection. Use trusted, bounded expressions, limit input sizes and test worst-case inputs. Java regular expressions can backtrack extensively. Never take patterns from request data or embed real personal data in configuration.

When a rule pattern depends on a Spring placeholder, supply the value in every active
configuration. The starter checks the pattern before opening a managed detector. If
the placeholder cannot be resolved, startup reports the indexed property name without
printing the pattern. This also applies when the unresolved text happens to be a valid
regular expression, for example `EMP-[${badge.digits}]{4}` with `badge.digits` missing.

## Spring AI adapters

Provide a dedicated ChatModel without default tools, history or context injection. Spring Boot discovers ProtectedChat and ProtectedTools when there is one candidate or one primary candidate. Inject these beans explicitly. Existing user-defined adapters take precedence. By default the ordinary ChatClient and direct ChatModel calls bypass these adapters. Enable the [guarded builder](ADVISOR.md) to integrate protection into ordinary ChatClient calls and streams. Keep each Scope local to a request or authenticated conversation and close it at the end.

### Reviewed free text

Inject `incognito.boot.DetectionPolicy` alongside `ProtectedChat`. Pass `policy.detector()` to `callReviewed` or `streamReviewed` with the original text, a request scope and your local approval predicate. See [calls and streams with and without Boot](USAGE.md#reviewed-free-text) and the [packaged consumer](examples/boot/src/test/java/example/NamedModelTest.java).

The starter provides one policy when it creates the [local pseudonymizer](#local-pseudonymization) or the [guarded builder](#guarded-builder). For explicit reviewed calls alone, enable `incognito.pseudonymization.enabled=true` and choose a profile. If your application supplies its own `Pseudonymizer`, only the guarded builder activates the starter policy. A `ChatModel`, ONNX or rules alone leave it inactive.

The policy shares the configured profile, local model where applicable, Spanish and domain rules, and optional detection metrics. A raw `Detector` bean represents the local model and can be absent with `performance` or a named provider. Registering `policy.detector()` as another `Detector` bean would interfere with local model selection. The adapter still adds its baseline checks and requires explicit approval for each request. Enabling detection alone leaves ordinary chat calls unguarded.

## Guarded builder

The [existing application example](examples/boot/README.md) checks the actual messages delivered before and after enabling the guard, including what happens to a pre-existing system instruction. Check every client creation path before adopting the starter.

Set `incognito.advisor.enabled=true` and provide a local `DispatchReview` bean to opt in. The default `balanced` profile and `strict` need a local detector or a named provider. The `performance` profile uses only rules. The guarded builder replaces the standard Spring AI builder for this context, requires exclusive ownership and skips ChatClient customizers and client observation hooks. Use the [Advisor guide](ADVISOR.md) for examples, restrictions and streaming tool calls. The explicit adapters remain available separately.

### Add language or domain rules

For the local bean and guarded builder, each module can contribute one or more `incognito.boot.DetectionRule` beans. For example, add these methods to a Spring configuration class using `incognito.Detector`, `java.util.regex.Pattern` and Spring's `@Bean` annotation.

```java
@Bean
DetectionRule employeeBadges() {
    return new DetectionRule(Detector.pattern("BADGE", Pattern.compile("\\bEMP-[0-9]{4}\\b")));
}

@Bean
DetectionRule inventoryLots() {
    return new DetectionRule(Detector.pattern("LOT", Pattern.compile("\\bLOT-[A-Z]{3}\\b")));
}
```

The starter runs the profile detector first, followed by any enabled Spanish rules, configured patterns in list order and `DetectionRule` beans on the same original text. Use Spring's `@Order` on the bean methods to control their sequence. Keep rules local and thread-safe, and avoid logging sensitive text. `Detector.combine` merges overlapping spans and uses `SENSITIVE` when their types differ. A rule failure blocks dispatch before `DispatchReview`.

The `performance` profile uses built-in and contributed rules without invoking a local model. The `balanced` and `strict` profiles require a local detector from ONNX, a named provider or the application. Registering a `DetectionRule` leaves ONNX auto-configuration active when enabled. Registering a standalone `Detector` selects a custom local detector instead. Injecting the raw `Detector` bypasses this composition.

## Measure detection

Set `incognito.metrics.enabled=true` with a Micrometer registry to time the configured detection profile and count its final spans. This works with rules alone. The separate `incognito.onnx.metrics-enabled` switch measures local model admission and execution. Both default to off. See [comparing configurations with Prometheus or OTLP](OPERATIONS.md#compare-detection-profiles).

## Optional local inference

Add `io.github.abrxu:incognito-onnx:0.1.0` and review the [model terms](THIRD-PARTY.md). For a local pseudonymizer with automatic installation of the recommended PT-BR model, use these properties.

```properties
incognito.pseudonymization.enabled=true
incognito.profile=balanced
incognito.onnx.enabled=true
incognito.onnx.download-mode=auto
```

Set `incognito.onnx.model=pii-distilbert-en` to download English instead. The starter reuses the [setup cache](ONNX.md#provision-once). To deploy offline, run `./setup-models pii-br` in the library checkout and omit `download-mode`. Use the same OS user or specify the exact directory where you mounted the files. The following YAML shows an offline deployment.

```yaml
incognito:
  pseudonymization:
    enabled: true
  profile: balanced
  onnx:
    enabled: true
    model: pii-br
    directory: /opt/models/pii-br
    intra-op-threads: 2
    max-concurrent-inferences: 1
    max-pending-inferences: 16
    queue-timeout: 1s
    metrics-enabled: false
```

Use `model: pii-br` for Brazilian Portuguese (the default, also used when `model` is omitted). Use `model: pii-distilbert-en` and `directory: /opt/models/pii-en` for English. The model directory must contain the pinned files for the selected model as described in [ONNX.md](ONNX.md). The context closes its managed model on shutdown.

With eager initialization, an unknown model, missing module, invalid directory or unsupported weights stop startup when the starter manages the detector. With `spring.main.lazy-initialization=true`, checks for an otherwise unused detector can wait until bean creation. Resolve it during startup if your service needs to verify local inference before accepting traffic.

For a rules-only application, leave `incognito.onnx.enabled` off. Choosing `performance`
skips model inference in the policy. An explicitly enabled offline detector can still
load its files for callers that inject the raw `Detector` bean.

The example shows the defaults for CPU threads, admission and metrics. To try one CPU thread per ONNX operation, set `incognito.onnx.intra-op-threads=1` in application.properties. Both built-in models accept a positive integer. The count includes the calling thread. The session shares its workers across requests.

`max-concurrent-inferences` independently sets the positive limit on active detector calls. The pending limit and queue timeout must be nonnegative. Zero for either requests immediate admission or rejection. A full queue or expired wait blocks dispatch. To enable Micrometer, set `metrics-enabled: true` and provide a single or primary `MeterRegistry`. The starter creates no registry or exporter. Custom `Detector` beans manage their own limits and metrics.

**Upgrading from `f76582b`** — The existing queue defaults remain 16 waiting requests and a one-second admission timeout. The starter settings and `InferenceLimits` both expose `intraOpThreads`. All previous constructors remain available and use two intra-op threads. Update record patterns for the new component. See [overload handling, Micrometer and container sizing](OPERATIONS.md).

The `Detector` bean works without a `ChatModel`. Its selection is independent of the downstream Spring AI `ChatModel`, which the application configures through its chosen Spring AI provider. The host can inject the detector for local detection. Enabling the detector does not automatically scan outgoing traffic.

To include the synthetic local model smoke tests, run `./mvnw -pl starter -am test -Dincognito.ptbr.directory=/opt/models/pii-br -Dincognito.en.directory=/opt/models/pii-en`. These tests verify wiring, local inference and shutdown. General detection quality requires separate evaluation. They also check that a 511-WordPiece turn is rejected with `DETECTION_FAILED` before review and dispatch on a call and a stream, and that a 510-piece retry succeeds. See [the boundary check](ONNX.md#check-the-510-wordpiece-boundary-on-guarded-calls-and-streams).

### Both local models

Applications processing both languages can register both detectors and a primary combined detector. Spring manages the lifetime of the two native sessions. Every call to the combined detector runs both models and merges overlapping detections.

```java
@Configuration(proxyBeanMethods = false)
class PiiModels {
    @Bean(destroyMethod = "close")
    PtBrDetector ptBrDetector() {
        return new PtBrDetector(Path.of("/opt/models/pii-br"));
    }

    @Bean(destroyMethod = "close")
    EnglishDetector englishDetector() {
        return new EnglishDetector(Path.of("/opt/models/pii-en"));
    }

    @Bean
    @Primary
    Detector combinedDetector(PtBrDetector portuguese, EnglishDetector english) {
        return Detector.combine(portuguese, english);
    }
}
```

Import `incognito.Detector`, `incognito.onnx.PtBrDetector`, `incognito.onnx.EnglishDetector`, `java.nio.file.Path` and the Spring configuration annotations. The custom detector beans take precedence over ONNX auto-configuration. The advisor uses the primary detector for `balanced` and `strict`.

### Select a named model

For a custom model, register a Spring bean implementing [`ModelProvider`](core/src/main/java/incognito/ModelProvider.java). Give it a unique `name()`. Its `detector(String model)` method receives the configured identifier and returns a thread-safe local detector. The provider owns loading, validation and shutdown. Reject unsupported names. See the [working Boot example](examples/local/src/test/java/example/LocalProtectionTest.java).

```properties
incognito.pseudonymization.enabled=true
incognito.profile=balanced
incognito.model.provider=company
incognito.model.name=pii-v2
```

This selects a registered provider for the local pseudonymizer and guarded builder. Use it instead of a standalone `Detector` bean or managed ONNX. The identifier is passed to your code. It never triggers an arbitrary model download by the library. A custom engine sees the original text, so keep it inside your approved environment.

### Application-provided local detection

The application can supply its own `Detector`, including an adapter over an approved offline LLM or local inference service, without selecting either built-in model. Register it as a Spring bean, for example using an application-defined `CompanyLocalPiiEngine` with a `findPii(String)` method returning `List<Detector.Hit>`.

```java
@Bean
Detector piiDetector(CompanyLocalPiiEngine engine) {
    return engine::findPii;
}
```

The engine receives the original sensitive text. Host and configure it within the approved local environment, with no external calls, conversation logging or tools. Return validated ranges in Java string indices (UTF-16), with start inclusive, end exclusive and types matching `[A-Z][A-Z0-9_]{0,47}`. Throw on an inference failure or malformed output so protection cannot continue with silently skipped detections. The application owns this engine and its lifecycle. The Java core provides the detection contract, and the chosen downstream Spring AI `ChatModel` receives the protected content when called through the protection adapters.

## Optional in-memory conversations

Enable a local `ConversationStore` with the following defaults. The starter creates no store unless explicitly enabled. A user-defined store takes precedence. No ChatModel is required.

```yaml
incognito:
  conversation:
    enabled: true
    ttl: 30m
    max-conversations: 256
    max-turns: 32
    max-references: 1024
```

Inject the store and call `store.get(principal, conversationId)` explicitly. Enabling the bean never attaches history to requests automatically. With the guarded builder, pass the handle per request using `IncognitoAdvisor.conversation(conversation)` for reference continuity, `IncognitoAdvisor.withHistory(conversation, previousTurns)` for protected history as recorded or `IncognitoAdvisor.withConfirmedHistory(conversation, previousTurns)` for history using confirmed references. Supply any trusted `IdentityBinding` instances through these methods. Use the [conversation guide](CONVERSATIONS.md) for the request API and identity rules.

Use a stable authenticated principal unique across tenants, and authorize the conversation ID before each lookup. Both keys are exact, case-sensitive strings. Keep identifiers opaque and limit identifier and message lengths in the host application. The bounds count conversations, turns and references, not bytes.

The fixed lifetime starts at creation. Access does not extend it. Held handles reject use at expiry, including commits on active turns. A later lookup creates fresh state. Expired entries are reclaimed lazily on lookup of the same key, capacity checks or `store.size()`. There is no cleanup thread. At capacity, new conversations fail with `IllegalStateException` while existing users retain their state.

The store keeps sensitive mappings in JVM memory. Call `store.remove(principal, conversationId)` when the conversation ends or access is revoked. For cleanup tied to a particular handle, use `store.remove(principal, conversationId, conversation)` to remove only that instance. Removal closes the handle and discards any active turn. Shutdown closes all remaining handles. Replicas do not share state, so route a conversation to the same instance. Restarts lose the mappings.

## Updating a local build

The examples stage each checkout in its own Maven repository. Keep the Spring Boot 3 and 4 builds in separate checkouts. They require different major versions of Spring AI. Replace the old snapshot coordinates in your application with the group and version above. Build the host against the matching framework line.

Existing reviewed calls keep using the detector you pass. To adopt the configured rules, inject [`DetectionPolicy`](#reviewed-free-text) and pass `policy.detector()` at each call site.

Earlier builds ignored the `.enable` spelling on [feature switches](#feature-switches). Before upgrading, rename keys such as `incognito.advisor.enable` to `incognito.advisor.enabled` and `INCOGNITO_SPANISH_ENABLE` to `INCOGNITO_SPANISH_ENABLED`. If both spellings are present, remove the incorrect one from every active source. Confirm which features you intend to enable before restarting.

For clients built against `f76582b`, check these changes when recompiling.

- Existing constructors of `InferenceLimits` and `OnnxAutoConfiguration.Settings` still use two intra-op threads. Record patterns must account for `int intraOpThreads` and, in the starter settings, a final `String downloadMode`. Older constructors default to offline.
- The starter binds `IncognitoAdvisorAutoConfiguration.Settings` under [the new prefix](#configuration-prefix). The example builds use `incognito.setup.model` and `incognito.setup.directory` for [model provisioning](ONNX.md#provision-during-a-build).
- `@Sensitive` now also targets fields for [Kotlin JVM records](examples/kotlin/README.md). The structured adapter reads record components. A field annotation alone does not authorize a call.
- A review callback can no longer look up the current candidate's tentative mappings in its scope. Approval publishes the batch. Previously committed mappings remain available. See [reviewed calls](USAGE.md) for the dispatch boundary.
