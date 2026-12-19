version = 14

cloudstream {
    language = "id"
    authors = listOf("RockyRec")
    status = 1
    tvTypes = listOf("TvSeries", "Movie")
    iconUrl = "https://www.google.com/s2/favicons?domain=https://tv9.nontondrama.my&sz=%size%"
}

dependencies {
    implementation(project(":lib:hydrax"))
    implementation(project(":lib:videonode"))
    implementation(project(":lib:p2pextractor"))
    implementation(project(":lib:castextractor"))
}
