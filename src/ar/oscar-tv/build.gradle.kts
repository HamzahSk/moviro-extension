version = 2

cloudstream {
    description = "أفلام ومسلسلات وأنمي وقنوات مباشرة — Oscar TV — سيرفرات مباشرة 360p-1080p"
    authors = listOf("ExtremeBoy")
    language = "ar"

    status = 0

    tvTypes = listOf("Movie", "TvSeries", "Anime", "Live")
iconUrl = "https://www.google.com/s2/favicons?domain=ostv-11-11.xyz&sz=%size%"
}


dependencies {
    implementation(project(":lib:oscartv"))
    compileOnly("org.jetbrains.kotlinx:kotlinx-serialization-json:1.8.1")
}
