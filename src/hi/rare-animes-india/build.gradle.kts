version = 2

dependencies {
    implementation("com.google.android.material:material:1.12.0")
}

cloudstream {
    language = "hi"
    authors = listOf("ExtremeBoy")
    status = 3 // Migrated; playback has not yet been verified on a device.
    tvTypes = listOf("Anime", "Cartoon", "TvSeries", "Movie")
    iconUrl = "https://www.google.com/s2/favicons?domain=rareanimesindia.in&sz=%size%"
}

dependencies { implementation(project(":lib:rareanimesindia")) }
