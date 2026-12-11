version = 3

cloudstream {
    description = "XVideos catalogue: newest, best of the month, tags, search and playback"
    language = "all"
    authors = listOf("ExtremeBoy")
    status = 1
    tvTypes = listOf("NSFW")
    iconUrl = "https://www.google.com/s2/favicons?domain=xvideos.com&sz=%size%"
}

dependencies { implementation(project(":lib:xvideosextractor")) }
