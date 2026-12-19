# Streaming with Spring AI

For a Boot application using `ChatClient.Builder`, see [the guarded Advisor](ADVISOR.md). Both `.stream().content()` and `.call().content()` can use one explicitly bound lookup. Start a fresh prompt for every new attempt. Spring AI 2.1.1 can consume its advisor chain on the first subscription. The guarded model rejects subsequent attempts that lack a fresh approval.

For record-based requests with a tool, use [ProtectedTools.stream](TOOLS.md). It validates assembled tool calls, protects the local result and runs at most one follow-up.

## Annotated records without tools

`ProtectedChat.stream(Scope, Record)` returns a cold Reactor `Flux<ChatResponse>`. The synchronous and streaming paths use the same annotation validation and substitution. For a request-scoped stream, create and release the scope within the reactive lifecycle.

```java
@ProtectedPrompt("Draft a receipt for {name}, document {document}.")
public record Receipt(@Sensitive("PERSON") String name, @Sensitive("DOCUMENT") String document) {}
```

```java
public Flux<ChatResponse> receiptStream(ProtectedChat chat, Receipt receipt) {
    return Flux.using(Scope::new, scope -> chat.stream(scope, receipt), Scope::close);
}
```

Each subscription validates the record, issues fresh references and calls the model once. Invalid input or a closed scope fails before dispatch. Cancellation propagates upstream. The adapter has no retry, synchronous fallback or response-driven follow-up. A new subscription or an application-level retry can incur another request. Providers can have separate retry policies.

A token may span multiple events. Chunks are forwarded as received, with no restoration. Never treat a fragment as a complete token. Keep model output untrusted. The guarded advisor owns the tool lifecycle via the Spring AI 2 `ToolAdvisor` marker. This prevents automatic registration of a second tool loop. Use a dedicated model with no default tools, automatic history or custom interceptors that inject private context. ProtectedChat streams do not run tools.

The cold publisher retains its input until released. Avoid caching publishers, logging records, or closing a caller-owned scope before subscription. Keep conversation scopes isolated and close them on expiry.

`StreamTests` covers lazy dispatch, split tokens, failure, cancellation and closed scopes. `StreamPayloadTests` exercises the Spring AI OpenAI client against a loopback SSE server and checks the outbound JSON and the single request count. No provider credentials are required.

## Reviewed text and restoration

`ProtectedChat.streamReviewed` runs detection and the local policy on Reactor’s bounded elastic scheduler. Each subscription stages its own mappings. Cancelling during review discards that batch without waiting for the reviewer, even if it later approves. The adapter commits once the subscription accepts the reviewed candidate for dispatch, before the model checks its defaults. Cancellation after publication propagates to the provider and leaves committed mappings in the caller's scope. Close the scope when the request ends.

Make the authorization context explicit. Never return a raw-value fallback after an error. The stream forwards provider output as received. Generated chunks can contain sensitive text. For authorized display, collect the complete bounded output locally, then call `scope.restore` with an independently authorized subset before closing the scope. Do not restore partial chunks. Keep restored content out of model history, logs and follow-up requests. By default the guarded client closes its scopes privately. A [bound conversation](CONVERSATIONS.md) keeps user mappings after successful completion with a normal stop. Cancellation or failure discards the draft. Consume the entire stream before using an authorized local mapping. Tool mappings stay private.
