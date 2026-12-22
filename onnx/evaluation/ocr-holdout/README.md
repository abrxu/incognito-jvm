# Do the numeric OCR improvements carry over?

Yes, on these 160 new synthetic forms. On PT-BR forms, the new rules fully covered 20 additional values
in Performance, 4 in Balanced and 4 in Strict. On US English forms the gains were 10, 3 and 2.
The two CPU runs agreed on every **gain count**. Across all six comparisons per host, no previously
covered value lost coverage. No message had more exposed or excess UTF-16 units.
Only one English message had less excess in Strict, a reduction of seven units.

**Limits for callers.** Even after the improvement, Balanced left some text visible in 25 of 56
positive PT-BR forms and 12 of 56 English forms on the first host. It also masked text on 9/24 and
12/24 controls. In Performance, the number of incomplete messages with a hit **rose** from 14 to 21
in PT-BR and from 18 to 19 in English. A detector can now find one value while missing its neighbor.
Review the entire protected message before sending it.

## Independent inputs

The [protocol](PROTOCOL.md) preceded inspection of the samples. Separate authors wrote the
[PT-BR](portuguese.md) and [English](english.md) forms. A third agent checked both sets in a
[blind review](review.md). The three used GPT-6.3 Astra at high effort in separate contexts.
The [freeze](https://github.com/abrxu/incognito-jvm/commit/8392c80406fb76e61a66c16a5d5ba935ff2f534c)
contains the inputs, [digests](SHA256SUMS) and scoring harness before either run.
The inventory test checks normalized messages and templates across the other corpora.

Each language has 56 positive forms and 24 controls. Quotas favor the fields targeted by
[PR #17](https://github.com/abrxu/incognito-jvm/pull/17). The samples simulate transcription errors
with text. There were no real scans, customer records or human adjudication. The authors and reviewer
share a model family. These small samples cannot establish field accuracy or rank languages.
Subsequent changes can use these forms for regression checks. They need fresh data to test generalization.

## First comparison

Only the core sources changed between runs, from `c43b6f8` to `d5a2cf1` (the same repository tree as `1208bb4`).
Both used macOS arm64, Java `21.0.10+7-LTS` and the same local models. Performance uses rules alone.
Balanced and Strict use the corresponding language model. The shared [scorer](../../LOCAL-EVALUATION.md#read-the-results)
counts a value as covered if the union of predictions masks all its units. Exact matches also require
the annotated type and both offsets. P, R and F1 are exact-match percentages.

| Language | Profile | Rules | Covered | Partial | Missed | Exact | Unmatched | P | R | F1 |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| PT-BR | Performance | Before | 18/102 | 5 | 79 | 18 | 10 | 64.3 | 17.6 | 27.7 |
| PT-BR | Performance | After | 38/102 | 4 | 60 | 37 | 10 | 78.7 | 36.3 | 49.7 |
| PT-BR | Balanced | Before | 67/102 | 31 | 4 | 45 | 155 | 22.5 | 44.1 | 29.8 |
| PT-BR | Balanced | After | 71/102 | 28 | 3 | 56 | 121 | 31.6 | 54.9 | 40.1 |
| PT-BR | Strict | Before | 68/102 | 30 | 4 | 42 | 171 | 19.7 | 41.2 | 26.7 |
| PT-BR | Strict | After | 72/102 | 27 | 3 | 53 | 138 | 27.7 | 52.0 | 36.2 |
| English | Performance | Before | 25/85 | 7 | 53 | 25 | 14 | 64.1 | 29.4 | 40.3 |
| English | Performance | After | 35/85 | 7 | 43 | 35 | 14 | 71.4 | 41.2 | 52.2 |
| English | Balanced | Before | 70/85 | 10 | 5 | 56 | 54 | 50.9 | 65.9 | 57.4 |
| English | Balanced | After | 73/85 | 9 | 3 | 59 | 52 | 53.2 | 69.4 | 60.2 |
| English | Strict | Before | 71/85 | 11 | 3 | 49 | 87 | 36.0 | 57.6 | 44.3 |
| English | Strict | After | 73/85 | 10 | 2 | 52 | 84 | 38.2 | 61.2 | 47.1 |

An incomplete row has at least one exposed unit. “With hits” counts the subset that also triggered
a prediction. Exposed units are sensitive text left visible. Excess units are public text masked.
Controls count rows with no labels that triggered a prediction.

| Language | Profile | Rules | Incomplete | With hits | Controls | Exposed | Excess |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| PT-BR | Performance | Before | 51 | 14 | 5/24 | 1243/1689 | 63/5564 |
| PT-BR | Performance | After | 44 | 21 | 5/24 | 1018/1689 | 63/5564 |
| PT-BR | Balanced | Before | 28 | 27 | 9/24 | 145/1689 | 127/5564 |
| PT-BR | Balanced | After | 25 | 25 | 9/24 | 120/1689 | 127/5564 |
| PT-BR | Strict | Before | 28 | 27 | 14/24 | 138/1689 | 348/5564 |
| PT-BR | Strict | After | 25 | 25 | 14/24 | 113/1689 | 348/5564 |
| English | Performance | Before | 45 | 18 | 7/24 | 726/1220 | 86/5132 |
| English | Performance | After | 39 | 19 | 7/24 | 614/1220 | 86/5132 |
| English | Balanced | Before | 15 | 14 | 12/24 | 112/1220 | 245/5132 |
| English | Balanced | After | 12 | 11 | 12/24 | 90/1220 | 245/5132 |
| English | Strict | Before | 14 | 14 | 20/24 | 92/1220 | 598/5132 |
| English | Strict | After | 12 | 12 | 20/24 | 81/1220 | 591/5132 |

## Fully covered values by label

Each cell gives the count before and after the change, followed by the number of labels.
A type can have full coverage even when the detector assigned it a different token type.

### Brazilian Portuguese

| Label | Performance | Balanced | Strict |
| --- | ---: | ---: | ---: |
| ADDRESS | 1 → 1 / 7 | 5 → 5 / 7 | 5 → 5 / 7 |
| CEP | 0 → 7 / 14 | 8 → 10 / 14 | 8 → 10 / 14 |
| CNPJ | 8 → 9 / 13 | 9 → 10 / 13 | 9 → 10 / 13 |
| CPF | 2 → 9 / 14 | 13 → 13 / 14 | 13 → 13 / 14 |
| DATE_OF_BIRTH | 0 → 5 / 14 | 8 → 9 / 14 | 8 → 9 / 14 |
| DOCUMENT | 0 → 0 / 7 | 3 → 3 / 7 | 3 → 3 / 7 |
| EMAIL | 7 → 7 / 7 | 7 → 7 / 7 | 7 → 7 / 7 |
| PERSON | 0 → 0 / 13 | 11 → 11 / 13 | 12 → 12 / 13 |
| PHONE | 0 → 0 / 13 | 3 → 3 / 13 | 3 → 3 / 13 |

### US English

| Label | Performance | Balanced | Strict |
| --- | ---: | ---: | ---: |
| ADDRESS | 0 → 0 / 7 | 6 → 6 / 7 | 6 → 6 / 7 |
| DATE_OF_BIRTH | 4 → 7 / 16 | 7 → 10 / 16 | 8 → 10 / 16 |
| DOCUMENT | 0 → 0 / 9 | 6 → 6 / 9 | 6 → 6 / 9 |
| EMAIL | 7 → 7 / 7 | 7 → 7 / 7 | 7 → 7 / 7 |
| PERSON | 0 → 0 / 13 | 13 → 13 / 13 | 13 → 13 / 13 |
| PHONE | 8 → 11 / 16 | 15 → 15 / 16 | 15 → 15 / 16 |
| SSN | 6 → 10 / 17 | 16 → 16 / 17 | 16 → 16 / 17 |

## Portability check

Linux x64 with AVX2 and Java `21.0.13.1+2-1-26.04.1-Ubuntu` repeated the comparison with
[the ONNX precision option](https://github.com/abrxu/incognito-jvm/pull/19) on **both** sides.
Only the core sources changed within that pair. The English and rules-only totals were identical
to the first host. In PT-BR, Balanced covered 68 → 72 values and Strict covered 69 → 73.
In both profiles each x64 run had one more fully covered label, one fewer partial label, one fewer
unmatched prediction, one fewer incomplete message and one fewer exposed and excess unit.
The same model weights can produce different predictions across CPUs. The regression limits use
the less favorable measurements from these two hosts, with separate limits for each language and profile.

## Subsequent regression check for scanned phones

The original comparison above stays fixed. After reviewing the results, we extended the phone rules
and checked the same messages again. This is a **regression check on known inputs**. The comparison
uses the same pinned models and JDKs, changing the core from `f52936b` to `54a858a`.

| Language | Profile | Phones fully covered | All values fully covered | Exposed units | Incomplete positives |
| --- | --- | ---: | ---: | ---: | ---: |
| PT-BR | Performance | 0 → 7 / 13 | 38 → 45 / 102 | 1018 → 909 | 44 → 40 / 56 |
| PT-BR | Balanced | 3 → 8 / 13 | 71 → 76 / 102 | 120 → 109 | 25 → 21 / 56 |
| PT-BR | Strict | 3 → 8 / 13 | 72 → 77 / 102 | 113 → 102 | 25 → 21 / 56 |
| English | Performance | 11 → 12 / 16 | 35 → 36 / 85 | 614 → 599 | 39 → 38 / 56 |
| English | Balanced | 15 → 15 / 16 | 73 → 73 / 85 | 90 → 90 | 12 → 12 / 56 |
| English | Strict | 15 → 15 / 16 | 73 → 73 / 85 | 81 → 81 | 12 → 12 / 56 |

The table uses the first host. Linux x64 had the same gains and the same one-value difference
in the PT-BR model runs described above. Neither host lost a covered value or increased exposure
or excess on any row. Control counts stayed the same. In PT-BR Performance, incomplete messages
with hits rose from 21 to 22. Most English phones were already covered by the model-backed profiles.

For the first results on **new** phone inputs, see the [independent phone and form sample](../fields/README.md).

### International prefixes and local English phone fields

We reran the paired comparison on the same now-known inputs with `b01bbe7` and `88050c7`.
The updated rules covered two more PT-BR phones in every profile on both hosts. On the first
host, Performance rose from 45 to 47 of 102 values (909 to 874 exposed units), Balanced from
76 to 78 (109 to 107 units) and Strict from 77 to 79 (102 to 100 units). The one-value PT-BR
difference on Linux x64 persisted. No English row changed here. Neither host lost coverage or
increased exposure or excess on any row. The [second sample](../fields/README.md#subsequent-phone-regression-check)
has separate results for phones, including the remaining false alarms.

## Reproduce the comparison

Use a JDK 21 installation, Python 3.9 or later and the [pinned model files](../../../ONNX.md#provision-once).
The PT-BR `model_int8.onnx` SHA-256 was
`70ddf90720a1275fe66be7c9122ec5fc6163e769d3335e08b28e5af0abf71b63`.
The English `model_quantized.onnx` SHA-256 was
`d4b83e05c192ef949fb84889afbbf9b321d0ca580e9b82f509c913867f3755ac`.

From the repository root, the following Bash commands export isolated sources to a new directory.
They leave the checkout untouched. The harness at the freeze predates the regression limits.
Set `portable=1` to include the same x64 correction for each revision.

```bash
set -euo pipefail
models="$HOME/.cache/incognito/models"
freeze=8392c80406fb76e61a66c16a5d5ba935ff2f534c
git cat-file -e "$freeze^{commit}" 2>/dev/null || git fetch origin refs/pull/22/head
work="$(mktemp -d)"
printf 'Comparison directory %s\n' "$work"
for ref in c43b6f88ca40289838d885406e975e1b5a431ad3 1208bb4349ea49a42c5446f64ee07db49c68ba31
do
  mkdir "$work/$ref"
  git archive "$freeze" -- . ':(exclude)core' | tar -xf - -C "$work/$ref"
  git archive "$ref" core | tar -xf - -C "$work/$ref"
  if [[ "${portable:-0}" = 1 ]]; then
    git archive 93a3898a5fe5b74642ec96f7bba1c55e7d3b15a6 onnx/src/main/java/incognito/onnx/WordPieceDetector.java |
      tar -xf - -C "$work/$ref"
  fi
  (cd "$work/$ref" && ./mvnw -ntp -B -pl onnx -am test \
    -Dtest=OcrHoldoutTests -Dsurefire.failIfNoSpecifiedTests=false \
    -Dincognito.ocr.report=true -Dincognito.ocr.pairs=true -Dincognito.revision="$ref" \
    -Dincognito.ptbr.directory="$models/pii-br" \
    -Dincognito.en.directory="$models/pii-distilbert-en") > "$work/$ref.log"
done
python3 onnx/evaluation/ocr-holdout/compare.py "$work"/c43b6f8*.log "$work"/1208bb4*.log
```

[compare.py](compare.py) requires distinct revisions, 480 rows per report, the reviewed file hashes and identical
runtime and weight metadata. It compares label coverage in annotation order and reports the number
of rows with more or less exposure and excess. Each log includes totals and per-type counts.
Use `./mvnw -pl onnx -am test -Dtest=OcrHoldoutTests,CorpusInventoryTests -Dsurefire.failIfNoSpecifiedTests=false`
for the current rules and input checks. Add both model paths as above to enforce model-specific limits.
