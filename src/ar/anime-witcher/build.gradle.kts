version = 2

cloudstream {
    description = ""
    authors = listOf("ExtremeBoy")
    language = "ar"

    status = 3

    tvTypes = listOf("Anime", "AnimeMovie")

    iconUrl = "https://www.google.com/s2/favicons?domain=animewitcher.com&sz=%size%"
}


dependencies {
    implementation(project(":lib:animewitcher"))
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
}
