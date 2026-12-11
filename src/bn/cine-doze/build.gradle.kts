version = 2

cloudstream {
    description = "CineDoze Movies & Web Series"
    language = "bn"
    authors = listOf("ExtremeBoy")
    status = 3 // Preserves down status; otherwise beta until playback is verified.
    tvTypes = listOf("NSFW", "Movie", "TvSeries", "Anime", "AnimeMovie", "AsianDrama")
    iconUrl = "https://www.google.com/s2/favicons?domain=cinedoze.me&sz=%size%"
}

dependencies {
    implementation(project(":lib:cinedoze"))
    implementation(project(":lib:bdhosts"))
}
