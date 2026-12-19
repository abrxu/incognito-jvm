# A bounded Spring AI tool call

For free text, use [IncognitoAdvisor.lookup](ADVISOR.md#add-one-protected-tool-to-a-request) on the guarded ChatClient. The following examples use annotated input records and an explicit scope. Inject ProtectedTools from the starter. Select a fixed tool name in trusted code. Bind the lookup to a single authenticated, authorized resource before dispatch. Use a read-only operation that checks authorization again at execution time. Do not expose arbitrary callbacks or pass identity data through the tool name.

```java
@ProtectedPrompt("Check the current account for {person}.")
public record Request(@Sensitive("PERSON") String person) {}

@ProtectedPrompt("The account is active. Contact {email}.")
public record Active(@Sensitive("EMAIL") String email) {}
```

For an already authorized active account, return only the status sentence and a tokenized email. Static text is visible to the provider. Only use approved templates and trusted record types.

```java
try (var scope = new Scope()) {
    return tools.call(scope, new Request(account.displayName()), "status",
            () -> new Active(account.authorizedContactEmail()));
}
```

The model sees a no-argument declaration. The host closure stays in process and is never registered as a callable restoration method. No identity, account identifier or secret can be supplied by the model as an argument. A model response with no tool request ends the exchange. The adapter accepts a single completed function call with the configured name, a constrained call ID, an empty JSON object and a tool_calls finish reason. Arguments are limited to 64 characters of empty-object JSON and normalized to `{}` before the follow-up. Multiple calls, truncation, wrong names and nonempty arguments are rejected. A closed scope blocks lookup before it starts.

The adapter rebuilds the assistant message without its prose, protects the result with the record renderer, then issues one follow-up without tools. A further tool call fails. One successful lookup costs a second model invocation and repeats the protected prompt. Network clients may add retries. The adapter never restores tokens or exposes a restoration tool.

Use a dedicated model without preconfigured tools, interceptors or private history. Treat responses as untrusted. Keep free text, exception details and model output out of the static templates. See ProtectedToolsTests for the complete loopback HTTP test and rejection cases.

## Streaming with a single lookup

Use the explicit ProtectedTools stream when the model may request the bound record. ProtectedChat.stream remains tool-free.

```java
return Flux.using(Scope::new, scope ->
        tools.stream(scope, new Request(account.displayName()), "status",
                () -> new Active(account.authorizedContactEmail())),
        Scope::close);
```

Every subscription starts a fresh exchange. Normal text is forwarded as it arrives and may include introductory prose before a tool request. A completed tool request is withheld from subscribers. Spring AI 2.1 emits partial `ToolCallPart` frames and the assembled call. Both stages withhold raw argument fragments. Mixed or incomplete tool frames fail locally. Incognito validates the resulting call and waits for clean upstream completion. Adapters that emit unassembled tool requests without a tool_calls finish reason are rejected. Metadata-only chunks with no generations are skipped. Any additional generation after a terminal finish reason is rejected, including a tool request after a stop.

The lookup runs on Reactor's bounded elastic scheduler. Bind an explicit authorization context to the supplier. Request-thread locals may be absent. The follow-up contains the original protected user message, the validated call and the protected result. It advertises no further tools and goes directly to the dedicated model. Any subsequent tool request fails. The adapter adds no retries or synchronous fallback. Re-subscribing can repeat both model calls and the read.

Cancelling the initial stream before completion prevents dispatch of the pending lookup. Once a supplier starts, cancellation cannot guarantee interruption of external work. Use a bounded, read-only operation with its own timeout.

StreamToolPayloadTests exercises two local HTTP SSE responses with fragmented arguments. StreamToolTests covers cancellation, rejection, budget exhaustion, error handling and immediate text delivery.
