version = 3

cloudstream {
    description = ""
    authors = listOf("ExtremeBoy")
    language = "ar"

    status = 3

    tvTypes = listOf("Movie", "TvSeries", "Anime")

    iconUrl = "https://www.google.com/s2/favicons?domain=shahheed4u.co&sz=%size%"
}


dependencies {
    implementation(project(":lib:earnvids"))
    implementation(project(":lib:shahid4u"))
    implementation(project(":lib:shahid4uplayback"))

}
