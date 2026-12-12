version = 4

cloudstream {
    description = ""
    authors = listOf("RockyRec")
    language = "ar"

    status = 3

    tvTypes = listOf("Anime", "AnimeMovie")

    iconUrl = "https://www.google.com/s2/favicons?domain=anime-phoenix.com&sz=%size%"
}


dependencies {
    implementation(project(":lib:animephoenix"))

}
