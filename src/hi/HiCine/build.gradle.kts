version = 4

cloudstream {
    language = "hi"
    authors = listOf("RockyRec")
    status = 3 // Migrated; playback has not yet been verified on a device.
    tvTypes = listOf("Movie", "TvSeries", "Anime", "AnimeMovie")
    iconUrl = "https://www.google.com/s2/favicons?domain=hicine.biz&sz=%size%"
}

dependencies { implementation(project(":lib:hicine")) }
