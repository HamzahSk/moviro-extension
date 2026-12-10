version = 2

android {
    buildFeatures { buildConfig = true }
    defaultConfig {
        buildConfigField("String", "FB_API_KEY", "\"AIzaSyDdHIwVAD3XgP5bEwZOcR1QIz7gO5q5EoM\"")
        buildConfigField("String", "FB_APP_ID", "\"1:239487160038:android:308875071ce6f0fd48f527\"")
        buildConfigField("String", "FB_PROJECT_NUMBER", "\"239487160038\"")
    }
}

dependencies {
    implementation("com.google.android.material:material:1.12.0")
}

cloudstream {
    requiresResources = true
    language = "en"
    authors = listOf("ExtremeBoy")
    status = 3 // Migrated; playback has not yet been verified on a device.
    tvTypes = listOf(
        "Live",
    )
    iconUrl = "https://www.google.com/s2/favicons?domain=reliablewebcenter.online&sz=%size%"
}

dependencies { implementation(project(":lib:livetv")) }
