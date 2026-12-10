version = 2

dependencies {
    implementation("com.google.android.material:material:1.12.0")
}

cloudstream {
    language = "en"
    authors = listOf("ExtremeBoy")
    status = 3 // Migrated; playback has not yet been verified on a device.
    tvTypes = listOf("Movie", "TvSeries", "Anime", "AnimeMovie", "Cartoon")
    iconUrl = "https://www.google.com/s2/favicons?domain=nepu.io&sz=%size%"
}

dependencies { implementation(project(":lib:nepu")) }
