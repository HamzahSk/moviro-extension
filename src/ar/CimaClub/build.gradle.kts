version = 4

cloudstream {
    description = "سيرفرات الموقع بها ضعف احيانا اذا لم يفتح  غالبا المشكلة من الموقع"
    authors = listOf("RockyRec")
    language = "ar"

    status = 3

    tvTypes = listOf("TvSeries", "Movie")

    iconUrl = "https://www.google.com/s2/favicons?domain=cimacub.com&sz=%size%"
}


dependencies {
    implementation(project(":lib:cimaclub"))

}
