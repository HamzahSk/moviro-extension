# AGENTS.md — moviro-extension (CloudStream 3 extensions)

Panduan untuk semua agent yang bekerja di repo ini, termasuk workflow
`.github/workflows/free-pi.yml`, `freebuff.yml`, dan `codex.yml`.
Baca sebelum mengubah apa pun.

## Apa repo ini

Kumpulan plugin **CloudStream 3** untuk aplikasi Moviro / CloudStream,
mencakup provider Indonesia, Inggris, dan multibahasa serta library ekstraktor
bersama. Bahasa **Kotlin**, build **Gradle (Kotlin DSL)**. Gunakan Gradle
Wrapper; jangan menjalankan npm atau menambahkan tooling web untuk build plugin.

## Struktur

```
src/<lang>/<ekstension>/build.gradle.kts                     # metadata cloudstream
src/<lang>/<ekstension>/src/main/kotlin/com/moviro/<Ekstensi>.kt        # class : MainAPI()
src/<lang>/<ekstension>/src/main/kotlin/com/moviro/<Ekstensi>Plugin.kt  # @CloudstreamPlugin class : Plugin()
lib/<modul>/build.gradle.kts                              # dependency library Android bersama
lib/<modul>/src/main/kotlin/com/moviro/lib/<paket>/         # ekstraktor, resolver, utilitas
lib/<modul>/src/main/resources/                           # aset library, jika diperlukan
lib/<modul>/src/test/kotlin/                               # unit test, jika tersedia
lib/README.md                                            # panduan integrasi ekstraktor
lib/MIGRATION.md                                         # inventaris dan keputusan deduplikasi
build.gradle.kts                                         # konfigurasi global dan pengemasan library
settings.gradle.kts                                      # auto-discovery provider dan library
gradle/wrapper/                                          # Gradle Wrapper
```

`repo.json` adalah metadata distribusi (nama, deskripsi, `pluginLists`).
Workflow rilis menghasilkan file ini di branch `builds`; file tersebut tidak
harus tersedia di checkout pengembangan.

Aturan penamaan:

- `<lang>` = kode bahasa CloudStream: `id`, `en`, atau `all` (multi-bahasa).
  Ikuti nilai `language` di blok `cloudstream { }` modul tersebut.
- `<ekstension>` = nama situs/provider dengan kapitalisasi yang mudah dibaca, tanpa
  tanda hubung (contoh `AnimeIndo`, `ArrowTV`, `PusatFilm`, `CA3D`, `LK21`).
- Path Gradle modul = `:<lang>:<ekstension>` (contoh `:id:Anichin:make`).
- Path Gradle library = `:lib:<modul>` (contoh `:lib:core`). Library otomatis
  terdaftar jika memiliki `build.gradle.kts` dan direktori `src/main/kotlin`.

Modul yang ada:

```
src/all/ : BilibiliTV, JustPlay, Movy, MultiMovies, NetNaija, NetNaijaBox, Play4U, TheMoviesFlix, TorrentsV1, XVideos, YouTube
src/ar/ : 5TV, Aflaam, Akwam, AlooyTV, AnimePhoenix, AnimeRift, AnimeWitcher, Anime3rb, Anime4up, Animerco, ArabicToons, Asia2TV, Bristege, Carateen, Cartoony, Cee, CimaClub, Cimalight, Cimatn, Cinemana, CleanWatch, ConanAraby, DimaToon, EgyBest, EgyWatch, EgyDead, Elif, FaselHDX, Krmzy, LarozaTV, LodyNet, MyCima, OscarTV, PGMED, Qeseh, QFilm, ShahidWBas, Shahid4U, StarDima, SyriaLive, TopCima, TukTukCima, TuniflexBlog, Tuniflix, TVGarden, Viu, Vodu, WeCima, WitAnime, YacineTV
src/bn/ : BanglaPlex, BDIXBDIPTV, BDIXCircleFTP, BDIXCloudTV, BDIXDflix, BDIXDhakaFlix, BDIXRoarZone, CineDoze, EMWBD, MLSBD
src/en/ : AniChan, AniHosts, AniKotoAnime, AniLight, AniPM, AniSuge, AniWaves, Anidap, ANV, ArrowTV, DamiTV, GoTaku, Hanime, Kdesa, LiveTV, MoviPK, Nepu, NineAnime, RaghavAnime, ReAnime, ReplayMatch, TwoDHive, VegaMovies, XAnime
src/hi/ : 9KMovies, AnimeWorldIndia, EliteStreams, HDHub4U, HiCine, LiveTGTV, MP4Moviez, RareAnimesIndia, Toonix
src/id/ : Anichin, Animasu, AnimeInWeb, AnimeIndo, BlurayUFR, CA3D, Donghub, GfyMultimedx, Idlix, Kuramanime, Kuronime, LayarAsia, LK21, MovieBox, NekoPoi, Nimegami, Oploverz, Otakudesu, Pahe, PusatFilm, Rebahin, SemiRebahin, Sokuja, YunshanID
src/th/ : AnimeTH
```

## Library ekstraktor bersama

- Gunakan kembali implementasi di `lib/` sebelum membuat ekstraktor baru atau
  menyalin logika host ke provider. Baca `lib/README.md` dan `lib/MIGRATION.md`.
- Tambahkan hanya library yang dibutuhkan ke `build.gradle.kts` provider:

  ```kotlin
  dependencies {
      implementation(project(":lib:kwikextractor"))
  }
  ```

- Kode provider memakai paket `com.moviro`; kode library memakai
  `com.moviro.lib.<paket>`. Namespace Android global tetap `com.moviro`.
- Daftarkan ekstraktor melalui `registerExtractorAPI(...)` pada class plugin
  bila sesuai. Resolver atau dispatcher yang dipanggil langsung mengikuti API
  masing-masing; lihat contoh integrasi di `lib/README.md`.
- Library bukan provider: jangan menambahkan entry point `@CloudstreamPlugin`
  atau metadata rilis `cloudstream { }` ke library. Library tidak menghasilkan
  `.cs3` sendiri dan tidak masuk `plugins.json`.
- Konfigurasi root memasukkan kode library transitif ke `compileDex` dan aset
  `src/main/resources` ke `.cs3`. Pertahankan pengemasan ini agar plugin dapat
  dipakai tanpa menginstal library secara terpisah.
- Pertahankan header, cookie, referer, subtitle, kualitas, serta track audio
  saat mengubah resolver atau konversi callback bersama.

### Aturan wajib migrasi dan penggabungan extractor

- Anggap kode aktif di `src/`, `lib/`, riwayat Git, dan seluruh call site sebagai
  sumber perilaku produksi. Folder `source/`, arsip, hasil ekspor, dan salinan
  tempel hanya bahan pembanding: versinya mungkin lebih lama atau kehilangan
  perbaikan yang sudah ada. Jangan memilih implementasi hanya karena terlihat
  lebih baru, lebih panjang, atau berada di folder bernama `source`.
- Sebelum mengganti atau menggabungkan extractor, periksa `git log`/diff historis,
  semua implementasi terkait, provider yang memanggilnya, dependency transitif,
  plugin registration, dan test/fixture yang sudah ada. Catat perilaku aktif yang
  tidak boleh hilang sebelum mengedit.
- Buat perbandingan varian per host/protokol sebelum menggabungkan. Periksa URL
  halaman/embed/API, alias domain dan bentuk ID, GET/POST serta body, query/token,
  redirect/cookie, User-Agent/Origin/Referer/header, enkripsi/challenge, format
  MP4/HLS/DASH/range, pemetaan kualitas, subtitle, audio track, WebView, dan
  fallback. Nama class atau host yang sama tidak membuktikan kontrak server sama.
- Jangan menyalin satu versi lama secara utuh di atas kode aktif dan jangan
  menghapus jalur lama hanya agar implementasi terlihat seragam. Gabungkan
  perilaku yang setara secara bertahap; pertahankan adapter atau fallback
  provider-spesifik bila urutan server, key, header, atau kebijakan kualitas
  memang berbeda. Hapus jalur lama hanya setelah semua call site dan varian
  didukung oleh implementasi pengganti serta regression test.
- Pertahankan kontrak playback sampai ke callback: URL lengkap dan query bertanda
  tangan, kualitas, tipe link, referer/header, subtitle, audio track, dan error
  yang bermakna. Jangan menurunkan DASH/HLS/MP4 menjadi format generik, membuang
  header, atau mengubah redirect/range tanpa bukti dan test untuk setiap pemakai.
- Tambahkan atau perbarui fixture terpisah untuk setiap perbedaan protokol dan
  regresi yang ditemukan. Utamakan data offline yang disanitasi; test harus
  memeriksa request serta hasil callback, termasuk URL relatif, query encoding,
  header, redirect, subtitle/audio, kualitas, dan fallback yang relevan. Jangan
  bergantung pada situs live untuk membuktikan migrasi.
- Jika versi aktif dan salinan sumber bertentangan atau bukti belum cukup, jangan
  memilih diam-diam atau menghapus implementasi yang sudah berfungsi. Pertahankan
  jalur kompatibilitas, dokumentasikan perbedaannya di `lib/MIGRATION.md`, lalu
  jelaskan varian yang belum dapat diverifikasi. Naikkan versi setiap provider
  yang perilaku atau artefaknya berubah melalui dependency langsung/transitif.

## Build & verifikasi

Untuk perubahan Kotlin, dependency, konfigurasi build, atau aset runtime,
jalankan build penuh sebelum selesai:

```bash
chmod +x gradlew
./gradlew --no-daemon make makePluginsJson     # compile semua modul + build/plugins.json
```

Hasil yang diharapkan:

- artefak `.cs3` provider di direktori `build/` modul, kemudian disalin oleh
  task root `make` ke `build/` di root,
- `build/plugins.json` valid (JSON array), hanya berisi provider,
- semua library terkompilasi, termasuk library yang belum dipakai provider.

Kompilasi satu modul saja saat iterasi cepat:

```bash
./gradlew --no-daemon :id:Anichin:make
```

Untuk perubahan library yang mempunyai unit test, jalankan test modul terkait,
misalnya `./gradlew --no-daemon :lib:core:testDebugUnitTest`. Jika perubahan
mempengaruhi komponen bersama, jalankan juga test library yang terdampak;
daftar suite tersedia di `lib/README.md`.

Toolchain proyek: Gradle Wrapper 8.5, Android Gradle Plugin 8.2.2,
Kotlin 2.3.0, dan JDK/JVM target 17. Android: `minSdk 21`, `compileSdk 33`,
`targetSdk 33`. Pastikan JDK dan Android SDK tersedia di lingkungan lokal;
jangan menganggap lingkungan lokal sama dengan runner CI.

Untuk perubahan dokumentasi saja, cukup periksa akurasi terhadap konfigurasi
aktual dan jalankan `git diff --check`; build Kotlin tidak diperlukan.
Jika verifikasi tidak dapat dijalankan, laporkan perintah dan penyebabnya;
jangan menyatakan build atau test lulus tanpa hasil eksekusi.

## Menambah provider baru

1. Buat folder `src/<lang>/<NamaProvider>/` dengan `build.gradle.kts`
   berisi `version = 2` dan blok `cloudstream { language = "<lang>";
   authors = listOf("RockyRec"); status = 1; tvTypes = listOf(...);
   iconUrl = "https://www.google.com/s2/favicons?domain=<situs>&sz=%size%" }`.
   `<lang>` harus sama dengan folder induknya (`id`, `en`, atau `all`).
2. Tambahkan `<Ekstensi>.kt` (`class <Ekstensi> : MainAPI()`) dan
   `<Ekstensi>Plugin.kt` dengan `@CloudstreamPlugin` + `registerMainAPI(...)`.
3. Gunakan paket `com.moviro` untuk provider dan entry point plugin.
4. Jangan mengubah `settings.gradle.kts` (auto-discovery `src/<lang>/<ekstension>`)
   dan jangan menambah dependency baru tanpa alasan kuat — dependency bersama
   sudah ada: NiceHttp, jsoup, jackson-module-kotlin, khttp-android,
   kotlinx-coroutines, rhino.
5. Gunakan library ekstraktor yang sesuai melalui dependency `:lib:<modul>`.
6. Jalankan `./gradlew --no-daemon make makePluginsJson` sampai hijau.

Untuk perubahan perilaku provider yang sudah ada, naikkan `version` integer
di `build.gradle.kts` provider agar pembaruan terdeteksi. Jika library bersama
berubah, periksa provider pemakainya, termasuk dependency transitif, dan naikkan
versi provider yang perilaku atau artefaknya ikut berubah.

## Konvensi kode

- Gunakan API CloudStream3 (`MainAPI`, `mainPageOf`, `newHomePageResponse`,
  `newMovieSearchResponse`, `newEpisode`, `newExtractorLink`, `loadExtractor`).
- Ambil data dengan `app.get(...).document` (jsoup) atau `app.get(...).text`.
- URL relatif selalu lewat `fixUrl(...)`.
- Tangani `null` dengan `mapNotNull`; jangan lempar exception tanpa pesan jelas.
- Ikuti pola coroutine dan callback CloudStream yang sudah dipakai; jangan
  menambahkan blocking call yang tidak diperlukan.
- Jangan menambahkan logging token/kredensial, dan jangan pernah scrape situs
  yang butuh login pribadi.

## Yang jangan disentuh

- `.github/workflows/build.yml` (pipeline rilis `.cs3` + branch `builds`).
- `.github/free-pi/**` dan `.github/freebuff/**` kecuali memang diminta.
- `prompt.md` tidak boleh dihapus; marker `<freepi>` / `<freebuff>` hanya
  ditambahkan user bila ingin memulai/melanjutkan sesi agent.

## Aturan kerja khusus Arena Agent

Aturan ini melengkapi panduan repo di atas untuk sesi coding Arena; jika ada
konflik, instruksi user dan kebijakan branch dari Arena yang sedang aktif tetap
menjadi prioritas.

### Implementasi, pemeriksaan, dan perbaikan

- Sebelum mengedit, baca instruksi repo, `git status`, konfigurasi modul, test,
  serta workflow CI yang terkait. Jangan menimpa perubahan pengguna yang sudah
  ada.
- Setelah mengubah kode, jalankan pemeriksaan yang relevan sampai lulus: test
  offline terlebih dahulu, lalu build Gradle sesuai dampak perubahan. Untuk
  perubahan provider/library Kotlin, ikuti perintah build penuh di bagian
  **Build & verifikasi**; untuk parser/script JS, jalankan
  `node --test tests/*.mjs`. Jika ada kegagalan, telusuri penyebabnya, perbaiki
  bila berada dalam cakupan perubahan, lalu jalankan ulang pemeriksaan terkait.
  Jangan menyembunyikan kegagalan atau menyebut CI/build lulus tanpa bukti.
- Sebelum membuka PR, tinjau `git diff`, jalankan `git diff --check`, dan
  pastikan tidak ada artefak build, cache, data live, rahasia, atau perubahan
  yang tidak terkait.

### Pull request otomatis

- Setelah implementasi yang diminta selesai dan pemeriksaan lokal yang relevan
  sudah dijalankan, siapkan PR dari branch kerja aktif menuju `main`, kecuali
  user meminta tidak membuat PR atau hanya meminta saran/rencana tanpa perubahan.
- Gunakan branch aktif yang diberikan Arena; jangan membuat, mengganti nama,
  checkout, atau push ke branch lain. Jangan pernah menargetkan branch `builds`
  untuk PR kode. Jangan merge PR tanpa instruksi eksplisit user.
- Periksa PR terbuka dari branch tersebut sebelum membuat yang baru. Jika PR
  sudah ada, tambahkan perubahan pada PR itu; jika belum, push hanya branch
  aktif lalu buat PR dengan `gh pr create` dan ringkasan perubahan serta hasil
  verifikasi yang faktual. Jangan mengklaim PR dibuat jika push atau `gh` gagal;
  laporkan kendalanya dan biarkan perubahan lokal tetap utuh.
- Bila koneksi/auth GitHub tidak tersedia, jangan meminta token atau kredensial
  lewat chat. Selesaikan pemeriksaan lokal, lalu jelaskan bahwa PR belum dapat
  dibuat dan koneksi GitHub perlu dipulihkan.

### Diagnostik situs live, Chromium, dan perbedaan jaringan

- Untuk menganalisis perubahan provider atau perilaku situs live, utamakan
  workflow/script Chromium yang sudah ada (`.github/workflows/*probe*.yml`,
  `*audit*.yml`, dan `scripts/`). Gunakan workflow yang sesuai dan input URL
  hanya untuk target yang relevan; jangan memasang scraper baru jika probe yang
  ada sudah mencakup kasusnya. Bila perlu menambah probe, buat output yang
  dapat direproduksi, berwaktu terbatas, serta laporan yang sudah disanitasi.
- Perlakukan hasil live dari GitHub Actions sebagai observasi dari jaringan
  runner, bukan bukti tunggal kondisi semua pengguna. Runner GitHub memakai
  egress/IP cloud yang bisa dibatasi, diblokir, terkena rate limit, CAPTCHA,
  geoblock, atau reputasinya berbeda. Sebaliknya, akses yang gagal di runner
  tidak otomatis berarti extension rusak; sukses dari runner pun tidak
  menjamin playback di CloudStream.
- Bedakan kegagalan jaringan/situs (DNS, timeout, TLS, HTTP 403/429/5xx,
  challenge/ban) dari regresi kode (URL/request salah, parsing berubah, header,
  cookie, referer, redirect, atau format stream hilang). Catat status, tahap
  request, dan pesan error yang aman; jangan menyamakan halaman challenge atau
  blokir IP dengan halaman situs normal.
- Saat hasil CI mencurigakan, cocokkan temuan dengan implementasi aktif dan
  fixture/test offline, lalu bandingkan bila memungkinkan dengan browser atau
  aplikasi CloudStream pada jaringan pengguna. Perhatikan perbedaan IP/ASN,
  DNS, lokasi, WebView/browser, User-Agent, cookie/session, header, redirect,
  serta aturan akses host stream. Jika tidak bisa menguji dari lingkungan
  pengguna, nyatakan kesimpulan sebagai belum terverifikasi—jangan mengubah
  kode hanya untuk menyiasati blokir runner dan jangan mendiagnosis situs mati
  berdasarkan satu probe.
- Probe harus hemat request, memiliki timeout, hanya mengakses halaman publik
  yang diperlukan, serta tidak mencoba melewati login, CAPTCHA, paywall, atau
  kontrol akses. Redaksi cookie, token, kredensial, URL bertanda tangan, dan
  data pribadi dari log/artifact; jangan commit hasil scrape live atau data
  pengguna. Laporkan URL/host yang diuji, konteks runner, timestamp, status
  yang relevan, dan keterbatasan hasil tanpa menyertakan rahasia.
- Jika perlu menjalankan workflow manual, pastikan script dan perubahan sudah
  tersedia pada ref yang diuji. Workflow PR yang mengakses situs live boleh
  gagal karena kondisi eksternal; pisahkan hasil probe tersebut dari hasil
  build/test deterministik dan jelaskan dampaknya secara terpisah.

## Checkpoint

- Setelah perubahan, pastikan `git status` hanya berisi file yang relevan.
- Periksa status awal; pertahankan perubahan pengguna yang sudah ada dan
  jangan memasukkannya ke perubahan tugas ini.
- Jalankan `git diff --check` dan tinjau diff sebelum selesai. Jangan memasukkan
  artefak build, cache Gradle, kredensial, atau konfigurasi SDK lokal ke commit.
- Ringkasan akhir menyebutkan perubahan, verifikasi yang dijalankan, dan kendala
  yang masih ada.
- Jangan commit ke branch `builds` dari sini; itu tugas `build.yml`.
