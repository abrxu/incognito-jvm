# Ambiguous first names

A name can also be a color, a place or a verb. In `Rosa escolheu a cor rosa.` the PT-BR detector can now mark the first word and keep the color. In `My manager Will approved it.` the English detector can recover the name between the role and the action. Both detectors keep the existing model files and run inference once.

The PT-BR rule looks at the first word only. It must fit in one WordPiece and have a lowercase counterpart nearby in the same sentence. The classifier must rank the outside label first and the start of a person second. The minimum ratio between those scores after softmax is 1 to 10 with a past-tense suffix. A choice verb or a direct address allows 1 to 100. These are experimental cutoffs for the pinned model. The English rule uses a possessive, a personal relationship or occupation, a capitalized word and an action or reported speech. It skips overlaps with existing predictions.

These cues can also occur in headlines or product names. When rendering trusted fields, prefer [explicit bindings](../CONVERSATIONS.md) over relying on detection. Review the full candidate before sending it.

## Synthetic evaluation

Separate agents generated [ten batches](src/test/resources/first-names) without access to the detectors or each other's examples. Each file contains 50 messages with one labeled PERSON span and 50 controls with no labeled spans. Each line is a separate request. We checked the annotations, clarified ambiguous controls and checked for repeated messages and templates. The corpus deliberately concentrates on difficult cases. The class balance and error rates do not represent a production traffic sample.

- PT-BR batches A–C cover homographs, customer support, vocatives and organizations acting like people. English A–D cover common words, help requests, relatives and occupations. These batches informed the final rules.
- PT-BR D–E cover daily life, media and sports. English E covers family and workplace roles. The final rules for each language were frozen before scoring these three batches. Treat all ten as regression fixtures for future changes.

### First comparison

We compared commit `1959aee` and this change on JDK 21 with the same pinned models and the balanced profile. Arrows show the baseline followed by the proposed behavior. Exact matches require the type and both boundaries. False alarms count controls with any prediction. The [scorer](LOCAL-EVALUATION.md) counts exposure and excess masking in UTF-16 units.

| Language and split | Exact | Unmatched predictions | Fully covered | Missed | False alarms | Exposed units | Excess units |
|---|---:|---:|---:|---:|---:|---:|---:|
| PT-BR A–C | 134 → 135 / 150 | 7 | 135 → 136 | 15 → 14 | 4/150 | 80 → 77 / 778 | 50/17120 |
| PT-BR D–E | 69 → 74 / 100 | 3 | 69 → 74 | 31 → 26 | 3/100 | 160 → 132 / 543 | 20/11539 |
| English A–D | 188 → 194 / 200 | 38 | 189 → 195 | 11 → 5 | 36/200 | 40 → 17 / 833 | 211/22440 |
| English E | 48 → 50 / 50 | 3 | 48 → 50 | 2 → 0 | 3/50 | 8 → 0 / 216 | 20/5611 |

No labels were partially covered. Unmatched predictions, controls flagged and excess units stayed unchanged for every batch. Across the five batches per language, PT-BR precision went from 95.31% to 95.43%, recall from 81.20% to 83.60% and F1 from 87.69% to 89.13%. English precision went from 85.20% to 85.61%, recall from 94.40% to 97.60% and F1 from 89.56% to 91.21%. The English model still flagged 39 of 250 controls, especially in the homograph batch.

### Why the stricter PT-BR rule

An earlier local experiment accepted 1 to 100 odds for any past-tense ending with a repeated word. On PT-BR A–E it recovered 14 names above baseline, compared with six here. On the earlier development set it also masked a municipality and a company. The [focused tests](src/test/java/incognito/onnx/FirstNameTests.java) retain those two counterexamples. We chose the stricter rule to avoid those errors. This is a precision trade-off relative to that experiment.

## Reproduce

[Provision both models](../ONNX.md). Run the following from the repository root with the model directories available locally. Without the model properties, the two inference tests are skipped. The fixture and rule tests still run.

```sh
models="$HOME/.cache/incognito/models"
./mvnw -pl onnx -am -Dtest=FirstNameTests,CorpusInventoryTests \
  -Dsurefire.failIfNoSpecifiedTests=false \
  -Dincognito.ptbr.directory="$models/pii-br" \
  -Dincognito.en.directory="$models/pii-distilbert-en" test
```

For the baseline, use [LocalEvaluation](LOCAL-EVALUATION.md) from the earlier checkout with the same files and compare its BALANCED rows. The [regression tests](src/test/java/incognito/onnx/FirstNameTests.java) set a minimum exact count and maximum unmatched, control and excess counts per file.
