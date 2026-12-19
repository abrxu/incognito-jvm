# Bilingual pseudonymization challenge

The local evaluation uses synthetic messages and two pinned ONNX models. Language selection happens before inference. All measurements below use the same annotations and weights on both sides of each comparison. These examples informed development and measure regression. They cannot establish safety on unseen messages.

## Phone and document classification

The comparison uses the source archive from before the phone classification changes as its baseline. The original 360 messages, including 88 negative controls, are unchanged. Both profiles covered all 415 annotated values before and after the change.

| Profile | Dataset | Exact type and boundaries | Exact phones | Controls flagged | Extra UTF-16 units masked |
| --- | --- | ---: | ---: | ---: | ---: |
| BALANCED | PT-BR | 123 → 159 of 177 | 4 → 16 of 17 | 2 → 2 of 44 | 32 → 32 |
| BALANCED | English | 200 → 216 of 238 | 20 → 23 of 23 | 5 → 2 of 44 | 24 → 18 |
| **BALANCED** | **Both** | **323 → 375 of 415** | **24 → 39 of 40** | **7 → 4 of 88** | **56 → 50** |
| STRICT | Both | 308 → 362 of 415 | 24 → 39 of 40 | 25 → 22 of 88 | 401 → 382 |

A model can label the tail of a phone number as a document. The profile now prefers a complete structured number over contained numeric guesses. Conflicting structured labels or crossing spans still produce a protected union. On the original set, BALANCED predictions without an exact annotation fell from 108 to 52. That count includes wrong types, extended spans and fragments. It differs from the number of clean messages flagged.

The remaining [phone mismatch](src/test/resources/challenge-v2/pt/reserve/tech_support.txt#L7) has 11 digits and no explicit phone label. The fallback masks it as `CPF`. Use a trusted binding when the application knows the field. Four controls still trigger substitutions, including a highway location and invoice number in Portuguese and a return reference and ticket in English. The English detector now discards a single short `ADDRESS` prediction in narrow status code and quantity contexts. A nearby address cue or another detected value keeps the prediction.

### New synthetic messages

An independent author provided [24 Portuguese and 24 English messages](src/test/resources/semantics). Seven generic document annotations were mapped to the explicit passport or driver’s license category used by the library before scoring both versions. Text and span boundaries stayed fixed. There are 23 annotated values and eight controls per language. Each message starts a new conversation.

| Profile | Full coverage | Exact type and boundaries | Exact phones | Controls flagged | Extra UTF-16 units masked |
| --- | ---: | ---: | ---: | ---: | ---: |
| BALANCED | 42 → 46 of 46 | 34 → 46 of 46 | 10 → 18 of 18 | 0 → 0 of 16 | 0 → 0 |
| STRICT | 44 → 46 of 46 | 35 → 46 of 46 | 10 → 18 of 18 | 0 → 0 of 16 | 35 → 30 |

The four original BALANCED coverage gaps were two English surnames, part of a Brazilian local telephone number and a passport. STRICT still masks two occurrences of “Social Security” as names. The later [conversation changes](TURNS.md) exclude the leading verb “Text” in this sample and improve two further exact matches on the original set.

### Identity across turns

[ConversationSemanticTests](src/test/java/incognito/onnx/ConversationSemanticTests.java) binds the same digits as one person’s phone and another person’s CPF. All three profiles reuse the right references for explicit labels. An isolated ambiguous number and tested label-format conflicts receive `SENSITIVE` references. The tests verify that graph edges remain unchanged and a grant to restore the phone cannot restore the CPF. A separate 24-turn PT-BR claim now yields 31 of 31 exact values without bindings, up from 30.

## Original challenge history

The following results describe the earlier implementation before the classification changes above.

### What happened on new inputs

Independent authors created the PT-BR and English [conversations](src/test/resources/challenge-v2), the [evasion examples](src/test/resources/red-team-v2), the [acceptance messages](src/test/resources/acceptance-v2) and a final [form audit](src/test/resources/audit-v2). The audit author worked without reading the application, logs or other examples. Diagnostic and evasion cases guided initial development. The following rows preserve the first evaluation of each subsequent batch before corrections based on that batch. Each row uses the version available at that stage.

| Batch | BALANCED on the previous archive | First evaluation on new code | After fixes |
| --- | ---: | ---: | ---: |
| Reserved conversations | 78/112 | 92/112 | 112/112 |
| Acceptance messages | 63/72 | 69/72 | 72/72 |
| Final form audit | 48/54 | 53/54 | 54/54 |

- The reserved conversations revealed incomplete names, addresses, identifiers and dictated contact details. They also surfaced a card expiry labeled as a birth date. The original annotation stays frozen. The rule emits `CREDIT_CARD_EXPIRY`, so the value counts as covered and the type counts as a disagreement.
- The three gaps in the acceptance batch were internal separators in a Brazilian health card number, a mobile number and a payment card. The detector had already covered every digit. A separator still counts as a partial span.
- The audit exposed one missed date after an English correction cue and an em dash. BALANCED refused that message because it found no sensitive span. STRICT covered the date with its broad rule. The targeted correction now covers it in both profiles. The final run on this batch is a regression check.

### Original results

| Profile | Language | Full coverage before | Full coverage now | Exact now | Controls flagged | Extra UTF-16 units masked |
| --- | --- | ---: | ---: | ---: | ---: | ---: |
| BALANCED | PT-BR | 141/177 | 177/177 | 123/177 | 2/44 | 32 |
| BALANCED | English | 181/238 | 238/238 | 200/238 | 5/44 | 24 |
| STRICT | PT-BR | 141/177 | 177/177 | 119/177 | 15/44 | 227 |
| STRICT | English | 183/238 | 238/238 | 189/238 | 10/44 | 174 |

BALANCED went from 258 to 323 exact matches. Its control alarms rose from 6 to 7 and its extra masked units from 47 to 56. The additional alarm was a return label reference treated as a document. Some English model predictions also mask ordinary quantities. STRICT reached 308 exact matches and flagged 25 controls. BALANCED is the starting point for testing these two languages. Review effects on application-specific content before choosing a policy.

| BALANCED by input | Before | After | Exact after | Controls flagged |
| --- | ---: | ---: | ---: | ---: |
| PT-BR diagnostic conversations | 36/41 | 41/41 | 29 | 0/12 |
| PT-BR evasion | 21/32 | 32/32 | 25 | 2/6 |
| PT-BR reserved conversations | 30/41 | 41/41 | 30 | 0/12 |
| PT-BR acceptance | 30/36 | 36/36 | 22 | 0/8 |
| PT-BR audit | 24/27 | 27/27 | 17 | 0/6 |
| English diagnostic conversations | 54/74 | 74/74 | 67 | 0/12 |
| English evasion | 22/30 | 30/30 | 24 | 1/6 |
| English reserved conversations | 48/71 | 71/71 | 57 | 0/12 |
| English acceptance | 33/36 | 36/36 | 32 | 2/8 |
| English audit | 24/27 | 27/27 | 20 | 2/6 |

## How the test works

[ChallengeTests](src/test/java/incognito/onnx/ChallengeTests.java) verifies file digests, unique messages, valid labels, counts and nonblank boundaries. Each of the 24 eight-turn threads uses its own `Conversation`. Each of the other 216 messages gets a fresh conversation. No identity binding, prior gold spans, external resolver or language router assists detection. Some conversations reuse the same value across turns. This measures span protection. Separate tests check whether mentions refer to the same person.

For each committed turn, the test reconstructs original offsets from the tokens, checks that restoration with an empty allowlist fails, and verifies a character-for-character round trip when authorized. A refused turn must leave history unchanged. A positive message with no detections counts as missed even if the application would refuse to send it. The current BALANCED run has zero such messages.

- **Full coverage** requires every UTF-16 unit inside the annotation to be masked. A merged token or several adjacent tokens can cover a value.
- **Exact** requires one prediction with matching start, end and type. Overlapping rules and model predictions can produce a generic `SENSITIVE` token. Type conflicts matter for applications that use typed links.
- **Controls flagged** counts unmarked messages with any substitution. **Extra units** counts masked positions outside annotations on all messages.
- Each language, batch and profile must retain full coverage, a minimum exact count and ceilings on control alarms and extra masked units. A detector that hides the entire message fails these checks.

## Reproduce offline

Use Java 21, cached Maven dependencies and the [two local model directories](../ONNX.md). From the project root run

```sh
./mvnw -o -pl onnx -am test -Dtest=ChallengeTests,ConversationSemanticTests \
  -Dsurefire.failIfNoSpecifiedTests=false -Dincognito.holdout=true \
  -Dincognito.ptbr.directory="$PWD/../models/pii-br" \
  -Dincognito.en.directory="$PWD/../models/pii-en"
```

Expect seven tests and zero skips. Without model paths, only fixture integrity and the rules-only graph test run. Omitting `incognito.holdout` selects diagnostics, evasion and the new classification cases for model inference. Add `-Dincognito.trace=true` for local failure analysis by row, offset and type. Trace output omits raw message text.

## Limits and next tests

Synthetic distributions differ across languages, especially the number of labeled service references. Do not rank the models by the totals. The next blind evaluation should vary domains, authors, OCR quality, code switching and false-positive controls. Record its first result before changing any detector. Keep customer data outside the repository.

A partial detection can leave clear text next to a token. Use [classified input fields and local dispatch review](../ADVISOR.md) to enforce the application's disclosure policy. The [demo](../demo/README.md) shows a local rejection when an extra field falls outside that policy.
