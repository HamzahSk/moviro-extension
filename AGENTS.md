# AGENTS.md — moviro-extension (CloudStream 3 extensions)

Panduan untuk agent otomatis (workflow `.github/workflows/free-pi.yml` dan
`freebuff.yml`). Baca ini sebelum mengubah apa pun.

## Apa repo ini

Kumpulan plugin **CloudStream 3** untuk situs streaming Indonesia. Bahasa:
**Kotlin**, build: **Gradle (Kotlin DSL)**, bukan proyek Node.js/npm.
Tidak ada `package.json`, tidak ada Playwright, tidak ada `src/index.js`.

## Struktur

```
src/<lang>/<ekstension>/build.gradle.kts                     # metadata cloudstream
src/<lang>/<ekstension>/src/main/kotlin/com/moviro/<Ekstensi>.kt        # class : MainAPI()
src/<lang>/<ekstension>/src/main/kotlin/com/moviro/<Ekstensi>Plugin.kt  # @CloudstreamPlugin class : Plugin()
build.gradle.kts                       # konfigurasi global semua subproject (namespace com.moviro)
settings.gradle.kts                    # auto-include setiap src/<lang>/<ekstension>/build.gradle.kts
repo.json                              # metadata repo plugin (nama deskripsi, pluginLists)
```

Aturan penamaan:

- `<lang>` = kode bahasa CloudStream: `id`, `en`, atau `all` (multi-bahasa).
  Ikuti nilai `language` di blok `cloudstream { }` modul tersebut.
- `<ekstension>` = nama situs/provider yang dinormalisasi: huruf kecil, kata
  dipisah `-` (contoh `anime-indo`, `arrow-tv`, `pusat-film`, `ca3d`, `lk21`).
- Path Gradle modul = `:<lang>:<ekstension>` (contoh `:id:anichin:make`).

Modul yang ada:

```
src/id/ : anichin, animasu, anime-indo, bluray-ufr, ca3d, donghub, gfy-multimedx,
          idlix, kuramanime, kuronime, layar-asia, lk21, movie-box, nekopoi, nimegami,
          oploverz, otakudesu, pahe, pusat-film, rebahin, semi-rebahin, sokuja, yunshan-id
src/en/ : arrow-tv, hanime
src/all/ : bilibili-tv
```

## Build & verifikasi (wajib sebelum selesai)

```bash
chmod +x gradlew
./gradlew --no-daemon make makePluginsJson     # compile semua modul + build/plugins.json
```

Hasil yang diharapkan:

- satu file `build/<Provider>.cs3` untuk setiap modul,
- `build/plugins.json` valid (JSON array).

Kompilasi satu modul saja saat iterasi cepat:

```bash
./gradlew --no-daemon :id:anichin:make
```

Lingkungan di runner sudah menyiapkan JDK 17 + Android SDK (platform 33,
build-tools 33.0.2). `minSdk 21`, `compileSdk 33`, `targetSdk 33`.

## Menambah provider baru

1. Buat folder `src/<lang>/<nama-ternormalisasi>/` dengan `build.gradle.kts`
   berisi `version = 2` dan blok `cloudstream { language = "<lang>";
   authors = listOf("ExtremeBoy"); status = 1; tvTypes = listOf(...);
   iconUrl = "https://www.google.com/s2/favicons?domain=<situs>&sz=%size%" }`.
   `<lang>` harus sama dengan folder induknya (`id`, `en`, atau `all`).
2. Tambahkan `<Ekstensi>.kt` (`class <Ekstensi> : MainAPI()`) dan
   `<Ekstensi>Plugin.kt` dengan `@CloudstreamPlugin` + `registerMainAPI(...)`.
3. Paket selalu `com.moviro`, karena `namespace` global di `build.gradle.kts`.
4. Jangan mengubah `settings.gradle.kts` (auto-discovery `src/<lang>/<ekstension>`)
   dan jangan menambah dependency baru tanpa alasan kuat — dependency bersama
   sudah ada: NiceHttp, jsoup, jackson-module-kotlin, khttp-android,
   kotlinx-coroutines, rhino.
5. Jalankan `./gradlew --no-daemon make makePluginsJson` sampai hijau.

## Konvensi kode

- Gunakan API CloudStream3 (`MainAPI`, `mainPageOf`, `newHomePageResponse`,
  `newMovieSearchResponse`, `newEpisode`, `newExtractorLink`, `loadExtractor`).
- Ambil data dengan `app.get(...).document` (jsoup) atau `app.get(...).text`.
- URL relatif selalu lewat `fixUrl(...)`.
- Tangani `null` dengan `mapNotNull`; jangan lempar exception tanpa pesan jelas.
- Jangan menambahkan logging token/kredensial, dan jangan pernah scrape situs
  yang butuh login pribadi.

## Yang jangan disentuh

- `.github/workflows/build.yml` (pipeline rilis `.cs3` + branch `builds`).
- `.github/free-pi/**` dan `.github/freebuff/**` kecuali memang diminta.
- `prompt.md` tidak boleh dihapus; marker `<freepi>` / `<freebuff>` hanya
  ditambahkan user bila ingin memulai/melanjutkan sesi agent.

## Checkpoint

- Setelah perubahan, pastikan `git status` hanya berisi file yang relevan.
- Jangan commit ke branch `builds` dari sini; itu tugas `build.yml`.
