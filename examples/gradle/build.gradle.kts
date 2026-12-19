plugins {
    java
}

java {
    toolchain.languageVersion = JavaLanguageVersion.of(21)
}

repositories {
    exclusiveContent {
        forRepository {
            maven { url = uri("../target/repository") }
        }
        filter { includeGroup("dev.incognito") }
    }
    mavenCentral()
}

dependencies {
    implementation(platform("org.springframework.boot:spring-boot-dependencies:4.2.1"))
    implementation("dev.incognito:incognito-spring-boot-starter:0.1.0-SNAPSHOT")
    runtimeOnly("org.yaml:snakeyaml")
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test {
    useJUnitPlatform()
}

val selectedModel = providers.gradleProperty("incognito.model")
if (selectedModel.isPresent) {
    val modelSetup by configurations.creating
    dependencies {
        modelSetup("dev.incognito:incognito-model-setup:0.1.0-SNAPSHOT")
        runtimeOnly("dev.incognito:incognito-onnx:0.1.0-SNAPSHOT")
    }
    val modelDirectory = providers.gradleProperty("incognito.modelDirectory")
        .orElse(selectedModel.map { "models/$it" })
    val directory = file(modelDirectory.get()).absolutePath
    val offline = gradle.startParameter.isOffline
    val provisionModel by tasks.registering(JavaExec::class) {
        classpath = modelSetup
        mainClass.set("incognito.setup.ModelSetup")
        args(directory, selectedModel.get(), "--offline=$offline")
    }
    tasks.processResources {
        dependsOn(provisionModel)
    }
    tasks.test {
        systemProperty("spring.incognito.profile", "balanced")
        systemProperty("spring.incognito.onnx.enabled", "true")
        systemProperty("spring.incognito.onnx.model", selectedModel.get())
        systemProperty("spring.incognito.onnx.directory", directory)
    }
}
