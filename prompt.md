# Tugas FreePI: implementasikan ekstensi Xhamster dengan playback terverifikasi

Buat ekstensi **Xhamster** untuk Moviro / CloudStream 3 berdasarkan
`xhamster-toolkit.js` di root repo. Gunakan `src/all/XVideos/` sebagai referensi
arsitektur provider, plugin, preferences, cookie/session, dan integrasi player.
Kerjakan sampai implementasi, test, build, dan verifikasi stream selesai; jangan
berhenti pada analisis atau scraper JavaScript terpisah.

## Persiapan dan batas perubahan

- Baca `AGENTS.md`, `lib/README.md`, dan `lib/MIGRATION.md`. Periksa status Git
  awal dan pertahankan perubahan pengguna. Jangan menimpa atau menghapus
  `xhamster-toolkit.js`. Jika referensi hilang, laporkan; jangan mengaku membacanya.
- Baca toolkit secara utuh, khususnya CookieJar/request, URL builder,
  `parseInitials`, `parseListing`, `parseVideoInitials`, `decipherHexString`,
  `decipherFormatUrl`, `collectStreams`, `parseM3u8Master`, dan fallback-nya.
  Cocokkan komentar dengan implementasi dan respons situs aktual.
- Pelajari `Xvideos.kt`, `XvideosPlugin.kt`, `XvideosPreferences.kt`, serta
  `lib/xvideosextractor/` dan test-nya. Jangan menganggap protokol/cookie kedua
  situs identik atau mengganti implementasi aktif dengan salinan referensi.
- Jangan mengubah workflow, `.github/free-pi/**`, `.github/freebuff/**`, atau
  `settings.gradle.kts`. Jangan menghapus `prompt.md` atau menambahkan marker
  pemicu sesi. Batasi perubahan pada implementasi, test, dan dokumentasi relevan.

## Fitur dan struktur provider

1. Buat `src/all/Xhamster/` berisi `build.gradle.kts`, `Xhamster.kt`, dan
   `XhamsterPlugin.kt`, ditambah preferences jika diperlukan. Gunakan paket
   `com.moviro`, nama tampilan `Xhamster`, bahasa `all`, dan `TvType.NSFW`.
   Metadata: `version = 2`, `authors = listOf("RockyRec")`, `status = 1`,
   `tvTypes = listOf("NSFW")`, dan favicon domain situs. Daftarkan MainAPI
   melalui plugin `@CloudstreamPlugin`.
2. Sediakan pengaturan persisten **Straight**, **Gay**, dan **Transgender**,
   mengikuti pola settings XVideos. Petakan Transgender ke nilai/path situs
   `shemale` sesuai toolkit. Terapkan cookie `x_content_preference_index` dan
   path beranda yang sesuai.
3. Beranda cukup memuat katalog mode yang dipilih, dengan pagination/`hasNext`
   berdasarkan respons. Jangan menyalin baris mode XVideos menjadi kategori
   permanen yang mencampur semua mode.
4. Implementasikan pencarian dengan encoding query yang benar, kartu video
   dengan judul/thumbnail/URL detail, halaman detail (deskripsi, durasi, tag
   bila tersedia), dan rekomendasi melalui `LoadResponse.recommendations`.
   Rekomendasi harus dapat dibuka dan diputar. Jangan mengarang metadata.
5. Terapkan mode pada katalog, pencarian, detail, dan rekomendasi sejauh situs
   mendukungnya. Verifikasi respons, bukan hanya bahwa cookie terkirim.
   Tangani Set-Cookie, consent, redirect, dan pergantian mode; cegah state
   cookie/mode tercampur saat request paralel. Simpan cookie secara privat
   bila dibutuhkan. Jangan mencetak token/cookie atau meminta login pribadi.

## Ekstraksi dan kontrak playback

- Port bagian toolkit yang relevan ke Kotlin menggunakan dependency dan HTTP
  client repo. Node.js/npm/Chromium tidak boleh menjadi dependency runtime
  Android. Chromium dan DevTools/Network boleh digunakan untuk investigasi
  endpoint/request aktual jika tersedia.
- Parse `window.initials` secara tahan terhadap kurung, escape, dan tanda kutip
  di dalam string, bukan regex rakus. Dukung sumber yang benar-benar tersedia:
  `xplayerSettings.sources`, HLS utama/fallback, formats, dan `videoModel.sources`.
- Port decoder hex/XOR dengan semantik integer/byte JavaScript yang benar;
  buktikan melalui test vector, termasuk URL polos dan varian terenkripsi.
  Jangan menganggap semua string hex pasti URL terenkripsi.
- Pertahankan URL lengkap, query bertanda tangan, encoding, kualitas, tipe
  HLS/MP4, referer, User-Agent, Origin/header, serta cookie yang diperlukan
  hingga callback player. Batasi cookie menurut scope domain/path; jangan
  membocorkan cookie situs ke CDN yang tidak berhak menerimanya.
- Resolve URL relatif playlist terhadap URL playlist akhir sesudah redirect.
  Pertahankan query yang ada; jangan menempelkan token ke URL lain tanpa bukti.
  Deduplikasi stream dan tentukan kualitas dari metadata/resolusi sebenarnya.
- Pertahankan fallback valid bila satu sumber gagal. Template download yang
  belum diuji, trailer, preview, iklan, HTML, dan URL embed bukan bukti video
  penuh. Jangan mengganti video penuh dengan preview secara diam-diam.
- `loadLinks` harus mengambil sumber segar dari halaman/API saat dipanggil;
  jangan menyimpan URL bertoken sebagai data permanen. Sukses memerlukan
  callback link video yang valid; bila semua sumber gagal, berikan error jelas
  tanpa mengekspos token/kredensial.
- Gunakan library bersama bila sesuai. Jika membuat `lib/xhamsterextractor/`,
  ikuti struktur library repo dan tambahkan dependency provider agar kode
  terkemas dalam `.cs3`; library tidak memiliki entry point/metadata provider.
  Jangan menggabungkan resolver XVideos dan Xhamster hanya karena mirip.
  Jika mengubah library aktif, ikuti audit migrasi, regression test, dan bump
  versi semua provider terdampak sesuai `AGENTS.md`.

## Verifikasi wajib: stream benar-benar bekerja

Build sukses atau URL berhasil diekstrak saja tidak cukup untuk menyatakan
playback bekerja. Lakukan test offline serta smoke test live berikut.

### Test offline

- Tambahkan fixture tersanitasi dan test Kotlin untuk listing/pagination,
  pencarian, detail/rekomendasi, parser initials, decoder URL, kualitas,
  fallback, URL relatif, dan query bertanda tangan.
- Periksa request/session dan output callback: cookie per mode, header,
  redirect, hasil kosong/error, serta regresi yang ditemukan. Gunakan token
  placeholder; jangan menyimpan cookie rahasia atau URL CDN aktif ke Git.
- Pastikan test menjalankan parser/resolver yang dipakai provider produksi.
  Test replika JavaScript saja tidak membuktikan implementasi Kotlin bekerja.

### Smoke test live dan aplikasi

- Uji beranda, pencarian, detail, dan rekomendasi ketiga mode. Uji minimal dua
  video publik berbeda per mode bila tersedia. Catat waktu, ID/URL halaman
  publik, mode, jenis stream, dan hasil tanpa token/cookie.
- Uji sumber dari jalur Kotlin/provider dengan header player yang sama, bukan
  hanya hasil toolkit JavaScript.
- Untuk HLS: GET master, variant/media playlist, dan beberapa segmen; periksa
  key/init segment jika digunakan serta byte media. Respons 200 berisi HTML
  challenge dianggap gagal. Untuk MP4: GET Range kecil, periksa status
  200/206 dan byte/container media. HEAD saja tidak cukup. Hindari download
  seluruh video untuk pengujian.
- Bila tersedia, gunakan ffprobe/ffmpeg untuk membuktikan stream bisa dibaca
  dan didecode. Uji HLS serta MP4/fallback jika tersedia; jangan menyatakan
  varian yang belum diuji sudah lulus.
- Gunakan emulator Android/Moviro/CloudStream yang disediakan workflow jika
  tersedia: muat `.cs3` hasil build, buka detail, mulai playback, pastikan
  waktu player maju dan gambar video tampil. Coba seek serta pergantian
  kualitas jika tersedia; simpan bukti diagnostik tersanitasi.
- Jika probe HTTP berhasil tetapi player gagal, telusuri header/cookie,
  token, redirect, MIME, playlist, dan kompatibilitas player. Perbaiki lalu
  ulangi pemeriksaan yang terdampak.
- Bila jaringan, challenge, wilayah, tool, atau emulator menghalangi pengujian,
  laporkan hambatan dan langkah yang sudah dicoba. Pisahkan status test
  offline, probe media, dan playback aplikasi. Jangan mengklaim “stream
  bekerja” jika playback belum benar-benar terbukti.

## Build dan hasil akhir

Gunakan Gradle Wrapper dan toolchain repo. Jalankan test modul terkait
(misalnya `:lib:xhamsterextractor:testDebugUnitTest` jika task tersedia),
build provider saat iterasi, lalu build penuh wajib:

```sh
./gradlew --no-daemon :all:Xhamster:make
./gradlew --no-daemon make makePluginsJson
git diff --check
```

Pastikan `build/plugins.json` berupa JSON array, memuat Xhamster, dan hanya
berisi provider. Periksa `.cs3` serta pengemasan dependency/resource. Jangan
commit artefak, cache, kredensial, atau konfigurasi SDK lokal. Tinjau diff dan
status akhir; pertahankan file pengguna di luar tugas.

Laporan akhir harus menyebutkan perubahan, file penting, perintah verifikasi
beserta hasil eksekusi, matriks mode/video/jenis stream yang diuji, bukti
probe/playback, dan kendala tersisa. Jangan mengklaim build/test/playback lulus
tanpa bukti. Implementasi yang belum terverifikasi harus disebut demikian.

<freepi>