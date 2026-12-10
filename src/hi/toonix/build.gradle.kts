version = 2

cloudstream {
    language = "hi"
    authors = listOf("ExtremeBoy")
    status = 3 // Migrated; playback has not yet been verified on a device.
    tvTypes = listOf("Cartoon", "Anime", "Movie", "TvSeries")
    iconUrl = "https://www.google.com/s2/favicons?domain=toonix.com&sz=%size%"
}

dependencies { implementation(project(":lib:toonix")) }
