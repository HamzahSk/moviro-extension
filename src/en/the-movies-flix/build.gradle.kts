version = 2

cloudstream {
    language = "en"
    authors = listOf("ExtremeBoy")
    status = 3 // Migrated; playback has not yet been verified on a device.
    tvTypes = listOf(
        "Movie",
        "TvSeries"
    )
    iconUrl = "https://www.google.com/s2/favicons?domain=fastdl.zip&sz=%size%"
}

dependencies { implementation(project(":lib:themoviesflix")) }
