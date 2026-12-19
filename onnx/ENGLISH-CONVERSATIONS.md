# English multi-turn evaluation

The English conversation holdout consists of five independently written, fictional threads of seven turns each. It includes rehearsal scheduling, tenancy administration, account recovery, museum archive reconciliation and fieldwork reimbursement. The text represents natural user messages, including repeated names and values, shared contacts, ambiguous first names, aliases, addresses and national or account identifiers. Spelling variations include separated characters, spaced phone digits and spoken or bracketed email separators. The control spans include dates, times, titles and catalog identifiers intended to remain readable.

There are 35 turns, 49 gold PII occurrences, 15 gold trusted binding spans, three ambiguous mentions and 15 explicit controls. Ten turns contain no gold PII.

The fixture text and annotations were written and frozen before any inference on this holdout. The matching hashes are checked by `EnglishConversationTests.fixturesAreFrozen`. This is a synthetic evaluation and its results describe these examples only.

| Fixture | SHA-256 |
|---|---|
| account-recovery | cd93fa909f81dbe5d98b607b688477bd97a46916fd787644ef6b0a50d6cb7e32 |
| archive | f90a346168ea16a544504a8d8f705d3d5079057c68c770cbd6bfeba06877b851 |
| fieldwork | 8b026fd63e64a8869f556fb09827070ecd6feff0256165c5745b1074007d3d0b |
| rehearsal | 27c3a67ceb4dba6355d73c31a4dea53e441b69ce35021478e9fdf03331c2b72a |
| tenancy | 2f5089055fb1b1976b286a65ed2be0d52fa932e259818d769bd9cd01a8b1d87d |

The first evaluation informed subsequent detector changes. These frozen conversations now serve as regression tests. See the [bilingual challenge](CHALLENGE.md) for the newer datasets and results kept separate by split.

## Reproduction

Provision the pinned English model with [the ONNX installer](../ONNX.md). Run the test offline from the repository root.

```sh
./mvnw -o -pl onnx -am test -Dtest=EnglishConversationTests \
  -Dsurefire.failIfNoSpecifiedTests=false \
  -Dincognito.en.directory="$PWD/../models/pii-en"
```

The model-dependent test skips when the directory property is absent. The fixture integrity test always runs.

The test removes the inline gold markers before inference and measures character coverage in three configurations.

- BALANCED uses `EnglishDetector` and `DetectionProfile.BALANCED` on each turn separately.
- The unassisted conversation uses the same detector with a fresh `Conversation` per thread, committing successful turns without application bindings.
- The trusted conversation adds application-supplied bindings for the explicitly annotated mentions and relationship values. Its results have a separate denominator for these known spans, and all remaining spans still depend on automatic detection or known vocabulary.

Coverage is full when every character of a gold occurrence is protected, partial when some are protected and missed when none are protected. This measures redaction, regardless of assigned token label. For conversations, the test restores emitted token occurrences to establish their exact source spans and verifies the complete round trip. Failed or empty-detection turns contribute zero coverage and have a separate turn count. Overlap with any control character counts as a control hit. Coverage of non-whitespace outside gold spans is also recorded per turn.

Successful trusted bindings must preserve distinct canonical identities, alias links, expected shared attribute links and unresolved ambiguity when a candidate mention is created. Unassisted conversations must have an empty identity graph. The test checks that failed turns leave history and graph state unchanged and that conversation-local token sets are disjoint.

## Current regression results

Local run with the pinned English quantized ONNX model and the current BALANCED profile. Both tests passed.

| Configuration | Full | Partial | Missed | Full coverage | Any coverage |
|---|---:|---:|---:|---:|---:|
| Stateless BALANCED | 49 | 0 | 0 | 100% | 100% |
| Unassisted conversation | 49 | 0 | 0 | 100% | 100% |
| Conversation with trusted bindings | 49 | 0 | 0 | 100% | 100% |

The three configurations produced equal gold-span coverage. All 15 spans used as trusted bindings were already fully covered by the automatic detector. Each configuration also covered all 34 other occurrences completely. Conversation state added identity information in this evaluation without increasing span coverage.

| Fixture | Full | Partial | Missed | Explicit control hits |
|---|---:|---:|---:|---:|
| Account recovery | 8 | 0 | 0 | 0/3 |
| Archive | 11 | 0 | 0 | 0/3 |
| Fieldwork | 10 | 0 | 0 | 1/3 |
| Rehearsal | 9 | 0 | 0 | 0/4 |
| Tenancy | 11 | 0 | 0 | 0/2 |
| Total | 49 | 0 | 0 | 1/15 |

Each conversation configuration committed 26/35 turns, reported no detections for nine turns and had zero binding-overlap or unknown-identity rejections. All nine turns without detections contained no gold PII. One of ten PII-free turns produced a detection, and one of all 35 turns had coverage outside gold spans.

| Gold type | Full | Partial | Missed |
|---|---:|---:|---:|
| Person | 21 | 0 | 0 |
| Email | 7 | 0 | 0 |
| Date of birth | 1 | 0 | 0 |
| Username | 1 | 0 | 0 |
| Phone | 5 | 0 | 0 |
| Password | 1 | 0 | 0 |
| Address | 7 | 0 | 0 |
| Passport | 2 | 0 | 0 |
| SSN | 1 | 0 | 0 |
| IBAN | 1 | 0 | 0 |
| Driver licence | 2 | 0 | 0 |

The fieldwork map title in turn 7 still triggered a false alarm. The coverage metric does not require an exact type or a single token per occurrence. A fully covered address or account number could span several tokens.

### Historical comparison

The original run covered 45 of 49 occurrences fully in each configuration. Two more had partial coverage and two were missed. The four cases below informed rule changes.

| Thread and turn | Gold occurrence | First run | Current run |
|---|---|---|---|
| Account recovery, 5 | Phone number with a space between each digit | Partial | Full |
| Archive, 5 | Surname spelled with a space between each letter | Missed | Full |
| Fieldwork, 5 | Surname spelled with a space between each letter | Missed | Full |
| Fieldwork, 6 | Space-separated IBAN | Partial | Full |

### Identity with trusted application information

| Check | Observed |
|---|---:|
| Exact committed binding spans | 15/15 |
| Distinct canonical person pairs | 3/3 |
| Correct alias links | 2/2 |
| Correct shared attribute relationships | 2/2 |
| Ambiguous mentions with correct unresolved candidates | 3/3 |

The rehearsal and fieldwork threads each reused a single shared contact token across two distinct canonical people. The rehearsal and tenancy aliases linked to their corresponding canonical person. In all three ambiguous first-name cases, the graph contained both expected candidates and left the mention unresolved. No identity links or candidate mentions appeared in the unassisted graphs, and round-trip restoration and independent conversation scope assertions passed.

These identity results rely on application-provided binding metadata in the annotated cases. Full coverage on these synthetic examples does not guarantee complete PII removal in deployment. Review each candidate locally before dispatch.
