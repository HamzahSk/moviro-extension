// Shared CloudStream library; configured by the root build.

dependencies {
    api(project(":lib:core"))
    implementation(project(":lib:cryptoaes"))
    implementation(project(":lib:unpacker"))
}
