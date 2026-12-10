version = 2

cloudstream {
    language = "en"
    authors = listOf("ExtremeBoy")
    status = 3 // Migrated; playback has not yet been verified on a device.
    tvTypes = listOf("Movie", "TvSeries", "Anime")
    iconUrl = "https://www.google.com/s2/favicons?domain=7movies.ws&sz=%size%"
}

dependencies { implementation(project(":lib:kdesa")) }
