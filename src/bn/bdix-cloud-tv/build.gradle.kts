version = 2

cloudstream {
    description = "BDIX Live Tv in Bangladesh"
    language = "bn"
    authors = listOf("ExtremeBoy")
    status = 0 // Preserves down status; otherwise beta until playback is verified.
    tvTypes = listOf("Live")
    iconUrl = "https://www.google.com/s2/favicons?domain=172.19.178.180&sz=%size%"
}

dependencies {
    implementation(project(":lib:bdix"))
}
