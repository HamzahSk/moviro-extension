version = 2

cloudstream {
    description = "Movie website in Bangladesh"
    language = "bn"
    authors = listOf("ExtremeBoy")
    status = 3 // Preserves down status; otherwise beta until playback is verified.
    tvTypes = listOf("Movie", "TvSeries", "AnimeMovie", "AsianDrama", "NSFW")
    iconUrl = "https://www.google.com/s2/favicons?domain=www.emwbd.site&sz=%size%"
}

dependencies {
    implementation(project(":lib:emwbd"))
    implementation(project(":lib:bdhosts"))
}
