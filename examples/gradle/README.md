# Use the Spring Boot starter from Gradle

This standalone project uses Gradle Kotlin DSL to build a Java 21 consumer. The [build](build.gradle.kts) consumes the packaged starter for Spring Boot 4.2.1 and Spring AI 2.1.1. The [test](src/test/java/example/ReceiptClientTest.java) starts Boot with a local recording model. It needs no provider SDK, credentials, Python or model weights. For Kotlin application code, see the [Kotlin consumer](../kotlin/README.md).

## Run from this checkout

Use JDK 21 and Gradle 9.3.0. From the repository root, run

```sh
./mvnw -B -ntp -pl starter -am -Dmaven.test.skip=true clean package
sh examples/verify.sh stage
gradle --no-daemon -p examples/gradle clean test
```

Maven packages the library without running tests. The `stage` command copies the local JARs and POMs into `examples/target/repository`. Run `sh examples/verify.sh` without arguments to test the [Maven consumers](../README.md) too. Gradle [resolves `io.github.abrxu` exclusively from that directory](https://docs.gradle.org/current/userguide/filtering_repository_content.html) and downloads third-party dependencies from Maven Central. Repeat both staging steps after modifying the library. With cached Gradle dependencies and the staged files, rerun the last step with `--offline`.

## Add to an existing application

To try the local build, run `./mvnw -pl starter -am install` from the repository root. Copy the example's `exclusiveContent` block and replace `maven { url = uri("../target/repository") }` with `mavenLocal()`. Once version `0.1.0` is available from Maven Central, you can remove that block and use `mavenCentral()` alone.

In the application's `build.gradle.kts`, add

```kotlin
dependencies {
    implementation("io.github.abrxu:incognito-spring-boot-starter:0.1.0")
}
```

Enable the advisor in [application.yml](src/test/resources/application.yml), supply a local `DispatchReview` and use the Boot-managed `ChatClient.Builder`. This standalone build includes `runtimeOnly("org.yaml:snakeyaml")` to load YAML with the version selected by the Boot platform. If your application already supplies SnakeYAML or uses `application.properties`, you can omit that extra dependency.

Spring AI 2 lets an advisor own the tool-call loop. Incognito takes that role for the guarded builder. Keep additional advisors and automatic tool callbacks off this client. The [migration guide](../boot/README.md) covers clients that bypass the guard.

The default example uses rules only. [Select a model at build time](../../ONNX.md#provision-during-a-build) to test the same guard with local inference. The review allows one receipt template. The model gets a single message containing an email token for `desk1234@example.org`. Adding unexpected text triggers `REVIEW_DENIED` before the model receives a call. Adjust the review and the [detector profile](../../STARTER.md) for your own message formats.

## Check the resolved versions

The starter targets `spring-boot-autoconfigure` 4.2.1 and `spring-ai-client-chat` 2.1.1. A platform or a dependency constraint in a consuming application can change the selected versions. Inspect the test runtime classpath from the repository root.

```sh
gradle -p examples/gradle dependencyInsight --configuration testRuntimeClasspath --dependency spring-boot-autoconfigure
gradle -p examples/gradle dependencyInsight --configuration testRuntimeClasspath --dependency spring-ai-client-chat
```
