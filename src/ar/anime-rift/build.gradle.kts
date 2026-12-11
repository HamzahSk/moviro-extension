version = 2

cloudstream {
    description = "⚠️ تنبيه: يُرجى استخدام VPN لتجنب حظر عنوان الـ IP الخاص بك"
    authors = listOf("ExtremeBoy")
    language = "ar"

    status = 3

    tvTypes = listOf("Anime", "AnimeMovie", "OVA", "TvSeries", "Movie")

    iconUrl = "https://www.google.com/s2/favicons?domain=gateway.kindlewick.xyz&sz=%size%"
}


dependencies {
    implementation(project(":lib:animerift"))

}
