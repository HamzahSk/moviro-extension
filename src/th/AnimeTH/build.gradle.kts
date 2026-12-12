version = 4

cloudstream {
    language = "th"
    authors = listOf("RockyRec")
    status = 3 // Migrated; playback has not yet been verified on a device.
    tvTypes = listOf(
        "Anime",
        "AnimeMovie"
    )
    iconUrl = "https://www.google.com/s2/favicons?domain=anime-th.com&sz=%size%"
}

dependencies { implementation(project(":lib:animeth")) }
