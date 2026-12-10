// Shared CloudStream library; configured by the root build.

dependencies {
    api(project(":lib:core"))
    implementation(project(":lib:hlsdash"))
    implementation(project(":lib:playlistutils"))
}

dependencies { testImplementation("junit:junit:4.13.2") }
