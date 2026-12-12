version = 6

cloudstream {
    language = "id"
    authors = listOf("RockyRec")
    status = 1
    tvTypes = listOf("Movie", "TvSeries", "AsianDrama")
    iconUrl = "https://www.google.com/s2/favicons?domain=https://server-1.layar.asia&sz=%size%"
}

dependencies { implementation(project(":lib:hydrax")) }

dependencies { implementation(project(":lib:byse")) }

dependencies { implementation(project(":lib:upnshare")) }
