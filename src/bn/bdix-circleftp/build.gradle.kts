version = 2

cloudstream {
    description = "Only works in Bangladesh. Works even in internet Shutdown"
    language = "bn"
    authors = listOf("ExtremeBoy")
    status = 3 // Preserves down status; otherwise beta until playback is verified.
    tvTypes = listOf("Movie", "TvSeries", "Anime", "AnimeMovie", "OVA", "Cartoon", "AsianDrama", "Others", "Documentary")
    iconUrl = "https://www.google.com/s2/favicons?domain=new.circleftp.net&sz=%size%"
}

dependencies {
    implementation(project(":lib:circleftp"))
}
