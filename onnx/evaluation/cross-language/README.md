# Cross-language false positives

This diagnostic measures what each detector hides when it receives text in the other language or in both at once. It is separate from the [blind intake evaluation](../intake/README.md) and from the [bilingual regression benchmark](../../BILINGUAL.md). It does not test routing, and no rule or model was changed for it.

## Fixtures

Three files hold 20 invented messages each: [Portuguese](portuguese.txt), [English](english.txt) and [mixed](mixed.txt), where a sentence switches language midway. They use the [local scorer's](../../LOCAL-EVALUATION.md) `⟦TYPE:value⟧` markup, so expected spans are fixed UTF-16 offsets in the unmarked text.

Every file has the same structure:

| Group | Rows | What it contains |
| --- | ---: | --- |
| Clean | 6 | Only public codes and quantities: order, ticket, lot, room and incident numbers, a tracking code, a flight and item counts. These are controls. |
| Sensitive only | 5 (4 in mixed) | An email, phone, person, CPF or document number with no public code. Line 1 of each of the Portuguese and English files is the `Envie para demo@example.org.` and `Send to demo@example.org.` pair. |
| Both | 9 (10 in mixed) | A public code and a sensitive value in the same message. English line 11 pairs order `48213` with passport `YA482913`. Line 14 in each file pairs coupon `5529982` with student ID `2024118833`. |

Each file has 14 positive rows with 21 labeled spans. Types are `PERSON`, `EMAIL`, `PHONE`, `CPF`, `CNPJ` and `DOCUMENT`. Emails use reserved example domains and phones use the fictional 555-0100 range. The CPF and CNPJ values fail their checksums. [SHA256SUMS](SHA256SUMS) freezes the files. I wrote and labeled them before running any detector and did not edit them after the first run. The labels follow the intake convention of grouping passports and driver’s licenses under `DOCUMENT`.

The Portuguese and English files deliberately reuse the same public codes, so the three inputs are not independent samples.

## Reproduce

Use JDK 21. From the repository root, [provision both models](../../../ONNX.md#provision-once) and cache Maven dependencies once while online.

```sh
./setup-models
./mvnw -o -q -pl onnx -am test-compile
models="$HOME/.cache/incognito/models"
ORT="$HOME/.m2/repository/com/microsoft/onnxruntime/onnxruntime/1.22.0/onnxruntime-1.22.0.jar"
cp="onnx/target/test-classes:onnx/target/classes:core/target/classes:$ORT"
java -cp "$cp" incognito.onnx.CrossLanguageEvaluation \
  "$models/pii-br" "$models/pii-distilbert-en" onnx/evaluation/cross-language
```

The command prints nine lines, one per input and detector, without message text. `flaggedLines` lists the line numbers of flagged controls. The detectors are `rules` (the `performance` profile, no model), `balanced-pt` (`balanced` with the PT-BR model) and `balanced-en` (`balanced` with the English model).

The model-free check validates the fixture hashes, row counts, spans and structure, the aggregation arithmetic, and the rules-only result. It needs no model files.

```sh
./mvnw -o -q -pl onnx -am test -Dtest=CrossLanguageTests -Dsurefire.failIfNoSpecifiedTests=false
```

To check the recorded model results as well, add `-Dincognito.ptbr.directory="$HOME/.cache/incognito/models/pii-br"` and `-Dincognito.en.directory="$HOME/.cache/incognito/models/pii-distilbert-en"`. Expect five passing tests and no skips.

## Results

The run used the repository at `56d1065` plus this change, Microsoft OpenJDK 21.0.10 on macOS arm64, ONNX Runtime 1.22.0 and the [pinned models](../../../ONNX.md). Each cell is one pass over 20 rows.

- **Controls flagged**: clean rows with any detection, out of 6.
- **Excess units**: masked UTF-16 units outside labels on the 14 positive rows, over their unlabeled units.
- **Exposed units**: unmasked units inside labels, over all labeled units.
- **Exact**: spans with the exact type, start and end, out of 21. **Covered** ignores the type and requires every unit of the span to be masked.

| Input | Detector | Controls flagged | Excess units | Exposed units | Exact | Covered |
| --- | --- | ---: | ---: | ---: | ---: | ---: |
| PT-BR | rules | 0/6 | 0/528 | 86/323 | 13/21 | 14/21 |
| PT-BR | balanced, PT-BR model | 0/6 | 0/528 | 10/323 | 18/21 | 20/21 |
| PT-BR | balanced, English model | 3/6 | 44/528 | 10/323 | 18/21 | 20/21 |
| English | rules | 0/6 | 0/505 | 113/290 | 8/21 | 12/21 |
| English | balanced, PT-BR model | 0/6 | 0/505 | 34/290 | 14/21 | 18/21 |
| English | balanced, English model | 3/6 | 15/505 | 2/290 | 15/21 | 20/21 |
| Mixed | rules | 0/6 | 0/560 | 110/308 | 11/21 | 12/21 |
| Mixed | balanced, PT-BR model | 0/6 | 0/560 | 28/308 | 17/21 | 18/21 |
| Mixed | balanced, English model | 3/6 | 36/560 | 10/308 | 17/21 | 20/21 |

## What the rows show

- The PT-BR model never flagged a control and never masked text outside a label, on all three inputs. Its cost is exposure: it left 34 of 290 labeled units visible in English and 28 of 308 in mixed messages, and covered 18 of 21 spans in each.
- The English model flagged three of six controls in every input and caused all of the excess masking. It tagged numbers and codes as `ADDRESS` or `PASSPORT`: for example `7731`, `220`, `4`, `30` and `AZ 4512`. It also tagged the imperative verbs `Envie` and `Encaminhe` and the noun `aluna` as `PERSON`. On Portuguese and mixed line 1 it masked `Envie` along with the email. Both balanced profiles masked only the email in the paired English example, `Send to demo@example.org.`. This comparison row counts as positive because it contains an email.
- The English model's controls were not limited to Portuguese input. On English input it flagged the lot and ticket row (line 2), the tracking code (line 4) and the incident number (line 6).
- The English model covered 20 of 21 spans in every input and exposed the fewest units on English input (2 of 290). The PT-BR model on English input exposed 34 units but flagged no control.
- Rules alone flagged no control and masked nothing extra, but exposed 27% to 39% of labeled units. They are not a replacement for either model on this set.
- The gap between covered and exact is mostly type. Both balanced profiles returned `PASSPORT` on English line 7 and `DRIVER_LICENSE` on English line 9. These correct subtypes miss the exact match against `DOCUMENT`. On Portuguese line 9, the PT-BR profile returned `RG` for a passport, a genuine type error. All three examples have full coverage. Compare covered and exposed units to judge protection.

## Limits

Twenty messages per input and 21 spans per file cannot estimate rates for real traffic. One flagged control moves the control rate by 17 points. The labels have a single author and no adjudication. The public codes are few and recur across files. A detector can behave differently on other code formats, other names or longer messages. Treat the table as a diagnostic that locates failure modes, and keep tuning examples out of this set so it remains usable as a frozen reference. Language routing and rule changes remain follow-up work.
