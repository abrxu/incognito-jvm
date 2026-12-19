# Evidence and decisions

This comparison draws on project documentation, source code and published research. We have not benchmarked third-party implementations.

| Reference | Relevant behavior | Decision for this project |
|---|---|---|
| [Spring Prism](https://github.com/catalin87/spring-prism) | Signed reversible references, local or Redis storage | Keep scope ownership explicit. Test cross-scope rejection before adding persistence. |
| [Spring AI Privacy Guardrails](https://github.com/ultramancode/spring-ai-privacy-guardrails) | Request-scoped tokens and selective disclosure to tools | Keep link inference separate from disclosure policy. |
| [Presidio design discussion](https://github.com/data-privacy-stack/presidio/discussions/1118) | One-to-one substitutions raise mapping lifetime, concurrency and storage questions | Preserve exact text at the mention level. Equal strings alone cannot establish identity. |
| [PII Veil, Rust](https://docs.rs/pii-veil-core/latest/pii_veil_core/) | Numbered placeholders and restoration across stream chunks | Forward protected fragments. Restore only after assembling the complete response locally with an explicit allowlist. |
| [PII Vault, Rust and TypeScript](https://github.com/Jiansen/pii-vault) | Typed deterministic vault references and persistent mappings | Use random scope-local references initially. Measure token cost before shortening them. |
| [LOPSIDED](https://arxiv.org/abs/2510.27016) | Evaluates semantically consistent replacements in conversations | Compare realistic surrogates with opaque tokens on Brazilian Portuguese tasks. |
| [TrustNLP 2023](https://aclanthology.org/2023.trustnlp-1.20/) | Studies the impact of pseudonymization on downstream model quality | Measure task accuracy alongside detection recall. |

## Priorities for the next PT-BR and English evaluation

1. **Check every mention across turns.** [Pilán et al., TAB, §6.2](https://aclanthology.org/2022.cl-4.19.pdf#page=22) count an entity as protected only when all its mentions are masked. Our [turn tests](onnx/TURNS.md#coverage-of-every-explicit-name-mention) report coverage of all explicitly owned name mentions, with ambiguous mentions counted separately. For other attributes, give each identifier an annotation-only ID within its conversation. Include aliases, repeated names and corrected numbers. Report how many IDs had every mention fully covered, out of all annotated IDs, alongside span scores. If one of four mentions remains visible, coverage is 3/4 by mention and 0/1 for that identifier. Count refused positives as detection misses and track actual dispatch separately. This proposed adaptation measures masking across turns and cannot establish anonymity.
2. **Preserve independent examples.** [Presidio Research](https://github.com/data-privacy-stack/presidio-research/blob/6056700e15ec12c8b366e415bb61e958f01ed167/notebooks/3_Split_by_pattern_number.ipynb) groups generated sentences by source pattern when splitting data. A local check on [challenge-v2](onnx/src/test/resources/challenge-v2) found zero identical normalized lines between the 48 probe and 48 reserve messages in each language after replacing annotated values with their types, case-folding and collapsing whitespace. Paraphrases and translations can still share a source. Record a family ID for generated examples and keep all variants of each source and conversation in one split. Preserve the first measurement before tuning.
3. **Separate classification from masking.** Presidio's [pattern recognizers](https://github.com/data-privacy-stack/presidio/blob/b35148ccca54515060881d6cd48e95f96deff2ff/docs/analyzer/adding_recognizers.md) support context and validation such as checksums. Our [profile tests](core/src/test/java/incognito/DetectionProfileTests.java) already vary the cue around identical digits. Extend the matrix with a valid synthetic document, a one-digit transcription error, an OCR separator and a similar public reference. A failed checksum alone should never expose a labeled document. Compare full coverage, type errors, controls flagged and excess masked units per language and profile using the [challenge metrics](onnx/CHALLENGE.md).

## Pending references

Default to local processing. Preserve ambiguity when a task can proceed. When a decision depends on the identity, ask one clarifying question using permitted distinguishing details. Resolving a name and granting access to a record are separate operations.

External assistance is deferred. A same-call hint would add prompt tokens and reveal candidate relationships. A dedicated second call would also add latency and another billable request. The current adapter does neither. A future opt-in external suggestion could attach the following instruction to an already protected request. Even candidate lists disclose relationships. Only send references already authorized for that context. Example labels are abbreviated.

> M refers to A or B. Use only explicit evidence in this conversation. Return A, B or UNKNOWN. If no evidence distinguishes them, return UNKNOWN.

Treat the result as an untrusted suggestion. Validate membership and scope locally. Never let it confirm an identity, reveal a value or authorize a tool by itself. A larger model cannot recover missing evidence. No calls for external identity resolution are implemented.

## Corrections and shared values

The [local conversation evaluation](onnx/TURNS.md) tests a design choice informed by the comparison above. A lookup by literal alone collapses two people with the same name. A single owner per attribute also loses information when two people share a contact or document. A typed local token can be the target of several edges. The application identifies the edge to replace and supplies the previous token. A stale correction fails while unrelated owners and the history retain their references.

This follows the separation between reversible references and authorization discussed above. We reused the existing draft and commit lifecycle to handle cancellations. A new inference service, domain schema or graph database would add deployment work without supplying trustworthy evidence of ownership. The tests compare local versions of Spring Incognito. No third-party code or external resolver is involved.

## Evaluation plan

Compare independent typed tokens, hierarchical tokens and natural surrogates on identical synthetic dialogues. Include shared phones, homonyms, corrected statements and missing evidence. Track missed sensitive spans, wrong merges, unresolved mentions, unnecessary clarification turns, original text recovery, downstream answer correctness, added tokens, latency and memory. Evaluate ordered turns separately from single messages.
