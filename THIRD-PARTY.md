# Third-party provenance and release checks

Incognito JVM is an independent project licensed under [Apache-2.0](LICENSE). References to Spring and Quarkus describe compatibility. Neither project sponsors or endorses Incognito JVM. The code license grants no rights to third-party trademarks. See the [Spring trademark guidelines](https://spring.io/trademarks/).

## What the build references

This inventory covers the Maven reactor and selected example dependencies. It uses their build files, cached Maven Central POMs and JARs, and the packaged reference application. The inspected core, Spring AI adapter, starter, ONNX, model setup and demo JARs carry `META-INF/LICENSE` and contain no nested JARs, model weights or vocabulary. Core declares no third-party runtime dependency.

| Component | Use | Declared license and notice evidence |
|---|---|---|
| Spring AI 2.1.1 | Chat client, model API, chat client and tool auto-configuration, OpenAI integration | Apache-2.0 in all five dependency POMs. |
| Spring Boot 4.2.1 | Auto-configuration and test support | Apache-2.0. The `spring-boot-autoconfigure` and `spring-boot-test` JARs include `META-INF/LICENSE` and `META-INF/NOTICE`. |
| OpenAI Java Core 4.101.0 and OkHttp 4.12.0 | SDK and HTTP transport pulled in by `spring-ai-openai` | Apache-2.0 in both POMs. OkHttp also carries `okhttp3/internal/publicsuffix/NOTICE` for the Public Suffix List data under MPL-2.0. |
| Micrometer Core 1.18.1 | Optional ONNX metrics in the starter | Apache-2.0. The JAR includes `META-INF/LICENSE` and `META-INF/NOTICE`. |
| Microsoft ONNX Runtime Java 1.22.0 | Native inference via `incognito-onnx`, optional for starter consumers | [MIT](https://github.com/microsoft/onnxruntime/blob/v1.22.0/LICENSE). The runtime JAR contains native binaries and `ThirdPartyNotices.txt`. Preserve that file when repackaging. |
| Jackson Databind 3.1.9 and 2.21.9 | `tools.jackson.core` 3.1.9 for Spring AI. `com.fasterxml.jackson.core` 2.21.9 for the SDK, demo and [model installer](model-setup/pom.xml). The installer ships transitively with `incognito-onnx`. | Apache-2.0. Both JARs include `META-INF/LICENSE` and `META-INF/NOTICE`. |
| SnakeYAML 2.7 | Starter tests and standalone Boot and Gradle YAML examples | Apache-2.0 in the dependency POM. |
| Kotlin 2.4.21 | Standard library, reflection and Maven plugin in the [Kotlin consumer](examples/kotlin/pom.xml) | Apache-2.0 in the runtime POMs and the plugin's `kotlin-project` parent POM. |
| JUnit Jupiter 6.1.3 and AssertJ Core 3.27.7 | Reactor tests | EPL-2.0 and Apache-2.0 respectively. Jupiter includes `META-INF/LICENSE.md` and `META-INF/LICENSE-notice.md`. |

## Provider and packaging boundaries

The [Spring AI adapter](spring-ai/pom.xml) declares [`spring-ai-openai`](https://repo.maven.apache.org/maven2/org/springframework/ai/spring-ai-openai/2.1.1/spring-ai-openai-2.1.1.pom) as optional. The [demo](demo/pom.xml) depends on it explicitly. The adapter, starter and demo import [Boot's dependency management](https://repo.maven.apache.org/maven2/org/springframework/boot/spring-boot-dependencies/4.2.1/spring-boot-dependencies-4.2.1.pom), which selects the Jackson 3.1.9 and 2.21.9 BOMs plus `kotlin-stdlib` and `kotlin-reflect` 2.4.21. Check the consuming application's resolved graph before redistribution.

The [loopback demo](demo/src/main/java/incognito/demo/LoopbackProvider.java) supplies dedicated synchronous and asynchronous SDK clients with retries set to zero. When integrating a provider, audit transport headers, interceptors, logging and retries on the SDK clients. The advisor checks exposed model options and cannot inspect private client configuration.

The [reference application](examples/reference/pom.xml) uses the Boot 4.2.1 parent, Web MVC, Actuator and the Boot packaging plugin. Its executable JAR includes the Incognito modules, the model installer, ONNX Runtime, Spring Framework 7.1.1, Micrometer Core and its Prometheus registry 1.18.1, `tools.jackson.core` Databind 3.1.9 and Tomcat 11.0.30. It uses a local model stub. Model weights, the OpenAI integration and the SDK are absent. The Jackson 3 Databind, Prometheus registry and embedded Tomcat Core JARs each include `META-INF/LICENSE` and `META-INF/NOTICE`.

## Separately provisioned PT-BR assets

[The Java installer](model-setup/src/main/java/incognito/setup/ModelSetup.java) downloads the INT8 ONNX weights and tokenizer.json from [brennocm/PII-BR at the pinned revision](https://huggingface.co/brennocm/PII-BR/tree/42f9202e1431c0daf8f1a8e7ab98db9097a3c280). It verifies SHA-256 digests and derives vocab.txt in token-ID order. Neither file is bundled with this source project or its library JARs.

The model card declares MIT and names [BERTimbau Base](https://huggingface.co/neuralmind/bert-base-portuguese-cased), also marked MIT. The [upstream project](https://github.com/brennocm/PII-BR) distinguishes its MIT model, Apache-2.0 code and CC-BY-4.0 training dataset. The installer does not fetch that training dataset or Python package. The local evaluation fixtures are independently written synthetic examples.

## Separately provisioned English assets

The [pinned DistilBERT v5 model card](https://huggingface.co/ChadTollison/pii-distilbert-v5/blob/65dff25ab51fd09349796ef93223d0f88e9a8951/README.md) declares Apache-2.0. The installer downloads only `onnx/model_quantized.onnx` and `vocab.txt` and checks both digests. It does not install an upstream Python package. The model card describes its base checkpoint and training sources, including Ai4Privacy and NVIDIA datasets under CC BY 4.0, Gretel under Apache-2.0 and generated sentences. No training datasets are included. Check the separate rights, attribution and notice obligations for the actual deployment or redistribution method.

## Separately provisioned Spanish name recognition

The optional `ner-es` download uses the [pinned ONNX Community export](https://huggingface.co/onnx-community/bert-base-multilingual-cased-ner-hrl-ONNX/tree/cfe67b1c1c4c91c1b26ac192955fc0971e62d8c8) of [Davlan multilingual NER](https://huggingface.co/Davlan/bert-base-multilingual-cased-ner-hrl). The export's model card lists AFL-3.0. Review the upstream terms and training sources for your deployment. The installer verifies the quantized ONNX file and vocabulary. Neither is bundled.

## Maven Central distribution

The [release bundle](RELEASE.md) contains two parent POMs and eight library modules with their sources and Javadoc. It excludes the demo, independent examples, trained weights and vocabularies. ONNX Runtime and framework dependencies are resolved separately by the consuming build. Applications that assemble a fat JAR or container need their own inventory.

## Open release checks

- Keep model caches out of source archives and release images by default. The pinned PII-BR tree has no standalone LICENSE file. Before redistributing weights or the derived vocabulary, confirm the applicable copyright and permission texts, including tokenizer provenance, with upstream and include them. The installer currently verifies bytes only.
- For each actual release format, inventory the resolved transitive graph and native components, including demo dependencies if distributed. Inspect the final archive or container for embedded assets and preserve applicable license, attribution and notice files. The inspected Spring AI and OpenAI SDK JARs omit standalone license files. Check their upstream texts when assembling a distribution. This selected inventory does not establish clearance for the full graph.
