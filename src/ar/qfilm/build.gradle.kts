version = 4

dependencies {
    implementation(project(":lib:qfilm"))
}

cloudstream {
    authors = listOf("RockyRec")
    language = "ar"
    status = 3
    tvTypes = listOf("Movie", "TvSeries", "Anime")
    iconUrl = "https://www.google.com/s2/favicons?domain=a.qfilm.tv&sz=%size%"
}
