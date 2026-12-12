version = 6

cloudstream {
    language = "all"
    authors = listOf("RockyRec")
    status = 1
    tvTypes = listOf("Movie", "TvSeries", "Anime", "AnimeMovie")
    iconUrl = "https://www.google.com/s2/favicons?domain=https://movy.sx&sz=%size%"
}

dependencies { implementation(project(":lib:movy")) }
