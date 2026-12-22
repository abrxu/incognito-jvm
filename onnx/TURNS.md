# Homonyms and corrections across turns

Two authors wrote synthetic conversations independently of detector implementation. A separate review looked for ways to break token reuse and replay. All evaluations ran locally with the same [Portuguese and English models](../ONNX.md), isolated conversations and no external identity resolver. The fixtures now serve as regression tests. Scores on them do not predict production recall.

## Detection without identity bindings

Each of the ten conversations has ten user messages, including two controls without sensitive spans. The 113 labels count occurrences, including repeats. An exact match requires one token with the expected type and the same UTF-16 boundaries. The comparison uses the previous local source package and the current implementation. Both get the raw messages in order, with no labels or owner IDs supplied to the detector.

| Profile | PT-BR exact | English exact | Total exact | Controls flagged |
| --- | ---: | ---: | ---: | ---: |
| Previous BALANCED | 50/58 | 49/55 | 99/113 | 0/20 |
| BALANCED | 58/58 | 55/55 | 113/113 | 0/20 |
| STRICT | 58/58 | 55/55 | 113/113 | 0/20 |
| PERFORMANCE | 39/58 | 37/55 | 76/113 | 0/20 |

The rules-only profile missed 37 name occurrences. No ownership edges are expected in any unbound run. Without verified IDs, identical names can share a lexical token. The library cannot tell which individual was meant from that spelling.

### Coverage of every explicit name mention

The test reports three additional counts separately for each language, profile and binding mode.

- `peopleFullyCovered` groups `PERSON#a` and `PERSON#b` mentions by their annotated owner within one conversation. The same owner letter in another file starts a new group. Each person counts once, including people mentioned only once. A group is covered only if every UTF-16 unit of every one of its name spans was masked, regardless of predicted type.
- `knownMentions` counts fully covered name spans with an explicit owner over all such spans. For example, if two of one person's three names and the only name of a second person are covered, this count is `3/4` and `peopleFullyCovered` is `1/2`. A refused positive contributes a miss even though the message was never dispatched.
- `ambiguousNames` counts `PERSON#?` mentions separately. They remain in the ordinary span scores. Guessing their owner would distort the group counts.

| Language | People | People with repeated mentions | Explicit name mentions | Ambiguous name mentions |
| --- | ---: | ---: | ---: | ---: |
| PT-BR | 10 | 6 | 20 | 5 |
| English | 10 | 2 | 14 | 5 |

With the `f76582b` detector and no bindings, PERFORMANCE fully covered 5/20 explicit PT-BR mentions and all mentions for 2/10 people. In English it fully covered 1/14 explicit mentions and all mentions for 0/10 people. With trusted bindings, PERFORMANCE covered every explicit mention for all ten people in each language.

The unbound run uses the owner labels only for scoring. Equal spellings may refer to different people, and one person may have several spellings. The metric measures name masking only. Identity resolution and permission to restore remain separate checks.

### Coverage of contact details and corrected numbers

[TurnIdentifiers](src/test/java/incognito/onnx/TurnIdentifiers.java) assigns a separate ID to each annotated attribute in one conversation. Each declaration lists the type and turns where the value occurs. The test checks that every non-name span has exactly one annotation and every annotation is used. These ten files contain at most one span of a given attribute type per turn. The IDs never enter detection or binding.

A shared contact counts once even when it has two owners. A correction starts a new ID. Later references to the old value still count toward its original ID, including references with no binding (`?`). The annotations allow alternate spellings of one value and independent IDs for equal text. A hand-checked test refuses one of four mentions of a shared phone. That gives 3/4 by mention, 0/1 for the original number and 1/1 for its replacement.

The following results use the `f52936b` detector on the same ten regression conversations. PERFORMANCE, BALANCED and STRICT gave the same attribute counts with and without bindings on Linux x64, JDK 21. The first column of scores (`identifiersFullyCovered`) includes singletons. Every UTF-16 unit of every mention must be masked, even if covered by several tokens. Exact type and boundaries are scored separately above.

| Language | All IDs | Attribute mentions | Repeated IDs | Repeated contacts | Previous numbers | Replacement numbers |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| PT-BR | 21/21 | 33/33 | 12/12 | 6/6 | 5/5 | 5/5 |
| English | 22/22 | 36/36 | 14/14 | 7/7 | 5/5 | 5/5 |

The subsets overlap. Contacts include phones and email addresses. Numbers include phones, documents and alphanumeric references. In each language the five previous numbers occur ten times and the five replacements occur seven times. The sixth correction changes an email address. These counts measure masking on known examples and cannot establish anonymity or correct ownership.

Coverage of all attributes can coexist with visible names. Without bindings, PERFORMANCE refused five positives in each language (`refusedPositives`). Among the remaining positives, 14/35 PT-BR and 13/35 English messages entered local history with at least one incomplete span (`incompleteCommitted`). With bindings, both languages had zero refusals and 0/40 incomplete commits. Controls are excluded from both counts. The test makes no provider calls. A commit records local history only.

### First results on new batches

Each row preserves the first BALANCED run before using that batch to change the implementation. The same messages were then rerun after the fixes. Four generic document labels for explicitly named Brazilian RGs in the rowing conversation were normalized to `RG` before either version was scored. The text and boundaries stayed fixed.

| New conversations | First exact | Final exact | First error |
| --- | ---: | ---: | --- |
| Ceramics, relay, concert tour, flights, rental application and pottery | 60/68 | 68/68 | Five missed references and three lease codes with the hyphen outside the mask |
| [Photography](src/test/resources/turns/pt/ensaio_fotografico.txt) and [parcel pickup](src/test/resources/turns/en/parcel_pickup.txt) | 18/23 | 23/23 | Five work-order and shipping references missed |
| [Rowing](src/test/resources/turns/pt/clube_de_remo.txt) and [van rental](src/test/resources/turns/en/van_rental.txt) | 21/22 | 22/22 | A first name missed after two distinct full names |

A message with no detection is refused by `Conversation`. The tests count any sensitive value in it as missed. When another span is detected in the same message, a missed value can remain visible beside a token. Always check outbound messages with a local [dispatch policy](../ADVISOR.md). A clean control correctly has no detections and stays out of history.

Reference rules require nearby labels and bounded connectors. A product code alone stays unmarked in the tested controls. A repeated first name from different lexical full names can be protected without assigning an owner. In STRICT, leading English commands such as “Call” and “Put” previously expanded a name across a trusted boundary. That rejected a bound turn and could keep later turns from finding the person. The broad name rule now skips selected commands preceding two capitalized name words.

## Identity with verified bindings

The application supplies the owners of known fields. All three profiles reached 113 exact matches with those bindings. Previous BALANCED also reached 113 with bindings and manual updates between turns. The gain here is in how corrections commit and how the graph behaves when evidence is incomplete.

- Four conversations have identical full names. Six share only the first name. All ten unbound name mentions remained pending with both verified candidates. Neither an ownership edge nor a disclosure grant was inferred.
- Six conversations share a document, three share a phone and one shares an email. The tests compare the full set of expected edges after each committed turn. All 12 corrections updated only the named owner's selected link. Subsequent mentions of superseded values preserved the old reference without recreating a removed link.
- Every committed output must round-trip locally with the explicit set of allowed tokens. Empty restoration grants must fail. Every control must leave the graph unchanged.
- [Core tests](../core/src/test/java/incognito/ConversationTests.java) also cover multiple values per owner, stale or contradictory replacements, numeric fragments and conflicting type guesses. Before the fix, two trusted segments in `12/45` could remain in clear text on a later turn and pass the replay check. The repeated sequence now uses its previous references and replay of the exposed history is blocked.
- [Real model regressions](src/test/java/incognito/onnx/ConversationSemanticTests.java) check that a superseded guess cannot change a shared document on a later detector miss. [Advisor tests](../spring-ai/src/test/java/incognito/springai/ConversationAdvisorTests.java) cancel a stream before commit and retry the correction. The first attempt preserves history and both owners.

A binding records verified application evidence. The library cannot validate the truth of a customer ID or infer a correction safely from prose. Equal references can reveal a relationship to the provider. Review whether sharing that correlation is permissible. See [custom types, replacement semantics and limits](../CONVERSATIONS.md#correct-one-relationship).

## Reproduce locally

[IdentityTurnsTests](src/test/java/incognito/onnx/IdentityTurnsTests.java) reads [PT-BR](src/test/resources/turns/pt) and [English](src/test/resources/turns/en) in file order, one conversation per file. In `⟦DOCUMENT#a+b:REF-48261⟧`, `a+b` supplies both owners of one span. A trailing `!` selects the verified owner's previous token of that type in these fixtures. A `?` withholds the binding. The annotation format is test-only. Real callers pass the specific previous token, including when several active values have the same type.

With Java 21, cached dependencies and both local model directories, run from the project root

```sh
./mvnw -o -pl onnx -am test -Dtest=IdentityTurnsTests,ConversationSemanticTests \
  -Dsurefire.failIfNoSpecifiedTests=false \
  -Dincognito.ptbr.directory="$PWD/../models/pii-br" \
  -Dincognito.en.directory="$PWD/../models/pii-en"
```

Expect eleven tests with no skips. Without model paths, the two rules-only tests and four checks of annotations and scoring run. The five model-dependent tests skip. For prior coverage and false alarms see the [bilingual challenge](CHALLENGE.md). A fresh evaluation should include multiple corrections to the same field, OCR, language switches and domain-specific public references.
