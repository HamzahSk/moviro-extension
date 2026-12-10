# Tugas: Pisahkan & konversi ekstraktor stream ke folder `lib` (format CloudStream3)

Repo ini adalah ekstensi **CloudStream 3** (Kotlin + Gradle). Saat ini ekstraktor stream tersebar di dua tempat dengan format berbeda:

- `lib/*` — format **Aniyomi** (`package aniyomi.lib.*`, class `...Extractor(private val client: OkHttpClient)` dengan `videosFromUrl(...) -> List<Video>`).
- `src/<lang>/<plugin>/*Extractors.kt` / `*Extractor.kt` — format **CloudStream3** (`ExtractorApi`, object resolver, callback `ExtractorLink`).

## Tujuan

1. Semua ekstraktor stream dipindah ke folder `lib`, agar bisa dipakai **global** oleh extension mana pun.
2. Ekstraktor di `lib` dikonversi dari format Aniyomi ke format **CloudStream3**.
3. Semua ekstraktor yang saat ini ada di extension (di `src/...`) juga dipindahkan ke `lib`.
4. Jika ada ekstraktor yang sama (berdasarkan nama/host/domain), pertahankan versi **paling lengkap** (kualitas, subtitle, header, edge case, fallback), hapus duplikat yang lain.
5. Build harus tetap hijau: `./gradlew --no-daemon make makePluginsJson`.

## Aturan

- Jangan menambah dependency baru kecuali sangat perlu; gunakan yang sudah ada (NiceHttp, jsoup, jackson, khttp, coroutines, rhino).
- Jangan hapus fitur atau provider yang sudah ada.
- Jangan mengubah `settings.gradle.kts` auto-discovery untuk `src/<lang>/<ekstension>`; jika `lib` perlu didaftarkan, tambahkan auto-discovery terpisah untuk `lib/<modul>` tanpa merusak yang lama.
- Paket global tetap `com.moviro` (namespace). Untuk modul lib gunakan `com.moviro.lib.<nama>` agar tidak bentrok.
- URL relatif selalu lewat `fixUrl(...)`.
- Tangani `null` dengan `mapNotNull`; jangan lempar exception tanpa pesan jelas.
- Jangan log token/kredensial, dan jangan scrape situs yang butuh login pribadi.

## Rencana kerja

### A. Inventarisasi

- Daftar semua file `*Extractor*.kt` dan `*Extractors.kt` di `src/` dan `lib/`.
- Catat nama ekstraktor, host/domain, dan fiturnya (m3u8, mp4, subtitle, webview, dekripsi, PoW, dll).

### B. Konversi ekstraktor Aniyomi di `lib` ke CloudStream3

- Ubah source path dari `lib/<modul>/src/aniyomi/...` ke `lib/<modul>/src/main/kotlin/com/moviro/...`.
- Ubah package `aniyomi.lib.<modul>` menjadi `com.moviro.lib.<modul>`.
- Ganti API Tachiyomi (`eu.kanade.tachiyomi.animesource.model.Video/Track`, `eu.kanade.tachiyomi.network.GET/POST`) dengan API CloudStream (`ExtractorApi`, `ExtractorLink`, `SubtitleFile`, `app`).
- Konversi `videosFromUrl(url, prefix, headers): List<Video>` menjadi `getUrl(url, referer, subtitleCallback, callback)` yang memanggil `callback` untuk setiap link, dan `subtitleCallback` untuk subtitle.
- Konversi HTTP Aniyomi/OkHttp ke `app.get`/`app.post` atau OkHttp standar yang tersedia di CloudStream.
- Pertahankan logika dekripsi, PoW, WebView, dan parsing yang sudah ada.

### C. Pindahkan ekstraktor dari extension ke `lib`

- Pindahkan class/object ekstraktor dari `src/.../*Extractors.kt` ke modul `lib` yang sesuai, atau buat modul baru jika belum ada.
- Update provider extension untuk `import` dari `lib` dan memanggil ekstraktor global.
- Hapus duplikat lokal setelah migrasi berhasil.

### D. Deduplikasi

- Bandingkan ekstraktor berdasarkan nama/host/domain.
- Simpan versi paling lengkap; hapus versi lain.
- Catat keputusan dedup (file mana yang dipertahankan) di commit message/PR.

### E. Wiring Gradle

- Update `build.gradle.kts` modul `lib` bila perlu agar kompatibel dengan CloudStream (plugin `com.android.library` + `kotlin-android`, dependency `cloudstream3`).
- Tambahkan `implementation(project(":lib:<modul>"))` di extension yang memakainya.
- Pastikan modul `lib` terdaftar di Gradle dan bisa di-build.

### F. Verifikasi

- Jalankan `./gradlew --no-daemon make makePluginsJson`.
- Perbaiki semua compile error sampai hijau.
- Pastikan tidak ada referensi ke `aniyomi`/`tachiyomi` tersisa di kode yang sudah dikonversi.
- Pastikan `git status` hanya berisi file relevan.

## Pattern CloudStream3 yang harus diikuti

- Extractor klasik: `class X : ExtractorApi() { override val name; override val mainUrl; override val requiresReferer; override suspend fun getUrl(...) }`.
- Resolver object (mis. `Ca3dExtractors`): pertahankan sebagai `object`/fungsi di `lib` dengan callback `ExtractorLink`, lalu provider memanggilnya.
- Gunakan `newExtractorLink`, `M3u8Helper`, `loadExtractor` sesuai kebutuhan.
- Tangani `null` dengan `mapNotNull`.

## Output yang diharapkan

- Struktur `lib/` berisi ekstraktor CloudStream3 yang reusable.
- Extension tidak lagi menduplikasi ekstraktor; import dari `lib`.
- Build hijau dan `build/plugins.json` valid.

<freepi>