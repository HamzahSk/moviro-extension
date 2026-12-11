version = 2

cloudstream {
    description = "Discovery BDIX Provider"
    language = "bn"
    authors = listOf("ExtremeBoy")
    status = 0 // Preserves down status; otherwise beta until playback is verified.
    tvTypes = listOf("Movie", "TvSeries", "Anime", "AnimeMovie", "OVA", "Cartoon", "AsianDrama", "Others", "Documentary")
    iconUrl = "https://www.google.com/s2/favicons?domain=movies.discoveryftp.net&sz=%size%"
}

dependencies {
    implementation(project(":lib:bdix"))
}
