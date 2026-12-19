# Spring integration design notes

The project targets Java 21 bytecode. The [verification workflow](.github/workflows/verify.yml) exercises Spring AI 2.1.1 on JDK 21 and 25, including the separate consumer builds. The links below illustrate upstream patterns on development branches. The starter targets Spring Boot 4.2.1.

## Upgrading a host application

1. Use JDK 21 or 25, Boot 4.2.1 and Spring AI 2.1.1 together. Rebuild the application and check its resolved dependencies. The published API of Spring AI changed between major versions. The Java core has no Spring dependency. For YAML, include a Boot starter or SnakeYAML in the host, as in the [isolated Boot example](examples/boot/pom.xml).
2. Start with a dedicated model and review policy. Expose the model's defaults through `ChatModel.getOptions()`. Spring AI 2 accepts a builder in `client.prompt().options(builder)`. The [guarded client](ADVISOR.md#boundary-and-limitations) discards those per-request options and validates the dedicated model's defaults before dispatch. It also skips `ChatClientBuilderCustomizer` beans. Move an approved system instruction into the [explicit configuration](examples/boot/README.md).
3. In Spring AI 2 the client normally installs a tool advisor. `IncognitoAdvisor` implements `ToolAdvisor` so the framework leaves the two-stage lookup to this integration. Do not install a second advisor. An empty tool declaration, a scoped callback and a second provider invocation are distinct things. Check the [bounded lookup](TOOLS.md) before granting access to a local read.
4. For the OpenAI adapter, inject dedicated synchronous and asynchronous SDK clients with connection settings on the clients. Keep those settings out of chat options. The [loopback test helper](spring-ai/src/test/java/incognito/springai/LoopbackModel.java) demonstrates the boundary using fake credentials and zero transport retries. Inspect actual headers, logging, telemetry and retry behavior in your deployment. The library cannot examine private SDK state.
5. Exercise positive, denied and cancelled calls with a test model before switching traffic. The [wire tests](spring-ai/src/test/java/incognito/springai/AdvisorPayloadTests.java) check both regular and streamed requests, transport overrides and retries. Run `sh examples/verify.sh reference` and `sh examples/verify.sh kotlin` after packaging. See also the [upstream migration notes](https://docs.spring.io/spring-ai/reference/upgrade-notes.html).

If your custom `ChatModel` exposed defaults through `getDefaultOptions()` in Spring AI 1, implement `getOptions()` when upgrading. Spring AI 2's inherited `getOptions()` returns empty settings. When the model class overrides only the legacy getter, Incognito rejects it without invoking the getter. Models with no custom defaults may inherit both methods. An interface proxy can hide the target's legacy override. In that case the check can pass and the model can receive a call. Verify the underlying target and the provider payload through the proxy before enabling traffic.

## Upstream practices for contributors

The [Spring AI quickstart](https://github.com/spring-projects/spring-ai#getting-started) shows a working call before listing integrations. For Incognito, the first example should show what the provider receives. The [invoice test](spring-ai/src/test/java/incognito/springai/InvoicePromptTests.java) checks that promise with five synthetic fields.

| Project | Practice | Application in Incognito |
| --- | --- | --- |
| Spring AI | The [build guide](https://github.com/spring-projects/spring-ai/blob/main/CONTRIBUTING.md#integration-tests) scopes integration tests by module. The [advisor API](https://docs.spring.io/spring-ai/reference/api/advisors.html) separates calls and streams. | Exercise both paths against a local provider and inspect the outgoing payload. |
| Spring Cloud Commons | The [contribution notes](https://github.com/spring-cloud/spring-cloud-commons#contributing) encourage unit tests. The [discovery guide](https://docs.spring.io/spring-cloud-commons/reference/spring-cloud-commons/common-abstractions.html) describes interchangeable implementations and defaults. | Keep [Detector](core/src/main/java/incognito/Detector.java) independent of Spring. Test which implementation the starter selects when an application [supplies its own](STARTER.md#application-provided-local-detection). |
| Micrometer | The [contributor guide](https://github.com/micrometer-metrics/micrometer/blob/main/CONTRIBUTING.md#running-docker-integration-tests) separates optional integration tests. Its [in-memory registry](https://docs.micrometer.io/micrometer/reference/concepts/registry.html) works without an exporter. | Check [meter values and allowed tag keys](starter/src/test/java/incognito/boot/MicrometerInferenceObserverTests.java) without starting a monitoring service. |
| Resilience4j | The [bug guide](https://github.com/resilience4j/resilience4j/blob/master/CONTRIBUTING.adoc#bugs) asks for a small JUnit reproduction. Its [examples](https://resilience4j.readme.io/docs/getting-started) show how to compose retries and other decorators. | Reproduce [retry and cancellation behavior](spring-ai/src/test/java/incognito/springai/AdvisorRetryTests.java) by counting calls and checking that an approval cannot be reused. |

[Spring Cloud Commons](https://github.com/spring-cloud/spring-cloud-commons#checkstyle-configuration) documents how to enable Checkstyle. [Micrometer](https://github.com/micrometer-metrics/micrometer/blob/main/CONTRIBUTING.md#code-formatting) runs formatting checks in its build. Incognito's [parent POM](pom.xml) pins the compiler and Surefire plugins. The [contributor guide](CONTRIBUTING.md) uses the wrapper and requires no IDE plugins.

## Current checks

JUnit Jupiter and AssertJ run through Maven Surefire. Core tests exercise graph snapshots, exact restoration, failed detection, scope isolation and trusted ID binding. ProtectedChatTests use a recording ChatModel to check the number of calls, including zero on invalid input. ProviderPayloadTests use Spring AI’s OpenAI client with a local HTTP server. They inspect the decoded JSON and simulate a request for the original document. The adapter declares the OpenAI dependency optional for option validation. The demo includes it directly. The local servers supply scripted replies without contacting a hosted model.

AdvisorRetryTests exercises repeated call specifications, retries, a second subscriber while a review is paused and cancellation. With Spring AI 2.1.1, a rejected attempt can consume an advisor without consuming the model at the end of the chain. The dedicated ChatModel therefore validates one-use approval immediately before dispatch. AdvisorToolTests, StreamToolPayloadTests and the demo cover the two-stage exchange, including fragmented arguments. Only approved literals and classified record fields can contribute to a tool result.

ConversationIsolationTests drives 64 principals with the same local thread identifier, one authorized mapping pair per principal, 1,280 committed turns and 320 discarded drafts. All 8,064 cross-principal restoration attempts must fail. ConversationAdvisorTests and ConversationPayloadTests cover bounded replay, cancellation, repeated review and a confirmed reference in a streaming lookup. The ONNX module verifies the [bilingual fixtures](onnx/BILINGUAL.md) separately from the [Portuguese](onnx/EVALUATION.md) and [English](onnx/ENGLISH-CONVERSATIONS.md) multi-turn challenges.

## Build boundaries

[Spring AI’s Maven build](https://github.com/spring-projects/spring-ai/blob/main/pom.xml) separates the model, chat client, integration tests and dependency management. [Spring Boot’s Jackson module](https://github.com/spring-projects/spring-boot/blob/main/module/spring-boot-jackson/build.gradle) declares test support through Gradle’s test configuration.

The Maven reactor separates Spring integration from the optional incognito-onnx inference module.

- `incognito-core` keeps zero runtime dependencies.
- `incognito-spring-ai` supplies the guarded client factory and explicit record adapters. Internal provider checks are separate from the core.
- `incognito-spring-boot-starter` provides adapter beans and opt-in detector and guarded builder configuration.
- `incognito-demo` consumes Boot auto-configuration, the PT-BR model, optional English model and Spring AI’s OpenAI adapter. It stays out of the install and deploy lifecycle.

Pin a compatible pair of Spring Boot and Spring AI dependency BOMs. Run `./mvnw verify` in CI and inspect the packaged core’s dependency tree before release.

## Annotation design

[Spring AI’s Tool](https://github.com/spring-projects/spring-ai/blob/main/spring-ai-model/src/main/java/org/springframework/ai/tool/annotation/Tool.java) declares runtime retention, explicit targets and defaults. Spring Data Commons pairs a small [Id marker](https://github.com/spring-projects/spring-data-commons/blob/main/src/main/java/org/springframework/data/annotation/Id.java) with a [property reader](https://github.com/spring-projects/spring-data-commons/blob/main/src/main/java/org/springframework/data/mapping/model/AnnotationBasedPersistentProperty.java) that detects conflicting declarations.

The adapter uses runtime @Sensitive on record components and @ProtectedPrompt on record types. ClassValue caches template metadata per class. Missing or unmatched slots fail before invocation. Keep restoration permissions in the caller’s policy. An annotation alone cannot authorize disclosure.

## Tests for the first release

| Layer | Upstream example | Incognito acceptance check |
|---|---|---|
| Core | JUnit Jupiter tests in core | Use two scopes with the same synthetic email. Each must reject the other’s token. |
| Advisor | [SafeGuardAdvisorTests](https://github.com/spring-projects/spring-ai/blob/main/spring-ai-client-chat/src/test/java/org/springframework/ai/chat/client/advisor/SafeGuardAdvisorTests.java) mocks the downstream chain | Capture the forwarded request. Expect one protected call on success and zero calls on detector failure. |
| Starter | [JacksonAutoConfigurationTests](https://github.com/spring-projects/spring-boot/blob/main/module/spring-boot-jackson/src/test/java/org/springframework/boot/jackson/autoconfigure/JacksonAutoConfigurationTests.java) varies beans with ApplicationContextRunner | Check disabled, enabled, missing dependency and user override cases. With a custom detector, assert the advisor uses that exact instance. |
| End to end | [Boot consumer with HTTP and SSE](demo/README.md) | Inspect decoded request bodies, tool declarations and protected responses. Verify no network call on local rejection. |

A separate local smoke run launched a minimal Boot application from the built core, adapter and starter JARs. No reactor classes, OpenAI provider or ONNX runtime were on its classpath. The rules-only builder approved one masked prompt and rejected another. Repeat this check with resolved release artifacts and each supported provider before a release. Retrieval, provider-side logging, private transport interceptors and external memory still need separate coverage.
