version = 4

cloudstream {
    description = ""
    authors = listOf("RockyRec")
    language = "ar"

    status = 3

    tvTypes = listOf("Movie", "TvSeries")

    iconUrl = "https://www.google.com/s2/favicons?domain=tuniflix.site&sz=%size%"
}


dependencies {
    implementation(project(":lib:tuniflix"))

}
