# First evaluation of the Spanish rules

On 96 synthetic Spanish messages, opting in to [Spanish detection](../../../SPANISH.md) increased
full coverage from **16 to 36 of 90 values**. The same 3 of 32 controls triggered a false alarm.
No message gained exposed or excess units. The rules missed most names in conversation and often
stopped before the end of an address. **47 of 64** messages with labels still contained unprotected
text from at least one labeled value.

## Inputs and scope

A Spanish-language author created [eight country blocks](spanish.md), each with eight positive
messages and four controls. A different agent [reviewed the labels](review.md). Both used GPT-6.3
Astra at high effort, in independent contexts without access to detector code or results.
The [freeze](https://github.com/abrxu/incognito-jvm/commit/86b797008a9e4bb3616e78c91a63d5ddb487e70f)
contains the inputs, [hashes](SHA256SUMS) and paired test before scoring. Every message is invented.
Some contacts, documents and passports contain placeholder digits or masked characters.
There was no human adjudication, live traffic or OCR. The small blocks illustrate different
vocabulary and formats. They cannot establish accuracy for a country or dialect.

[SpanishEvaluationTests](../../src/test/java/incognito/onnx/SpanishEvaluationTests.java) compares
`DetectionProfile.PERFORMANCE.detector(null)` with `Detector.combine(rules, Detector.spanish())`
on the same text in the same JVM. Neither side uses an ONNX model. The first run used JDK 25 with
the rules from `c8c4f0e`. JDK 21 reproduced the scores after integration with the OCR rules.

## First results

An exact match requires the annotated type and offsets. Full coverage only requires that every
UTF-16 unit is masked. [Metric definitions](../../LOCAL-EVALUATION.md#read-the-results)
explain how a value can be protected under a different type, including `SENSITIVE`.

| Configuration | Exact | Unmatched | Precision | Recall | F1 | Covered | Partial | Missed |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| Performance | 13 | 9 | 59.1% | 14.4% | 23.2% | 16/90 | 3 | 71 |
| With Spanish | 32 | 12 | 72.7% | 35.6% | 47.8% | 36/90 | 5 | 49 |

| Configuration | Exposed units | Excess units | Controls flagged | Incomplete positive messages | Incomplete messages with hits |
| --- | ---: | ---: | ---: | ---: | ---: |
| Performance | 1,376/1,744 | 36/7,370 | 3/32 | 55/64 | 10 |
| With Spanish | 964/1,744 | 36/7,370 | 3/32 | 47/64 | 21 |

The number of incomplete messages with hits increased. A masked phone or email can sit next to
a missed name or address. Review the entire protected message locally before dispatch.
The test checks each message for lost coverage, more exposure and extra public text masked.
It also requires the 36 originally covered values to stay covered, then checks aggregate coverage,
exact matches, unmatched predictions, controls and unit counts.

### By type

Cells show Performance → Performance with Spanish. The denominator is the number of labels.

| Type | Exact | Covered | Partial | Missed |
| --- | ---: | ---: | ---: | ---: |
| ADDRESS | 0 → 1 | 0 → 1 / 8 | 0 → 5 | 8 → 2 |
| DATE_OF_BIRTH | 0 → 5 | 0 → 5 / 10 | 0 → 0 | 10 → 5 |
| DOCUMENT | 0 → 6 | 2 → 9 / 14 | 1 → 0 | 11 → 5 |
| EMAIL | 12 → 12 | 12 → 12 / 12 | 0 → 0 | 0 → 0 |
| PASSPORT | 0 → 1 | 1 → 2 / 8 | 0 → 0 | 7 → 6 |
| PERSON | 0 → 1 | 0 → 1 / 25 | 0 → 0 | 25 → 24 |
| PHONE | 1 → 6 | 1 → 6 / 13 | 2 → 0 | 10 → 7 |

### By country block

| Setting | Covered | Incomplete positives | Controls flagged | Exposed units | Excess units |
| --- | ---: | ---: | ---: | ---: | ---: |
| Spain | 2 → 8 / 11 | 7 → 3 | 0 → 0 / 4 | 154 → 45 / 204 | 0 → 0 / 981 |
| Mexico | 1 → 4 / 11 | 7 → 6 | 1 → 1 / 4 | 195 → 133 / 233 | 12 → 12 / 911 |
| Argentina | 1 → 3 / 11 | 8 → 7 | 0 → 0 / 4 | 158 → 107 / 206 | 0 → 0 / 813 |
| Colombia | 4 → 5 / 11 | 5 → 5 | 1 → 1 / 4 | 156 → 127 / 228 | 12 → 12 / 938 |
| Chile | 2 → 3 / 12 | 7 → 7 | 1 → 1 / 4 | 179 → 141 / 227 | 12 → 12 / 881 |
| Peru | 3 → 6 / 11 | 7 → 5 | 0 → 0 / 4 | 166 → 124 / 208 | 0 → 0 / 956 |
| Uruguay | 1 → 4 / 12 | 7 → 7 | 0 → 0 / 4 | 184 → 113 / 209 | 0 → 0 / 919 |
| Ecuador | 2 → 3 / 11 | 7 → 7 | 0 → 0 / 4 | 184 → 174 / 229 | 0 → 0 / 971 |

## Subsequent regression check

After inspecting the first results, we added service roles, signatures, corrected birth dates,
regional document formats, masked numbers and more address components. The forms stayed unchanged.
These are regression results on **known inputs**. Both columns include the Spanish rules.

| Fully covered | First run | Updated rules |
| --- | ---: | ---: |
| Address | 1/8 | 6/8 |
| Birth date | 5/10 | 10/10 |
| Document | 9/14 | 14/14 |
| Email | 12/12 | 12/12 |
| Passport | 2/8 | 8/8 |
| Person | 1/25 | 8/25 |
| Phone | 6/13 | 10/13 |
| **All values** | **36/90** | **68/90** |

On JDK 21 the updated core (`2e08f37`) had 64 exact matches, 7 unmatched predictions
and 26 unmatched labels. Exposed UTF-16 units fell from 964 to 430. Excess stayed at 36 and
the same 3 controls triggered false alarms.
Of 64 positive messages, 21 still have visible sensitive text. **12 of those 21 also have a hit**.
Names in free text remain the largest gap, with 17 of 25 missed.

See the [separate Spanish forms](../fields/README.md) for the first evaluation of the updated
rules on inputs held out from development.

### Regional form regression

After seeing both datasets, we adapted the rules to additional form labels and address formats.
The opt-in (`2b54728`) covered **71/90**, including 7/8 addresses and 12/13 phones.
The other types stayed at the levels in the updated column. The new test guards all 71 values by row.
There were 67 exact matches, 7 unmatched predictions, 23 unmatched labels, 345 exposed UTF-16 units
and 36 excess units. The same 3/32 controls triggered predictions. Of the 18 incomplete positive
messages, 12 also had a hit. These are known inputs.

## Reproduce

Run from the repository root with JDK 21 or 25. This tests the current rules and checks for
duplicate messages or templates across the other evaluation inputs. The breakdown prints counts
without the original text.

```sh
./mvnw -pl onnx -am test -Dtest=SpanishEvaluationTests,CorpusInventoryTests \
  -Dsurefire.failIfNoSpecifiedTests=false -Dincognito.breakdown=true
```

To repeat the first run, use the same command in a separate checkout at
`86b797008a9e4bb3616e78c91a63d5ddb487e70f`. Fetch `refs/pull/23/head` from `origin` first
if the commit is missing from a squash-only clone. Changes based on these results should keep
this table and report subsequent regression scores separately.
