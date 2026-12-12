version = 4

cloudstream {
    description = ""
    authors = listOf("RockyRec")
    language = "ar"

    status = 3

    tvTypes = listOf("Movie", "TvSeries", "AsianDrama")

    iconUrl = "https://www.google.com/s2/favicons?domain=www.viu.com&sz=%size%"
}


dependencies {
    implementation(project(":lib:viu"))

}
