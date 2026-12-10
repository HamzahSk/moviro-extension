version = 2

cloudstream {
    language = "hi"
    authors = listOf("ExtremeBoy")
    status = 3 // Migrated; playback has not yet been verified on a device.
    tvTypes = listOf(
        "Movie",
        "TvSeries"
    )
    iconUrl = "https://www.google.com/s2/favicons?domain=new17.hdhub4u.cl&sz=%size%"
}

dependencies { implementation(project(":lib:hdhub4u")) }
