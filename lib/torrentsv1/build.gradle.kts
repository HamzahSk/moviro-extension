// Playback resolver and shared models; no release entry point.

dependencies {
    implementation("androidx.appcompat:appcompat:1.7.0")
}

android {
    buildFeatures { buildConfig = true }
    defaultConfig {
        buildConfigField("String", "TMDB_KEY", "\"1865f43a0549ca50d341dd9ab8b29f49\"")
    }
}
