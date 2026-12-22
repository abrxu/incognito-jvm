# Local Spring Boot pseudonymization

Use the [starter dependency and its two Maven exclusions](pom.xml) when a Boot application needs local rules without Spring AI. The starter supplies `incognito-core` directly. Exclude `io.github.abrxu:incognito-spring-ai` and `org.springframework.ai:*` on that dependency and leave the advisor disabled. Maven exclusions apply to this path only. Check for other dependencies that bring the same libraries into your application.

Keep the full [starter](../../STARTER.md) if you need `@ProtectedPrompt`, `@Sensitive` or the guarded `ChatClient.Builder`.

Enable the local bean in `application.properties`. To use YAML, include SnakeYAML on the runtime classpath. A conventional Spring Boot starter usually supplies it. This minimal example omits it.

```properties
incognito.pseudonymization.enabled=true
incognito.profile=performance
```

Inject `incognito.boot.Pseudonymizer` and use a fresh `incognito.Scope` per request. The [example properties](src/test/resources/application.properties) add a badge pattern and the [application](src/test/java/example/LocalProtectionTest.java) supplies a `DetectionRule` bean for stock lots. Both are optional.

```java
try (var scope = new Scope()) {
    var candidate = service.protect(scope, "EMP-1234, demo@example.org, LOT-ABC.");
    // With both rules, the candidate is <BADGE:…>, <EMAIL:…>, <LOT:…>.
}
```

The service preserves unmatched text. Review the entire candidate before sharing it. Closing the scope discards its mappings.

## Select a company model

The [Boot example](src/test/java/example/LocalProtectionTest.java) registers a `ModelProvider` bean named by its `name()` method. Its `pii-v2` detector uses a pattern for synthetic contractor IDs in place of a real inference engine. To select it, keep pseudonymization enabled and set these properties.

```properties
incognito.profile=balanced
incognito.model.provider=company
incognito.model.name=pii-v2
```

The provider owns any engine resources. The test also sets `incognito.spanish.enabled=true` to add the [Spanish rules](../../SPANISH.md). It verifies that the name in `Me llamo Luz.`, contractor IDs, configured badges, email addresses and stock lots are all protected in the same request.

## Run from the repository root

Use Java 21 or 25. These commands build and [stage the local JARs](../README.md) and test the consumer. Maven may download additional Spring dependencies on the first run. For later offline runs, append `-o` to the second command.

```sh
./mvnw -B -ntp -pl starter -am clean package
sh examples/verify.sh local
```

The tests start Boot with the packaged JARs and check rule and provider substitutions and the absence of Spring AI, the Incognito AI adapter, ONNX Runtime and Micrometer's `MeterRegistry`. Spring Context still uses Micrometer Observation and Commons. No provider credentials or model files are needed.
