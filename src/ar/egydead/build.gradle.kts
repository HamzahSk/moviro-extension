version = 4

cloudstream {
    description = ""
    authors = listOf("RockyRec")
    language = "ar"

    status = 3

    tvTypes = listOf("Movie", "TvSeries")

    iconUrl = "https://www.google.com/s2/favicons?domain=egydead.life&sz=%size%"
}


dependencies {
    implementation(project(":lib:egydead"))
    compileOnly("org.jetbrains.kotlinx:kotlinx-serialization-json:1.8.1")
}
