# Bilingual detector benchmark

The [synthetic fixtures](src/test/resources/bilingual) contain 104 independent messages with 170 annotated spans. Each language has 26 ordinary messages containing personal data, 16 with deliberate obfuscation, and ten negative controls split six and four. Obfuscations include zero-width characters, spaced digits and letters, mixed case, and spelled-out email separators. Some messages mix clear and disguised values.

These examples helped guide rule development. The scores measure regression on these examples and give no estimate of accuracy on unseen traffic. The benchmark selects the detector by language in advance. It does not test language routing or multi-turn identity resolution.

See the [bilingual challenge](CHALLENGE.md) for the newer datasets and the separate results for each split.

## Run locally

Use JDK 21 and the [local model files](../ONNX.md). Run from the repository root with the wrapper, dependencies, and models already cached.

```sh
./mvnw -o -q -pl onnx -am test \
  -Dtest=BilingualEvaluationTests -Dsurefire.failIfNoSpecifiedTests=false \
  -Dincognito.ptbr.directory="$PWD/../models/pii-br" \
  -Dincognito.en.directory="$PWD/../models/pii-en" \
  -Dincognito.bilingual.trace=true
```

The fixture and PERFORMANCE tests run without model files. An omitted model property skips the corresponding language test. With both supplied, check for four passing tests and zero skips. The trace identifies missed and partially covered labels and flagged controls by file and line without printing message content.

## Reading the results

- **Direct** uses the local ONNX detector with its built-in baseline email and CPF rules.
- **Before** records BALANCED on the same messages and detectors before the bilingual rule changes. This historical measurement is fixed. The command reruns the four current variants.
- **Performance** uses rules alone. **Balanced** combines model and rules. **Strict** adds broader matching.
- **Covered** counts spans with every UTF-16 position masked, including internal spaces and punctuation. Multiple hits may cover one span. Any uncovered position makes its message incomplete.
- **Exact** requires identical offsets and type. FP counts predictions without an exact match, including fragments, expanded spans and type disagreements. F1 uses these exact matches. Controls flagged counts negative messages with any hit.
- **Tokenized rows** counts messages with at least one substitution. For each, the test rejects restoration with an empty allowlist. All messages must round-trip exactly with their own authorized tokens. A missed value can survive unchanged and still pass restoration.

Each profile has per-file floors for fully covered and exact spans and ceilings on unmatched predictions. The rules-only test requires zero excess units and zero flagged controls. For BALANCED and STRICT, any uncovered unit fails the test. The allowed excess and control alarms come from the same fixed files. The English evasion controls account for the 13 excess UTF-16 units allowed on that split.

## Regression results and historical baselines

The table records the `f76582b` detector on Linux x86-64 with JDK 21 and the pinned models. Direct quantized inference can vary by host. All 416 round trips passed across the four variants. Each variant processed all 104 messages with a fresh scope per message. BALANCED tokenized 86 rows, including the two false alarms in the English evasion controls. The sample label and meeting room in lines 18 and 20 were already flagged by the direct English detector.

| Language and input | Detector | Covered | Exact | FP | F1 (%) | Incomplete rows | Controls flagged | Tokenized rows |
| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| PT-BR | direct | 40/53 | 35 | 47 | 51.9 | 12 | 0/6 | 26/32 |
| PT-BR | before | 42/53 | 37 | 23 | 65.5 | 11 | 0/6 | 26/32 |
| PT-BR | performance | 28/53 | 28 | 0 | 69.1 | 25 | 0/6 | 26/32 |
| PT-BR | balanced | 53/53 | 48 | 5 | 90.6 | 0 | 0/6 | 26/32 |
| PT-BR | strict | 53/53 | 48 | 5 | 90.6 | 0 | 0/6 | 26/32 |
| PT-BR evasion | direct | 8/32 | 8 | 42 | 19.5 | 16 | 0/4 | 15/20 |
| PT-BR evasion | before | 8/32 | 8 | 33 | 21.9 | 16 | 0/4 | 15/20 |
| PT-BR evasion | performance | 24/32 | 24 | 1 | 84.2 | 8 | 0/4 | 16/20 |
| PT-BR evasion | balanced | 32/32 | 25 | 7 | 78.1 | 0 | 0/4 | 16/20 |
| PT-BR evasion | strict | 32/32 | 25 | 7 | 78.1 | 0 | 0/4 | 16/20 |
| EN | direct | 44/53 | 44 | 14 | 79.3 | 9 | 0/6 | 26/32 |
| EN | before | 44/53 | 44 | 14 | 79.3 | 9 | 0/6 | 26/32 |
| EN | performance | 28/53 | 27 | 1 | 66.7 | 25 | 0/6 | 26/32 |
| EN | balanced | 53/53 | 52 | 1 | 98.1 | 0 | 0/6 | 26/32 |
| EN | strict | 53/53 | 52 | 1 | 98.1 | 0 | 0/6 | 26/32 |
| EN evasion | direct | 16/32 | 12 | 27 | 33.8 | 13 | 2/4 | 18/20 |
| EN evasion | before | 15/32 | 11 | 29 | 30.6 | 14 | 2/4 | 18/20 |
| EN evasion | performance | 24/32 | 24 | 1 | 84.2 | 8 | 0/4 | 16/20 |
| EN evasion | balanced | 32/32 | 30 | 5 | 89.6 | 0 | 2/4 | 18/20 |
| EN evasion | strict | 32/32 | 30 | 5 | 89.6 | 0 | 2/4 | 18/20 |

BALANCED and STRICT both covered all 170 annotated spans, including the 64 in the evasion files. Each matched 155 spans exactly and produced 18 unmatched predictions. Both profiles flagged two of 20 negative controls. Complete character coverage can still include an incorrect type or merged values.

### Historical comparison

Before bilingual rule development, BALANCED covered 109/170 spans. The next run reached 169/170, with 140 exact matches. That run missed the name on [Portuguese line 25](src/test/resources/bilingual/portuguese.txt#L25) while protecting the CNPJ. A later run covered all 170 spans, with 141 exact matches and 32 unmatched predictions. The table above records 14 additional exact matches on the same messages.
