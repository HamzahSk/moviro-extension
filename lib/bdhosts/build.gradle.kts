dependencies {
    implementation(project(":lib:doodextractor"))
    implementation(project(":lib:streamtapeextractor"))
    implementation(project(":lib:mixdropextractor"))
    testImplementation("junit:junit:4.13.2")
}

// CloudStream API initializes its registry/mapper in JVM fixtures; runtime is supplied by the app on Android.
dependencies {
    testRuntimeOnly("org.jetbrains.kotlinx:kotlinx-serialization-json:1.8.1")
    testRuntimeOnly("dev.whyoleg.cryptography:cryptography-provider-jdk:0.6.0")
}
