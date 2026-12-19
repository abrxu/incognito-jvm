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
        filter { includeGroup("io.github.abrxu") }
    }
    mavenCentral()
}

dependencies {
    implementation(platform("org.springframework.boot:spring-boot-dependencies:4.2.1"))
    implementation("io.github.abrxu:incognito-spring-boot-starter:0.1.0")
    runtimeOnly("org.yaml:snakeyaml")
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test {
    useJUnitPlatform()
}

val selectedModel = providers.gradleProperty("incognito.setup.model")
if (selectedModel.isPresent) {
    val modelSetup by configurations.creating
    dependencies {
        modelSetup("io.github.abrxu:incognito-model-setup:0.1.0")
        runtimeOnly("io.github.abrxu:incognito-onnx:0.1.0")
    }
    val modelDirectory = providers.gradleProperty("incognito.setup.directory")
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
        systemProperty("incognito.profile", "balanced")
        systemProperty("incognito.onnx.enabled", "true")
        systemProperty("incognito.onnx.model", selectedModel.get())
        systemProperty("incognito.onnx.directory", directory)
    }
}
