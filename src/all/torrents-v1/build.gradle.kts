version = 2

android {
    buildFeatures { buildConfig = true }
    defaultConfig {
        buildConfigField("String", "TMDB_KEY", "\"1865f43a0549ca50d341dd9ab8b29f49\"")
    }
}

dependencies {
    implementation("androidx.appcompat:appcompat:1.7.0")
}

cloudstream {
    language = "all"
    authors = listOf("ExtremeBoy")
    status = 3 // Migrated; playback has not yet been verified on a device.
    tvTypes = listOf("Anime", "AnimeMovie", "OVA", "Movie", "TvSeries", "Torrent")
    iconUrl = "https://www.google.com/s2/favicons?domain=graphql.anilist.co&sz=%size%"
}

dependencies { implementation(project(":lib:torrentsv1")) }
