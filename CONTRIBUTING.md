# Contributing to Spring Incognito

A short example of a missed email or a public reference number masked by mistake can be enough to start a fix. You can also improve a guide, add a regression test or pick a problem from the [backlog](BACKLOG.md). For a new integration, describe the use case and what the provider would receive.

## Report a problem

Use the [synthetic reproduction template](.github/ISSUE_TEMPLATE/synthetic-reproduction.md). Invent the example from scratch, even in a private issue. Leave out real prompts, transcripts, token mappings, production logs, credentials and model files.

For detection, show the smallest input that triggers the problem, the expected match and what actually happened. This pair of examples shows what `Detector.baseline()` should match.

| Synthetic input | Expected result |
| --- | --- |
| `Email demo@example.org.` | One `EMAIL` match at `[6, 22)`. The period stays visible. |
| `Email the team.` | No matches. |

Offsets use Java `String` indices in UTF-16, including the start and excluding the end. For a conversation, include only the turns needed to reproduce the problem and say which references should stay distinct. For a rejected request, say whether the model received a call.

## Run a focused test

Use JDK 21 or 25 and a Unix shell at the repository root. The wrapper needs `curl`, `unzip` and either `sha256sum` or `shasum`. The first build downloads Maven and dependencies.

```sh
./mvnw -pl core -Dtest=DetectionProfileTests test
```

Pick the smallest test that can observe your change. Use JUnit Jupiter and AssertJ for regressions.

| Change | Where to start | What to check |
| --- | --- | --- |
| Rule or custom detector | [DetectionProfileTests](core/src/test/java/incognito/DetectionProfileTests.java) | Assert the full span and type. Include nearby text that should stay visible. |
| Spring AI call or stream | [AdvisorPayloadTests](spring-ai/src/test/java/incognito/springai/AdvisorPayloadTests.java) | Inspect the local provider request. A refusal before dispatch must make zero calls. |
| Boot configuration | [IncognitoAdvisorAutoConfigurationTests](starter/src/test/java/incognito/boot/IncognitoAdvisorAutoConfigurationTests.java) | Exercise the default, opt-in and application-supplied bean paths. |
| Local inference | [ONNX guide](ONNX.md) and [evaluation](onnx/CHALLENGE.md) | Add new synthetic cases separately. Keep the frozen evaluation sets unchanged. |

## Check the packaged library

The [CI workflow](.github/workflows/verify.yml) builds the modules, tests the Java and Boot consumers against the resulting JARs, then verifies the reference HTTP service. These tests need permission to open local sockets. They run without provider keys or model weights.

```sh
./mvnw clean verify
sh examples/verify.sh
sh examples/verify.sh reference
```

Model-dependent tests are skipped without the corresponding local files. If you change inference, follow the [model setup and test instructions](ONNX.md) and report which models you tested.

## Open a pull request

Explain the behavior before and after the change. Link the regression test or show how to repeat your check. Mention any commands you skipped and update the relevant guide if an API or default changed.
