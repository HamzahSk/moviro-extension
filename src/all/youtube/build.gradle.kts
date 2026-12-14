version = 5

cloudstream {
    description = "Global YouTube catalogue with playlists, Shorts and configurable feeds"
    authors = listOf("RockyRec")
    language = "all"

    status = 3

    tvTypes = listOf("Movie", "Live")

    iconUrl = "https://www.google.com/s2/favicons?domain=www.youtube.com&sz=%size%"
}


dependencies {
    implementation(project(":lib:youtube"))
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.preference:preference-ktx:1.2.1")
    implementation("com.google.android.material:material:1.12.0")
}
