# Contributing to Incognito JVM

A missed email, an overmasked reference or a failing consumer build makes a useful first issue. You can also [add a language rule](examples/plain/LANGUAGES.md), improve a guide or pick a problem from the [backlog](BACKLOG.md).

**Use invented examples only**, even in private issues and tests. Leave out real prompts, transcripts, production logs, credentials, token mappings and model files. Check staged changes and screenshots before sharing them. A pseudonymized transcript can still identify someone.

## Report a problem

For a suspected vulnerability, [report it privately](SECURITY.md). Keep the details out of issues and pull requests, even if the reproduction uses invented data.

Use the [synthetic reproduction template](.github/ISSUE_TEMPLATE/synthetic-reproduction.md). For detection, pair the smallest failing input with a nearby case that should stay visible. For example, these two cases specify the behavior of `Detector.baseline()`.

| Synthetic input | Expected result |
| --- | --- |
| `Email demo@example.org.` | One `EMAIL` match at `[6, 22)`. The period stays visible. |
| `Email the team.` | No matches. |

Use Java `String` indices in UTF-16, including the start and excluding the end. For a conversation, include only necessary turns and say which references must stay distinct. For a rejected request, say whether the provider received a call. Use the [evaluation template](.github/ISSUE_TEMPLATE/evaluation.md) for a disputed label, scoring error or new batch of examples.

## Run a focused test

Use a full JDK 21 or 25 and a Unix shell at the repository root. The wrapper needs `curl`, `unzip` and either `sha256sum` or `shasum`. The first build downloads Maven and dependencies. Check `javac -version` and `./mvnw -v` if compilation fails.

```sh
./mvnw -pl core -Dtest=DetectionProfileTests test
./mvnw -pl starter -am test
```

The second command also tests the starter's dependencies in this checkout. Add a JUnit Jupiter test with AssertJ under the module's `src/test/java`, following the `*Tests.java` naming convention. Run it before and after the fix. Check the class appears in the Surefire report, especially when filtering by `-Dtest`.

| Change | Test to extend | What to check |
| --- | --- | --- |
| Quarkus JVM extension | [Startup tests](quarkus/deployment/src/test/java/incognito/quarkus/deployment) and [ticket consumer](examples/quarkus-extension/src/test/java/example/TicketServiceTest.java) | Run `sh examples/verify-quarkus.sh`. With local models, append the [model directory](QUARKUS.md#verify-the-extension) to exercise both languages and Micrometer. |
| Rule or detector | [DetectionProfileTests](core/src/test/java/incognito/DetectionProfileTests.java) | Assert exact type and offsets, surrounding punctuation, a control and overlaps with existing rules. |
| Restoration or conversation | [CoreTest](core/src/test/java/incognito/CoreTest.java), [ConversationIsolationTests](core/src/test/java/incognito/ConversationIsolationTests.java) | Restore only authorized values, reject foreign tokens and discard failed turns. |
| Annotated fields or guarded calls | [ProtectedChatTests](spring-ai/src/test/java/incognito/springai/ProtectedChatTests.java), [AdvisorPayloadTests](spring-ai/src/test/java/incognito/springai/AdvisorPayloadTests.java) | Inspect what reaches the local model or HTTP stub, including streams. Expect zero calls on pre-dispatch rejection. |
| Retry, cancellation or tools | [AdvisorRetryTests](spring-ai/src/test/java/incognito/springai/AdvisorRetryTests.java), [AdvisorToolTests](spring-ai/src/test/java/incognito/springai/AdvisorToolTests.java) | Count dispatches and lookups. Check that approval cannot be reused. |
| Boot configuration | [Starter tests](starter/src/test/java/incognito/boot) | Cover defaults, opt-in, invalid properties, missing optional classes and application beans. Exercise property binding and a packaged consumer. |
| Model setup or evaluation | [ModelSetupTests](model-setup/src/test/java/incognito/setup/ModelSetupTests.java), [EvaluationTests](onnx/src/test/java/incognito/onnx/EvaluationTests.java) | Check corrupt files, fixture integrity and hand-calculated scores separately from inference. |

## Check the packaged library

The [Verify workflow](.github/workflows/verify.yml) runs these checks on JDK 21 and 25. They use local stubs and loopback sockets without provider keys or model weights.

```sh
./mvnw clean verify
sh examples/verify.sh
sh examples/verify.sh reference
sh examples/verify.sh kotlin
sh examples/verify.sh local
```

- Maven tests the reactor modules, including scoring logic and fixture checks. The default commands skip tests that require model paths, including real inference, model-backed starter streaming, the demo replay and the reference application's exact bilingual templates.
- The first script invocation stages the local JARs and POMs and tests the [plain Java and Boot consumers](examples/README.md). Rebuild and stage again after changes. The second runs the [reference service tests](examples/reference/src/test/java/example/reference), including HTTP, streams, overload recovery and metrics. The last two verify the [Kotlin JVM consumer](examples/kotlin/README.md) and the [local Boot consumer without Spring AI](examples/local/README.md).
- The JDK 21 job checks model directory selection with `python3 -m unittest examples/test_model_directories.py` using a stub Maven wrapper. It also tests the load monitors using `python3 -m unittest discover -s examples/reference -p 'test_*.py'`. This reads synthetic CSVs and starts no services.
- [Gradle](.github/workflows/gradle.yml) and [Quarkus](.github/workflows/quarkus.yml) run separately on every PR. Gradle uses `sh examples/verify.sh stage` to copy the packaged starter without repeating the Maven consumer tests. Quarkus uses `sh examples/verify-quarkus.sh --skip-upstream-tests` to test the extension and both consumers while Verify covers the upstream modules on both JDKs. The standalone Quarkus command still tests its dependencies by default.
- The [load tests](PERFORMANCE.md) and [bilingual soak](examples/reference/MIXED.md) are separate experiments. For performance changes, report the input mix, CPU and memory limits, warmup, throughput, latency percentiles and refusals before and after.

## Add or review detection evidence

1. Start with a focused test. For a new batch, record who generated the synthetic cases, how they were constructed, language, domain, expected types and number of unmarked controls. Keep PT-BR and English results separate. Include lookalikes such as an order code next to a document number.
2. Review the labels before running a detector. Check exact boundaries, omitted labels, duplicate messages and repeated templates across splits. Keep each conversation together. Give each new batch its own file and a test that loads it, checks counts and scores the intended profile. Leave frozen fixtures and their digests intact. Report suspected annotation errors by file and line.
3. [LocalEvaluation](onnx/LOCAL-EVALUATION.md) reads one independent message per line, e.g. `Envie para ⟦EMAIL:demo@example.org⟧.`. The smaller `make evaluate DATA=samples.txt` uses [square brackets](samples.txt) and scores only `Detector.baseline()`. Use [turn fixtures](onnx/TURNS.md) to test identity across messages.
4. Record the first result on an unseen batch before tuning. Once examples inform a change, describe subsequent runs as regression checks. Compare the same revisions of the data and models on both sides. Report exact type and span precision, recall and F1, fully covered labels, partial and missed labels, controls flagged and excess masking with denominators. A wrong type can still cover every character.

For model-dependent changes, review [third-party terms](THIRD-PARTY.md) and use JDK 21 or 25 with Python 3. The following command [provisions](ONNX.md#provision-during-a-build) and verifies both pinned models and runs all reactor tests including the holdout batches. It also tests the packaged reference application, requiring both a call and a stream to match the exact template for each of the [42 mixed turns](examples/reference/MIXED.md). It fails on missing required tests or skips in ONNX, starter, demo and reference.

A fresh directory gets `pii-br` and `pii-en`. If you also provision `ner-es` under the same root, the script requires the optional [Spanish inference test](SPANISH.md#recognize-spanish-names-locally). Otherwise it excludes the `spanish-model` tag and still requires zero skipped tests. To reuse the [setup tool's cache](ONNX.md#provision-once), pass `"$HOME/.cache/incognito/models"` instead. The script uses `pii-distilbert-en` there unless `pii-en` also exists. Relative paths start at the repository root. Keep the cache outside all build output directories because Maven cleans them before verification.

```sh
sh examples/verify-models.sh "$PWD/../models"
```

The manual **Verify** workflow offers the same check on JDK 21 when you select **models**. Regular pull requests do not download weights. To run only the reactor with already provisioned models use

```sh
./mvnw clean verify -Dincognito.ptbr.directory="$PWD/../models/pii-br" \
  -Dincognito.en.directory="$PWD/../models/pii-en" -Dincognito.holdout=true
```

Use `-Dincognito.breakdown=true` to inspect type and domain counts. [CorpusInventoryTests](onnx/src/test/java/incognito/onnx/CorpusInventoryTests.java) checks for normalized duplicates, and [model-free challenge tests](onnx/CHALLENGE.md#checks-without-model-files) catch regressions in the rules.

Check each module's `target/surefire-reports` for executed and skipped tests. In [ChallengeTests](onnx/CHALLENGE.md), the reserve, acceptance and audit batches run inside the language tests only when `incognito.holdout=true`. Check for those batches in the output even if the language tests report zero skips.

## Compatibility and versioning

Before the first publication, update callers, docs and tests together. After `0.1.0`, protect consumers even during 0.x. All modules share one version. Compare the full change since the latest stable version published to Maven Central. Use the highest impact across modules.

| Change | Example | Next version from 0.1.0 |
| --- | --- | --- |
| Patch | Restore documented behavior without changing the supported API | `0.1.1` |
| Minor | Add an optional detector, method or setting while keeping existing behavior | `0.2.0` |
| Major | Remove a method, rename a configuration key, raise the JDK floor or break a supported default | `1.0.0` |

For a breaking change, discuss affected applications, alternatives, deprecation and migration with maintainers before tagging. A major bump permits an intentional break after review. It never authorizes disclosure of sensitive values.

The [release check](scripts/release.py) uses japicmp on public and protected members. A patch rejects API changes. A minor rejects detected binary or source incompatibilities. Major changes are reported for review. PRs still using the previous version get the compatibility check before the release bump. A matching tag cannot republish that version.

Check behavior separately. The comparison ignores unresolved external supertypes and cannot prove compatibility of configuration binding, annotations, Kotlin call sites, bean selection, detection defaults, restoration permissions, telemetry or dispatch refusal. Run representative consumers, including previous configurations and failure cases, and document any migration.

## Open a pull request

Link any related issue and list the checks you ran or skipped. For behavior changes, describe the difference and link the regression test. Update the affected guide and any relevant consumer example when an API or default changes. Report aggregate metrics and explain trade-offs such as increased masking of public codes.

For a public API change, check both source and binary compatibility. Compile an isolated consumer against the previous JARs, run it with the new JARs and then recompile it. Keep the matching Spring dependency versions for each run. Compare constructors and method descriptors with `javap -public -s` and check record patterns and runtime annotations separately. Describe any migration steps in the [starter guide](STARTER.md#updating-a-local-build).

Maintainers can [check the Maven Central bundle](RELEASE.md) without uploading it. Ordinary contributions need no signing key or Central account.
