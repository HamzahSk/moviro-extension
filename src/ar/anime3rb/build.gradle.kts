version = 2

cloudstream {
    description = ""
    authors = listOf("ExtremeBoy")
    language = "ar"

    status = 3

    tvTypes = listOf("Anime", "AnimeMovie", "OVA")

    iconUrl = "https://www.google.com/s2/favicons?domain=anime3rb.com&sz=%size%"
}


dependencies {
    implementation(project(":lib:anime3rb"))

}
