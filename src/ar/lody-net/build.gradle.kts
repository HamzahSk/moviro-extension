version = 2

cloudstream {
    description = ""
    authors = listOf("ExtremeBoy")
    language = "ar"

    status = 3

    tvTypes = listOf("Movie", "TvSeries", "AsianDrama")

    iconUrl = "https://www.google.com/s2/favicons?domain=lodynet.watch&sz=%size%"
}


dependencies {
    implementation(project(":lib:lodynet"))

}
