version = 2

cloudstream {
    description = ""
    authors = listOf("ExtremeBoy")
    language = "ar"

    status = 3

    tvTypes = listOf("TvSeries", "Movie", "Anime", "AsianDrama")

    iconUrl = "https://www.google.com/s2/favicons?domain=mycima.recipes&sz=%size%"
}


dependencies {
    implementation(project(":lib:mycima"))

}
