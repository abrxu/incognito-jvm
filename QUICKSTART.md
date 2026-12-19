# Spring Boot quickstart

Turn `Send to demo@example.org.` into `Send to <EMAIL:…>.` inside your JVM with `incognito-spring-boot-starter`. The example shortens the token ID. You can run it without an AI model or credentials.

For Quarkus, see the [CDI extension guide](QUARKUS.md) and run `sh examples/verify-quarkus.sh` to test the extension in a standalone application.

## Run the example

Use JDK 21 or 25 and a Unix shell with `curl`, `unzip` and either `sha256sum` or `shasum`. From the repository root, run the following commands. The first run downloads Maven and dependencies.

```sh
./mvnw -pl starter -am clean package
sh examples/verify.sh local
```

Look for `BUILD SUCCESS` after each command. The [tests](examples/local/src/test/java/example/LocalProtectionTest.java) start Spring Boot without Spring AI and check that the starter replaces an email address, an employee badge ID and a lot code. The script uses an isolated Maven repository at `examples/target/repository`.

## Add the starter to your application

Version `0.1.0` is not yet on Maven Central. Run `./mvnw -pl starter -am install` from the library root to install the artifacts locally. Add this dependency to your application's `pom.xml`.

```xml
<dependency>
    <groupId>io.github.abrxu</groupId>
    <artifactId>incognito-spring-boot-starter</artifactId>
    <version>0.1.0</version>
</dependency>
```

To omit Spring AI, copy the exclusions from the [local example](examples/local/pom.xml).

Enable the `Pseudonymizer` bean in `src/main/resources/application.properties`.

```properties
incognito.pseudonymization.enabled=true
incognito.profile=performance
```

If you use [YAML](STARTER.md#local-pseudonymization), put `incognito:` at the root. If you're upgrading from an older snapshot, [update the configuration prefix](STARTER.md#configuration-prefix) in all active profiles and environment variables. Legacy keys prevent startup.

## Protect a message

Create `LocalPreview.java` in the same package as your `@SpringBootApplication` class. Add this code after the package declaration. Spring injects the pseudonymizer through the constructor.

```java
import incognito.Scope;
import incognito.boot.Pseudonymizer;
import org.springframework.stereotype.Service;

@Service
public class LocalPreview {
    private final Pseudonymizer pseudonymizer;

    public LocalPreview(Pseudonymizer pseudonymizer) {
        this.pseudonymizer = pseudonymizer;
    }

    public String prepare(String message) {
        try (var scope = new Scope()) {
            return pseudonymizer.protect(scope, message).text();
        }
    }
}
```

Use one `Scope` per request. The `try` block closes the scope and discards the token mappings when the method returns. If you need to restore values, restore only authorized ones while the scope is open.

## Check the result

With `spring-boot-starter-test` on the test classpath, create `LocalPreviewTest.java` under `src/test/java` in the same package. The test checks the token format because each call generates a fresh ID.

```java
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest
class LocalPreviewTest {
    @Autowired LocalPreview preview;

    @Test
    void replacesEmail() {
        String text = preview.prepare("Send to demo@example.org.");
        assertTrue(text.matches("Send to <EMAIL:[0-9a-f]{32}>[.]"));
    }
}
```

Run `./mvnw -Dtest=LocalPreviewTest test` from your application root.

**Review the entire result before sharing it.** The `performance` profile uses rules and can leave names visible. If no rule matches, the original input passes through unchanged. Pseudonymization does not guarantee anonymity. Keep inputs, outputs and tokens out of logs.

## Add a local model (optional)

Review the [model terms](THIRD-PARTY.md) and add `io.github.abrxu:incognito-onnx:0.1.0` to your application. The starter does not detect the input language. For English, replace the earlier properties with these and rerun `LocalPreviewTest`.

```properties
incognito.pseudonymization.enabled=true
incognito.profile=balanced
incognito.onnx.enabled=true
incognito.onnx.model=pii-distilbert-en
incognito.onnx.download-mode=auto
```

For Brazilian Portuguese, set `incognito.onnx.model=pii-br` and replace the body of `replacesEmail` with this example.

```java
String text = preview.prepare("Envie para demo@example.org.");
assertTrue(text.matches("Envie para <EMAIL:[0-9a-f]{32}>[.]"));
```

In a standalone Spring Boot test, each model replaced only the email address in its own language. On the Portuguese sentence, the English model also labeled the verb `Envie` as `PERSON`. If you [enable both models](STARTER.md#both-local-models), both inspect every message.

The `auto` setting downloads the selected model if it's missing. For offline startup, [provision the model](ONNX.md#provision-once) in advance and remove the `download-mode` line to restore the `offline` default. If the application runs as a different user, mount the model directory with read access and set `incognito.onnx.directory` to its exact path.

[Evaluate representative messages in each language](onnx/LOCAL-EVALUATION.md). Coverage measures whether the detector hid the entire labeled value. An exact match also requires the correct type and boundaries. Check both missed values and words the model hid by mistake.

To use your own model, register a [`ModelProvider`](STARTER.md#select-a-named-model) and replace the ONNX settings with `incognito.model.provider` and `incognito.model.name`. The [Quarkus example](QUARKUS.md#select-a-named-model) uses the same interface with the `quarkus.incognito` prefix.

[Custom rules](STARTER.md#configure-rules) · [`@ProtectedPrompt` and `@Sensitive`](USAGE.md#structured-spring-ai-calls) · [Spring AI message review](ADVISOR.md) · [Kotlin](examples/kotlin/README.md)
