version = 4

cloudstream {
    description = ""
    authors = listOf("RockyRec")
    language = "ar"

    status = 3

    tvTypes = listOf("Movie", "TvSeries", "Anime")

    iconUrl = "https://www.google.com/s2/favicons?domain=n.elif.news&sz=%size%"
}


dependencies {
    implementation(project(":lib:elif"))

}
