version = 4

dependencies {
    implementation(project(":lib:googledriveextractor"))
}

cloudstream {
    authors = listOf("RockyRec")
    language = "ar"
    status = 3
    tvTypes = listOf("Movie", "TvSeries")
    iconUrl = "https://www.google.com/s2/favicons?domain=drive.google.com&sz=%size%"
}
