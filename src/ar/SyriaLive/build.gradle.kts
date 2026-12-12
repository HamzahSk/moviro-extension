version = 4

cloudstream {
    description = ""
    authors = listOf("RockyRec")
    language = "ar"

    status = 3

    tvTypes = listOf("Live")

    iconUrl = "https://www.google.com/s2/favicons?domain=getkoora.quest&sz=%size%"
}


dependencies {
    implementation(project(":lib:syrialive"))

}
