version = 2

cloudstream {
    language = "all"
    authors = listOf("ExtremeBoy")
    status = 3 // Migrated; playback has not yet been verified on a device.
    tvTypes = listOf(
        "Movie",
        "TvSeries"
    )
    iconUrl = "https://www.google.com/s2/favicons?domain=play4u.org&sz=%size%"
}

dependencies { implementation(project(":lib:play4u")) }
