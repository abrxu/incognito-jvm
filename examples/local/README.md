# Local Spring Boot pseudonymization

Use the [starter dependency and its two Maven exclusions](pom.xml) when a Boot application needs local rules without Spring AI. The starter supplies `incognito-core` directly. Exclude `dev.incognito:incognito-spring-ai` and `org.springframework.ai:*` on that dependency and leave the advisor disabled. Maven exclusions apply to this path only. Check for other dependencies that bring the same libraries into your application.

Keep the full [starter](../../STARTER.md) if you need `@ProtectedPrompt`, `@Sensitive` or the guarded `ChatClient.Builder`.

Enable the local bean in `application.properties`.

```properties
spring.incognito.pseudonymization.enabled=true
spring.incognito.profile=performance
```

Inject `incognito.boot.Pseudonymizer` and use a fresh `incognito.Scope` per request. The [example properties](src/test/resources/application.properties) add a badge pattern and the [application](src/test/java/example/LocalProtectionTest.java) supplies a `DetectionRule` bean for stock lots. Both are optional.

```java
try (var scope = new Scope()) {
    var candidate = service.protect(scope, "EMP-1234, demo@example.org, LOT-ABC.");
    // With both rules, the candidate is <BADGE:…>, <EMAIL:…>, <LOT:…>.
}
```

The service preserves unmatched text. Review the entire candidate before sharing it. Closing the scope discards its mappings.

## Run from the repository root

Use Java 21 or 25. The first two commands build and [stage the snapshots](../README.md). Maven may download additional Spring dependencies on the first run.

```sh
./mvnw -B -ntp -pl starter -am clean package
sh examples/verify.sh
./mvnw -B -ntp \
  "-Dmaven.repo.local=$PWD/examples/target/repository" \
  "-Dmaven.repo.local.tail=$HOME/.m2/repository" \
  -f examples/local/pom.xml clean test
```

The tests start Boot with the packaged JARs and check the three substitutions and the absence of Spring AI, the Incognito AI adapter, ONNX Runtime and Micrometer's `MeterRegistry`. Spring Context still uses Micrometer Observation and Commons. No provider credentials or model files are needed.
