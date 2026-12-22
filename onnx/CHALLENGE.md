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

On the original 360 messages, BALANCED at `f76582b` produced 375 exact matches, 52 unmatched predictions and 40 unmatched annotations. These totals give 87.8% micro precision, 90.4% recall and 89.1% F1. The detector masked all 7,232 labeled UTF-16 units and 50 of 20,683 unlabeled units. The classification cases below form a separate batch.

A model can label the tail of a phone number as a document. The profile now prefers a complete structured number over contained numeric guesses. Conflicting structured labels or crossing spans still produce a protected union. On the original set, BALANCED predictions without an exact annotation fell from 108 to 52. That count includes wrong types, extended spans and fragments. It differs from the number of clean messages flagged.

A disagreement can also reflect the annotation policy. In the [PT-BR legal probe](src/test/resources/challenge-v2/pt/probe/legal.txt#L5) the frozen label for a CNH is `DOCUMENT`. PERFORMANCE predicts `DRIVER_LICENSE` at the same offsets. This counts as one covered span, one false positive and one false negative. Preserve this result when comparing revisions.

The remaining [phone mismatch](src/test/resources/challenge-v2/pt/reserve/tech_support.txt#L7) has 11 digits and no explicit phone label. The fallback masks it as `CPF`. Use a trusted binding when the application knows the field. Four controls still trigger substitutions, including a highway location and invoice number in Portuguese and a return reference and ticket in English. The [English filtering rules](../ONNX.md#model-and-rule-boundaries) cover isolated status codes and quantities, including a status such as `HTTP 503` split into two `ADDRESS` predictions.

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
- For BALANCED and STRICT, each language and batch must retain full coverage, a minimum exact count and ceilings on unmatched predictions, control alarms and extra masked units. Splitting one mistyped span into multiple tokens can increase unmatched predictions while leaving coverage unchanged.

## Checks without model files

Run the corpus audit and the rules-only diagnostic probes from the repository root. These tests also run during the default Maven build.

```sh
./mvnw -pl onnx -am test -Dtest=CorpusInventoryTests,ChallengeTests \
  -Dsurefire.failIfNoSpecifiedTests=false -Dincognito.breakdown=true
```

[CorpusInventoryTests](src/test/java/incognito/onnx/CorpusInventoryTests.java) reads all ONNX test resource text files, including those with ownership markers and annotated controls. It compares independent messages and files after Unicode NFC normalization, lowercasing and folding whitespace. It also repeats the check with each sensitive value replaced by a placeholder to catch reused message templates. The detector still receives the original text with annotation markup removed. Repeated templates within a single thread can represent corrections, as in [the claims fixture](src/test/resources/conversations/claims.txt).

The [intake sample](evaluation/intake/README.md) adds 80 messages in two files, including 20 controls and 76 labels. Including the [cross-language diagnostic](evaluation/cross-language/README.md), both [OCR batches](evaluation/ocr-holdout/README.md), the [Spanish rules evaluation](evaluation/spanish/README.md) and the [phone and form sample](evaluation/fields/PROTOCOL.md), the inventory contains 101 files, 2,813 unique messages, 950 controls, 2,600 labeled spans and 2,811 distinct templates.

The inventory at `f76582b` contains 78 files, 1,153 messages, 248 control rows and 1,434 labeled spans. The two repeated templates occur within the claims thread. It covers several tasks, from stateless detection through trusted identity binding. There is no single accuracy score for this collection. Duplicate checks cannot detect paraphrases, verify the author's intent or guarantee an independent split. The [OCR sample](evaluation/ocr/README.md) adds 96 rows with 104 labels, including 28 controls, and `CorpusInventoryTests` includes them in the duplicate checks. Before adding a new blind batch, ask a second reviewer to verify its types, boundaries, negative controls and domain assumptions. Freeze the annotations and record the first run before tuning.

[ChallengeTests](src/test/java/incognito/onnx/ChallengeTests.java) replays the 12 diagnostic conversations with PERFORMANCE, including 24 negative turns. The model-free checks enforce a minimum covered count and exact count and a maximum unmatched prediction count **per domain**. They also require exact phones and emails, zero masked controls and zero excess units across each language. A gain on one thread cannot offset a regression below another thread's limits.

| Diagnostic baseline at `f76582b` | Fully covered | Exact | Fully covered names | Controls flagged |
| --- | ---: | ---: | ---: | ---: |
| PT-BR PERFORMANCE | 32/41 | 29/41 | 0/8 | 0/12 |
| English PERFORMANCE | 50/74 | 50/74 | 1/24 | 0/12 |

The name counts illustrate why these synthetic probes alone cannot qualify a profile for free-text use. Each domain has only one eight-turn conversation per split and language. Use `-Dincognito.breakdown=true` for per-thread metrics and per-type totals within each batch and profile. The flag prints counts without message text. A type's precision uses predictions of that type. Its recall and coverage use annotations of that type. A wrong label reduces exact recall and can still provide full coverage. A dash means the denominator is zero. The [local evaluation guide](LOCAL-EVALUATION.md#read-the-results) describes the unit and control denominators.

## Reproduce offline

Use Java 21, cached Maven dependencies and the [two local model directories](../ONNX.md). From the project root run

```sh
./mvnw -o -pl onnx -am test -Dtest=CorpusInventoryTests,ChallengeTests,ConversationSemanticTests \
  -Dsurefire.failIfNoSpecifiedTests=false -Dincognito.holdout=true \
  -Dincognito.ptbr.directory="$PWD/../models/pii-br" \
  -Dincognito.en.directory="$PWD/../models/pii-en"
```

Expect ten tests and zero skips. Without model paths, five tests run and five model-dependent tests skip. Omitting `incognito.holdout` selects diagnostics, evasion and the new classification cases for model inference. Add `-Dincognito.trace=true` for local failure analysis by row, offset and type. Trace output omits raw message text.

### Paired phone and form evaluation

See the [paired results](evaluation/fields/README.md) for the first run on 168 messages and the command to compare two core revisions with the original scorer.

[FieldSampleTests](src/test/java/incognito/onnx/FieldSampleTests.java) verifies the manifest frozen at `b8ca1d5`. Each phone set has 48 rows, 32 labeled phones and 16 controls. The Spanish set has 72 rows, 82 labels and 24 controls. To check the inputs and inventory without running detectors, select `-Dtest='CorpusInventoryTests,FieldSampleTests#verifyInputs'` in the offline command above.

For each revision, run the same harness with the same two local models from a clean checkout.

```sh
./mvnw -o -pl onnx -am test -Dtest=FieldSampleTests \
  -Dsurefire.failIfNoSpecifiedTests=false -Dincognito.revision="$(git rev-parse HEAD)" \
  -Dincognito.ocr.pairs=true \
  -Dincognito.ptbr.directory="$PWD/../models/pii-br" \
  -Dincognito.en.directory="$PWD/../models/pii-en"
```

Expect five tests, zero skips and 432 `fields pair` lines. The three phone profiles contribute 144 lines per language. Spanish PERFORMANCE and PERFORMANCE+SPANISH contribute 72 each. Check the Java version, architecture, manifest, weight and vocabulary hashes before pairing by language, profile and one-based line number. The `covered` and `exact` bits follow annotation order and are empty on controls. Compare each bit, the `exposed` and `excess` UTF-16 unit counts and the control `alarm` flag. The report omits message text and annotated values. Use `-Dincognito.ocr.report=true` alone for metadata and aggregate results.

### Printed OCR evaluation

The [first printed sample](evaluation/scans/README.md) and the
[independent recheck](evaluation/scans/recheck/README.md) each pair 144 clean synthetic
lines with two Tesseract readings per line. The [transfer study and replication](evaluation/scans/transfer/README.md)
add 180 more lines, plus 56 English operational messages tested as clean text.
The [mailbox and inventory study](evaluation/scans/field/README.md) adds 108 pilot
lines and an independent set of 72 lines. Both sets include PT-BR and Spanish
email addresses and English controls that resemble personal numbers.
Use the frozen transcriptions directly.
No OCR installation is required.

```sh
./mvnw -o -pl onnx -am test -Dtest=PrintedSampleTests,CorpusInventoryTests \
  -Dsurefire.failIfNoSpecifiedTests=false -Dincognito.revision="$(git rev-parse HEAD)" \
  -Dincognito.ocr.pairs=true \
  -Dincognito.ptbr.directory="$PWD/../models/pii-br" \
  -Dincognito.en.directory="$PWD/../models/pii-distilbert-en" \
  -Dincognito.es.directory="$PWD/../models/ner-es"
```

Expect eight tests, zero skips, 1,152 pairs each for `scans` and `recheck`, 972 for
`transfer` and `field` individually and 648 each for `replication` and `sealed`.
Without models, three tests skip. The limits for the [first study](evaluation/scans/limits.tsv)
and [recheck](evaluation/scans/recheck/limits.tsv) list one-based lines allowed to be incomplete or
trigger on controls. A dash means none. The test also bounds total exposed and excess UTF-16
units and unmatched predictions and requires a minimum number of exact matches. Use
`python3 onnx/evaluation/scans/compare.py before.log after.log` to see individual changes.
Append `--recheck` to compare the second sample instead.

## Limits and next tests

Synthetic distributions differ across languages, especially the number of labeled service references. Do not rank the models by the totals. The next blind evaluation should vary domains, authors, OCR quality, code switching and false-positive controls. Record its first result before changing any detector. Keep customer data outside the repository.

A partial detection can leave clear text next to a token. Use [classified input fields and local dispatch review](../ADVISOR.md) to enforce the application's disclosure policy. The [demo](../demo/README.md) shows a local rejection when an extra field falls outside that policy.
