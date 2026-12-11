version = 2

cloudstream {
    description = "BDIX Live Tv in Bangladesh"
    language = "bn"
    authors = listOf("ExtremeBoy")
    status = 3 // Preserves down status; otherwise beta until playback is verified.
    tvTypes = listOf("Live")
    iconUrl = "https://www.google.com/s2/favicons?domain=tv.bdiptv.net&sz=%size%"
}

dependencies {
    implementation(project(":lib:bdix"))
}
