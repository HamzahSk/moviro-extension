version = 5

cloudstream {
    description = "عد بالزمن للوراء وشاهد كارتون الطفولة ✨"
    authors = listOf("RockyRec")
    language = "ar"

    status = 3

    tvTypes = listOf("Movie", "TvSeries", "Anime", "Cartoon", "Live")
    iconUrl = "https://www.google.com/s2/favicons?domain=carateen.tv&sz=%size%"
}


dependencies {
    implementation(project(":lib:carateen"))
    implementation(project(":lib:carateenplayback"))
    compileOnly("org.jetbrains.kotlinx:kotlinx-serialization-json:1.8.1")
}
