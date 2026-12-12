version = 4

cloudstream {
    description = ""
    authors = listOf("RockyRec")
    language = "ar"

    status = 3

    tvTypes = listOf("TvSeries", "Movie")

    iconUrl = "https://www.google.com/s2/favicons?domain=qeseh.net&sz=%size%"
}


dependencies {
    implementation(project(":lib:qeseh"))

}
