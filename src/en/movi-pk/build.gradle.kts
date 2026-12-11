version = 2

cloudstream {
    description = "Watch & Download Bollywood, Hollywood Hindi Dubbed, South Indian, and Web Series"
    language = "en"
    authors = listOf("ExtremeBoy")
    status = 3 // Preserves down status; otherwise beta until playback is verified.
    tvTypes = listOf("Movie", "TvSeries")
    iconUrl = "https://www.google.com/s2/favicons?domain=www.movi.pk&sz=%size%"
}

dependencies {
    implementation(project(":lib:movipk"))
    implementation(project(":lib:bdhosts"))
}
