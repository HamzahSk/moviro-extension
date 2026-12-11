version = 2

cloudstream {
    description = "9kMovies (Info & Org) - Bollywood, Dual Audio & South Indian Movies"
    language = "hi"
    authors = listOf("ExtremeBoy")
    status = 3 // Preserves down status; otherwise beta until playback is verified.
    tvTypes = listOf("Movie", "TvSeries")
    iconUrl = "https://www.google.com/s2/favicons?domain=9kmovies.org&sz=%size%"
}

dependencies {
    implementation(project(":lib:ninekmovies"))
    implementation(project(":lib:bdhosts"))
}
