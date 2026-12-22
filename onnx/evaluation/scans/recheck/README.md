# A second blind test with printed service records

**The coverage gains on the first printed sample did not repeat here.** Relative to
`93ada20`, the changes through `a790394` gained no fully covered values and lost one
English date on the reduced reading in Performance and Balanced. Strict still masked
the date but lost the exact type. Restoring the date boundary in `ea80c6c` returned
all 1,152 paired records on each host to their `93ada20` scores.

## First scores before any tuning

Each entry gives **clean / clear / reduced**. Full coverage counts 32 personal values
per language, even if the type differs. Alarms count 16 controls per language.
The [full table](first-results.tsv) includes exact matches, exposure, excess and
partial hits on both machines for all three original revisions.

| Language | Profile | Fully covered | Controls with hits on Linux |
| --- | --- | --- | --- |
| PT-BR | Performance | 23 / 17 / 16 | 2 / 2 / 2 |
| PT-BR | Balanced | 31 / 25 / 25 | 2 / 2 / 2 |
| PT-BR | Strict | 32 / 26 / 26 | 6 / 6 / 5 |
| English | Performance | 24 / 24 / 16 | 3 / 3 / 3 |
| English | Balanced | 30 / 30 / 26 | 10 / 10 / 10 |
| English | Strict | 30 / 30 / 27 | 13 / 13 / 13 |
| Spanish | Performance | 7 / 1 / 1 | 0 / 0 / 0 |
| Spanish | Performance with Spanish | 18 / 11 / 10 | 0 / 0 / 0 |

The table shows `a790394`. The Spanish opt-in covered **11 / 10 / 9** more values
than default Performance. It still missed 22 of 32 on the reduced reading. The
English model-backed profiles often masked public controls. Avoid treating one hit
as evidence that an entire message is safe to forward.

Compared with the earlier core `c43b6f8`, Strict masked 15 fewer public UTF-16 units
on each reading of the same English SSN line (40). The date regression also applies
to this comparison. That earlier core had no Spanish opt-in.

## What was held fixed

After the [protocol](PROTOCOL.md) was committed in `deb9cef`, three fresh GPT-6.3
Astra high-effort authors each produced 48 lines in isolation. Separate reviewers
checked [clean labels](clean-review.md) and [OCR boundaries](ocr-review.md) without
detector feedback. The inventory found no repeated clean messages or templates
across samples. The inputs were frozen in `2af2dde`, the reviewed readings in
`0fa5072` and the scoring checkout in `b9f4c27`. The first comparison was saved
in `2f4df51` before fixing the date.

Using the [first study's renderer and language packs](../README.md#reproduce-ocr-separately),
we substituted Lato Regular and ran Tesseract 5.5.0 twice on the Linux host. Both runs
returned identical text on all 288 images. Across 192 readings of values, 41 changed
and none disappeared. Differences below count all edits, including punctuation and spaces.

| Language | Changed clear lines | Clear edits / code points | Changed reduced lines | Reduced edits / code points |
| --- | ---: | ---: | ---: | ---: |
| PT-BR | 9/48 | 13/3,216 | 23/48 | 37/3,216 |
| English | 11/48 | 39/3,651 | 29/48 | 75/3,651 |
| Spanish | 12/48 | 17/3,608 | 26/48 | 54/3,608 |

Only the core varied within each host. Both used the same ONNX adapter, model and
vocabulary hashes. Full coverage and paired changes agreed on macOS arm64 (JDK 21.0.10)
and Linux amd64 (JDK 21.0.13.1). Six records differed in each revision. In Balanced
and Strict, Linux exposed one fewer UTF-16 unit on clear Portuguese line 5 and
masked one extra unit on English control 36 in clean and clear text. The latter
caused one additional alarm. The [limits](limits.tsv) allow those observed differences.

These are 144 synthetic lines, with dependent readings and profiles. The same model
family authored all three sets. The sample cannot establish production accuracy or
isolate a font effect.

## Regression check after inspection

Reduced English line 12 contains a date followed immediately by an underscore and
then whitespace. A guard against identifier suffixes such as `_id` had also rejected
this form underline. The fix keeps the underline public, preserves the surname
`Nascimento` and restores the original date span. Reduced English coverage is now
**17 / 27 / 27** for Performance, Balanced and Strict. Only those three records
changed. See [results after inspection](known-results.tsv). This run uses known data.

## Reproduce

Use JDK 21 and the local dependencies from the [first study](../README.md#reproduce-the-detector-comparison).
From the repository root, fetch the historical commits if needed. The fourth log
contains the correction after inspection.

```sh
git fetch origin refs/pull/47/head
bash onnx/evaluation/scans/replay.sh /path/to/pii-br /path/to/pii-en /tmp/second-reports --recheck
python3 onnx/evaluation/scans/compare.py --recheck /tmp/second-reports/93ada20.log /tmp/second-reports/ea80c6c.log
```

The final command should report 1,152 pairs and no changes. To regenerate the
readings separately on the original Linux toolchain, use the font hash from the
protocol and set `TESSDATA_PREFIX` if necessary.

```sh
(
  set -eu
  cd onnx/evaluation/scans/recheck
  sha256sum --check SOURCE_SHA256SUMS
  work=$(mktemp -d)
  trap 'rm -rf "$work"' EXIT
  cp ../RenderLines.java ../recognize.py ./*.txt "$work/"
  python3 "$work/recognize.py" /usr/share/fonts/truetype/lato/Lato-Regular.ttf
)
```
