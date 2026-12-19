# Incognito JVM roadmap

## Detection in Brazilian Portuguese and English

- **[Collect an independent OCR sample](https://github.com/abrxu/incognito-jvm/issues/1).** Ask new authors to invent forms with scan errors and realistic lookalikes in each language. Have a second reviewer check the labels before the first run. Keep the [previous intake](onnx/evaluation/intake/README.md) frozen for regression tests.
- **[Measure false positives when languages mix](https://github.com/abrxu/incognito-jvm/issues/2).** Run the same messages through both local models and the rules alone. Check whether public references stay visible while nearby personal details remain covered. Report [exact matches, exposed text and excess masking](onnx/LOCAL-EVALUATION.md) separately for each language and model.

## Guarded calls and streams

- **[Test the 510 WordPiece limit at dispatch](https://github.com/abrxu/incognito-jvm/issues/3).** The [bundled ONNX detectors](ONNX.md#model-and-rule-boundaries) reject longer inputs without splitting them. Verify that a 511-piece turn never reaches the chat model or enters history and that a reviewed 510-piece retry can succeed.
- **[Measure HTTP 503s under sustained CPU pressure](https://github.com/abrxu/incognito-jvm/issues/4).** Repeat the [longer-message comparison](PERFORMANCE.md#choosing-onnx-concurrency-for-longer-messages) without draining the queues between measurement windows. Count full queues and admission timeouts separately, then check recovery on both HTTP and SSE.

## First contributions without model files

- **[Count incomplete messages with hits](https://github.com/abrxu/incognito-jvm/issues/5).** Extend [LocalEvaluation](onnx/src/test/java/incognito/onnx/LocalEvaluation.java) to count messages where the detector found something but left part of a labeled value exposed.
- **[Combine two language rules in one message](https://github.com/abrxu/incognito-jvm/issues/6).** Extend the [plain Java example](examples/plain/LANGUAGES.md) with Spanish and German policy numbers side by side. Check that an unrelated product code stays visible and that restoration requires permission for both values.

Use invented examples only. See [Contributing](CONTRIBUTING.md) for test commands and [Security](SECURITY.md) for private reporting.
