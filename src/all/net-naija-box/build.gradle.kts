version = 2

dependencies {
    implementation("androidx.appcompat:appcompat:1.7.0")
}

cloudstream {
    requiresResources = true
    language = "all"
    authors = listOf("ExtremeBoy")
    status = 3 // Migrated; playback has not yet been verified on a device.
    tvTypes = listOf("Movie", "TvSeries", "Live")
    iconUrl = "https://www.google.com/s2/favicons?domain=net-naija-box.com&sz=%size%"
}

dependencies { implementation(project(":lib:netnaijabox")) }
