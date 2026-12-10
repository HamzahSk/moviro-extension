version = 3

dependencies {
    implementation("com.google.android.material:material:1.12.0")
    compileOnly("com.google.code.gson:gson:2.10.1")
}

cloudstream {
    language = "en"
    authors = listOf("ExtremeBoy")
    status = 3 // Migrated; playback has not yet been verified on a device.
    tvTypes = listOf(
        "Anime",
        "AnimeMovie",
        "OVA"
    )
    iconUrl = "https://www.google.com/s2/favicons?domain=play.echovideo.ru&sz=%size%"
}

dependencies { implementation(project(":lib:raghavanime")) }
