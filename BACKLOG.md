# Incognito JVM roadmap

## Follow-up work

- **Check OCR rules on unseen forms.** The [current sample](onnx/evaluation/ocr/README.md#regression-after-adding-labeled-numeric-fields) informed the numeric rules. Freeze a new PT-BR and English sample before measuring it. Include names, addresses and public codes next to corrupted numbers. Keep the [existing inputs and digests](onnx/evaluation/ocr/PROTOCOL.md) unchanged.
- **Track exposure across turns.** The [turn tests](onnx/TURNS.md#coverage-of-every-explicit-name-mention) check every explicit name mention. Extend the [evaluation](RESEARCH.md#priorities-for-the-next-pt-br-and-english-evaluation) to repeated contact details and corrected numbers. Report how many identifiers had every mention covered.
- **Investigate variation at 8 requests per second.** The [continuous-arrival experiment](PERFORMANCE.md#continuous-arrivals-across-window-boundaries) saw 0 and 328 PT-BR timeouts with the same adjusted setting. Repeat on a dedicated host and record CPU throttling alongside admission timeouts.

## Completed work

- [Mixed-language false positives](https://github.com/abrxu/incognito-jvm/issues/2) — [results for both models and rules](onnx/evaluation/cross-language/README.md).
- [HTTP 503s under sustained CPU pressure](https://github.com/abrxu/incognito-jvm/issues/4) — [admission and recovery results](PERFORMANCE.md#continuous-arrivals-across-window-boundaries).
- [Incomplete messages with hits](https://github.com/abrxu/incognito-jvm/issues/5) — [how to interpret `incompleteWithHits`](onnx/LOCAL-EVALUATION.md#read-the-results).

Use invented examples only. See [Contributing](CONTRIBUTING.md) for test commands and [Security](SECURITY.md) for private reporting.
