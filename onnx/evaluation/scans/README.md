# Do the gains survive a real OCR engine?

Only a small part carried over. On these **144 new synthetic records**, the rules covered
one additional PT-BR birth date in the clean text and in both OCR readings. Full coverage
in English and in both model-backed profiles stayed the same. English Strict stopped masking
15 public UTF-16 units on one line in all three readings. No other paired row changed.

The [earlier results](../ocr-holdout/README.md) came from simulated transcription errors.
Here Tesseract introduced the errors. The [phone and Spanish form changes](../fields/README.md)
did not produce the same gains on this sample. The Spanish opt-in still protected more
fields than the default, including nine of 32 at reduced resolution compared with three.

## How the sample was frozen

Three fresh GPT-6.3 Astra high-effort agents wrote one set each without the detector or
earlier samples. A fourth checked the [clean labels](clean-review.md) before rendering.
The [protocol](PROTOCOL.md), inputs and renderer were
[frozen together](https://github.com/abrxu/incognito-jvm/commit/854dd03ea26a8df40ccef93f2b1baa2a16926d7c).
Each language has 32 lines with one value and 16 controls. The authors used synthetic data.
The labels cover 12 phones, eight identifiers, four names, four birth dates and four emails
per language. The corpus inventory checks normalized clean lines and templates for duplicates.

We rendered every line at 22 px and at 13 px with a 0.4° skew and seeded noise.
Tesseract 5.5.0 used the corresponding language pack, 160 dpi and single-line mode.
A fresh [blind review](ocr-review.md) adjusted one boundary on Spanish reduced line 46.
No output was empty or lost a whole value. All [288 transcriptions](https://github.com/abrxu/incognito-jvm/commit/f8065146e7de7816d184b6c326ad7b182e8737a1)
and the [scorer](https://github.com/abrxu/incognito-jvm/commit/97a5b7442ee4b02865f5ea7ba61c4d0664cf2ac1)
were fixed before the first detector run. Repeating the rendering and recognition reproduced
all 288 texts on the same Linux host.

| Language | Clear lines changed | Clear edits / code points | Reduced lines changed | Reduced edits / code points |
| --- | ---: | ---: | ---: | ---: |
| PT-BR | 17/48 | 81/2,465 (3.3%) | 32/48 | 113/2,465 (4.6%) |
| US English | 19/48 | 115/2,749 (4.2%) | 35/48 | 149/2,749 (5.4%) |
| Spanish | 34/48 | 142/2,860 (5.0%) | 38/48 | 170/2,860 (5.9%) |

The character error rate includes spaces and punctuation. We summed minimum edit distances
over Unicode code points and divided by the total length of the clean text. The variants
are repeated readings of the same lines. They do not increase the number of independent examples.

## First results

Each cell gives **clean / clear / reduced** for core `93ada20`. Full coverage counts labeled
values whose entire observed span was masked, regardless of type. Exact matches require both
boundaries and the type. A hit can leave part of a value exposed. The counts of exposed
sensitive text and excess public text use UTF-16 units.

The [complete results](first-results.tsv) give both endpoints, including precision, recall
and F1 in percent for exact typed spans, partial and missed values, controls and unit counts
with denominators. Both intermediate versions gave the same aggregate rows as `93ada20`.

| Language | Profile | Covered of 32 | Exact of 32 | Exposed | Excess | Controls flagged of 16 | Incomplete with hits |
| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: |
| PT-BR | Performance | 26/22/17 | 26/22/17 | 93/182/243 | 9/9/9 | 1/1/1 | 0/0/0 |
| PT-BR | Balanced | 32/28/27 | 32/28/26 | 0/54/72 | 20/20/22 | 3/3/4 | 0/2/2 |
| PT-BR | Strict | 32/28/27 | 32/28/26 | 0/54/72 | 80/80/82 | 7/7/8 | 0/2/2 |
| English | Performance | 22/22/19 | 21/21/17 | 136/136/170 | 34/34/12 | 3/3/1 | 0/0/2 |
| English | Balanced | 30/30/28 | 28/28/25 | 7/7/21 | 67/67/76 | 5/5/5 | 2/2/4 |
| English | Strict | 30/30/28 | 28/28/25 | 7/7/21 | 141/141/163 | 8/8/8 | 2/2/4 |
| Spanish | Performance | 8/4/3 | 7/3/3 | 306/395/405 | 0/0/0 | 0/0/0 | 2/2/2 |
| Spanish | Performance with Spanish | 15/10/9 | 14/9/9 | 233/331/341 | 0/0/0 | 0/0/0 | 0/0/0 |

- **`c43b6f8` to `d2f3a17`.** PT-BR Performance started at 25/21/16 covered and exact,
  with 103/192/253 units exposed. The one gain was line 32, an abbreviated birth field.
  English Strict started at 156/156/178 excess units. The reduction was on line 13, a labeled
  SSN. All other coverage, exact, exposure, excess and control flags stayed the same.
  The first core predates `Detector.spanish()`, so 1,008 row and profile pairs are comparable.
- **`d2f3a17` to `3957e14` to `93ada20`.** All 1,152 paired records stayed unchanged
  in both comparisons. This includes the newer phone rules and the regional Spanish fields.
  None of the matched pairs lost a covered or exact span, exposed more units, increased
  excess or added a control alarm.

The PT-BR and Spanish OCR readings lost the `@` in all four addresses per language,
in both settings. In reduced English, three of four emails acquired internal spaces.
All four incomplete English Balanced rows at reduced resolution had hits. Check the
entire output before dispatch. Do not infer safety from a detection count or an OCR error.

We changed only the core classes for each comparison. Every run used the same ONNX
adapter, [pinned weights and vocabularies](../ocr-holdout/README.md#reproduce-the-comparison).
The macOS arm64 JDK `21.0.10+7-LTS` and Linux x64 JDK `21.0.13.1+2-1-26.04.1-Ubuntu`
runs agreed on all 4,464 row and profile records across the four revisions. This measures
core changes under fixed inference settings. It does not compare entire historical releases.

All authors and reviewers share a model family, with no human adjudication. The language
sets differ in content. These results cannot predict performance on photographs, handwriting,
production documents, different fonts or OCR engines. Treat any later use as regression testing.

## Checks after tuning

These inputs informed the following changes. The [latest regression results](known-results.tsv)
use the same metrics as the unmodified [first run](first-results.tsv). Each count below
is out of 32, in clean / clear / reduced order.

After adding role-qualified birth fields, format hints and dotted leaders (`8527338`),
Performance covered **28/24/19 PT-BR** and **24/24/20 English** values. English Balanced
and Strict both reached **31/31/29**, with six fewer exposed UTF-16 units per reading.
PT-BR model-backed coverage stayed at 32/28/27. Among all 1,152 records, 17 gained full
and exact coverage, with no losses, increases in exposure or excess, or new control alarms.
A birth label read as `Dos` remains ambiguous and the English rules missed that reduced line.

Adding Spanish field captions, holder roles and contact cues (`1ff3873`) raised coverage
with the Spanish rules from 15/10/9 to **25/20/16**. All 27 gains were exact. Among the
1,152 records, no value lost coverage, exposure and excess never increased, and the
Spanish rules still raised no alarms on the 16 controls per reading. The other profiles
were unchanged. Half the values in reduced Spanish scans remain incompletely protected.

Allowing printed CPF group commas, a slash after a US area code and SSN length hints
(`925f6cd`) brought Performance to **28/24/22 PT-BR** and **26/26/22 English**. The
nine exact gains came from five lines. Three reduced CPFs and all three readings of
one US phone and one SSN gained full coverage. None of the other records changed.
The model-backed profiles had already covered those values. The rules preserve the
observed text, including any misread characters, when authorized restoration is requested.

After the mailbox boundary change (`0a3f65e`), nine records improved, all exact, from
just two lines. Performance reached **28/25/23 PT-BR** and **26/26/23 English**. Both
model-backed profiles reached **32/29/28 PT-BR** and **31/31/30 English**. No other
record changed. The rules require a field or delivery cue before a split domain suffix.
If OCR removes `@`, a mailbox label plus evidence such as a `+` tag is needed.
A dotted domain can already be a complete address. In `dock-lease@harbor.example org`,
the rule leaves `org` outside the existing address to preserve its restoration permission.
This still exposes part of the original value on that reduced scan.

The [independent recheck with Lato](recheck/README.md) found no additional coverage
on 144 new lines and uncovered a date regression. Its first scores and the subsequent
correction are reported separately.

## Reproduce the detector comparison

The [current checks](../../CHALLENGE.md#printed-ocr-evaluation) need no rendering tools.
For the historical comparison, use Bash, Python 3.9+, JDK 21, a populated Maven cache
under `~/.m2/repository` and both [model directories](../../../ONNX.md#provision-once).
For offline use, cache the Maven 3.9.11 wrapper distribution under `~/.m2/wrapper`
or the configured `MAVEN_USER_HOME` beforehand.
Run from the repository root with a new output directory. The original scorer is a commit
on the PR branch. In a fresh clone, fetch that history first.

```sh
git fetch origin refs/pull/36/head
bash onnx/evaluation/scans/replay.sh /path/to/pii-br /path/to/pii-en /tmp/printed-reports
```

[replay.sh](replay.sh) builds the fixed harness offline in a temporary directory. It compiles
each historical core separately and runs it with the harness and ONNX runtime. The reports
contain metadata, counts and row numbers without the texts. [compare.py](compare.py)
checks input hashes, row completeness, architecture, JVM and both model fingerprints,
then prints each changed pair. Expect six changes in the first comparison and none in
the next two. Each log retains the aggregate `scans` lines.

## Reproduce OCR separately

This optional step uses the Linux JDK above and Python 3.10+. Set `TESSDATA_PREFIX` to the
language-pack directory if needed. The script writes images in a temporary directory,
checks each transcription against the frozen text and stops on a mismatch.

```sh
python3 onnx/evaluation/scans/recognize.py /usr/share/fonts/truetype/dejavu/DejaVuSans.ttf
```

| Input | SHA-256 |
| --- | --- |
| DejaVuSans.ttf | `b4c632e3cdf9acc7f28758fb5a323c8524d7fc6660d46904d9b6cbe2809c419c` |
| por.traineddata | `c4932b937207a9514b7514d518b931a99938c02a28a5a5a553f8599ed58b7deb` |
| eng.traineddata | `7d4322bd2a7749724879683fc3912cb542f19906c83bcc1a52132556427170b2` |
| spa.traineddata | `6f2e04d02774a18f01bed44b1111f2cd7f3ba7ac9dc4373cd3f898a40ea6b464` |
