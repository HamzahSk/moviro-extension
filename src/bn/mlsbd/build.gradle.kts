version = 2

cloudstream {
    description = "The largest movie link store in Bangladesh"
    language = "bn"
    authors = listOf("ExtremeBoy")
    status = 3 // Preserves down status; otherwise beta until playback is verified.
    tvTypes = listOf("NSFW", "Movie", "TvSeries", "AnimeMovie", "AsianDrama")
    iconUrl = "https://www.google.com/s2/favicons?domain=mlsbd.co&sz=%size%"
}

dependencies {
    implementation(project(":lib:mlsbd"))
    implementation(project(":lib:bdhosts"))
}
