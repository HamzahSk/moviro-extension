// Shared CloudStream library; configured by the root build.

dependencies {
    api(project(":lib:videonode"))
    implementation(project(":lib:p2pextractor"))
    implementation(project(":lib:multimovies"))

    testImplementation("junit:junit:4.13.2")
}
