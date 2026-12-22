# Add the starter to an existing Spring AI client

The clinic already has a `ChatModel`, a `ChatClient` bean and a `ChatClientBuilderCustomizer` that adds a fixed system instruction. [ExistingClinicTest](src/test/java/example/ExistingClinicTest.java) starts the same application with the advisor disabled and enabled. An in-process model captures the actual messages. All inputs are synthetic.

## Check how the application creates clients

| Application code | Observed with the advisor enabled |
| --- | --- |
| A `ChatClient` bean built from the injected `ChatClient.Builder` | The model receives a reviewed email token. |
| A `ChatClient` bean created with `ChatClient.create(model)` | The model receives the original email. |
| A direct `ChatModel.call(...)` or `ChatModel.stream(...)` | The model receives the original email. |
| A second `ChatClient.Builder` bean | Startup fails because the guarded builder requires exclusive ownership. |

Search for `ChatClient.create(`, `ChatClient.builder(` and direct `ChatModel` calls or streams before enabling the advisor. For each route that needs protection, inject the Boot-managed builder. A bean that already uses this pattern can keep its call sites.

```java
@Bean
ChatClient clinicClient(ChatClient.Builder builder) {
    return builder.build();
}
```

## Enable review

Add the [starter dependency](pom.xml) using the [local installation instructions](../../STARTER.md). Use the [example settings](src/test/resources/application.yml) and provide a local review bean. This example uses rules only and approves a single sentence shape.

```java
@Bean
DispatchReview dispatchReview() {
    return text -> text.matches("(?:Envie para |Send to )<EMAIL:[0-9a-f]{32}>[.]");
}
```

The test starts with `Send to demo@example.org.` and checks the messages received by the local model. The placeholder below represents a random token.

| Configuration | System message | User message |
| --- | --- | --- |
| Advisor disabled | `Confirm the appointment.` | `Send to demo@example.org.` |
| Advisor enabled | None | `Send to <EMAIL:…>.` |
| Advisor enabled with the fixed instruction restored | `Confirm the appointment.` | `Send to <EMAIL:…>.` |

The guarded builder skips `ChatClientBuilderCustomizer` beans. To preserve the public instruction, set `incognito.advisor.trusted-system-prompt` to `Confirm the appointment.` and supply that exact text with `.system("Confirm the appointment.")` on each request or `.defaultSystem("Confirm the appointment.")` on the injected builder. If the property is set and the instruction is missing, dispatch fails locally. Review [the advisor limitations](../../ADVISOR.md) before migrating a client that also configures tools, advisors or request options.

## Check streaming after migration

Exercise each route through to the last response chunk with a synthetic address and a local model. A test that only constructs a `Flux` can pass without any dispatch. Assert what the model actually received. The manual client and direct model tests reproduce the bypass for both calls and streams.

The streaming test moves the instruction onto the injected builder with `.defaultSystem(...)`. Subscribing to a request with extra text fails with `REVIEW_DENIED` before the model receives anything. The same client then streams `OK` for an approved request. The test verifies that the model receives exactly one call after subscription, containing the trusted instruction and the protected user message. Spring AI's `MessageAggregator` can log the expected rejection as an aggregation error.

## Share a local detector with the guarded builder

[NamedModelTest](src/test/java/example/NamedModelTest.java) uses a [named provider and Spanish rules](../../ADVISOR.md#use-a-named-model-with-spanish-rules) with both `balanced` and `strict`. It checks that local protection, a call and a stream use one detector instance. A conflicting document type fails the application's review before the chat model receives a message.

## Verify locally

Follow the [packaged consumer instructions](../README.md) and run `sh examples/verify.sh` from the repository root. The Boot module runs migration tests and the [100-turn conversation test](src/test/java/example/ClinicConsumerTest.java). The migration checks include invalid switch values with lazy initialization and the ordinary builder after an explicit global disable. No credentials or model files are needed. Before connecting a provider, repeat these assertions with a local model and synthetic examples for each application route.
