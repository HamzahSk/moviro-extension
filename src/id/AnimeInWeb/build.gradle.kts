version = 4

cloudstream {
    language = "id"
    authors = listOf("RockyRec")
    status = 3 // Migrated; playback has not yet been verified on a device.
    tvTypes = listOf(
        "Anime",
        "AnimeMovie",
        "OVA",
        "TvSeries"
    )
    iconUrl = "https://www.google.com/s2/favicons?domain=animeinweb.com&sz=%size%"
}

dependencies { implementation(project(":lib:animeinweb")) }
