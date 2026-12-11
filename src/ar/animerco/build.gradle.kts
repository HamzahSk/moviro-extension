version = 2

cloudstream {
    description = ""
    authors = listOf("ExtremeBoy")
    language = "ar"

    status = 3

    tvTypes = listOf("Anime", "AnimeMovie", "OVA")

    iconUrl = "https://www.google.com/s2/favicons?domain=gat.animerco.org&sz=%size%"
}


dependencies {
    implementation(project(":lib:animerco"))
    compileOnly("org.jetbrains.kotlinx:kotlinx-serialization-json:1.8.1")
}
