# Do the P0 changes generalize?

The dedicated Spanish name detector helped on fresh inputs. Mailbox recovery
transferred to a few Portuguese and Spanish messages. English false alarms
remain common. The latest change improved known examples but did not reduce
alarms on the final unseen English set.

## Paired results

The baseline is `ab53fc9`. Full coverage requires every observed character of
a labeled value to be masked. It can include partial hits that together cover
the whole value. Exact matches require one span with the right type and offsets.
Alarms count control messages with any hit. We used the same PT-BR and English
models throughout. For Spanish the baseline is Performance with Spanish rules,
and the final column adds BETO through Balanced with the same opt-in rules.

| Reduced reading | Baseline | First candidate on this set | Final regression | Final alarms |
|---|---:|---:|---:|---:|
| Transfer, PT-BR Balanced | 10/20 | 10/20 | 13/20 | 1/16 |
| Transfer, English Balanced | 19/20 | 19/20 | 19/20 | 4/16 |
| Transfer, Spanish | 4/20 | 6/20 | 10/20 | 1/16 |
| Replication, PT-BR Balanced | 6/14 | 7/14 | 7/14 | 5/10 |
| Replication, English Balanced | 13/14 | 13/14 | 13/14 | 5/10 |
| Replication, Spanish | 0/14 | 7/14 | 7/14 | 0/10 |

- On the first transfer run, only one clear Spanish mailbox gained full coverage
  with rules. The initial multilingual person model covered three of five names
  on the reduced text. The dedicated Spanish model later covered four, with a
  new alarm on the software name Canva. English Performance gained one reduced
  mailbox after tuning. Balanced already covered it.
- On the independent replication, the candidate covered **one of eight**
  reduced PT-BR mailboxes and **two of eight** Spanish mailboxes, up from zero.
  English Balanced remained at seven of eight. Spanish rules alone covered
  two values. Adding the person detector covered all five names. One mailbox
  included 11 public UTF-16 units from a shared-inbox qualifier. The final
  correction kept that qualifier public. The final English alarm reduction
  from six to five came after inspection. No comparable row lost coverage.
- The two extra English sets are clean-text stress cases. On the [32-message
  set](../operations/english.txt), Balanced first left alarms at 11/16.
  After tuning, alarms reached 10/16. On the [24-message blind check](../operations/check.txt)
  alarms remained 12/12. Balanced fully protected 16/16 and 12/12 personal
  values respectively both before and after. These sets deliberately include
  public numbers resembling phones and SSNs. A mistagged personal identifier
  in an inventory field can still be exposed.

See [all transfer scores](results.tsv) and [all replication scores](../replication/results.tsv)
for clean, clear and reduced readings, including typed precision, recall, F1,
partial coverage and excess masking. Stages identify the source trees of the
three PRs in order, email / English / Spanish.

| Stage | Revisions | Data status |
|---|---|---|
| baseline | `ab53fc9` | Old code on each frozen set |
| prototype | `6535496` / `c6b1fb4` / `62deb83` | First transfer run, multilingual prototype |
| candidate | `57bc4d1` / `5cd4bc1` / `9768558` | Known transfer, first replication, dedicated BETO |
| final | `3608384` / `b4a67fb` / `9768558` | Both printed sets known, 24-message English check unseen |

The [operational scores](../operations/results.tsv) include the baseline, the
first pass on 32 messages with `4043c85` and the last revision. The 24-message
check was run after the last change. Both sets use the English model without
Spanish detection. The last set already trips on every control, so its tests
also bound the amount of public text masked. All three branches originated at `ab53fc9`.
The Spanish model files are pinned in the installer. No production traffic
or private documents were used.

## Method and replay

The [first protocol](PROTOCOL.md) and [replication protocol](../replication/PROTOCOL.md)
describe 108 and 72 clean lines and the separate fonts. Independent authors and
reviewers used the same model family. See the [first review](ocr-review.md) and
[replication review](../replication/ocr-review.md). All 360 Tesseract readings are
committed with their observed spans. The two readings of each source are dependent.
These small synthetic sets cannot establish accuracy on user documents.

We used Linux amd64 with JDK 21.0.13.1. The [test command](../../../CHALLENGE.md#printed-ocr-evaluation)
uses the frozen inputs and per-line regression limits. To score an earlier build,
use the final harness with its classes after the desired production classes.
Run the following from the final checkout with JDK 21, a populated Maven cache
and the three model directories in `$models` (an absolute path). The baseline omits the Spanish
model. Only the local test utility and pinned vocabularies and weights are needed.

```sh
set -eu
./mvnw -o -pl onnx -am test-compile
out=$(mktemp -d)
git archive ab53fc9 | tar -x -C "$out"
(cd "$out" && ./mvnw -o -pl onnx -am compile)
ort="$HOME/.m2/repository/com/microsoft/onnxruntime/onnxruntime/1.22.0/onnxruntime-1.22.0.jar"
cp="$PWD/core/target/classes:$PWD/onnx/target/classes:$PWD/onnx/target/test-classes:$ort"
before="$out/core/target/classes:$out/onnx/target/classes:$cp"
cd onnx
for sample in TRANSFER REPLICATION; do
  for revision in baseline final; do
    set -- -cp "$before"
    if [ "$revision" = final ]; then
      set -- -cp "$cp" "-Dincognito.es.directory=$models/ner-es"
    fi
    java "$@" -Dincognito.ocr.sample="$sample" -Dincognito.revision="$revision" \
      -Dincognito.ocr.pairs=true incognito.onnx.PrintedSample \
      "$models/pii-br" "$models/pii-distilbert-en" > "$out/$sample-$revision.log"
  done
done
for input in evaluation/scans/operations/*.txt; do
  java -cp "$before" incognito.onnx.LocalEvaluation en "$models/pii-distilbert-en" "$input"
  java -cp "$cp" incognito.onnx.LocalEvaluation en "$models/pii-distilbert-en" "$input"
done
```

Pair by language, reading, profile, line and type. Check model hashes before
comparing profiles. Spanish Balanced is an added profile and has no baseline.
For rendering, copy the [original tools](../README.md#reproduce-ocr-separately)
and each study's nine text files to a scratch directory. Adjust only the two
size checks in the scratch copy of `recognize.py` from 48/32 to 36/20 for
transfer or 24/14 for replication. Use the font specified in each protocol.
