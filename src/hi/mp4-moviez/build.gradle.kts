version = 2

cloudstream {
    description = "Download Mp4Moviez free full movies, high quality movies, latest movies from Mp4Moviez. Mp4moviez is number one entertainment hollywood bollywood website and provide free Mp4moviez full movie download facility"
    language = "hi"
    authors = listOf("ExtremeBoy")
    status = 3 // Preserves down status; otherwise beta until playback is verified.
    tvTypes = listOf("Movie", "TvSeries", "NSFW")
    iconUrl = "https://www.google.com/s2/favicons?domain=www.mp4moviez.capital&sz=%size%"
}

dependencies {
    implementation(project(":lib:mp4moviez"))
    implementation(project(":lib:bdhosts"))
}
