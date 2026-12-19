# Extend detection with a local language rule

[LanguageExtensionTest](src/test/java/example/LanguageExtensionTest.java) protects an insurance policy number in Spanish and German. A Chinese label exercises the Unicode word boundary. It uses only `incognito-core`. These are synthetic forms with a known format. They do not establish general language coverage.

## Try another label

1. Add a row to the parameterized test with the field label, a synthetic sentence containing `QX-7041` and an unrelated label for the same code. For example, try Italian with `numero di polizza`, `Numero di polizza: QX-7041. Contatto` and `Lotto`.
2. Run the [consumer tests](../README.md) from the repository root. Check both the complete protected text and the exact restored text. The example also checks that allowing only the email cannot restore the policy number.
3. Adapt the pattern to the actual identifier format. Add near misses, names with diacritics, punctuation, mixed languages and cases where another detector could match the same span. Use synthetic data only.

The factory quotes the field label and captures only the value. For another format, implement [`Detector`](../../core/src/main/java/incognito/Detector.java) and return one `Hit` per sensitive span. Use offsets into the original Java string, in UTF-16 code units, with an inclusive start and an exclusive end. The emoji before the label in each fixture catches many offset mistakes. Keep the same type across languages for the same concept. The second test checks that the same policy number retains its token when a conversation switches languages.

## Choose how to run it

- **Plain Java** can select a detector per turn. For a mixed-language field, compose the two rules with `Detector.combine(spanish, german)`. Overlapping hits of different types merge to `SENSITIVE`. Use `DetectionProfile.BALANCED.detector(local)` to include the built-in rules. They include locale-specific assumptions such as Brazilian document formats, so test false positives on your own inputs.
- **Spring Boot** can supply a single local `Detector` bean to the [guarded builder](../../STARTER.md) with `balanced` or `strict`. The `performance` profile skips custom detectors. Defining a detector also makes ONNX auto-configuration back off. When combining a model with custom rules, register the model yourself and expose a primary combined detector.
- **Local model contributors** can implement the same contract around an offline engine. A new bundled model needs separate work on tokenizer compatibility, label decoding, artifact verification, licensing, evaluation and starter selection. The two built-in model names are listed in the [starter guide](../../STARTER.md).

Keep the detector local and throw on inference failure. A successful match can still leave other sensitive fields exposed. Review the entire proposed message against a trusted template before dispatch and allow restoration only for authorized tokens.
