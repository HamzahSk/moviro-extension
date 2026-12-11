version = 2

cloudstream {
    description = "تاكد من انك تفتحه في العراق 🇮🇶 وعلى شبكة مدعومة"
    authors = listOf("ExtremeBoy")
    language = "ar"

    status = 3

    tvTypes = listOf("Movie", "TvSeries", "Anime")

    iconUrl = "https://www.google.com/s2/favicons?domain=movie.vodu.me&sz=%size%"
}


dependencies {
    implementation(project(":lib:vodu"))

}
