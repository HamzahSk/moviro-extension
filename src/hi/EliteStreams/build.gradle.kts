version = 4

cloudstream {
    language = "hi"
    authors = listOf("RockyRec")
    status = 3 // Migrated; playback has not yet been verified on a device.
    tvTypes = listOf("Live")
    iconUrl = "https://www.google.com/s2/favicons?domain=premiumplugx.com&sz=%size%"
}

dependencies { implementation(project(":lib:elitestreams")) }
