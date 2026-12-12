version = 4

cloudstream {
    description = ""
    authors = listOf("RockyRec")
    language = "ar"

    status = 3

    tvTypes = listOf("Movie", "TvSeries")

    iconUrl = "https://www.google.com/s2/favicons?domain=w30.shahidwbas.tv&sz=%size%"
}


dependencies {
    implementation(project(":lib:shahidwbas"))

}
