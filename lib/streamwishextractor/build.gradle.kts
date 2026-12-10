// Shared CloudStream library; configured by the root build.

dependencies {
    api(project(":lib:core"))
    implementation(project(":lib:playlistutils"))
    implementation(project(":lib:synchrony"))
    implementation(project(":lib:unpacker"))
}
