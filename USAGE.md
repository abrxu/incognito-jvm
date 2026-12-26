# Using Incognito JVM

See the [quick start](README.md) for a local build or run the [reference service](examples/reference/README.md) to inspect a guarded request over HTTP.

## Guarded ChatClient

Install the [starter](STARTER.md) in a dedicated application with a ChatModel. For a first run without weights, configure the rules-only profile and supply a strict local review bean. The production profile and approval policy must be chosen against application-specific examples.

```yaml
incognito:
  advisor:
    enabled: true
  profile: performance
```

```java
@Bean
DispatchReview dispatchReview() {
    return candidate -> candidate.matches("Check account for <EMAIL:[0-9a-f]{32}>[.]");
}
```

Inject `ChatClient.Builder`. The usual `.call()` and `.stream()` APIs use the same local review and a single-use approval check at the model boundary. Bind a read only for a pre-authorized resource. The tool result must be a classified record.

```java
@ProtectedPrompt("Active. Contact {email}.")
public record Active(@Sensitive("EMAIL") String email) {}
```

```java
var client = builder.build();
var answer = client.prompt().user("Check account for demo@example.org.").call().content();
var stream = client.prompt().user("Check account for demo@example.org.")
        .advisors(IncognitoAdvisor.lookup("status", () -> new Active("contact@example.org")))
        .stream().content();
```

The fixed status template is public. Use [the Advisor guide](ADVISOR.md) for imports, local ONNX configuration, mandatory review and compatibility. A successful tool request adds a second provider invocation. The model cannot select an identity or request a restored value through the lookup.

## Privacy boundary

Protection applies to the opt-in guarded builder and explicit adapters. Unwrapped ChatModel calls, independent clients, embeddings, retrieval and external memory are outside that boundary. Keep raw values, restored output, tool secrets and scope identifiers out of logs and provider messages. Confirming a graph link never grants disclosure rights. Only trusted application code may restore selected originals locally.

## Structured Spring AI calls

Declare a public record in a trusted application package. Keep the template and labels static and free of personal data. Every component must be a nonblank String annotated with a type and referenced in the template.

```java
import incognito.springai.ProtectedPrompt;
import incognito.springai.Sensitive;

@ProtectedPrompt("Draft a receipt for {name}, document {document}.")
public record Receipt(@Sensitive("PERSON") String name, @Sensitive("DOCUMENT") String document) {}
```

Inside application code with a dedicated, tool-free ChatModel and a Receipt instance, use the adapter explicitly.

```java
try (var scope = new Scope()) {
    var response = new ProtectedChat(model).call(scope, receipt);
    return response.getResult().getOutput().getText();
}
```

The adapter builds one fresh prompt from static text and opaque tokens. Repeated slots reuse a token within the call. Each subsequent call issues new tokens. All fields must pass validation before any new reference becomes visible in the scope. If the last field contains a reserved token, earlier fields from this record are discarded too.

No graph, original field, application ID or restoration capability is passed to the model. The response stays untrusted and pseudonymized. No follow-up, tool execution or restoration is performed by the adapter. Use a dedicated model without default tools, history, interceptors or context injection. Provider clients may have their own retries. Do not log input records or send restored text back into history.

The host application owns authorization, scope lifetime, logs and model configuration. No general data leakage guarantee is possible. See [Spring design and tests](SPRING-PRACTICES.md).

## Reviewed free text

With Spring Boot, inject `incognito.springai.ProtectedChat` as `chat` and [`incognito.boot.DetectionPolicy`](STARTER.md#reviewed-free-text) as `policy`. Pass `policy.detector()` to both reviewed methods. A raw `Detector` bean can omit the configured rules and can be absent entirely. For a rules-only example with a dedicated `ChatModel`, use these properties.

```properties
incognito.pseudonymization.enabled=true
incognito.profile=performance
incognito.spanish.enabled=true
incognito.rules[0].type=BADGE
incognito.rules[0].pattern=\\bEMP-[0-9]{4}\\b
```

Review the entire candidate locally. This example accepts only a fixed template. Treat the candidate as sensitive and never send it to a remote reviewer.

```java
var input = "Me llamo Luz Niebla. EMP-1234 demo@example.org";
var detector = policy.detector();
java.util.function.Predicate<String> review = text -> text.matches(
        "Me llamo <PERSON:[0-9a-f]{32}>[.] <BADGE:[0-9a-f]{32}> <EMAIL:[0-9a-f]{32}>");
try (var scope = new Scope()) {
    return chat.callReviewed(scope, input, detector, review);
}
```

For streaming, replace the `try` block with the following return statement. Reactor opens a scope per subscription and closes it on completion, error or cancellation.

```java
return reactor.core.publisher.Flux.using(Scope::new,
        scope -> chat.streamReviewed(scope, input, detector, review), Scope::close);
```

Without Boot, construct `new ProtectedChat(model)` and build the same rules with `incognito.Detector` and `incognito.DetectionProfile`.

```java
var detector = Detector.combine(DetectionProfile.PERFORMANCE.detector(null), Detector.spanish(),
        Detector.pattern("BADGE", java.util.regex.Pattern.compile("\\bEMP-[0-9]{4}\\b")));
```

Both reviewed methods also run `Detector.baseline()`. Give them the original input. Calling `Pseudonymizer.protect` first would publish a separate set of tokens before review.

The review receives the exact candidate prompt after overlapping detections are merged. During review, the new tokens are absent from `scope.referencesFor` and cannot be restored. Detector failure, zero matches, a denied or throwing review, or closing the scope during review prevents dispatch and discards the batch. Rejection preserves earlier and concurrent successful batches in an open scope. The adapter commits after successful record validation or free-text approval. This happens before checking model defaults and calling the provider. A later rejection of model defaults or a provider failure leaves those references available until the scope closes.

Review is mandatory because detection can miss data even when some matches are correct. Never use an unconditional approval predicate. For more on scope lifetime, see [the streaming guide](STREAMING.md).

## Local detector experiment

```java
import incognito.Detector;
import incognito.Scope;
import java.util.Set;

try (var scope = new Scope()) {
    var message = scope.detectAndProtect("Contato: ana@example.org", Detector.baseline());
    String protectedText = message.text();
    String localPreview = scope.restore(protectedText, Set.copyOf(message.tokens()));
}
```

Only restore into an authorized local destination. The example authorizes every token from this one synthetic message for a local round trip. In a real application, derive the allowed subset from a trusted policy. Never take it from a model response.

When a local policy permits all email addresses in a reviewed message, select them by exact type. This avoids parsing token strings or depending on detector order.

```java
try (var scope = new Scope()) {
    var message = scope.detectAndProtect("CPF 000.000.000-00, desk@example.org", Detector.baseline());
    var emails = message.tokensOfType("EMAIL");
    // This synthetic example has exactly one approved mailbox.
    String reply = "Sent to " + emails.iterator().next();
    String display = scope.restore(reply, emails); // Sent to desk@example.org
}
```

`tokensOfType` returns an immutable set for this result only. An absent type gives an empty set. A token from another message, a CPF or a merged `SENSITIVE` match is outside this selection. Restoring a reply that also contains any unapproved token fails the entire operation. If two addresses have different permissions, narrow the set using trusted application data before restoring.

### Pick a detector for the input

`Detector.baseline()` covers a narrow set of email and CPF patterns. Use
`DetectionProfile.PERFORMANCE.detector(null)` in plain Java or
`incognito.profile=performance` in Boot for the wider rules. Reuse
the detector across requests and keep the scope local.

| Synthetic input | Behavior covered by tests |
| --- | --- |
| `CNPJ: 2NP47R0Y00B170` | Match the whole labeled registration, including letters. An unlabeled compact code can be a public reference. |
| `Fature para 2N.P47.R0Y/00B1-70.` | Standard formatting gives evidence for a CNPJ even without the label. The last two characters must be digits. Checksum validity is not required. |
| `i.o'connell+help@example.org` | Include the internal apostrophe and tag in the email span. |
| `Nome do cliente: Iara Mota` | Match a name after an explicit personal field. Free-form names can still be missed. |
| `Full Name: Dana Phone No.: (OO) 9 5555-O1 12` | Protect the name and scanned phone separately, leaving both labels visible. |
| `DOB: 1O.12.198O@example.org` | Keep the complete mailbox as `EMAIL` when the date match falls entirely inside it. |
| `C P F: OOO.123 .456-7l` | Mask the scanned value, including the spaces and letters. Authorized restoration returns exactly what the scanner produced. |

All three detection profiles apply [OCR rules](core/src/test/java/incognito/OcrFieldTests.java) to labeled
CPF, CNPJ, CEP, SSN, phone and birth date fields. These rules require a supported format and at least
three digits in the value. They tolerate some letter substitutions such as `O` for `0` and `l` for `1`.
[Scanned phones](core/src/test/java/incognito/OcrPhoneTests.java) can include spaces in the label,
an international prefix and line breaks between groups. For example, in `Te1ef0ne: +55 (4I) 9 8765–43O1`,
only the number is protected. A specific English phone cue also allows two groups of three and four
characters separated by spaces, as in `Voicemail: 555 O1Z3`. Here `Z` can stand for `2`.
Without a label, the OCR phone rule requires a clear `+55` or `+1` prefix, an area code, a separate
final group of four characters and at least six actual digits across the number, as in `+1 (2O2) 555-O1Z3`.
Other rules and models can also match unlabeled values. See the [OCR evaluation](onnx/evaluation/ocr/README.md)
for missed values and false alarms.

[Scanned mailboxes](core/src/test/java/incognito/OcrMailboxTests.java) need a recognized ending.
A nearby email label or delivery instruction helps recover split words, as in \`Email: river stone47@horizon org\`
and \`Send it to maya li@office org\`. More distinctive forms such as \`call@site. org\` and
\`press+group(Hsender test\` can match without a label.
Adding \`Detector.spanish()\` enables cues such as \`Correo:\` and \`Buzón:\`. Restoration preserves the
observed characters. With a delivery cue the rules can also recover some substitutions for `@`,
as in `Escrever para propostasQarquivo.com.br`. A long lowercase string with an internal `g` can
also match after a cue. Tagged addresses such as `nota+novaGcontato.empresa.org` can match
without a cue, including up to two extra dotted host labels. Public domains can look like these forms,
and ambiguous or unlabeled damage can be missed.

See the [registration](core/src/test/java/incognito/AlphanumericCnpjTests.java),
[email](core/src/test/java/incognito/ObfuscationDetectorTests.java) and
[name](core/src/test/java/incognito/NameDisclosureTests.java) regressions.
A successful match does not validate the person's identity or the document.

## What the prototype guarantees

A Scope owns an in-memory lookup table. Create one per request. For multi-turn chat, use [Conversation](CONVERSATIONS.md) with an authorized principal, a short expiry and explicit history policy. Close it when done. Never share a scope between principals. Closing drops internal references but cannot wipe immutable strings or invalidate snapshots held by callers.

Direct `scope.issue` and `scope.detectAndProtect` publish on success. For a set of values that should become available together, open `try (var batch = scope.beginBatch())`, use `batch.issue` or `batch.detectAndProtect`, and call `batch.commit()` only after local validation. Closing an uncommitted batch or failing during issuance or detection discards its pending references. Finish each batch method before issuing, detecting or committing again on that batch. Separate batches can run concurrently. Closing the parent scope invalidates outstanding batches.

Each low-level Scope issuance is distinct, including identical names. Reuse an issued token in `Scope.Span` when the application knows the identity. Automatic detection creates a fresh token per hit.

For both `Scope.Span` and custom `Detector.Hit` values, use nonempty ranges in the original Java string. Count UTF-16 code units, with an inclusive start and an exclusive end. In `😀Ana`, the emoji spans `[0, 2)` and the name spans `[2, 5)`. An endpoint at index 1 splits the surrogate pair. Scope rejects that operation, and `Detector.combine` rejects the hit even if another match covers the whole pair.

The core baseline uses exploratory email and CPF-shaped patterns without checksum validation. They miss people and other sensitive content. Unrecognized input passes through unchanged. Never forward this experimental output to a real provider on the assumption it is safe.

Detection exceptions and inconsistent spans interrupt substitution. A successful call cannot prove complete coverage. Canonical unknown or unauthorized tokens fail restoration. Malformed placeholders remain literal. A token is a reference, never authorization.

## Two people with the same first name

```java
try (var scope = new Scope()) {
    var silva = scope.issue("PERSON", "João Silva");
    var pereira = scope.issue("PERSON", "João Pereira");
    var mention = scope.pending("PERSON", "João", Set.of(silva, pereira));
    var document = scope.issue("DOCUMENT", "12345678");
    scope.link(mention, "PRESENTED", document);
    var firstTurn = scope.snapshot();
    scope.registerApplicationId(pereira, "customer-42");
    scope.confirmByApplicationId(mention, "customer-42");
    var secondTurn = scope.snapshot();
}
```

Confirmation represents a trusted later clarification. Resolve IDs from authenticated application evidence only. Never trust an ID generated by the model. This step is local and adds zero provider calls. The original edge still points at the mention. Follow its resolved reference in the second snapshot. Earlier text and snapshots remain unchanged. Presenting a document does not establish ownership. Restoring the mention returns the original short name. The Conversation API adds candidate matching, trusted attribute bindings and optional reviewed replay.

`Scope.referencesFor(type, original)` finds all matching local references by exact type and original text, including duplicates. Matching text alone cannot establish identity or access rights. Use a fresh scope and an explicit disclosure policy. Never obtain the allowlist from the provider.

## Evaluate locally

The [multi-turn report](onnx/TURNS.md) covers 100 synthetic messages in PT-BR and English. With local models and no application bindings, `BALANCED` improved from 99 to 113 exact matches out of 113. Separate tests check corrections, shared attributes and pending homonyms against application-supplied identities. See [how to replace one relationship](CONVERSATIONS.md#correct-one-relationship).

Start with [the bilingual challenge](onnx/CHALLENGE.md). On the original 360 messages, `BALANCED` covered all 415 annotated values. Exact phone matches improved from 24 to 39 of 40. Overall exact matches rose from 323 to 375, and control messages flagged fell from seven to four of 88. In 48 additional messages it matched all 46 values exactly and flagged none of 16 controls. These are local regression results on synthetic data. Unseen prompts can still expose sensitive text.

The [earlier bilingual benchmark](onnx/BILINGUAL.md) covers another 104 messages. The [PT-BR report](onnx/EVALUATION.md) includes the single-message evaluation, throughput and memory measurements. With the current rules, `BALANCED` covers 68/68 values in the earlier Portuguese conversation set and 49/49 in [English conversations](onnx/ENGLISH-CONVERSATIONS.md). The [conversation guide](CONVERSATIONS.md) explains how identity and history are handled locally.

For a quick rules-only check, use the core evaluator below. It has a separate input format.

Run `make evaluate DATA=/absolute/path/to/local.txt` with a UTF-8 file, one example per line. Keep real data outside the project. Mark every expected span as `[TYPE:value]`. Literal brackets and nested labels are unsupported. An unmarked line is a negative example. Only aggregate exact type and span matches are printed. TP, FP and FN mean true positives, false positives and false negatives. Undefined ratios appear as n/a. Four samples demonstrate failure modes and cannot establish quality. Submit synthetic regressions only.

See [design evidence](RESEARCH.md) and [planned work](BACKLOG.md). External resolution and distributed persistence remain out of scope for this build.
