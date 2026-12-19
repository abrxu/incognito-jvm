# Synthetic intake for independent review

A language model authored these two sets independently in Brazilian Portuguese
and English. The author had no access to detector outputs during drafting and
did not read project rules, source, documentation, feedback or existing examples.
The messages cover reservations, onboarding, education, billing, support and
everyday requests. They use invented details and do not represent actual users.

Each UTF-8 line is one complete message. A marker such as
`⟦PERSON:Maia Alderwick⟧` encloses only the sensitive value. Retain that value
when removing markup for evaluation. Unmarked lines are negative controls,
including some that mention a field without supplying a value.

| Language | Positive messages | Controls | Spans | PERSON | EMAIL | DOCUMENT | CPF | CNPJ | PHONE | ADDRESS | CEP | DATE_OF_BIRTH |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| Brazilian Portuguese | 30 | 10 | 40 | 12 | 11 | 5 | 3 | 2 | 2 | 2 | 1 | 2 |
| English | 30 | 10 | 36 | 11 | 11 | 5 | 1 | 1 | 3 | 2 | 0 | 2 |

Email addresses use reserved example domains. All phones use the North American
fictional range 555-0100 through 555-0199, so these sets do not measure domestic
Brazilian phone coverage. CPF and CNPJ values deliberately fail checksum checks.
They are marked sensitive to test protection of mistyped identifiers. DOCUMENT
covers invented passport, identity card, driver's license and student ID numbers.

A second model reviewed every label and control without running a detector.
One PT-BR sentence about a mistyped number was reworded before inference.
This small sample has no human adjudication. It cannot estimate production
performance or protection of valid tax IDs. The files were frozen before the
first run. Keep further tuning examples separate.

## First measurement

The first run used commit `0aedff1`, Temurin 21.0.13.1 and both [pinned models](../../../ONNX.md).
The two files were frozen in that commit. All subsequent runs are regression checks.
A true positive requires the exact span and type. Coverage ignores the type and
checks that every labeled UTF-16 unit was masked. Excess counts masked units
outside all labels. No profile flagged any of the ten controls per language.

| Language | Profile | TP / FP / FN | Precision | Recall | F1 | Fully covered | Exposed units | Excess units |
| --- | --- | --- | ---: | ---: | ---: | ---: | ---: | ---: |
| PT-BR | Performance | 23 / 3 / 17 | 88.5% | 57.5% | 69.7% | 26/40 | 223/736 | 0/2142 |
| PT-BR | Balanced | 35 / 5 / 5 | 87.5% | 87.5% | 87.5% | 40/40 | 0/736 | 0/2142 |
| PT-BR | Strict | 35 / 5 / 5 | 87.5% | 87.5% | 87.5% | 40/40 | 0/736 | 0/2142 |
| EN | Performance | 21 / 1 / 15 | 95.5% | 58.3% | 72.4% | 22/36 | 195/608 | 0/2447 |
| EN | Balanced | 31 / 4 / 5 | 88.6% | 86.1% | 87.3% | 35/36 | 14/608 | 0/2447 |
| EN | Strict | 31 / 5 / 5 | 86.1% | 86.1% | 86.1% | 35/36 | 14/608 | 13/2447 |

- Both model-backed profiles missed the uppercase name on English line 32. The line had zero hits, so the guarded client would refuse it. This test evaluates detection and never dispatches.
- Balanced covered all ten DOCUMENT spans. Of eight type disagreements, five were accurate finer labels for two Brazilian identity cards, two passports and a driver's license. Three contradicted the Portuguese text. The model-backed profile classified the passports on lines [11](portuguese.txt#L11) and [26](portuguese.txt#L26) as RG and the driver's license on [line 35](portuguese.txt#L35) as CPF. One English email became SENSITIVE. We retained the original labels.
- Performance missed every annotated name on this first pass. Its rules can be useful on a bounded format. An email match alone does not establish that a message can be sent.

## Regression after changes to name fields

With the rules at `e8a418e` on the same JDK and models, both model-backed
profiles covered all 76 spans, including the uppercase name. They matched the
exact type and boundaries on 67. English Balanced recorded 32 TP, 4 FP and
4 FN (F1 88.9%). English Strict recorded 32 TP, 5 FP and 4 FN (F1 87.7%),
including 13 excess UTF-16 units. PT-BR scores and all controls were unchanged.
These cases informed the changes. Use the first measurement above for evidence
from previously unseen inputs.

The rules-only Performance profile covered 26/40 PT-BR and 23/36 English spans.
It left 223 PT-BR and 181 English units exposed. Of the 27 incomplete messages,
**11 already had another detection** (7 PT-BR and 4 English). The
`incompleteWithHits` count isolates these cases. Rejecting only empty hit lists
would still let these messages through. Review the whole candidate locally.

## Regression after changes to document fields

With the rules at `7728d1f`, all profiles returned PASSPORT for the two
Portuguese passports and DRIVER_LICENSE for the CNH. The tests check these
subtypes separately. The frozen DOCUMENT labels still count all five
Portuguese subtypes as unmatched predictions. Balanced still covered 76/76
spans across both languages, with 67 exact matches and no excess masking.

Performance covered two additional passports. PT-BR coverage rose to 28/40
and exposed units fell to 207/736. Exact precision fell to 82.1% (23 TP, 5 FP,
17 FN) because the two new matches used the specific passport type. English
scores were unchanged. Across both languages, 25 messages still had exposed
values and 11 of those already had another detection. No control was flagged.

## Reproduce

Run from the repository root after [running `./setup-models`](../../../ONNX.md#provision-once). The regular
build checks the file digests, cross-corpus overlap and rules-only results.
The [intake tests](../../src/test/java/incognito/onnx/IntakeTests.java) also run
the model profiles when supplied with paths.

```sh
models="$HOME/.cache/incognito/models"
./mvnw -pl onnx -am test -Dtest=CorpusInventoryTests,IntakeTests \
  -Dsurefire.failIfNoSpecifiedTests=false -Dincognito.breakdown=true \
  -Dincognito.ptbr.directory="$models/pii-br" \
  -Dincognito.en.directory="$models/pii-distilbert-en"
```
