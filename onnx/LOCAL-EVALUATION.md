# Evaluate labeled messages locally

Use this [test utility](src/test/java/incognito/onnx/LocalEvaluation.java) to compare the three detection profiles against the same text. It reads a UTF-8 file, runs inside a local JVM and prints aggregate counts. It makes no provider requests. It lives in test sources, so applications do not depend on the evaluation code.

## Prepare a file

Use one message per line and one language per file. Enclose every sensitive value in `⟦TYPE:value⟧`, with whitespace and punctuation outside the brackets unless they are part of the value. Use the exact uppercase types you expect. A type starts with an ASCII capital letter and may contain up to 47 more capital letters, digits or underscores. A line without annotations is a negative control. Empty lines, unbalanced markers and empty or padded spans fail the run. The evaluator reserves the prefixes `[TYPE:` from `samples.txt` and `[[TYPE|` from the English conversations. Those formats fail validation so they cannot silently turn into controls. Ordinary brackets such as `[at]` in a disguised email are fine.

```text
Send the receipt to ⟦PERSON:Jo Bellmere⟧ at ⟦EMAIL:jo@example.org⟧.
The Front Desk opens after lunch.
```

Use synthetic examples to start. If you evaluate private material, keep the file outside the repository on a host authorized to process it. The whole file and the model must fit in memory. The utility removes annotations before detection and scores each line independently. It does not check conversation links, provider messages or a review policy.

## Run

From the project root, use JDK 21 and [run `./setup-models`](../ONNX.md#provision-once) to cache both models. Cache Maven dependencies first with `./mvnw -pl onnx -am test-compile` while online. The examples below use the standard local Maven repository. Update `ORT` if your cache lives elsewhere.

```sh
./mvnw -o -pl onnx -am test-compile
models="$HOME/.cache/incognito/models"
ORT="$HOME/.m2/repository/com/microsoft/onnxruntime/onnxruntime/1.22.0/onnxruntime-1.22.0.jar"
cp="onnx/target/test-classes:onnx/target/classes:core/target/classes:$ORT"
java -cp "$cp" incognito.onnx.LocalEvaluation pt "$models/pii-br" onnx/src/test/resources/roles/portuguese.txt
java -cp "$cp" incognito.onnx.LocalEvaluation en "$models/pii-distilbert-en" onnx/src/test/resources/roles/english.txt
```

Replace the final argument with your own labeled file. The evaluator reports the number of messages and controls for each profile. The output does not include prompts or per-message predictions. Examine the input labels independently before tuning a detector. For example, an unmarked contract number will count as an extra prediction if the detector correctly recognizes it.

## Read the results

- `TP` requires an exact match of type, start and end. `FP` counts unmatched predictions and `FN` counts unmatched labels. A type mismatch can contribute to both FP and FN.
- `P`, `R` and `F1` are micro-averaged exact-match percentages. `-` means a denominator was zero.
- `covered` counts expected spans where every UTF-16 unit was masked, regardless of type or excess masking. `partial` and `missed` count labels with some or no coverage. `incompleteRows` counts messages with at least one partial or missed span.
- `incompleteWithHits` is appended to each profile line. It counts messages that have at least one prediction and at least one exposed labeled UTF-16 unit, each message once. A message with a detected email and an unmasked name counts here. A message with no prediction does not, even though `incompleteRows` includes it. Predictions on unlabeled text count as hits, so a message whose only prediction is a false alarm and whose labels are all missed also counts. The difference `incompleteRows - incompleteWithHits` is the number of incomplete messages the profile left untouched.
- `exposedUnits` reports unmasked UTF-16 units inside annotations over all annotated units. `excessUnits` reports masked units outside annotations over all unannotated units, including those in positive messages. Overlapping predictions count each unit once.
- `falseAlarms` reports negative messages with any prediction over all controls. A count of `0/0` means there were no eligible examples or units.

Compare coverage, exact matches and false alarms together. A profile can mask every labeled name and still hide harmless job titles or assign the wrong token type. A successful command means scoring completed. Your application decides what level of error it can tolerate.

## Synthetic role and contact examples

The [Portuguese](src/test/resources/roles/portuguese.txt) and [English](src/test/resources/roles/english.txt) fixtures have 12 messages each, including three controls per language. The 55 labels cover fictional people, email addresses and document references. The examples include colleagues or relatives with shared names and identifiers. They were generated separately from the hour-long workload, checked for missing annotations and frozen before inference. They are a small regression set.
