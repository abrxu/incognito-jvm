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
    implementation("dev.incognito:incognito-spring-boot-starter:0.1.0-SNAPSHOT")
    testImplementation("org.junit.jupiter:junit-jupiter:5.13.4")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test {
    useJUnitPlatform()
}
