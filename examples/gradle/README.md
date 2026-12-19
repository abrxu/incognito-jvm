# Use the Spring Boot starter from Gradle

This standalone project uses Gradle Kotlin DSL and Java 21. The [build](build.gradle.kts) consumes the packaged starter and its transitive dependencies. The [test](src/test/java/example/ReceiptClientTest.java) starts Spring Boot with a local recording model. It needs no credentials, Python or model weights.

## Run from this checkout

Use JDK 21 and Gradle 9.3.0. From the repository root, run

```sh
./mvnw -B -ntp -pl starter -am clean package
sh examples/verify.sh
gradle --no-daemon -p examples/gradle clean test
```

Maven builds the library. The script runs the [Maven consumers](../README.md) and stages the snapshot JARs and POMs in `examples/target/repository`. Gradle [resolves `dev.incognito` exclusively from that directory](https://docs.gradle.org/current/userguide/filtering_repository_content.html) and downloads third-party dependencies from Maven Central. Repeat both staging steps after modifying the library. With cached Gradle dependencies and the staged files, rerun the last step with `--offline`.

## Add to an existing application

If you installed the snapshots with `./mvnw install`, use `mavenLocal()` in place of the example's `maven { url = uri("../target/repository") }`. Keep the group filter. In the application's `build.gradle.kts`, add

```kotlin
dependencies {
    implementation("dev.incognito:incognito-spring-boot-starter:0.1.0-SNAPSHOT")
}
```

Enable the advisor in [application.yml](src/test/resources/application.yml), supply a local `DispatchReview` and use the Boot-managed `ChatClient.Builder`. The [migration guide](../boot/README.md) covers clients that bypass the advisor.

The default example uses rules only. [Select a model at build time](../../ONNX.md#provision-once) to test the same guard with local inference. The review allows one receipt template. The model gets a single message containing an email token for `desk1234@example.org`. Adding unexpected text triggers `REVIEW_DENIED` before the model receives a call. Adjust the review and the [detector profile](../../STARTER.md) for your own message formats.

## Check the resolved Boot version

The standalone Gradle build selects `spring-boot-autoconfigure` 3.5.15 through Spring AI 1.1.8. The Maven consumer selects 3.5.14 from the starter. Both passed the advisor checks. If your application manages dependency versions, inspect its own runtime classpath. For this sample, use

```sh
gradle -p examples/gradle dependencyInsight --configuration testRuntimeClasspath --dependency spring-boot-autoconfigure
```
