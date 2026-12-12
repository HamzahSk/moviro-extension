version = 4

cloudstream {
    description = ""
    authors = listOf("RockyRec")
    language = "ar"

    status = 3

    tvTypes = listOf("Movie", "TvSeries", "Anime", "AsianDrama")

    iconUrl = "https://www.google.com/s2/favicons?domain=akwam.ss&sz=%size%"
}


dependencies {
    implementation(project(":lib:akwam"))

}
