version = 4

cloudstream {
    language = "en"
    authors = listOf("RockyRec")
    status = 3 // Migrated; playback has not yet been verified on a device.
    tvTypes = listOf(
        "Anime",
        "AnimeMovie",
        "OVA"
    )
    iconUrl = "https://www.google.com/s2/favicons?domain=play.echovideo.ru&sz=%size%"
}

dependencies { implementation(project(":lib:aniwaves")) }
