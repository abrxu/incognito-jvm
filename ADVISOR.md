# Incognito for Spring AI

The `incognito-spring-ai` adapter provides an opt-in advisor for a dedicated, text-only Spring AI 2.1.1 client. It supports synchronous calls and streaming. The local application reviews the complete proposed message before it can leave the JVM. Both the detector and the review code must be trusted and local. No model call is made to resolve ambiguity.

## Configure the Boot-managed builder

Follow [starter setup](STARTER.md), then configure the advisor. This example uses local PT-BR inference. Supply the separate `incognito-onnx` dependency and model files. To use your own detector, remove the `onnx` section and supply a `Detector` bean or [select a named model](#use-a-named-model-with-spanish-rules).

```yaml
incognito:
  profile: balanced
  onnx:
    enabled: true
    directory: /opt/models/pii-br
  advisor:
    enabled: true
```

Use `org.springframework.ai.chat.client.ChatClient`, `incognito.springai.DispatchReview`, `incognito.springai.IncognitoAdvisor` and Spring’s `org.springframework.context.annotation.Bean`. Declare a DispatchReview bean. A strict allowlist can restrict dispatch to one known text shape. This example permits exactly a fixed sentence and a single opaque email placeholder. Extra words, names and unclassified fragments fail the review.

```java
@Bean
DispatchReview dispatchReview() {
    return candidate -> candidate.matches("Prepare a reply for <EMAIL:[0-9a-f]{32}>[.]");
}
```

Inject `ChatClient.Builder` into the consumer. When enabled, the starter supplies a guarded prototype before Spring AI's standard auto-configuration runs. Each injection receives an independent builder. Neither the advisor nor the guarded model is registered as an injectable bean.

```java
var client = builder.build();
var answer = client.prompt().user("Prepare a reply for demo@example.org.").call().content();
var chunks = client.prompt().user("Prepare a reply for demo@example.org.").stream().content();
```

The opt-in switch defaults to false. When enabled, startup requires a resolvable ChatModel, a DispatchReview, and the detector listed below. Any competing builder bean, even a primary one, prevents startup. Disable the feature with `incognito.advisor.enabled=false` to return to ordinary Spring AI builder configuration. The global `incognito.enabled=false` also disables this protection and skips validation of subordinate switches.

Use `true` or `false` for both switches. A malformed value such as `incognito.advisor.enabled=treu` fails startup. A missing or misspelled property name can still leave the ordinary builder active. Verify the outgoing messages as in the [packaged client tests](examples/boot/README.md).

The guarded builder and the [auto-configured local pseudonymizer](STARTER.md#local-pseudonymization) share a detection profile and additional rules. Only the guarded builder requires `DispatchReview`.

| Profile | Detection | Required beans |
| --- | --- | --- |
| balanced (default) | Local detector plus structured rules | DispatchReview and either a Detector (managed ONNX or application bean) or a selected ModelProvider |
| strict | Balanced plus broader heuristics | Same as balanced |
| performance | Rules only, skips the local detector even if present | DispatchReview |

The ONNX switch is independent. Disable it if the model is unused. A dedicated manual client can use `IncognitoAdvisor.builder(model, detector, review).build()`. The factory uses exactly the supplied detector. `DetectionProfile.BALANCED.detector(local)` includes the built-in balanced policy. Add any Spanish rules, configured patterns or `DetectionRule` beans explicitly when composing a detector for this manual client.

## Use a named model with Spanish rules

Register a [ModelProvider](STARTER.md#select-a-named-model) bean alongside the application's `ChatModel` and `DispatchReview`. The provider supplies the local detector. The chat model receives approved messages. Leave managed ONNX disabled and omit standalone `Detector` beans when selecting a provider.

```properties
incognito.advisor.enabled=true
incognito.pseudonymization.enabled=true
incognito.profile=balanced
incognito.model.provider=company
incognito.model.name=projects-v2
incognito.spanish.enabled=true
```

The [Boot example](examples/boot/src/test/java/example/NamedModelTest.java) opens the named detector once and shares it across local pseudonymization, calls and streams. Its review accepts exactly `<PROJECT:…>, DNI: <DOCUMENT:…>`. The provider recognizes the project in `Bluebird, DNI: 00000000Z` and the [Spanish rules](SPANISH.md) recognize the document. Changing the final letter to `X` also matches a Brazilian RG. The combined type becomes `SENSITIVE`, so review blocks dispatch. Omit `incognito.pseudonymization.enabled` if only the guarded client needs the detector.

## Optional continuity

Attach `IncognitoAdvisor.conversation(chat, ...bindings)` to a request for stable references, `withHistory(chat, n, ...bindings)` for reviewed replay, or `withConfirmedHistory(chat, n, ...bindings)` to expose locally confirmed correlations. The default path has no history. [The conversation guide](CONVERSATIONS.md) covers trusted identities, ambiguity, costs, expiration, transactional completion and the exact content of replay. Each path works with one optional protected lookup.

## Optional trusted system instruction

An enabled advisor requires any Spring placeholders in its configured instruction to resolve
before the guarded client is created. If one is missing, startup reports the property name
without printing the instruction. A disabled advisor ignores this setting.

By default every system message is rejected. If a dedicated client requires a fixed instruction, set `incognito.advisor.trusted-system-prompt` to a nonblank, public, static literal such as `Write a receipt.`. With this property set, exactly one matching system message must precede the user message. Missing, repeated or modified instructions are blocked. Match the configuration in the builder.

```java
var client = builder.defaultSystem("Write a receipt.").build();
```

For manually built clients use `IncognitoAdvisor.builder(model, detector, review, "Write a receipt.")`. Keep the literal independent of user input, account data, credentials and runtime interpolation. The comparison uses the final rendered message. The advisor only forwards a new system message created from the trusted configuration and rebuilds the user message from reviewed text. Neither original metadata map is forwarded.

## Add one protected tool to a request

Use `incognito.springai.ProtectedPrompt` and `incognito.springai.Sensitive` on the public result record. The application chooses the resource before calling the model. Use only a read-only supplier, pass its authorization context explicitly and recheck permissions in the supplier.

```java
@ProtectedPrompt("Active. Contact {email}.")
public record Active(@Sensitive("EMAIL") String email) {}
```

```java
var chunks = client.prompt().user("Prepare a reply for demo@example.org.")
        .advisors(IncognitoAdvisor.lookup("status", () -> new Active(account.authorizedContactEmail())))
        .stream().content();
```

The same lookup works with `.call().content()`. The supplier is held locally. The advisor consumes its private binding and clears the request context. After local review the first model request advertises only the named no-argument function. The result is protected in a separate short-lived scope and sent with the same protected user text and optional fixed system instruction. The second request omits tools. A second tool request fails. There is no automatic restoration. See [tool validation and cancellation](TOOLS.md). Never store a user-specific supplier on a shared builder.

## Local rejection

`incognito.springai.DispatchRejectedException` exposes `reason()` for `NO_DETECTIONS`, `REVIEW_DENIED`, `DETECTION_FAILED`, `DETECTION_OVERLOADED` or `REVIEW_FAILED`. Callback exceptions are replaced by a fixed failure without a cause. A detector throwing `RejectedExecutionException` signals overload. For [a full queue or expired wait](OPERATIONS.md), return a temporary unavailable response if possible. Handle a refusal locally, for example by offering a structured form. Never retry the same text through an unprotected client. Unsupported request shapes and model defaults also block dispatch with an IllegalStateException. On streaming paths, detection and review run on Reactor's bounded elastic scheduler. Do not rely on request-thread local state.

## Why the model is guarded

A previously consumed advisor chain may skip the review step when a caller reuses a request or retries a subscription. The guarded model accepts only an internal, single-use prompt issued by its own advisor. An ordinary prompt reaching that model fails before provider dispatch. Always start a fresh `client.prompt()` for a new attempt. A new attempt can incur a provider charge.

The guarded builder deliberately skips Spring AI's ChatClientBuilderCustomizer beans and application-level ChatClient observation handlers. Those extensions could observe raw input before review or change the chain. Use this feature only where the application can dedicate the entire builder configuration to the protected path. Configure the provider itself with trusted defaults. Existing ChatClient instances, other model clients and model-level observations remain under application control.

## Boundary and limitations

- Without a conversation binding, each request has a new local scope. The scope closes after reviewing and constructing the protected prompt, before model invocation. The client forwards the provider's response without scanning generated text or restoring tokens. Treat that output as sensitive. No reference table, candidate list or restoration tool is provided to the model.
- Zero detections, rejection, detector exceptions and review exceptions prevent dispatch. Detection can miss personal data. Review the complete candidate locally. Never auto-approve a message simply because it has tokens.
- Only one standard UserMessage with no media is accepted. Caller-supplied history, dynamic system instructions, arbitrary tools, additional advisors and custom context parameters are rejected. Only Incognito’s conversation bindings and `IncognitoAdvisor.lookup` are supported.
- The advisor creates a fresh prompt from reviewed messages. It discards request metadata and request options, including per-request model and temperature changes. The guard validates and reapplies the dedicated model's defaults, including the model name and token limit, before each dispatch. This includes the follow-up after a lookup.
- The advisor owns the tool lifecycle through the Spring AI 2 `ToolAdvisor` marker. Only an explicitly bound lookup can introduce a declaration.
- Supported defaults are Spring AI's standard chat options, standard tool options without callbacks or context, and a restricted subset of `OpenAiChatOptions`. Stop strings, custom headers, credential and endpoint overrides, metadata, identifiers, tool choices, extra body fields, response formats, stream overrides, enabled storage and multiple choices block dispatch. Use [dedicated SDK clients](SPRING-PRACTICES.md#upgrading-a-host-application) to configure transport.
- Use a dedicated model without default tools, tool callbacks, extra headers containing user data, or hidden prompt injection. Model-level defaults, provider retries, logs and observation handlers are outside the advisor. Disable raw prompt capture before building the client.
- Direct model calls, manual builders without the advisor, overridden builder configuration and other clients bypass the protection. This integration is not a global outbound filter. The advisor never restores originals. Review and local identity resolution add no LLM request. A completed tool lookup adds one follow-up. Token lengths can still change billed input size.
