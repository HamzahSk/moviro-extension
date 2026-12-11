version = 2

cloudstream {
    description = ""
    authors = listOf("ExtremeBoy")
    language = "ar"

    status = 0

    tvTypes = listOf("Movie", "TvSeries")

    iconUrl = "https://www.google.com/s2/favicons?domain=www.cimatn.com&sz=%size%"
}


dependencies {
    implementation(project(":lib:cimatn"))

}
