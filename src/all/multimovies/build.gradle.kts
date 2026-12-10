version = 2

dependencies {
    implementation("com.google.android.material:material:1.12.0")
}

cloudstream {
    language = "all"
    authors = listOf("ExtremeBoy")
    status = 3 // Migrated; playback has not yet been verified on a device.
    tvTypes = listOf("Movie", "TvSeries", "Anime")
    iconUrl = "https://www.google.com/s2/favicons?domain=m1.multimovies.courses&sz=%size%"
}

dependencies { implementation(project(":lib:multimovies")) }
