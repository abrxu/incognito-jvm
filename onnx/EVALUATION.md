# Local PT-BR evaluation

The current BALANCED profile covered all 68 annotated spans in the six previously held-out threads. It matched 67 exactly and flagged one of twelve negative turns. These threads informed rule changes and now serve as regression tests. See the [bilingual challenge](CHALLENGE.md) for the newer datasets and their separate results.

## Reproduction

Run from the project root with JDK 21 on macOS or Linux. Use the pinned model from [the setup guide](../ONNX.md). Update MODEL_DIR and the Maven repository path if necessary. Cache Maven dependencies first. Remove the benchmark flag to run only the accuracy evaluation. No provider or telemetry is involved.

```sh
MODEL_DIR="$PWD/../models/pii-br"
./mvnw -o -pl onnx -am test -Dincognito.ptbr.directory="$MODEL_DIR"
ORT="$HOME/.m2/repository/com/microsoft/onnxruntime/onnxruntime/1.22.0/onnxruntime-1.22.0.jar"
java -Xms64m -Xmx512m -Dincognito.bench=true \
  -cp "onnx/target/test-classes:onnx/target/classes:core/target/classes:$ORT" \
  incognito.onnx.Evaluation "$MODEL_DIR"
```

The [synthetic corpus](src/test/resources/evaluation) contains four development slices of 15 independent examples each. Chat, document and structured rows include 80 labeled spans. Fifteen negative controls include invoice dates, identifiers, JSON, XML and product text. Labels use ⟦TYPE:value⟧ around exact sensitive spans, with UTF-16 offsets after the markup is removed. Numbers include intentionally invalid identifiers. Names, addresses and messages were invented. No customer data was used.

A fifth file contains 20 additional synthetic examples written after the profile definitions were fixed. The original holdout has since been inspected and rerun after profile changes. Treat it as a regression set. It is excluded from latency measurement. It is small and authored by the same team, so it cannot establish performance on production traffic.

Exact micro precision and recall require matching both offsets and type. Extra fragments count as false positives. Coverage counts an entity when the union of predicted spans covers all its UTF-16 units, even across labels or fragments. Partial means some units remain exposed. Missed means no overlap. A false alarm counts a negative row with at least one detection. Full coverage can hide excessive masking. Detection results never authorize transmitting unreviewed text.

## Current development results

PT_BR uses the shipped detector, combining PII-BR and baseline patterns. PERFORMANCE uses rules alone. BALANCED combines additional rules with the local detector. STRICT adds broader matches. Development examples informed the rule design.

| Detector | Exact P / R / F1 (%) | Fully covered | Partial | Missed | False alarms |
|---|---|---:|---:|---:|---:|
| BASELINE | 81.5 / 27.5 / 41.1 | 23/80 | 0 | 57 | 4/15 |
| PT_BR | 55.3 / 78.8 / 64.9 | 69/80 | 10 | 1 | 4/15 |
| PERFORMANCE | 92.6 / 62.5 / 74.6 | 50/80 | 0 | 30 | 4/15 |
| BALANCED | 95.2 / 100.0 / 97.6 | 80/80 | 0 | 0 | 4/15 |
| STRICT | 87.8 / 98.8 / 92.9 | 80/80 | 0 | 0 | 8/15 |

## Original holdout regression results

| Detector | Exact P / R / F1 (%) | Fully covered | Partial | Missed | False alarms |
|---|---|---:|---:|---:|---:|
| BASELINE | 100.0 / 16.7 / 28.6 | 5/30 | 0 | 25 | 0/5 |
| PT_BR | 55.3 / 70.0 / 61.8 | 25/30 | 4 | 1 | 1/5 |
| PERFORMANCE | 90.9 / 66.7 / 76.9 | 20/30 | 0 | 10 | 2/5 |
| BALANCED | 84.8 / 93.3 / 88.9 | 30/30 | 0 | 0 | 2/5 |
| STRICT | 68.6 / 80.0 / 73.8 | 30/30 | 0 | 0 | 4/5 |

Both hybrid profiles fully covered the 30 annotated spans in 15 positive rows. Exact matches rose from 25 to 28 for BALANCED and from 21 to 24 for STRICT. False alarms were unchanged at two of five negative rows for BALANCED and four for STRICT. Add `-Dincognito.trace=true` to the Java command for row numbers and incomplete entity types without printing input text.

With `incognito.ptbr.directory` set, `EvaluationTests` requires full coverage and explicitly authorized restoration across all 80 rows for the two hybrid profiles. It also checks minimum exact counts and ceilings on negative-row alarms and excess masking separately on development and holdout. The development limits allow 44 excess UTF-16 units for BALANCED and 115 for STRICT. On the holdout, they allow 30 and 94 respectively. BALANCED previously missed the ISO birth date under the camel-case JSON key `diaNascimento` in row 10, leaving 29 of 30 spans fully covered. The date and the hyphenated RG in row 14 are both fully covered in the current run.

## Historical local performance observation

The measurements below predate the latest rule changes. Run the benchmark command again on the target machine before using these figures for capacity planning.

One macOS ARM64 process, JDK 21, two ONNX intra-op threads. Other workloads were active on the same machine, so timings across profiles are noisy. After accuracy evaluation, each detector warms up with 20 inputs. Each measurement uses two passes through the 60 development examples, with one or four callers sharing a single detector. Percentiles are nearest rank, in milliseconds, including monitor wait. Throughput counts completed detections per second. The detector serialized ONNX inference in this historical run. See [current concurrency measurements](../CONCURRENCY.md) for configurable parallelism. Extra callers may experience large queue delays. These measurements omit Spring, token substitution, transport and LLM latency.

| Detector | 1 caller p50 / p95 | 1 caller/s | 4 callers p50 / p95 | 4 callers/s |
|---|---|---:|---|---:|
| BASELINE | 0.008 / 0.021 | 69496.4 | 0.010 / 0.021 | 274103.4 |
| PT_BR | 20.019 / 34.713 | 46.8 | 17.044 / 322.657 | 61.9 |
| PERFORMANCE | 0.045 / 0.073 | 20202.9 | 0.068 / 0.134 | 50708.7 |
| BALANCED | 17.921 / 28.728 | 53.3 | 75.689 / 142.833 | 50.7 |
| STRICT | 13.852 / 24.812 | 65.7 | 64.349 / 118.830 | 58.2 |

The rule-only runs last just milliseconds and are particularly sensitive to scheduling. Use repeated longer runs on deployment hardware before sizing.

Model construction including digest verification took 863 ms. Process RSS sampled via ps was 46 MiB before construction, 490 MiB afterwards, 519 MiB after evaluation and 546 MiB after benchmarking. JVM heap used at those points was 3, 9, 5 and 14 MiB. RSS includes native memory, mapped pages, heap and other resident JVM memory. These snapshots neither isolate the native allocator nor measure peak usage. If ps is unavailable, the runner reports RSS as unavailable.

## Five multi-turn conversations

The [conversation fixtures](src/test/resources/conversations) add 30 synthetic turns in Portuguese with short English and Spanish passages. Each of five conversations starts with a new local context. The examples cover a benefit claim with two people named João, a shared delivery phone followed by a correction, two students with identical names, a multilingual hotel booking and an insurance claim with a shared address. These are targeted regression cases, including variations of known failure patterns. They do not constitute an independent multilingual benchmark.

Run from the repository root after provisioning the local model.

```sh
./mvnw -o -pl onnx -am -Dtest=ConversationEvaluationTests \
  -Dsurefire.failIfNoSpecifiedTests=false \
  -Dincognito.ptbr.directory="$MODEL_DIR" test
```

| BALANCED conversation path | Exact typed spans | Partial | Missed | Incomplete turns |
|---|---:|---:|---:|---:|
| ONNX plus rules and conversation state | 52/52 | 0 | 0 | 0/30 |
| Same path with trusted bindings | 52/52 | 0 | 0 | 0/30 |

In the earlier run, the first path missed a birth date inside an XML attribute and covered only part of a hyphenated RG. Both paths now match every annotated span exactly. The second path receives exact UTF-16 boundaries, types and application IDs for 51 spans from synthetic application metadata. This path measures correct use of trusted evidence. The remaining short reference becomes pending, then a trusted local selection confirms the second João on the following turn. Equal names alone do not establish identity. The test requires distinct stable person tokens for the two students with separate application IDs. The shared phone correction removes only one user's old link while preserving the other user's link.

Scoring reconstructs masked offsets from the actual committed token stream with local authorization for synthetic values. Each turn verifies denial with an empty allowlist, exact restoration with only its own references and preservation of previous tokenized messages. No prompt is sent to a provider. A committed tokenized message can still contain undetected original data.

## Separate 24-turn claim regression set

The [extended auto insurance fixture](src/test/resources/conversations/claims.txt) runs under the same command. It adds 31 annotated spans across 24 turns, scored separately from the shorter threads and the single-message corpus. Treat these scores as regression measurements. Observations from this fixture informed a change to conversation state.

| BALANCED path | Exact TP / FP / FN | Exact F1 | Fully covered | Partial | Missed |
|---|---|---:|---:|---:|---:|
| Conversation without application bindings | 31 / 0 / 0 | 100% | 31/31 | 0 | 0 |
| Conversation with 29 trusted bindings | 31 / 0 / 0 | 100% | 31/31 | 0 | 0 |

Both paths initially masked the hyphen in `e-mail` in turn 23 as an RG after the detector split an RG in turn 14. Conversation state now excludes punctuation-only fragments from reuse while preserving protection on the original turn. Use `-Dincognito.trace=true` to inspect extra span types and UTF-16 offsets without logging the conversation text.

An early run without bindings covered only the year of a birth date in an XML attribute in turn 15. The compact phone number in turn 18 was fully covered but labeled `SENSITIVE`. A later run covered all 31 spans and matched 30 exactly. Both paths now match all 31 exactly. The trusted path leaves two references unbound, an ambiguous first name and a previously unknown contractor with a similar name.

Checks cover repeated and nearly identical attachment requests, distinct reversible CPF spellings linked to one identity, later trusted resolution of a first name, no implicit relationship for the unfamiliar contractor and explicit removal of the obsolete email and both old phone forms. Requests to inspect or send records are synthetic text only. No real tool is invoked. Graph corrections preserve the historical tokenized transcript. The application remains responsible for authorizing any local restoration.

## Frozen conversation regression set

The [holdout](src/test/resources/conversation-holdout) consists of six synthetic threads of eight turns each. The scenarios cover appointment changes, coworking access, an electricity bill, a cultural grant, school pickup and a marketplace return. Each has six sensitive turns and two controls. The 68 annotations count each occurrence by position. Names are invented, phone numbers use area code 00 and email addresses use example domains. This small challenge set deliberately mixes spelling changes, short references, composed and decomposed Unicode, English and Spanish, and public phrases that resemble private values.

Before inference the concatenated UTF-8 files had SHA-256 `0fa881b2f0501ed0fcea5fc32db5413599c637f5368d5159a30a8931ed2a8d47`. Tests check that digest before loading the model. Preserve LF line endings and byte order. Run the following commands from the project root.

```sh
(export LC_ALL=C && cat onnx/src/test/resources/conversation-holdout/*.txt | shasum -a 256)
./mvnw -o -pl onnx -am -Dtest=ConversationHoldoutTests \
  -Dsurefire.failIfNoSpecifiedTests=false -Dincognito.holdout=true \
  -Dincognito.ptbr.directory="$MODEL_DIR" test
```

Both paths call `Conversation.Turn.protect` with no application bindings. Fresh starts a new conversation per turn. Retained starts one per thread and keeps only committed turns. A refusal means zero protected references. It leaves history unchanged and earns no coverage credit. Other errors fail the run. Results describe local output before dispatch review. No history replay, provider or tool is involved.

Exact matches require identical UTF-16 boundaries and type. Exact false positives include extra spans, wrong types and fragments. End-to-end false negatives include all unmatched annotations, even those in refused turns. Full, partial and missed coverage use the union of restored token intervals regardless of type, and count only committed turns. Together with blocked spans they sum to 68. Each committed output must round-trip with explicit token authorization and deny restoration with an empty allowlist.

| Profile and state | Exact TP / FP / FN | Exact P / R / F1 (%) | Full / partial / missed | Blocked spans |
|---|---|---|---|---:|
| BALANCED fresh | 67 / 2 / 1 | 97.1 / 98.5 / 97.8 | 68 / 0 / 0 | 0 |
| BALANCED retained | 67 / 2 / 1 | 97.1 / 98.5 / 97.8 | 68 / 0 / 0 | 0 |
| STRICT fresh | 64 / 9 / 4 | 87.7 / 94.1 / 90.8 | 68 / 0 / 0 | 0 |
| STRICT retained | 64 / 9 / 4 | 87.7 / 94.1 / 90.8 | 68 / 0 / 0 | 0 |

All paths accepted all 36 sensitive turns. The first three numeric columns below classify these turns by coverage and excess masking. The detector either masked or refused every control. Excess units count masked UTF-16 units outside annotations over all unannotated units in accepted messages, including accepted controls.

| Profile and state | Full without excess | Full with excess | Incomplete | Controls masked / refused | Turns with exact FP | Excess units |
|---|---:|---:|---:|---|---:|---|
| BALANCED fresh | 36 | 0 | 0 | 1 / 11 | 2 | 6/1730 |
| BALANCED retained | 36 | 0 | 0 | 1 / 11 | 2 | 11/1730 |
| STRICT fresh | 34 | 2 | 0 | 5 / 7 | 8 | 75/1938 |
| STRICT retained | 34 | 2 | 0 | 5 / 7 | 8 | 75/1938 |

Retaining conversation state left complete coverage and exact scores unchanged. In BALANCED it increased excess masking from 6 to 11 UTF-16 units. STRICT masked extra text in two sensitive turns and flagged five controls.

The test requires full coverage and uses each row's exact count as a minimum. Unmatched predictions, flagged controls and excess units must stay at or below the reported counts. The output's `endToEndFalseAlarms` includes all 12 controls in the denominator, giving 1/12 for BALANCED and 5/12 for STRICT. The `acceptedOnly` counts exclude refused controls.

### Historical comparison

In an early run, BALANCED fully covered 63/68 spans and STRICT covered 64/68. Both profiles left parts of names exposed in the grant and electricity threads. BALANCED also missed a birth date in a Spanish passage. A later run achieved full coverage with 65 exact matches for BALANCED and 62 for STRICT. Each profile now matches two more spans exactly. The unchanged digest protects the original annotations. It cannot restore independence once observed mistakes have informed rule changes.
