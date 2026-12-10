// Common runtime for the shared CloudStream extractors.
dependencies {
    api("com.fasterxml.jackson.module:jackson-module-kotlin:2.15.3")
}

dependencies { testImplementation("junit:junit:4.13.2") }
// CloudStream supplies this at runtime; its API JAR needs it in JVM callback tests.
dependencies { testRuntimeOnly("org.jetbrains.kotlinx:kotlinx-serialization-json:1.8.1") }
dependencies { testRuntimeOnly("dev.whyoleg.cryptography:cryptography-provider-jdk:0.6.0") }
