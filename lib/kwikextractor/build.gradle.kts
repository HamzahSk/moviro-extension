// Shared CloudStream library; configured by the root build.

dependencies {
    implementation(project(":lib:cloudflareinterceptor"))
    api(project(":lib:core"))
    implementation(project(":lib:playlistutils"))
    implementation(project(":lib:unpacker"))
}
