version = 2

cloudstream {
    description = "لا يعمل خارج العراق او اي شبكة غير ايرثلنك"
    authors = listOf("ExtremeBoy")
    language = "ar"

    status = 3

    tvTypes = listOf("Movie", "TvSeries")

    iconUrl = "https://www.google.com/s2/favicons?domain=cinemana.shabakaty.cc&sz=%size%"
}


dependencies {
    implementation(project(":lib:cinemana"))
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.preference:preference-ktx:1.2.1")
    implementation("com.google.android.material:material:1.12.0")
    compileOnly("org.jetbrains.kotlinx:kotlinx-serialization-json:1.8.1")
}
