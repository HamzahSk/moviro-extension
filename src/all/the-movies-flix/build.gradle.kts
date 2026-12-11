version = 3

cloudstream {
    description = "720p Movies, 1080p movies, Dual Audio Movies, Hindi Dubbed Series, Hollywood Movies"
    language = "all"
    authors = listOf("ExtremeBoy")
    status = 3 // Migrated; playback has not yet been verified on a device.
    tvTypes = listOf(
        "Movie",
        "TvSeries",
        "NSFW"
    )
    iconUrl = "https://www.google.com/s2/favicons?domain=fastdl.zip&sz=%size%"
}

dependencies { implementation(project(":lib:themoviesflix")) }

dependencies { implementation(project(":lib:bdhosts")) }
