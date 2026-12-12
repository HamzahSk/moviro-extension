version = 4

cloudstream {
    description = "لا يعمل خارج العراق"
    authors = listOf("RockyRec")
    language = "ar"

    status = 3

    tvTypes = listOf("Movie", "TvSeries")

    iconUrl = "https://www.google.com/s2/favicons?domain=cee.buzz&sz=%size%"
}


dependencies {
    implementation(project(":lib:cee"))
    compileOnly("org.jetbrains.kotlinx:kotlinx-serialization-json:1.8.1")
}
