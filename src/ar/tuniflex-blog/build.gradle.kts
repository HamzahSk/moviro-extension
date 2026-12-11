version = 2

cloudstream {
    description = ""
    authors = listOf("ExtremeBoy")
    language = "ar"

    status = 3

    tvTypes = listOf("Movie", "TvSeries")

    iconUrl = "https://www.google.com/s2/favicons?domain=ttunflix.blogspot.com&sz=%size%"
}


dependencies {
    implementation(project(":lib:tuniflexblog"))

}
