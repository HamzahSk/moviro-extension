version = 4

dependencies {
    implementation(project(":lib:cartoony"))
}

cloudstream {
    authors = listOf("RockyRec")
    language = "ar"
    status = 3
    tvTypes = listOf("TvSeries", "Anime", "Movie")
    iconUrl = "https://www.google.com/s2/favicons?domain=cartoony.net&sz=%size%"
}
