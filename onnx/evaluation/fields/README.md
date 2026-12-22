# Do the phone and Spanish changes carry over?

On **168 new synthetic messages**, the updated Performance profile fully covered three more
OCR phones in each language. With local models, the gain was two phones in PT-BR. English
already covered all 32 phones, and one more had the exact type and boundaries. The updated
Spanish opt-in covered another 31 values. No row lost full or exact coverage, increased
exposure, masked additional public text or changed its control alarm status.

The checks also found practical limits. Balanced and Strict still exposed part or all of
6/32 PT-BR phones and masked text on 8/16 English controls. The Spanish opt-in still left
22/48 positive forms incomplete. **15 of those 22 also had at least one hit**. Review the
whole protected message before dispatch.

## What was held out

The [protocol](PROTOCOL.md) separates this sample from the earlier [OCR](../ocr-holdout/README.md)
and [Spanish](../spanish/README.md) evaluations. Different authors wrote the
[PT-BR and US English phones](phones/phones.md) and the [Spanish forms](spanish/spanish-forms.md).
Two more agents reviewed [phones](phones/review.md) and [forms](spanish/review.md) blind.
All four used separate GPT-6.3 Astra high-effort contexts without the detector or its predictions.
The [reviewed inputs](https://github.com/abrxu/incognito-jvm/commit/b8ca1d5b02c49d915840bbbd0d5a664e46217ded)
and [scorer](https://github.com/abrxu/incognito-jvm/commit/5ba6c3ec7fb3a00e86dc68a68fbfe888bd032e83)
were frozen before scoring. The inventory checks normalized messages and templates across corpora.

The phone messages simulate OCR in text. The Spanish forms contain no OCR. Invented values,
constrained number ranges and a shared model family limit generalization. No real scans,
traffic or human adjudication were involved. Treat these inputs as regression examples from
now on. More labels per form also make direct comparisons across languages misleading.

## First paired results

Each arrow compares the same detector configuration on the same rows before and after
[the phone change](https://github.com/abrxu/incognito-jvm/pull/27) and
[the Spanish change](https://github.com/abrxu/incognito-jvm/pull/28).
Full coverage measures masked text. Exact matches require the annotated type and UTF-16
boundaries. A split phone can be fully covered and still lack one usable `PHONE` reference.

| Input | Profile | Fully covered | Exact | Unmatched predictions | Incomplete positives | Controls flagged |
| --- | --- | ---: | ---: | ---: | ---: | ---: |
| PT-BR | Performance | 20 → 23 / 32 | 20 → 23 | 3 → 3 | 12 → 9 / 32 | 3 → 3 / 16 |
| PT-BR | Balanced | 24 → 26 / 32 | 20 → 23 | 22 → 19 | 8 → 6 / 32 | 3 → 3 / 16 |
| PT-BR | Strict | 24 → 26 / 32 | 20 → 23 | 22 → 19 | 8 → 6 / 32 | 3 → 3 / 16 |
| English | Performance | 22 → 25 / 32 | 22 → 25 | 4 → 4 | 10 → 7 / 32 | 3 → 3 / 16 |
| English | Balanced | 32 → 32 / 32 | 30 → 31 | 15 → 14 | 0 → 0 / 32 | 8 → 8 / 16 |
| English | Strict | 32 → 32 / 32 | 30 → 31 | 15 → 14 | 0 → 0 / 32 | 8 → 8 / 16 |
| Spanish | Performance | 11 → 11 / 82 | 9 → 9 | 6 → 6 | 47 → 47 / 48 | 0 → 0 / 24 |
| Spanish | Performance with Spanish | 28 → 59 / 82 | 26 → 55 | 8 → 7 | 41 → 22 / 48 | 0 → 0 / 24 |

The two rules-only Spanish runs show the effect of activating `Detector.spanish()` on each
revision. With it active, full coverage changed from 2 to 9 of 19 names, 0 to 11 of 15 phones,
4 to 8 of 12 documents, 1 to 8 of 8 passports and 3 to 5 of 8 addresses. Birth dates stayed at
10/12 and emails at 8/8. Exposure fell in 27 messages. A change can reduce exposure even if
another field in the message is still visible.

| Input | Profile | Exposed sensitive units | Excess public units | Incomplete rows with hits |
| --- | --- | ---: | ---: | ---: |
| PT-BR | Performance | 148 → 114 / 454 | 34 → 34 / 2,956 | 0 → 0 |
| PT-BR | Balanced and Strict, each | 29 → 21 / 454 | 48 → 48 / 2,956 | 7 → 5 |
| English | Performance | 123 → 81 / 425 | 47 → 47 / 3,175 | 0 → 0 |
| English | Balanced and Strict, each | 0 → 0 / 425 | 107 → 107 / 3,175 | 0 → 0 |
| Spanish | Performance | 1,133 → 1,133 / 1,402 | 0 → 0 / 3,426 | 12 → 12 |
| Spanish | Performance with Spanish | 777 → 368 / 1,402 | 0 → 0 / 3,426 | 21 → 15 |

Units are Java UTF-16 code units. The macOS arm64 JDK `21.0.10+7-LTS` and Linux x64 JDK
`21.0.13.1+2-1-26.04.1-Ubuntu` runs agreed on all 432 row and profile records on each side.
Both used the same [pinned weights](../ocr-holdout/README.md#reproduce-the-comparison) and vocabularies.
The first comparison used core `627b668` and `2e08f37`. A follow-up adjustment for adjacent
commemorative streets in `3d750df` left every record unchanged on both hosts.
`34d0d2d` on main contains the same core as `3d750df`.

## Subsequent phone regression check

After the first comparison, we used these cases to improve the phone rules. The following
numbers measure regression on known inputs. They do not establish performance on new scans.
Both JDK 21 hosts compared `b01bbe7` with `88050c7` using the same pinned models.

| Language | Profile | Full coverage | Exact spans | Exposed units | Controls with hits |
| --- | --- | ---: | ---: | ---: | ---: |
| PT-BR | Performance | 23 → 25 / 32 | 23 → 25 | 114 → 83 | 3 → 3 / 16 |
| PT-BR | Balanced and Strict, each | 26 → 28 / 32 | 23 → 25 | 21 → 16 | 3 → 3 / 16 |
| English | Performance | 25 → 28 / 32 | 25 → 28 | 81 → 48 | 3 → 3 / 16 |
| English | Balanced and Strict, each | 32 → 32 / 32 | 31 → 31 | 0 → 0 | 8 → 8 / 16 |

No row lost a covered field or exact match, increased exposure or masked more public text.
The model-backed profiles still missed part or all of four PT-BR phones and still triggered
on half of the English controls. The two Spanish runs were unchanged. The regression test
checks every previously covered phone as well as the aggregate limits.

## Subsequent Spanish regression check

After seeing the forms, we expanded regional labels, name fields, dates and addresses.
With Spanish enabled, `3957e14` to `2b54728` on JDK 21 gave the following changes on **known inputs**.

| Metric | Before | After |
| --- | ---: | ---: |
| Fully covered fields | 59/82 | 78/82 |
| Exact matches | 55 | 73 |
| Unmatched predictions | 7 | 5 |
| Exposed UTF-16 units | 368 | 80 |
| Incomplete positive forms | 22/48 | 4/48 |
| Incomplete forms with a hit | 15 | 2 |

No row lost coverage or an exact match. Both versions masked zero excess units and triggered
on zero of 24 controls. All four remaining misses were names. The tests guard the other 78
fields individually, including those on forms with an uncovered name. The default Spanish
result and all PT-BR and English rows were unchanged.

## Reproduce without altering the checkout

From the repository root with Bash, JDK 21, Python 3.9+ and both [local models](../../../ONNX.md#provision-once),
export the same frozen scorer on each side. This predates the regression limits in the current
[FieldSampleTests](../../src/test/java/incognito/onnx/FieldSampleTests.java). Use the
[challenge command](../../CHALLENGE.md#paired-phone-and-form-evaluation) to check the current code.

```bash
set -euo pipefail
models="$HOME/.cache/incognito/models"
freeze=5ba6c3ec7fb3a00e86dc68a68fbfe888bd032e83
git cat-file -e "$freeze^{commit}" 2>/dev/null || git fetch origin refs/pull/29/head
git cat-file -e 2e08f37^{commit} 2>/dev/null || git fetch origin refs/pull/28/head
work="$(mktemp -d)"
printf 'Logs and source exports in %s\n' "$work"
for ref in 627b66886542609a98116303edc0855577699971 2e08f37720549ebe59c65b7faf7fa9ff2e6bcedf
do
  mkdir "$work/$ref"
  git archive "$freeze" -- . ':(exclude)core' | tar -xf - -C "$work/$ref"
  git archive "$ref" core | tar -xf - -C "$work/$ref"
  (cd "$work/$ref" && ./mvnw -ntp -B -pl onnx -am test \
    -Dtest=FieldSampleTests -Dsurefire.failIfNoSpecifiedTests=false \
    -Dincognito.ocr.pairs=true -Dincognito.revision="$ref" \
    -Dincognito.ptbr.directory="$models/pii-br" \
    -Dincognito.en.directory="$models/pii-distilbert-en") > "$work/$ref.log"
done
python3 onnx/evaluation/fields/compare.py "$work"/627b668*.log "$work"/2e08f37*.log
```

[compare.py](compare.py) rejects missing, duplicate or malformed row records, identical revisions,
mismatched runtimes, architectures, manifest hashes, model weights and vocabularies. It reports
gains and losses by label, plus changes in exposure, excess and alarms by row. No example text
or values appear in the paired report.
