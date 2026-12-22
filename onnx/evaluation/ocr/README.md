# Synthetic forms with OCR errors

How often do the detectors miss a value when a scanned form breaks a label, drops a space or confuses a letter
and a digit? Two agents using Claude Sonnet 5.5 authored one sample each, in Brazilian Portuguese and English, without access
to detector rules, source, results or existing examples. A third, independent reviewer checked every label and
control without running a detector. See the [protocol](PROTOCOL.md), the [review](review.md) and the author
provenance files [`portuguese.md`](portuguese.md) and [`english.md`](english.md). The text is invented. It
uses no scans or customer records. Some cities and public postal codes are real.

Each UTF-8 line is one row of OCR output. `[TYPE|value]` encloses only the sensitive value, copied as it appears
in the row including every corruption. Rows without markup are controls.

| Language | Rows | Positive rows | Controls | Spans | PERSON | EMAIL | PHONE | ADDRESS | DATE_OF_BIRTH | DOCUMENT | CPF | CNPJ | CEP | SSN |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| Brazilian Portuguese | 48 | 34 | 14 | 60 | 17 | 5 | 8 | 6 | 6 | 5 | 5 | 3 | 5 | 0 |
| English | 48 | 34 | 14 | 44 | 9 | 5 | 7 | 7 | 6 | 6 | 0 | 0 | 0 | 4 |

The PT-BR sample spans 11 form domains and the English sample 8. Controls are benign lookalikes such as order,
protocol, tracking and part numbers shaped like identifiers, company or hospital names, dates that are not
birth dates, and labels without a value.

See the [independent follow-up](../ocr-holdout/README.md) for a paired comparison on 160 new forms after the numeric rules were developed.

## Limits of this sample

- Both authors and the reviewer used the same model in separate sessions. Both authors saw a shared
  review summary. The reviewer edited the initial drafts, then checked the expanded samples and changed
  only two metadata entries. There was no human adjudication.
- The sample is small. A single span changes a recall by 1.7 points in PT-BR and 2.3 points in English.
- Tax IDs fail their checksums before corruption, SSNs use non-issuable areas and phones use fictional ranges.
  The sample says nothing about valid identifiers.
- The authors' `Corrupted spans` counts are advisory. The reviewer could not verify them for PT-BR lines 41 and
  44, and the two languages count capitalization differently. Results are therefore **not stratified by
  corruption family**.
- The PT-BR author wrote 12 rows shorter than 40 characters. The reviewer recorded other non-blocking notes
  about corruption codes and real city names in postal codes. All of them are in [`review.md`](review.md).
- The first-run rows were not tuned and no rule or model changed for this sample.

## First measurement

The files were frozen in commit [`b37087b`](https://github.com/abrxu/incognito-jvm/commit/b37087bd8de6385112b11617f27964600beee3ff) before any detector ran on them. The first run used that commit,
Microsoft OpenJDK 25.0.3+9-LTS with two processors, and the [pinned models](../../../ONNX.md)
PII-BR at `42f9202e1431c0daf8f1a8e7ab98db9097a3c280` and PII DistilBERT v5 at
`65dff25ab51fd09349796ef93223d0f88e9a8951`. The report printed
these weight digests: PT-BR `model_int8.onnx` `70ddf90720a1275fe66be7c9122ec5fc6163e769d3335e08b28e5af0abf71b63`
and English `model_quantized.onnx` `d4b83e05c192ef949fb84889afbbf9b321d0ca580e9b82f509c913867f3755ac`.
The intake study ran on JDK 21, so the two runs differ in JDK. A true positive requires the exact span and type. **Covered** ignores the type and requires every labeled UTF-16 unit to be
masked. **Excess** counts masked units outside all labels. Controls flagged counts the controls with any detection.

| Language | Profile | TP / FP / FN | Precision | Recall | F1 | Fully covered | Partial / missed | Controls flagged | Exposed units | Excess units |
| --- | --- | --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| PT-BR | Performance | 8 / 7 / 52 | 53.3% | 13.3% | 21.3% | 8/60 | 4 / 48 | 3/14 | 825/1138 | 55/2439 |
| PT-BR | Balanced | 29 / 75 / 31 | 27.9% | 48.3% | 35.4% | 43/60 | 14 / 3 | 7/14 | 100/1138 | 203/2439 |
| PT-BR | Strict | 27 / 91 / 33 | 22.9% | 45.0% | 30.3% | 43/60 | 14 / 3 | 10/14 | 93/1138 | 558/2439 |
| EN | Performance | 7 / 7 / 37 | 50.0% | 15.9% | 24.1% | 7/44 | 3 / 34 | 4/14 | 619/813 | 44/3013 |
| EN | Balanced | 22 / 50 / 22 | 30.6% | 50.0% | 37.9% | 30/44 | 7 / 7 | 9/14 | 123/813 | 156/3013 |
| EN | Strict | 17 / 139 / 27 | 10.9% | 38.6% | 17.0% | 30/44 | 7 / 7 | 11/14 | 123/813 | 1277/3013 |

The denominator below includes all 48 rows per language, including 14 controls. Only the 34 positive rows
can expose a labeled unit. A hit can be a partial match on the exposed value itself.

| Language | Profile | Rows with exposed units | Of those, with any detection |
| --- | --- | ---: | ---: |
| PT-BR | Performance | 31/48 | 7 |
| PT-BR | Balanced | 14/48 | 14 |
| PT-BR | Strict | 14/48 | 14 |
| EN | Performance | 32/48 | 7 |
| EN | Balanced | 14/48 | 9 |
| EN | Strict | 14/48 | 13 |

- Neither model-backed profile fully covered every labeled value in either language. Balanced and Strict fully
  covered the same number of values in each language, so they differ mainly in false alarms and excess masking.
- Every row with an exposed unit under Balanced in PT-BR and 9 of 14 in English also contained at least one
  detection. Rejecting only empty hit lists would still send those rows.
- Exact matches are much lower than coverage, which ignores the type and the boundaries. For example, PT-BR
  Balanced covered 6/8 phones and 2/5 postal codes but matched none of either exactly. The per-type table
  below shows the pattern. This first run does not separate type errors from boundary errors.
- Controls were designed to look like personal values. Balanced flagged 7/14 PT-BR and 9/14 English controls,
  and Strict 10/14 and 11/14. The intake study flagged none of its ten controls per language.
- Strict masked 1277 of 3013 unlabeled English units. English Strict also reported 75 unmatched PERSON predictions.
- Performance, the rules-only profile, covered 8/60 PT-BR and 7/44 English values. Email was the only type
  it handled well in English (5/5 exact).

### By type

Covered / labeled, then exact matches (TP) out of labeled values.

| Type | PT-BR Performance | PT-BR Balanced | PT-BR Strict | EN Performance | EN Balanced | EN Strict |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| PERSON | 0/17, 0 | 15/17, 13 | 15/17, 12 | 1/9, 1 | 6/9, 5 | 6/9, 1 |
| EMAIL | 4/5, 4 | 4/5, 4 | 4/5, 4 | 5/5, 5 | 5/5, 3 | 5/5, 3 |
| PHONE | 0/8, 0 | 6/8, 0 | 6/8, 0 | 0/7, 0 | 6/7, 4 | 6/7, 4 |
| ADDRESS | 1/6, 1 | 5/6, 5 | 5/6, 4 | 0/7, 0 | 4/7, 4 | 4/7, 3 |
| DATE_OF_BIRTH | 0/6, 0 | 2/6, 2 | 2/6, 2 | 1/6, 1 | 2/6, 1 | 2/6, 1 |
| DOCUMENT | 0/5, 0 | 3/5, 0 | 3/5, 0 | 0/6, 0 | 4/6, 2 | 4/6, 2 |
| CPF | 1/5, 1 | 4/5, 3 | 4/5, 3 | none | none | none |
| CNPJ | 2/3, 2 | 2/3, 2 | 2/3, 2 | none | none | none |
| CEP | 0/5, 0 | 2/5, 0 | 2/5, 0 | none | none | none |
| SSN | none | none | none | 0/4, 0 | 3/4, 3 | 3/4, 3 |

Unmatched predictions carried finer or different types that the frozen labels do not use, among them RG
(9 in PT-BR Balanced), SENSITIVE, PASSPORT, DRIVER_LICENSE and USERNAME. The frozen labels still count a
passport, an identity card and a driver's license as `DOCUMENT`, as in the intake study.

## Regression after adding labeled numeric fields

The first measurement above informed the [field rules](../../../core/src/main/java/incognito/OcrFieldDetector.java).
The same 96 rows now serve as regression tests. The input files, their digests and both models are unchanged.
Microsoft OpenJDK 21.0.10 and 25.0.3 produced the same scores with two processors.

| Language | Profile | TP / FP / FN | Precision | Recall | F1 | Fully covered | Partial / missed | Controls flagged | Exposed units | Excess units |
| --- | --- | --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| PT-BR | Performance | 32 / 7 / 28 | 82.1% | 53.3% | 64.6% | 32/60 | 4 / 24 | 3/14 | 515/1138 | 55/2439 |
| PT-BR | Balanced | 47 / 36 / 13 | 56.6% | 78.3% | 65.7% | 54/60 | 4 / 2 | 7/14 | 44/1138 | 203/2439 |
| PT-BR | Strict | 46 / 49 / 14 | 48.4% | 76.7% | 59.4% | 54/60 | 4 / 2 | 10/14 | 37/1138 | 535/2439 |
| EN | Performance | 23 / 7 / 21 | 76.7% | 52.3% | 62.2% | 23/44 | 3 / 18 | 4/14 | 431/813 | 44/3013 |
| EN | Balanced | 29 / 43 / 15 | 40.3% | 65.9% | 50.0% | 36/44 | 5 / 3 | 9/14 | 76/813 | 156/3013 |
| EN | Strict | 24 / 132 / 20 | 15.4% | 54.5% | 24.0% | 36/44 | 5 / 3 | 11/14 | 76/813 | 1269/3013 |

The rules matched all 15 phones and 12 birth dates exactly. Controls flagged stayed unchanged. Strict masked 23 fewer public units in PT-BR and eight fewer in English.
The other profiles masked the same number of public units as before. Balanced still left text exposed in 6 of 48 PT-BR rows and
8 of 48 English rows. Six of those rows in each language also had a detection. Review the entire
candidate before dispatch. An independent sample is needed to measure how well the rules generalize.

## Reproduce

Run from the repository root after [running `./setup-models`](../../../ONNX.md#provision-once). The regular build
checks the digests, the shape of the files, the cross-corpus duplicates and the rules-only regression limits.
The model profiles run when the paths are supplied. The report flag adds the input and weight digests to
the scores printed by the tests. Use the frozen commit to reproduce the first measurement.

```sh
models="$HOME/.cache/incognito/models"
JAVA_TOOL_OPTIONS=-XX:ActiveProcessorCount=2 ./mvnw -pl onnx -am test \
  -Dtest=OcrSampleTests,CorpusInventoryTests -Dsurefire.failIfNoSpecifiedTests=false \
  -Dincognito.ocr.report=true -Dincognito.revision="$(git rev-parse --short HEAD)" \
  -Dincognito.ptbr.directory="$models/pii-br" \
  -Dincognito.en.directory="$models/pii-distilbert-en"
```
