version = 3

cloudstream {
    description = ""
    authors = listOf("ExtremeBoy")
    language = "ar"

    status = 3

    tvTypes = listOf("Movie", "TvSeries", "Anime", "AsianDrama")

    iconUrl = "https://www.google.com/s2/favicons?domain=web11118x.faselhdx.life&sz=%size%"
}


dependencies {
    implementation(project(":lib:faselhdx"))
    implementation(project(":lib:faselhd"))
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
}
