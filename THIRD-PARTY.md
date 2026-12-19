# Third-party provenance and release checks

Spring Incognito is an independent project. Its own code uses [Apache-2.0](LICENSE). No Spring sponsorship or naming approval is claimed. Check the proposed public name and branding against the [Spring trademark guidelines](https://spring.io/trademarks/) before publishing. Software licensing and trademark permissions are separate.

## What the build references

The following inventory uses the reactor and example POMs and the corresponding cached Maven Central POMs and JARs. The inspected core, Spring AI, starter and ONNX JARs carry the project license in META-INF and contain no nested JARs, model weights or vocabulary. Core declares no third-party runtime dependency.

| Component | Use | Declared license and notice evidence |
|---|---|---|
| Spring AI 1.1.8 | Chat client, model API and chat client auto-configuration. OpenAI is optional in the adapter and explicit in the demo. | Apache-2.0 in the four dependency POMs. |
| Spring Boot 3.5.14 | Auto-configuration and test support | Apache-2.0. Both JARs include META-INF/LICENSE.txt and META-INF/NOTICE.txt. |
| Micrometer Core 1.15.12 | Optional ONNX metrics in the starter | Apache-2.0 in the cached dependency POM. |
| Microsoft ONNX Runtime Java 1.22.0 | Native inference via incognito-onnx, optional for starter consumers | [MIT](https://github.com/microsoft/onnxruntime/blob/v1.22.0/LICENSE). The runtime JAR contains native binaries and ThirdPartyNotices.txt. Preserve that file when repackaging. |
| Jackson Databind 2.21.4 | Demo and isolated model setup dependency | Apache-2.0 in META-INF/LICENSE. The JAR also contains META-INF/NOTICE. |
| JUnit Jupiter 5.13.4 and AssertJ Core 3.27.7 | Tests only | EPL-2.0 and Apache-2.0 respectively, per published POMs. |

The separate [reference application](examples/reference/pom.xml) uses the Spring Boot 3.5.14 parent, Web, Actuator, test starter and packaging plugin. Its executable JAR includes nested dependencies, including Micrometer Core and its Prometheus registry at 1.15.11, Jackson Databind 2.21.2 and Tomcat 10.1.54 as managed by Boot. These application dependencies stay outside the library modules. The source archive excludes the executable JAR.

## Separately provisioned PT-BR assets

[The Java installer](model-setup/src/main/java/incognito/setup/ModelSetup.java) downloads the INT8 ONNX weights and tokenizer.json from [brennocm/PII-BR at the pinned revision](https://huggingface.co/brennocm/PII-BR/tree/42f9202e1431c0daf8f1a8e7ab98db9097a3c280). It verifies SHA-256 digests and derives vocab.txt in token-ID order. Neither file is bundled with this source project or its library JARs.

The model card declares MIT and names [BERTimbau Base](https://huggingface.co/neuralmind/bert-base-portuguese-cased), also marked MIT. The [upstream project](https://github.com/brennocm/PII-BR) distinguishes its MIT model, Apache-2.0 code and CC-BY-4.0 training dataset. The installer does not fetch that training dataset or Python package. The local evaluation fixtures are independently written synthetic examples.

## Separately provisioned English assets

The [pinned DistilBERT v5 model card](https://huggingface.co/ChadTollison/pii-distilbert-v5/blob/65dff25ab51fd09349796ef93223d0f88e9a8951/README.md) declares Apache-2.0. The installer downloads only `onnx/model_quantized.onnx` and `vocab.txt` and checks both digests. It does not install an upstream Python package. The model card describes its base checkpoint and training sources, including Ai4Privacy and NVIDIA datasets under CC BY 4.0, Gretel under Apache-2.0 and generated sentences. No training datasets are included. Check the separate rights, attribution and notice obligations for the actual deployment or redistribution method.

## Open release checks

- Keep model caches out of source archives and release images by default. The pinned PII-BR tree has no standalone LICENSE file. Before redistributing weights or the derived vocabulary, confirm the applicable copyright and permission texts, including tokenizer provenance, with upstream and include them. The installer currently verifies bytes only.
- For each actual release format, inventory the resolved transitive graph and native components, including demo dependencies if distributed. Inspect the final archive or container for embedded assets and preserve applicable license, attribution and notice files. This direct dependency inventory does not establish clearance for the full graph.
