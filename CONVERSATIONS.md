# Contextual identity across turns

Use a `Conversation` when one authenticated chat needs stable local references. A regular guarded call starts fresh. Only explicit request bindings enable conversation state. See [the local replay](demo/README.md) for a four-turn example with two people named João, a spelled-out mention and a tool call.

The [100-turn examples](examples/README.md) use `new Conversation(100, 1024)` or `spring.incognito.conversation.max-turns=100`. A history window controls what is sent. It does not shorten stored history or reset the default 32-turn limit. See [local measurements and limitations](LONG-TURNS.md).

## Start with a local conversation

This Java 21 example uses no network or Spring classes. The strings, offsets and IDs represent trusted form fields from an authorized application. The rules profile has limited coverage. Supply a local model through `DetectionProfile.BALANCED.detector(model)` for free text. Verify each proposed message locally before sending it anywhere.

```java
import incognito.Conversation;
import incognito.DetectionProfile;
import incognito.IdentityBinding;
import java.util.List;
import java.util.Set;

var rules = DetectionProfile.PERFORMANCE.detector(null);
try (var chat = new Conversation()) {
    try (var first = chat.begin()) {
        first.protect("João Silva e João Pereira", rules, List.of(
                IdentityBinding.person(0, 10, "customer-a"),
                IdentityBinding.person(13, 25, "customer-b")));
        first.commit();
    }
    String pending;
    try (var second = chat.begin()) {
        pending = second.protect("J O A O", rules, List.of());
        second.commit();
    }
    var candidates = chat.snapshot().mentions().get(pending).candidates();
    chat.confirmByApplicationId(pending, "customer-b");
    try (var third = chat.begin()) {
        String email = "joao@example.org";
        third.protect(email, rules, List.of(
                IdentityBinding.attribute("EMAIL", 0, email.length(), "customer-b", "CONTACT")));
        var replay = third.replay(2, Conversation.HistoryView.CONFIRMED_REFERENCES);
        third.commit();
    }
    String display = chat.restore(pending, Set.of(pending));
}
```

The example assumes a verified local selection of the second customer before confirmation. The pending reference restores to `J O A O`. It grants no permission to restore the candidate’s full name. The projected second message uses the canonical token, while `chat.history()` retains the original pending token. A future short mention can be ambiguous again. Keep IDs, candidates, relationships and originals local. Never accept an ID, binding, confirmation or restoration allowlist from a model.

## Attach a conversation to the guarded client

Configure the [starter](STARTER.md) with `spring.incognito.conversation.enabled=true`, a [guarded builder and DispatchReview](ADVISOR.md). Resolve the principal through authentication, include the tenant in its namespace and authorize the chat before every lookup. The example uses `incognito.ConversationStore` and `incognito.springai.IncognitoAdvisor`. The application supplies the verified customer ID, the authorized chat key and a review policy for every accepted message shape.

```java
var chat = store.get(principalKey, authorizedChatKey);
var text = "João Silva pediu atendimento.";
var person = IdentityBinding.person(0, "João Silva".length(), verifiedCustomerId);
var answer = client.prompt().user(text)
        .advisors(IncognitoAdvisor.conversation(chat, person))
        .call().content();

var stream = client.prompt().user("João Silva retornou.")
        .advisors(IncognitoAdvisor.withHistory(chat, 1, person))
        .stream().content();
```

Attach the handle per request. Never capture it on a shared builder. Subscribe once. A second attempt needs a fresh prompt and may incur another charge. A guarded request accepts one new plain user message and an optional preconfigured public system literal.

| Request binding | Visible to the provider |
|---|---|
| `conversation(chat, ...bindings)` | Only the reviewed current message, with local reference continuity. |
| `withHistory(chat, n, ...bindings)` | Up to `n` previously committed user messages as originally protected, followed by the current one. |
| `withConfirmedHistory(chat, n, ...bindings)` | Same window, with previously confirmed pending references projected onto their canonical person tokens. This deliberately reveals the correlation. |

History replay uses the saved messages and checks their literal segments against currently known values before dispatch. A newly recognized secret in the selected window blocks replay. This check uses exact matching with boundary rules. Spelling changes or an initial miss can still leave sensitive text in history. The application must review each proposed message again, including every replayed message. Historical context can make separate pieces of text identifying in combination. Choose a narrow window and allow only safe content. No assistant response, arbitrary caller-supplied history, tool result or graph is automatically replayed. The guarded client does not rerun the neural detector on old turns.

Identity resolution adds zero provider requests. Including history increases input length and may affect token charges. A successful [lookup](TOOLS.md) adds one model invocation. The result uses an independent short-lived scope. Its references cannot be restored through the conversation. User tokens, types, repeated phrases and approximate structure can reveal relationships even without original values.

## Identity evidence

- A binding uses start-inclusive, end-exclusive Java UTF-16 offsets in the final rendered user text. Binding two different people to one occurrence or crossing a binding with a detection rejects that turn. The host must independently validate offsets and ownership.
- Stable application IDs distinguish homonyms. A new spelling bound to the same ID creates a reversible alias with an `ALIAS_OF` edge. `personToken(id)` returns the canonical reference. Equal unbound text has a separate lexical reference. Even a single similar candidate does not establish ownership.
- Exact matches from earlier turns can protect repeated values when a detector misses them. Very short fragments use stricter boundaries. The library does not infer the subject of arbitrary pronouns or automatically resolve reformatted identifiers.
- The same literal can be one person's `PHONE` and another person's `CPF`. A clear field label can select the corresponding token. If both tokens already exist and the entire message contains only those digits and surrounding whitespace, a phone or CPF prediction yields a neutral `SENSITIVE` token. A trusted binding still takes precedence. This safeguard does not resolve ambiguous prose or compare different number formats. No inferred type adds an ownership edge.
- An already detected `PERSON` can propose multiple trusted candidates based on a first name or full name. For spellings of at least three code points after normalization, this comparison tolerates case, accents and some separators. The bytes used for restoration stay intact. Similar spelling can introduce spurious candidates. Confirmation requires trusted evidence for this specific occurrence.
- An attribute can refer to a person bound earlier or in the current request. Reuse a span in two attribute bindings to represent a shared value. Use `IdentityBinding.replacing` for a correction that belongs to the current turn. The existing `unlink` and `link` methods take effect immediately between turns. Removing a link retains the underlying mapping and historical record. Use `referencesFor(type, original)` only in trusted application logic.
- The application can supply its own types and relations using uppercase labels. Manual edges and trusted metadata stay in memory. Confirmation never changes disclosure permissions. Restore only explicitly approved tokens to an authorized local destination after the complete output has arrived.

## Correct one relationship

Suppose the application has already verified two customers and registered their IDs in `chat`. Both use the same membership code. Later the application verifies a different code for one of them. The host supplies the ID, the relationship and the **specific previous token**. It can do this even when a customer has several memberships.

```java
String shared;
try (var turn = chat.begin()) {
    String code = "MBR-71408";
    shared = turn.protect(code, rules, List.of(
            IdentityBinding.attribute("MEMBERSHIP", 0, code.length(), "customer-a", "HOLDS"),
            IdentityBinding.attribute("MEMBERSHIP", 0, code.length(), "customer-b", "HOLDS")));
    turn.commit();
}
try (var turn = chat.begin()) {
    String code = "MBR-71409";
    var change = IdentityBinding.replacing("MEMBERSHIP", 0, code.length(), "customer-a", "HOLDS", shared);
    String updated = turn.protect(code, rules, List.of(change));
    turn.commit();
}
```

Here the entire first message contains one value, so its protected output is exactly one token. In a longer message, retain the verified field token locally. The application can check the current edges in `chat.snapshot()` and use `referencesFor` to find the token for a known value. Do not use the last token seen in a prompt as evidence.

Only the selected customer's `HOLDS` edge changes. The other customer's link, earlier messages and the old token remain intact. Repeating an old value can still yield the old token. A reference in a message carries no authority to reinstate a link. A stale or missing edge, a type mismatch or a request to remove and reassert the same edge fails the operation. Review corrections before binding them. A draft is discarded when a turn closes without committing. The same binding works with `IncognitoAdvisor.conversation(chat, change)` for calls and streams.

Use `Detector.combine` to add a field format independent of these links. For example, with a local `model` and imports for `incognito.Detector` and `java.util.regex.Pattern`, add a membership pattern to the blended detector.

```java
var membership = Detector.pattern("MEMBERSHIP", Pattern.compile("\\bMBR-\\d{5}\\b"));
var detector = Detector.combine(DetectionProfile.BALANCED.detector(model), membership);
```

A custom detector supplies offsets. If two detectors disagree on a type, their combined span may become `SENSITIVE`. A verified field binding can supply its exact type and owner. The [starter](STARTER.md) accepts a custom local detector bean. Keep the application’s code formats and ownership rules there. Verify the selected profile against local examples.

### How evidence carries over

An observation with the same boundaries as a trusted binding cannot introduce a conflicting remembered type in that turn. The local state remembers adjacent numeric parts of the same type, including trusted segments, so a known sequence can be protected again and unsafe replay blocked. This mechanism is bounded and uses the original spelling. Fresh detections can still change the type. For example, the special isolated-digit safeguard for `PHONE` and `CPF` does not cover all custom pairs.

If two different unbound full names share an initial word of three or more letters, the library can mask a later standalone occurrence of that word with a lexical `PERSON` token. This exact-match heuristic can flag ordinary words. It never creates a customer ID, assigns an attribute or chooses a candidate. Two verified homonyms can instead produce a pending mention for local confirmation. See the [bilingual conversation tests](onnx/TURNS.md).

The five-argument `IdentityBinding` constructor and existing factories remain available. The record now has a sixth component, `previousToken`, which is null for ordinary bindings. Update record patterns and check code that inspects or serializes record components. Keep identity bindings out of provider payloads and logs.

## Lifecycle and failure

The default standalone conversation holds up to 32 committed turns and 1,024 references. Its owner controls its lifetime. The optional store adds a fixed TTL and a capacity bound. It expires lazily. Call `store.remove(principalKey, authorizedChatKey, chat)` to close that instance at the end of the conversation. Unconditional removal also revokes a current replacement. Apply independent limits to bytes, graph operations, message sizes and key lengths. No cross-process cache is configured. Route a conversation to one JVM. Restarts lose state.

Each handle allows one active turn. A draft is private until committed. The guarded client commits after a successful nonblank answer. A synchronous answer can omit its finish reason. Streams require a normal stop and completion. A rejected review, failed tool, cancellation, expiry or missing stop discards the draft. A rollback cannot undo provider traffic, tool side effects or chunks already delivered. Recheck permissions before every operation. An expired handle cannot affect a replacement.

The in-memory state contains sensitive originals. History, snapshots and local model inputs require protection even when tokenized. Closing drops the library’s references. Immutable strings and caller-held copies can remain in memory. Do not log them or use them in telemetry. Benchmark both [Portuguese](onnx/EVALUATION.md) and [English](onnx/ENGLISH-CONVERSATIONS.md) on local examples before choosing a policy.
