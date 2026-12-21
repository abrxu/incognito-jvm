# Protocol: independent PT-BR and English sample of forms with OCR errors

This protocol answers [issue 1](https://github.com/abrxu/incognito-jvm/issues/1): how often do the detectors
miss a value when a scanned form breaks a label, drops a space or confuses a letter and a digit? It complements
the [intake study](../intake/README.md), which remains frozen and untouched. The sample uses invented text only.
It involves no scans, customer records or detector changes.

## Roles

| Role | Does | Must not |
| --- | --- | --- |
| Author, one per language | Invents the rows, annotates the values and writes provenance | Read detector rules, source, results, documentation, detector feedback or existing examples, or the other author's files |
| Reviewer, independent of both authors | Checks every label, boundary, type and control. Writes `review.md` | Run a detector, or edit the final rows |
| Integrator | Builds the loader and tests, freezes digests, runs once and records the result | Read labels before the authors finish, change labels after submission, or run inference before review and freeze |

The reviewer corrected labels and synthetic values in the initial 24-row drafts. Both authors read the
shared review, retained those corrections and expanded their own files to 48 rows. The reviewer then
checked the final rows and edited only two provenance entries. See [review.md](review.md) for the changes
and before/after hashes. All three agents used Claude Sonnet 5.5. Blindness refers to detector access.

## Files

| File | Content |
| --- | --- |
| `portuguese.txt`, `english.txt` | One synthetic row per line, UTF-8, `\n` endings, a final newline, no blank lines |
| `portuguese.md`, `english.md` | Author, blindness statement, counts, domains, corruption styles, control design |
| `review.md` | Reviewer, what was read, what changed, remaining disagreements |
| `SHA256SUMS` | Digests of the five files above, written at freeze |

The files keep the reviewed bytes. The loader reads the authors' own markup, so there is no conversion step that
could alter a label.

## Annotation convention

- A sensitive value is marked inline as `[TYPE|value]`. `value` is the text exactly as it appears in the row,
  including every OCR corruption. The label never covers the field label.
- Corrupted values keep the type of the field the form intended. Example: a CPF read as `l23.456 .789-O1` is
  `[CPF|l23.456 .789-O1]`. A value that is not recoverable is not annotated.
- No leading or trailing whitespace inside the brackets. Inner whitespace and `|` are allowed.
- One contiguous span per value. No nesting or overlap. Outside annotations the row has no `[`, `]`, `⟦` or `⟧`.
- A row without markup is a control. Controls are benign lookalikes: protocol, order, tracking and part numbers
  shaped like identifiers, company names, dates that are not birth dates, field labels without values and
  other text that carries a personal-looking shape without a person.
- Types: `PERSON`, `EMAIL`, `PHONE`, `ADDRESS`, `DATE_OF_BIRTH`, `DOCUMENT`, `CPF`, `CNPJ`, `CEP`, `SSN`.
  `CREDIT_CARD`, `IBAN` and `IP_ADDRESS` are allowed when natural. All identity documents are `DOCUMENT`.

The loader (`Corpus.parseBracketed`) rejects padded values, empty values, lowercase types, nested or unbalanced
brackets and leftover brackets. `OcrSampleTests` also rejects unknown types and repeated messages.

## Synthetic data rules

Emails use reserved domains. Phone numbers use fictional ranges. Tax IDs, passports and other ID numbers are
invented and fail validity checks before corruption or sit in non-issuable ranges. Names, addresses and
companies are invented. The sample cannot estimate production performance and has no human adjudication.

## Order of work

1. Authors write their language file and provenance, without access to this repository.
2. The reviewer checks labels and controls and writes `review.md`. Corrections happen before step 3 and are
   listed in `review.md`.
3. The integrator copies the five files here under the names above, writes `SHA256SUMS`, adds the expected
   counts to `OcrSampleTests`, and commits. This commit is the freeze. No inference ran before it.
4. The first run uses the frozen commit, a recorded JDK and both pinned models.
5. Results go into `README.md` in this directory as the first measurement. Later runs and tuning results go in
   separate sections and never replace it.

## Freeze

```sh
cd onnx/evaluation/ocr
shasum -a 256 portuguese.txt english.txt portuguese.md english.md review.md > SHA256SUMS
```

From the freeze commit, `OcrSampleTests` verifies the digests and the shape of the files, and
`CorpusInventoryTests` includes every row in the cross-corpus duplicate check. The existing
[intake](../intake/README.md) files and every other fixture stay unchanged.

## First run

Run on the freeze commit after [`./setup-models`](../../../ONNX.md#provision-once). The report prints the revision,
JDK, input digests, model weight digests and, for each language and profile, the denominators the issue asks for.

```sh
models="$HOME/.cache/incognito/models"
JAVA_TOOL_OPTIONS=-XX:ActiveProcessorCount=2 ./mvnw -pl onnx -am test \
  -Dtest=OcrSampleTests -Dsurefire.failIfNoSpecifiedTests=false \
  -Dincognito.ocr.report=true -Dincognito.revision="$(git rev-parse --short HEAD)" \
  -Dincognito.ptbr.directory="$models/pii-br" \
  -Dincognito.en.directory="$models/pii-distilbert-en"
```

| Report field | Meaning |
| --- | --- |
| `TP`, `FP`, `FN`, `P`, `R`, `F1` | Exact span and type matches against all labels and all predictions |
| `covered=a/b` | Labeled values with every UTF-16 unit masked, ignoring type, out of all labeled values |
| `partial`, `missed` | Labeled values with some or no unit masked |
| `falseAlarms=x/y` | Controls with at least one detection out of all controls |
| `exposedUnits=a/b` | Labeled UTF-16 units left unmasked out of all labeled units |
| `excessUnits=a/b` | Masked units outside every label out of all unlabeled units |
| `incompleteRows`, `incompleteWithHits` | Rows with any exposed unit, and the subset that also had at least one detection |

The report always prints one line per type. Add `-Dincognito.trace=true` to list per-row misses.
