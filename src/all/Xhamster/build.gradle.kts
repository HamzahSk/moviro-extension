version = 4

cloudstream {
    description = "xHamster catalogue: straight, gay and transgender modes, search and playback"
    language = "all"
    authors = listOf("RockyRec")
    status = 1
    tvTypes = listOf("NSFW")
    iconUrl = "https://www.google.com/s2/favicons?domain=xhamster.com&sz=%size%"
}

dependencies { implementation(project(":lib:xhamsterextractor")) }
