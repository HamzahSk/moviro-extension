version = 2

cloudstream {
    description = "RoarZone Media Server (BDIX). Works on RoarZone / BDIX networks in Bangladesh."
    language = "bn"
    authors = listOf("ExtremeBoy")
    status = 3 // Preserves down status; otherwise beta until playback is verified.
    tvTypes = listOf("Movie", "TvSeries", "Anime", "AnimeMovie", "Cartoon", "AsianDrama", "Documentary", "Others")
    iconUrl = "https://www.google.com/s2/favicons?domain=160.187.56.254:8096&sz=%size%"
}

dependencies {
    implementation(project(":lib:roarzone"))
}
