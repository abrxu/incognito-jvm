# Incognito for Quarkus

The experimental JVM extension provides an injectable `Pseudonymizer` backed by the same [Java detection profiles](core/src/main/java/incognito/DetectionProfile.java) as the Spring Boot starter. It targets Quarkus 3.40.2.1 and Java 21 or later. Applications call it explicitly before dispatch. There is no automatic HTTP or AI client interception.

## Install from source

Until the [first release](RELEASE.md) reaches Maven Central, run this command from the library checkout.

```sh
./mvnw -Pquarkus -pl quarkus/deployment -am clean install
```

Quarkus resolves the deployment artifact at build time. In your application's Maven project, add only the runtime dependency below. The [consumer POM](examples/quarkus-extension/pom.xml) shows the platform BOM and plugin.

```xml
<dependency>
  <groupId>io.github.abrxu</groupId>
  <artifactId>incognito-quarkus</artifactId>
  <version>0.1.0</version>
</dependency>
```

The default application runs without Spring, ONNX Runtime, a metrics registry or model files. The `incognito-micrometer` bridge ships with the extension. Its Micrometer and ONNX dependencies are optional.

## Protect a request

Inject the service once and open a fresh scope per operation. Check the entire candidate before sending it. An undetected name or a second field can remain in a partially protected message.

```java
import java.util.function.Consumer;
import incognito.Scope;
import incognito.quarkus.Pseudonymizer;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

@ApplicationScoped
public class ReminderService {
    @Inject Pseudonymizer pseudonymizer;

    public void send(String request, Consumer<String> provider) {
        try (var scope = new Scope()) {
            var candidate = pseudonymizer.protect(scope, request);
            var tokens = candidate.tokens();
            if (tokens.size() != 1 || !tokens.getFirst().startsWith("<EMAIL:")
                    || !candidate.text().equals("Send to " + tokens.getFirst() + ".")) {
                throw new IllegalArgumentException("Unexpected reminder format");
            }
            provider.accept(candidate.text());
        }
    }
}
```

The [ticket example](examples/quarkus-extension/src/main/java/example/TicketService.java) handles Portuguese, English and Spanish requests. It restores only the ticket token in an approved response. The application owns the scope and must keep it open until any authorized restoration finishes. Never share mappings across users.

## Configure detection

Put the following in `src/main/resources/application.properties`. In a properties file, escape regex backslashes twice.

```properties
quarkus.incognito.profile=performance
quarkus.incognito.rules[0].type=TICKET
quarkus.incognito.rules[0].pattern=\\bTKT-[0-9]{4}\\b
```

| Profile | Local detection |
| --- | --- |
| `performance` (default) | Built-in rules. Works without weights. Free-text names can pass through. |
| `balanced` | Built-in rules plus a named provider, application detector or local ONNX model. |
| `strict` | Balanced detection plus broader rules. Check false positives against your domain. |

Configured rules apply to every profile. Use a trusted Java regex and an uppercase token type matching `[A-Z][A-Z0-9_]{0,47}`. Invalid patterns and patterns that match empty input fail at startup. Switches accept only `true` or `false` (case-insensitive). A misspelled value on a recognized switch fails startup.

- To add a rule in code, implement [DetectionRule](quarkus/runtime/src/main/java/incognito/quarkus/DetectionRule.java) as a CDI bean. The default producer checks switch names and configured patterns before resolving rule beans, including qualified beans. CDI destroys `@Dependent` rules even if `detector()` fails at startup. Each detector must support concurrent calls. See [BadgeRule](examples/quarkus-extension/src/main/java/example/BadgeRule.java).
- To supply local inference, provide one unqualified `incognito.Detector` bean for `balanced` or `strict`. Multiple competing beans or a missing detector fail startup. The application controls its detector's lifecycle.
- To own the whole policy, provide an unqualified [Pseudonymizer](quarkus/runtime/src/main/java/incognito/quarkus/Pseudonymizer.java) bean. It replaces the default producer, including the producer's rule composition and instrumentation.

### Upgrading applications with misspelled switches

Earlier versions could start after warning about a key such as `quarkus.incognito.spanish.enable=true`, leaving Spanish rules off. The default `Pseudonymizer` now fails startup and suggests the correct key if any of these four misspellings has a nonempty value in the active configuration. Rename or remove the incorrect key before upgrading, even if the correct key is also set.

| Replace | With |
| --- | --- |
| `quarkus.incognito.spanish.enable` | `quarkus.incognito.spanish.enabled` |
| `quarkus.incognito.metrics.enable` | `quarkus.incognito.metrics.enabled` |
| `quarkus.incognito.onnx.enable` | `quarkus.incognito.onnx.enabled` |
| `quarkus.incognito.onnx.metrics-enable` | `quarkus.incognito.onnx.metrics-enabled` |

Check environment variables too. For example, rename `QUARKUS_INCOGNITO_SPANISH_ENABLE` to `QUARKUS_INCOGNITO_SPANISH_ENABLED`. An application-provided `Pseudonymizer` bypasses this key check. Quarkus can still ignore other unknown keys after a warning.

## Enable Spanish rules

The default pseudonymizer leaves [Spanish field and contact rules](SPANISH.md) off. Enable them in `application.properties` or set `QUARKUS_INCOGNITO_SPANISH_ENABLED=true` at startup.

```properties
quarkus.incognito.spanish.enabled=true
```

Test a known Spanish field with your deployed configuration.

The rules run on every input alongside the selected profile, configured patterns and CDI rules. They require no model download. The `balanced` and `strict` profiles still require their usual detector or model. An application-provided `Pseudonymizer` controls its own policy.

For example, the [ticket service](examples/quarkus-extension/src/main/java/example/TicketService.java) accepts `Envía TKT-4821 de EMP-2734 a demo@example.org, DNI: 12345678Z.` only if the output matches its full template with `TICKET`, `BADGE`, `EMAIL` and `DOCUMENT` tokens. If another detector labels just the digits of the DNI as `REFERENCE`, the merged token covers the entire value, including the final letter, as `SENSITIVE`. The service rejects that unexpected type before dispatch.

## Select a named model

Register a CDI bean implementing [`ModelProvider`](core/src/main/java/incognito/ModelProvider.java). The [example provider](examples/quarkus-extension/src/main/java/example/CompanyModels.java) accepts a single model name. Its [consumer test](examples/quarkus-extension/src/test/java/example/CompanyModelTest.java) exercises this configuration.

```properties
quarkus.incognito.profile=balanced
quarkus.incognito.model.provider=company
quarkus.incognito.model.name=pii-v2
```

The extension selects a unique provider by `name()` and calls `detector("pii-v2")` once at startup. Supply a thread-safe detector, reject unknown model names and close resources when the CDI bean shuts down. The provider receives unredacted text through its detector. Use a trusted local implementation. Combining this configuration with managed ONNX or a default `Detector` bean fails startup.

## Enable a local model

Add `io.github.abrxu:incognito-onnx` at the same version and review the [model terms](THIRD-PARTY.md). To install the recommended PT-BR model on first startup, use these properties.

```properties
quarkus.incognito.profile=balanced
quarkus.incognito.onnx.enabled=true
quarkus.incognito.onnx.download-mode=auto
```

For offline startup, omit `download-mode` and [run setup](ONNX.md#provision-once) as the application user. The extension reads the same cache, verifies the files at startup and closes the detector on shutdown. If you mount a model directory instead, specify its path.

```properties
quarkus.incognito.profile=balanced
quarkus.incognito.onnx.enabled=true
quarkus.incognito.onnx.model=pii-br
quarkus.incognito.onnx.directory=/data/models/pii-br
```

For English, set the model to `pii-distilbert-en` and omit the directory or point it at the English weights and vocabulary. Select one model per configured service. Enabling ONNX with `performance` or with an application detector fails startup.

The defaults below match the Spring starter. The timeout covers waiting for a slot. Run blocking inference on a worker thread. Handle overload locally and never retry by sending the original text. See [admission and overload](OPERATIONS.md#handle-saturation) and [the bilingual workload](PERFORMANCE.md#choosing-onnx-concurrency-for-longer-messages) before changing limits.

```properties
quarkus.incognito.onnx.intra-op-threads=2
quarkus.incognito.onnx.max-concurrent-inferences=1
quarkus.incognito.onnx.max-pending-inferences=16
quarkus.incognito.onnx.queue-timeout=1s
```

## Enable metrics

Add `io.quarkus:quarkus-micrometer` and configure the application's registry or exporter. The switches are independent and default to `false`.

```properties
quarkus.incognito.metrics.enabled=true
quarkus.incognito.onnx.metrics-enabled=true
```

The first records `incognito.detection` and `incognito.detection.spans` for the composed detector. The second records [ONNX queue and execution metrics](OPERATIONS.md#inspect-onnx-admission-and-execution) for the managed model. The application controls export. Detection continues without metrics when Micrometer or a resolvable registry is absent. The library uses bounded tags and never adds input text or returned tokens to meters.

## Verify the extension

The [verification script](examples/verify-quarkus.sh) installs the extension into an isolated Maven repository. It tests startup and CDI overrides, the [core-only consumer](examples/quarkus/README.md) and the [packaged extension consumer](examples/quarkus-extension/src/test/java/example/TicketServiceTest.java).

To include the [model and meter tests](examples/quarkus-onnx/src/test/java/example/LocalModelTest.java), pass the cache root after [installing both models](ONNX.md#provision-once). Relative paths start in your working directory. Before starting Maven, the script checks for `pii-br` and either `pii-distilbert-en` or `pii-en`. It prefers `pii-en` when both English directories exist.

```sh
sh examples/verify-quarkus.sh
sh examples/verify-quarkus.sh "$HOME/.cache/incognito/models"
```

These checks cover the JVM. GraalVM Native Image has not been qualified.
