// Shared CloudStream library; configured by the root build.

dependencies {
    api(project(":lib:core"))
    implementation("com.github.komikku-app.nanohttpd:nanohttpd:4ccb73a3c3334fbbca8a5ffac557aec609f87387")
}
