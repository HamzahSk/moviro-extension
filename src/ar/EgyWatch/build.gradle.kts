version = 4

cloudstream {
    description = ""
    authors = listOf("RockyRec")
    language = "ar"

    status = 3

    tvTypes = listOf("Movie", "TvSeries", "Anime", "Live")

    iconUrl = "https://raw.githubusercontent.com/Abodabodd/re-3arabi/refs/heads/main/Egy/icon.png"
}


dependencies {
    implementation(project(":lib:egywatch"))

}
