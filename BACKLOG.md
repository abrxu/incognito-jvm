# Local issue drafts

## P0 · PT-BR detection and evaluation

Track full coverage, exact types, and excess masking for each [bilingual challenge batch](onnx/CHALLENGE.md). Focus on conflicting phone and document labels in PT-BR and on English false alarms for quantities and public reference codes. Keep the [PT-BR regressions](onnx/EVALUATION.md), [bilingual challenge](onnx/BILINGUAL.md) and [English threads](onnx/ENGLISH-CONVERSATIONS.md) as regression evidence. Add independently authored samples with OCR artifacts, multilingual content and unusual address formatting. Evaluate dates under unfamiliar keys and partial document spans on a new split. Separate checksum evidence from policy so malformed identifiers still receive protection. Extend [the container trials](OPERATIONS.md) to a full Spring service with mixed request lengths and production logging. Prioritize Portuguese, followed by English. Preserve frozen test sets and collect fresh blind examples for subsequent releases.

## P0 · Identity and policies

Extend the [ten bilingual conversations](onnx/TURNS.md) with repeated corrections of the same field, longer histories, aliases and conflicting claims from different sources. Test ambiguous values under more than two attribute types. Keep detection and linking thresholds independent. Add byte budgets and test repeated revocation under heavy contention. Evaluate selective redaction and user clarification in an instrumented local application. Never let a confirmed association enable disclosure.

## P0 · Spring AI release qualification

Guarded ChatClient calls and streams, a single approved tool, the starter, bounded conversation replay and inference in both languages have local tests. Verify the standalone consumer and HTTP checks on a clean CI runner. Test additional provider versions, cancellation under load, retry policies, logging, transport hooks and tool usage frames. Review the public API, name and [third-party terms](THIRD-PARTY.md) before distributing. The build runs locally and publishes no artifacts.

## P1 · Conversation continuity across replicas

Store protected history and a versioned mapping separately with access control and expiry. Test pod A issuing a token, pod B continuing from the same protected transcript without reprocessing 20 turns, concurrent writes, stale mappings and deletion. Evaluate an optional Redis adapter. No mandatory service.

## P1 · Session and tenant scopes

Define separate opt-ins, revocation and allowed correlation across conversations. A shared tenant identifier is insufficient authorization. Test two principals with the same conversation ID.

## P1 · Ambiguity suggestions

Compare local abstention with opt-in candidate suggestions. Test invented candidates, injected instructions, stale replies and wrong associations. Require trusted confirmation before an identity-dependent operation.

## P2 · Contributions

Accept synthetic regression examples only. Consider a community dataset after provenance review. Keep telemetry off. Review model licenses independently of the code license.
