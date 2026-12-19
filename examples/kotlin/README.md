# Spring Boot from Kotlin

This standalone [Maven consumer](pom.xml) compiles Kotlin 2.4.21 to JVM 21 bytecode against the packaged Spring Incognito starter for Spring Boot 4.2.1 and Spring AI 2.1.1. The tests use synthetic inputs and a recording `ChatModel` where needed. They require no provider SDK, model files or credentials.

## Local pseudonymization

For local processing, enable `spring.incognito.pseudonymization.enabled=true` and set `spring.incognito.profile=performance`. Leave the advisor disabled. Inject `incognito.boot.Pseudonymizer` and open a fresh scope per request.

```kotlin
val candidate = Scope().use { scope ->
    pseudonymizer.protect(scope, "Recibo RC-7891, lia@example.org")
}
```

The [configured receipt rule](src/test/resources/application.properties) and built-in email rule produce `Recibo <RECEIPT:…>, <EMAIL:…>`. Review the entire candidate locally. Unmatched text stays visible. [LocalReceiptTest](src/test/kotlin/example/LocalReceiptTest.kt) disables the advisor, runs without a chat model and verifies that a second scope cannot restore tokens from the first.

## Structured requests

For known fields, define a public [Kotlin JVM record](https://kotlinlang.org/docs/jvm-records.html#annotate-record-components-in-kotlin) like [Receipt](src/test/kotlin/example/Receipt.kt).

```kotlin
@JvmRecord
@ProtectedPrompt("Envie o recibo de {name} para {email}.")
data class Receipt(
    @Sensitive("PERSON") val name: String,
    @Sensitive("EMAIL") val email: String
) {
    override fun toString() = "Receipt[redacted]"
}
```

Inject `ProtectedChat` and open one scope for the request.

```kotlin
val response = Scope().use { scope -> chat.call(scope, receipt) }
```

The adapter reads Java record components. `@Sensitive` puts each classification on its component. A plain data class cannot be passed to this API. A record with any unclassified component is rejected before dispatch. Keep the record and the model reply out of logs. Closing the scope clears its local mappings. Restore only explicitly authorized tokens while it is open.

## Free text

The [properties](src/test/resources/application.properties) enable the guarded builder with the rules-only profile. [ReceiptTest](src/test/kotlin/example/ReceiptTest.kt) supplies a `DispatchReview` bean that accepts only the complete message `Send to <EMAIL:…>.` and gets `ChatClient.Builder` from Spring. An extra sentence blocks the call even when the email was detected. Adapt the review to the exact format your application permits. Direct model calls bypass this builder.

The test uses `@SpringBootApplication(proxyBeanMethods = false)` so its configuration class can stay final without the Kotlin Spring compiler plugin.

## Run from the repository root

Use JDK 21 or 25. The script [stages the snapshots](../README.md) and builds the Kotlin consumer. The first run downloads Kotlin dependencies.

```sh
./mvnw -B -ntp -pl starter -am clean package
sh examples/verify.sh kotlin
```

Use `sh examples/verify.sh kotlin -o` for a cached run. Rebuild the library after changing it.
