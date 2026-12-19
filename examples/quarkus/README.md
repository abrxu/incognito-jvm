# Protect a reminder in Quarkus on the JVM

This example constructs a detector directly. For injection, configuration in `application.properties`, optional models and metrics, see the [Incognito Quarkus extension](../../QUARKUS.md).

This standalone Maven project uses [Quarkus 3.40 LTS](https://quarkus.io/releases/) with ArC for CDI. Its only Incognito dependency is `dev.incognito:incognito-core`. The [POM](pom.xml) pins the platform and adds `quarkus-junit` for tests. The plugin’s `<extensions>true</extensions>` enables the [standard Quarkus Maven lifecycle](https://quarkus.io/version/3.40/guides/maven-tooling/).

## Why the application needs no Incognito extension

[ReminderService](src/main/java/example/ReminderService.java) is an ordinary `@ApplicationScoped` bean. ArC discovers it in the application. The bean constructs the baseline Java detector once and opens a fresh `Scope` inside each synchronous call. Only the detector is shared. Closing the scope drops its local mappings, including when review or delivery fails.

The service accepts exactly `Send to <EMAIL:…>.` after substitution. For example, `Send to demo@example.org. Patient Ana.` contains a detectable email but leaves a name in the remaining text. The service rejects the entire request before invoking its callback. Adapt the review to your own approved templates. A match alone cannot establish that the remaining text is safe.

This path needs no build-time registration of Incognito classes or automatic interception. Applications must call the service explicitly. The example covers JVM execution with a local recording callback. Native images and external AI clients are outside the test.

## Run from the repository root

Use JDK 21 on Unix. The first two commands build and [stage the local snapshots](../README.md) and run the existing examples. The staging step also handles Spring artifacts, which stay outside this consumer's classpath. The last command downloads Quarkus dependencies into the isolated repository on first use.

```sh
./mvnw -B -ntp -pl starter -am clean package
sh examples/verify.sh
./mvnw -B -ntp -Dquarkus.analytics.disabled=true \
  "-Dmaven.repo.local=$PWD/examples/target/repository" \
  "-Dmaven.repo.local.tail=$HOME/.m2/repository" \
  -f examples/quarkus/pom.xml clean test
```

[ReminderServiceTest](src/test/java/example/ReminderServiceTest.java) starts the application with [`@QuarkusTest`](https://quarkus.io/version/3.40/guides/getting-started-testing/) and injects the service. Expect three passing tests covering fresh email tokens, rejected requests and the absence of Spring Context and ONNX Runtime. Add `-o` to the last command for a cached run. Rebuild and stage again after changing the core.
