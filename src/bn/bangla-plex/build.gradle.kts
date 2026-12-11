version = 2

cloudstream {
    description = "BanglaPlex Movies & Web Series"
    language = "bn"
    authors = listOf("ExtremeBoy")
    status = 3 // Preserves down status; otherwise beta until playback is verified.
    tvTypes = listOf("Movie", "TvSeries")
    iconUrl = "https://www.google.com/s2/favicons?domain=banglaplex.one&sz=%size%"
}

dependencies {
    implementation(project(":lib:banglaplex"))
    implementation(project(":lib:bdhosts"))
}
