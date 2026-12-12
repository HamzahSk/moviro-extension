rootProject.name = "moviro-extension"

// Struktur project:
//   src/<lang>/<ekstension>/build.gradle.kts
//   contoh: src/id/Anichin, src/en/ArrowTV, src/id/MovieBox
//
// <lang>       : kode bahasa CloudStream ("id", "en", "all", ...)
// <ekstension> : satu situs/provider, nama folder mengikuti kapitalisasi situs
//                (contoh MovieBox, LK21, AnimeIndo)
//
// Setiap folder yang punya build.gradle.kts otomatis terdaftar sebagai modul
// Gradle dengan path ":<lang>:<ekstension>", jadi menambah provider baru cukup
// dengan menaruh foldernya di src/<lang>/<nama>.
val pluginsRoot = file("src")

pluginsRoot.listFiles()
    ?.filter { it.isDirectory }
    ?.sortedBy { it.name }
    ?.forEach { langDir ->
        langDir.listFiles()
            ?.filter { it.isDirectory && File(it, "build.gradle.kts").isFile }
            ?.sortedBy { it.name }
            ?.forEach { extensionDir ->
                val modulePath = ":${langDir.name}:${extensionDir.name}"
                include(modulePath)
                // Folder modul ada di src/<lang>/<ekstension>, bukan di root.
                project(modulePath).projectDir = extensionDir
            }
    }

// Shared extractors are Android libraries, never release plugins.
file("lib").listFiles()?.filter {
    it.isDirectory && File(it, "src/main/kotlin").isDirectory && File(it, "build.gradle.kts").isFile
}?.sortedBy { it.name }?.forEach { libraryDir ->
    val modulePath = ":lib:${libraryDir.name}"
    include(modulePath)
    project(modulePath).projectDir = libraryDir
}
