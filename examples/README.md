# Try the library from a separate Maven application

For the HTTP service with a local ONNX detector, Actuator and Prometheus, see [the Spring Boot reference application](reference/README.md).

For Spring Boot in Kotlin, see the [packaged Kotlin consumer](kotlin/README.md). It checks local pseudonymization, record annotations and the guarded client with `sh examples/verify.sh kotlin`.

For local pseudonymization without Spring AI, see the [minimal Boot consumer](local/README.md). Run `sh examples/verify.sh local` after packaging the starter.

[Quarkus on the JVM](../QUARKUS.md) has a [core-only consumer](quarkus/README.md), a [CDI extension consumer](quarkus-extension/src/main/java/example/TicketService.java) and a [local model test](quarkus-onnx/src/test/java/example/LocalModelTest.java). Use `sh examples/verify-quarkus.sh` from the repository root.

## Two Java examples without model weights

Both examples use Incognito 0.1.0 JARs built from this checkout. They run without provider credentials or model weights. Each project has its own POM and sits outside the main reactor. JUnit drives the examples and verifies what a consumer receives.

Use Java 21 on Unix. On a fresh checkout, run `./mvnw -pl starter -am clean package` from the repository root to build the JARs and cache the Maven wrapper, plugins and dependencies. Once cached, use these offline commands at the repository root. Skip packaging if the current JARs are already built.

```sh
./mvnw -o -pl starter -am package -DskipTests
sh examples/verify.sh
```

The script copies the parent POM, module POMs and JARs into `examples/target/repository`. The Maven 3.9.11 wrapper uses that directory as the writable repository and reads cached third-party dependencies from `~/.m2/repository`. The script leaves the shared cache untouched. Check for a successful build of both consumers, including the [existing application migration](boot/README.md). Run the script again after rebuilding the library.

If your dependency cache lives elsewhere, run `MAVEN_REPO_LOCAL=/absolute/path/to/repository sh examples/verify.sh`. For an application outside the checkout, copy the `io.github.abrxu` dependency from the relevant POM. Until version `0.1.0` is available from Maven Central, run `./mvnw -pl starter -am install` at the repository root to [install the library locally](../STARTER.md). JUnit is only for tests.

- [Plain Java](plain/src/test/java/example/PlainConsumerTest.java) needs only [incognito-core](plain/pom.xml). The test introduces two customers with the same name, a pending reference and a shared claim. Repeated corrections update one customer's link while the other keeps the original. Each message contains a single field, so its whole protected output is one token. The [language extension example](plain/LANGUAGES.md) adds Spanish and German insurance labels, checks token reuse across languages and composes both rules in one message.
- [Spring Boot](boot/src/test/java/example/ClinicConsumerTest.java) uses the [starter](boot/pom.xml) and [application.yml](boot/src/test/resources/application.yml). The test alternates 50 synchronous requests in Portuguese and 50 streams in English. It inspects the message received by a fake in-process model, including one previous user turn, and rejects an unexpected sentence halfway through. The rejected email never enters the committed state or the fake provider.

The default conversation limit is 32 committed turns. The examples deliberately set it to 100 with `new Conversation(100, 1024)` or `incognito.conversation.max-turns`. Replaying one message limits the provider context. Stored history still counts toward the conversation limit.

These examples use local rules. The language extension combines a custom detector with the built-in rules through the balanced profile. [Local inference](../ONNX.md) can extend detection to names and other free text. Keep [dispatch approval](../ADVISOR.md) local and specific to your templates. Obtain real ownership data from verified application state. See the [conversation guide](../CONVERSATIONS.md) before adding history or restoration.
