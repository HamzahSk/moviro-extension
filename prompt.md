# Tugas Freebuff: Extension XVideos lengkap dan perbaikan build Okru

## Konteks kerja

Kamu bekerja melalui workflow Freebuff di checkout repository ini. Baca
`AGENTS.md` yang berlaku sebelum mengubah apa pun, lalu baca konfigurasi Gradle
root, `lib/README.md`, dan `lib/MIGRATION.md`. Periksa status Git awal dan
pertahankan seluruh perubahan pengguna yang sudah ada.

Kerjakan implementasi sampai selesai, bukan hanya membuat rencana. Ada dua
hasil wajib: extension XVideos yang dapat digunakan di Moviro / CloudStream 3,
dan perbaikan build yang dilaporkan gagal akibat implementasi Okru tidak sinkron.
Jika sesi dilanjutkan, periksa checkpoint dan lanjutkan pekerjaan yang tersisa.
Jangan commit, push, mengubah workflow, atau menambahkan marker aktivasi sesi.

## 1. Sumber implementasi dan struktur

- Gunakan `xvideos-toolkit.js` di root sebagai referensi utama scraper XVideos.
  Baca seluruh implementasinya, bukan hanya komentar atau contoh penggunaan.
  Port perilaku request, parser, pengelolaan sesi, dan ekstraksi stream ke Kotlin
  memakai API serta dependency yang tersedia dalam repo.
- Toolkit bukan dependency runtime Android. Jangan menjalankan Node/Chromium
  sebagai backend extension, menambahkan npm, atau mengganti build Gradle.
- Verifikasi asumsi toolkit terhadap respons situs publik dan fixture. Jangan
  mengarang endpoint, nama cookie, selector, bentuk ID, atau URL stream.
- Buat provider di `src/all/xvideos/`, paket `com.moviro`, dengan class MainAPI,
  entry point plugin, dan metadata sesuai aturan repo: `version = 2`, bahasa
  `all`, authors `listOf("ExtremeBoy")`, serta ikon domain situs.
- Gunakan ekstraktor bersama yang kompatibel terlebih dahulu. Bila diperlukan
  resolver khusus, tempatkan di `lib/xvideosextractor/` dengan paket
  `com.moviro.lib.xvideosextractor` dan tambahkan dependency hanya pada pemakai.
  Ikuti auto-discovery; jangan mengubah `settings.gradle.kts` untuk registrasi.
- Seluruh konten provider wajib masuk kategori NSFW: metadata
  `tvTypes = listOf("NSFW")`, `supportedTypes = setOf(TvType.NSFW)`, dan tipe
  respons katalog, pencarian, rekomendasi, serta detail semuanya `TvType.NSFW`.

## 2. Fitur katalog lengkap

Implementasikan fitur yang didukung situs dan dapat ditampilkan melalui API
CloudStream: beranda terbaru, populer/best, kategori/tag, pencarian, pagination,
detail video, dan rekomendasi terkait. Adaptasikan fitur toolkit ke kemampuan
aplikasi; jangan menambahkan menu yang tidak bekerja atau stub hasil kosong.

- Ikuti pemetaan halaman toolkit, termasuk indeks halaman pencarian yang dapat
  berbeda dengan indeks halaman beranda. `hasNext` mengikuti bukti respons.
- Pertahankan judul, poster, URL detail, durasi, tag, uploader/channel, dan
  metadata lain jika tersedia serta didukung model CloudStream.
- Normalisasikan URL relatif, entity HTML, encoding query, bentuk ID/URL video,
  serta hasil duplikat. Abaikan kartu iklan dan entri tanpa URL video valid.
- Detail harus menghasilkan data playback yang dapat dipakai `loadLinks`;
  dukung membuka URL detail secara langsung, bukan hanya dari beranda.
- Tangani hasil kosong, konten dihapus, timeout, redirect, dan challenge dengan
  pesan bermakna. Jangan menyamarkan error jaringan sebagai katalog kosong.
- Fitur download/komentar toolkit hanya diadaptasikan bila API aplikasi memang
  mendukungnya; prioritaskan katalog, preferensi konten, dan playback lengkap.

## 3. Pengaturan jenis konten melalui cookie

Tambahkan pengaturan extension yang benar-benar bisa dibuka dari pengaturan
plugin CloudStream menggunakan pola `openSettings` yang sudah ada di repo.

- Sediakan pilihan **Straight** (default), **Gay**, **Lesbian**, dan **Trans**
  sesuai mode toolkit/situs yang terverifikasi. Simpan preferensi secara persisten
  dengan penyimpanan privat aplikasi dan pulihkan ketika plugin dimuat ulang.
- Pergantian konten wajib menggunakan sesi/cookie situs, bukan sekadar mengganti
  judul section atau memfilter hasil secara lokal. Pelajari `setOrientation`,
  `CookieJar`, dan `request` pada toolkit, termasuk POST
  `/switch-sexual-orientation/<mode>/<from>`, header, redirect, dan `Set-Cookie`.
  Verifikasi perilaku sebenarnya untuk setiap mode; dokumentasikan bila suatu
  mode juga memerlukan jalur tag khusus seperti pada toolkit.
- Gunakan cookie preferensi dari sesi publik yang diperoleh lewat request situs.
  Tidak perlu login pribadi atau cookie akun premium. Jangan menyalin cookie
  contoh, hardcode token, atau meminta kredensial pengguna.
- Pertahankan semua cookie sesi yang relevan sepanjang redirect dan request
  berikutnya, dengan cakupan domain/path/expiry yang benar. Jangan memecah
  `Set-Cookie` secara naif pada koma, karena atribut Expires mengandung koma.
- Perubahan pilihan harus memengaruhi beranda, pencarian, kategori/tag, populer,
  dan rekomendasi sejauh situs mendukungnya. Jangan menjanjikan filter mutlak
  jika situs tidak menyediakan kontrak tersebut; jelaskan batasnya di hasil.
- Sinkronkan cookie dan preferensi saat pergantian mode selesai. Tangani request
  bersamaan agar respons dari mode lama tidak menimpa sesi baru; pisahkan atau
  invalidasi cache berdasarkan mode. Pilihan tersimpan harus diterapkan kembali
  bila sesi kedaluwarsa atau setelah aplikasi dimulai ulang.
- Jangan mengirim cookie situs ke domain CDN/host lain tanpa kebutuhan yang
  terbukti. Jangan mencetak cookie, token, atau signed URL ke log/fixture.

## 4. Playback wajib diverifikasi

Port parser player toolkit, termasuk `setVideoHLS`, `setVideoUrlHigh`, dan
`setVideoUrlLow` serta fallback yang benar-benar didukung. Jangan mengembalikan
URL halaman HTML sebagai stream dan jangan menebak URL kualitas lain.

- Keluarkan HLS beserta kualitas dari playlist yang tersedia, dan MP4 high/low
  sebagai alternatif jika ada. Gunakan tipe `ExtractorLink` yang tepat serta
  label/kualitas akurat; jangan menyamakan semua link menjadi format generik.
- Pertahankan signed query, encoding, referer, User-Agent, serta header/cookie
  yang memang diperlukan server sampai callback player. Resolusi URL relatif
  playlist/varian/segmen harus mempertahankan kontrak URL server.
- Gunakan fallback ketika salah satu sumber gagal tanpa membuang sumber lain
  yang valid. Jangan memakai cache URL stream bertanda tangan tanpa batas waktu.
- Uji beberapa video publik yang tersedia, termasuk sampel tiap mode jika
  memungkinkan. Untuk HLS, periksa master/media playlist dan akses segmen;
  untuk MP4, periksa respons media dengan request Range terbatas (200/206 sesuai
  perilaku server). HTTP 200 yang ternyata HTML/challenge bukan bukti stream valid.
- Bila pengujian player Moviro tersedia, buktikan playback pada player. Bedakan
  hasil ekstraksi URL, probe jaringan, dan playback nyata dalam laporan; jangan
  mengklaim stream berfungsi hanya karena kompilasi atau parsing berhasil.
- Jangan mengunduh video penuh untuk verifikasi. Jika situs/CDN diblokir oleh
  lingkungan, catat tahap dan error persisnya tanpa mengklaim playback lulus.

## 5. Perbaiki kegagalan build Okru yang tidak sinkron

Diagnosis berdasarkan output compiler terlebih dahulu; istilah "tidak sinkron"
belum membuktikan penyebab tertentu. Periksa library aktif
`lib/okruextractor/`, `lib/core`, `lib/playlistutils`, semua import/call site,
registrasi plugin, dependency langsung/transitif, serta riwayat Git terkait.

- Cari ketidaksesuaian signature/constructor, `ExtractorApi` versus resolver
  `StreamExtractor`, tipe hasil/callback, visibilitas dependency, atau duplikasi
  class. Perbaiki penyebab yang terbukti pada kode aktif dan seluruh pemakainya.
- Jangan memaksa build hijau dengan menghapus Okru, menonaktifkan provider/task,
  mengganti hasil dengan stub, atau mengembalikan implementasi lama secara utuh.
- Sebelum menyatukan varian, catat perilaku yang harus dipertahankan: metadata
  object/string, URL embed/video, MP4 seluruh kualitas, HLS/DASH, fallback lama,
  signed query, header/referer, subtitle/audio jika ada. Bandingkan sumber aktif,
  riwayat, dan semua pemakai sesuai aturan migrasi di `AGENTS.md`.
- Pertahankan adapter/fallback untuk kontrak yang berbeda. Tambahkan regression
  fixture/test untuk perbedaan protokol yang disentuh dan cek request serta
  callback, bukan hanya parser. Gunakan data offline yang disanitasi.
- Catat keputusan dan kompatibilitas di `lib/MIGRATION.md`; perbarui
  `lib/README.md` bila API integrasi berubah. Naikkan versi setiap provider yang
  perilaku atau artefaknya berubah melalui dependency langsung/transitif.

## 6. Verifikasi dan kriteria selesai

Tambahkan test bermakna berbasis fixture untuk parser listing/detail/player,
pagination, URL/encoding, pergantian mode dan cookie termasuk redirect/expiry,
serta keluaran playback/header/fallback. Gunakan pola test library yang tersedia.
Jalankan test library terdampak yang mempunyai suite, termasuk dependensi
bersama Okru bila ikut berubah.

Build satu modul saat iterasi, lalu wajib jalankan build penuh:

```bash
chmod +x gradlew
./gradlew --no-daemon :all:xvideos:make
./gradlew --no-daemon make makePluginsJson
```

Pastikan seluruh library ikut terkompilasi, `.cs3` XVideos terbentuk, kode/aset
library transitif ikut dikemas, dan `build/plugins.json` berupa JSON array valid
berisi provider saja. Pastikan entri XVideos benar-benar berkategori NSFW.

Jalankan `git diff --check`, tinjau diff, dan bandingkan status akhir dengan
status awal. Jangan menyertakan artefak/cache, kredensial, konfigurasi SDK lokal,
atau perubahan pengguna yang tidak terkait ke hasil tugas. Pertahankan scraper
referensi dan jangan mengubah `.github/workflows/build.yml` maupun direktori
internal agent yang dilindungi aturan repo.

Laporan akhir wajib menyebutkan fitur yang selesai, cara memakai pengaturan
mode berbasis cookie, akar masalah dan perbaikan Okru, provider yang versinya
naik, perintah serta hasil build/test, hasil probe stream per format/mode,
dan batasan yang belum terverifikasi. Jika build atau akses situs terhalang,
laporkan penyebab nyata dan pekerjaan tersisa; jangan menyatakan lulus tanpa
hasil eksekusi.

<freebuff>