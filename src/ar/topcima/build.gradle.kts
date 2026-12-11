version = 3

cloudstream {
    description = ""
    authors = listOf("ExtremeBoy")
    language = "ar"

    status = 3

    tvTypes = listOf("Movie", "TvSeries", "Anime")

    iconUrl = "https://www.google.com/s2/favicons?domain=web8.topcinema.cam&sz=%size%"
}


dependencies {
    implementation(project(":lib:topcima"))
    implementation(project(":lib:topcinema"))

}
