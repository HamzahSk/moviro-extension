# Tugas Codex: Migrasi seluruh ekstensi ke format CloudStream 3 Moviro

## Instruksi awal untuk Codex di GitHub Actions

Kamu menjalankan tugas ini melalui `.github/workflows/codex.yml` di checkout
repository pada runner GitHub Actions, bukan sesi chat interaktif lokal.

1. **Baca seluruh `AGENTS.md` di root repository terlebih dahulu sebelum
   menjalankan tugas atau mengubah file apa pun.** Baca juga `AGENTS.md` yang
   berlaku di subdirektori tujuan, jika ada, dan patuhi aturan yang relevan.
2. Setelah itu, baca konfigurasi Gradle root, `lib/README.md`, dan
   `lib/MIGRATION.md`, lalu periksa status Git serta hasil pekerjaan yang sudah ada.
3. Kerjakan tugas secara mandiri sampai selesai. Untuk keputusan teknis rutin,
   gunakan aturan repository dan bukti kode; jangan menunggu balasan interaktif
   yang tidak tersedia di workflow. Jika informasi penting tidak tersedia,
   catat kendalanya dan lanjutkan bagian lain yang dapat dikerjakan dengan benar.
4. Workflow menyiapkan JDK 17 dan Android SDK 33. Periksa toolchain yang tersedia
   dan gunakan Gradle Wrapper untuk build plugin sesuai `AGENTS.md`.
5. Sesi dapat dilanjutkan otomatis setelah kegagalan atau timeout. Saat resume,
   baca ulang aturan dan prompt terbaru, periksa perubahan serta checkpoint yang
   tersedia, lalu lanjutkan pekerjaan tersisa tanpa mengulang pekerjaan yang
   selesai atau membatalkan perubahan yang benar.
6. Tinggalkan hasil perubahan di working tree untuk dikumpulkan workflow sebagai
   artifact. Jangan melakukan commit, push, atau mengubah marker aktivasi sesi.
   Berikan ringkasan akhir yang jelas beserta hasil verifikasi dan kendala nyata.

Kerjakan migrasi sampai selesai, bukan hanya membuat rencana atau contoh
satu provider.

## Tujuan dan cakupan

Migrasikan seluruh ekstensi yang ada di folder `source/` ke struktur dan
konvensi **CloudStream 3 Moviro** pada repo ini. Folder tersebut adalah bahan
migrasi, bukan struktur modul final. Inventarisasi seluruh isinya terlebih
 dahulu agar tidak ada provider, variasi bahasa, atau ekstraktor terlewat.

- Provider final berada di `src/<lang>/<nama-provider>/`.
- Semua ekstraktor stream dan resolver host yang dimigrasikan berada di
  `lib/<modul>/`, dapat dipakai bersama oleh berbagai provider.
- Hilangkan fitur donation dari bahan migrasi maupun hasil migrasinya.
- Gabungkan ekstraktor yang sama menjadi implementasi terbaik yang menjaga
  kemampuan masing-masing versi.
- Pertahankan provider yang sudah ada dan kompatibilitas CloudStream 3.

Jangan mengubah `AGENTS.md` untuk membahas folder bahan migrasi. Tugas ini
mengizinkan pembersihan komponen donation di `source/`, tetapi tidak
mengizinkan penghapusan seluruh folder atau bahan migrasi lainnya.

## 1. Inventarisasi dan pemetaan

1. Periksa status Git awal dan pertahankan perubahan pengguna yang sudah ada.
2. Temukan seluruh modul, class provider, entry point plugin, metadata bahasa,
   ekstraktor, resolver, aset runtime, dependency, dan komponen donation di
   `source/`. Jangan mengandalkan daftar nama yang ditulis manual.
3. Bandingkan dengan provider di `src/` dan library di `lib/` yang sudah ada.
   Provider yang sama, misalnya Movy, harus digabungkan ke modul yang ada;
   jangan membuat plugin duplikat hanya karena nama paket atau kapitalisasi berbeda.
4. Catat pemetaan asal → modul tujuan dan status setiap provider dalam
   `MIGRATION.md` di root. Untuk ekstraktor, perbarui `lib/MIGRATION.md`.
   Sertakan alasan penggabungan, fitur yang dipertahankan, dan kendala nyata.
5. Jika ada modul utilitas yang bukan provider, klasifikasikan berdasarkan
   pemakaiannya; jangan menerbitkannya sebagai provider kosong.

## 2. Format provider Moviro

- Gunakan struktur `src/<lang>/<nama-ternormalisasi>/build.gradle.kts` serta
  `src/main/kotlin/com/moviro/<Nama>.kt` dan `<Nama>Plugin.kt` di dalam modul.
- Nama folder huruf kecil, kata dipisahkan `-`. Folder bahasa mengikuti
  `cloudstream.language` yang benar berdasarkan isi provider: `id`, `en`,
  atau `all`. Jangan memaksakan provider berbahasa lain menjadi bahasa Indonesia;
  gunakan kode bahasa CloudStream yang sesuai bila diperlukan.
- Paket provider dan entry point plugin adalah `com.moviro`.
- Provider menggunakan `MainAPI`; entry point menggunakan
  `@CloudstreamPlugin`, `Plugin`, dan `registerMainAPI(...)`.
- Metadata mengikuti `AGENTS.md`: modul baru `version = 2`, authors
  `listOf("ExtremeBoy")`, bahasa yang benar, `status`, `tvTypes`, dan `iconUrl`.
  Tetapkan status berdasarkan kondisi nyata, jangan mengklaim stabil tanpa verifikasi.
- Untuk provider yang sudah ada, naikkan versi integer bila perilaku atau
  artefak berubah. Jangan menurunkan versi yang sudah lebih tinggi.
- Pertahankan fitur katalog, pencarian, detail, episode, pagination, subtitle,
  pilihan server, dan tipe media yang tersedia pada implementasi asal.
- Adaptasikan API dan model yang tidak kompatibel ke API CloudStream 3.
  Jangan membawa framework, namespace, atau build system proyek asal.
- Ikuti auto-discovery yang sudah ada; jangan mengubah `settings.gradle.kts`
  hanya untuk mendaftarkan modul baru dan jangan menyalin Gradle Wrapper,
  repository Maven lokal, atau konfigurasi build asal ke root repo ini.

## 3. Ekstraktor stream wajib di `lib/`

- Tempatkan kode ekstraksi URL video, parsing player, dekripsi host, unpacker,
  dan resolver stream bersama di `lib/<modul>/src/main/kotlin/com/moviro/lib/<paket>/`.
  Provider menyimpan logika katalog dan meneruskan URL/payload ke library.
- Gunakan modul library yang sudah ada bila cocok. Library baru mengikuti
  konfigurasi Android library repo dan paket `com.moviro.lib.<paket>`.
- Gunakan `ExtractorApi` dengan callback `ExtractorLink`/`SubtitleFile`, atau
  resolver bersama yang mengikuti pola library Moviro saat ini.
- Daftarkan ekstraktor dengan `registerExtractorAPI(...)` bila diperlukan;
  resolver langsung boleh dipanggil provider sesuai API-nya.
- Tambahkan `implementation(project(":lib:<modul>"))` hanya pada pemakai yang
  membutuhkan. Jangan membuat dependency library ke provider atau siklus dependency.
- Library tidak memiliki entry point plugin, metadata rilis provider, atau
  entri sendiri di `plugins.json`.
- Pertahankan referer, cookie, header, kualitas, HLS/DASH, MP4, subtitle, track
  audio, fallback, serta algoritme dekripsi yang diperlukan.
- Letakkan aset runtime di `src/main/resources` library dan pastikan kode
  library transitif serta asetnya benar-benar dikemas dalam `.cs3`.
- Gunakan dependency yang sudah tersedia; dependency tambahan memerlukan alasan
  teknis yang dicatat. Jangan menambahkan dependency seluruh aplikasi asal.

## 4. Gabungkan ekstraktor duplikat dengan versi terbaik

Bandingkan berdasarkan host/domain, alias, pola URL, dan algoritme, bukan
sekadar nama file atau class. Bandingkan implementasi di `source/`, `lib/`,
dan ekstraktor lokal pada provider yang terkait.

- Pilih implementasi dasar yang paling kompatibel dan lengkap, lalu gabungkan
  perbaikan serta kemampuan unik dari versi lain. Versi paling baru atau file
  paling panjang tidak otomatis paling baik.
- Pertahankan variasi domain, format URL, subtitle/audio, header, kualitas,
  dekripsi, dan fallback yang masih diperlukan. Hindari menimpa implementasi
  yang lebih baik dengan versi lebih sederhana.
- Jangan menggabungkan host berbeda hanya karena nama class-nya mirip.
- Perbarui seluruh import, pemanggil, registrasi plugin, dan dependency Gradle.
  Hapus implementasi runtime duplikat setelah pemakainya sudah dialihkan.
- Catat implementasi yang dipertahankan dan alasan keputusan di
  `lib/MIGRATION.md`. Jika library bersama berubah, periksa seluruh provider
  pemakai, termasuk pemakai transitif, dan naikkan versi yang terdampak.

## 5. Hapus fitur donation

Hapus komponen donation di `source/` dan jangan membawanya ke hasil migrasi:
`DonationManager`, `DonationDialogFragment`, pemanggilan dialog/banner/popup,
menu atau tombol donasi, tautan pembayaran khusus donasi, penyimpanan preferensi,
resource, serta dependency yang hanya dipakai untuk fitur tersebut.

Telusuri juga entry point plugin, manifest, layout, string, dan konfigurasi
Gradle agar tidak ada referensi rusak setelah penghapusan. Pertahankan kode
bersama yang masih diperlukan fitur streaming. Jangan menghapus LICENSE,
NOTICE, atribusi hak cipta, atau informasi lisensi dengan alasan donation.

## 6. Verifikasi dan penyelesaian

1. Build satu provider atau test library terkait selama iterasi. Tambahkan atau
   perbarui test yang bermakna untuk parsing, dekripsi, dan penggabungan perilaku
   ekstraktor; gunakan fixture tanpa kredensial pribadi.
2. Jalankan build penuh setelah seluruh migrasi:

   ```bash
   chmod +x gradlew
   ./gradlew --no-daemon make makePluginsJson
   ```

3. Jalankan `testDebugUnitTest` library yang terdampak dan mempunyai suite test.
4. Pastikan setiap provider tujuan terdaftar, menghasilkan `.cs3`, dan masuk
   ke `build/plugins.json` yang valid sebagai JSON array. Library tidak boleh
   muncul sebagai plugin rilis.
5. Periksa isi artefak yang relevan untuk memastikan ekstraktor, dependency
   runtime, dan aset yang diperlukan ikut dikemas. Build sukses saja tidak
   membuktikan streaming berhasil; laporkan pengujian situs yang benar-benar dilakukan.
6. Pastikan tidak ada referensi donation yang aktif atau referensi paket/API
   asal yang tidak kompatibel pada hasil migrasi. Periksa pula pembersihan
   donation di `source/` tanpa menghapus bahan migrasi lain.
7. Cocokkan inventaris dengan hasil akhir: setiap provider memiliki tujuan
   atau alasan kendala yang konkret. Jangan mengganti fitur dengan stub,
   hasil kosong, atau TODO hanya untuk meloloskan kompilasi.
8. Jalankan `git diff --check` dan tinjau status Git. Pertahankan workflow rilis,
   perubahan pengguna, dan file lain yang tidak terkait. Jangan commit artefak
   build/cache, jangan mengubah branch `builds`, dan jangan menambahkan marker
   pemicu sesi agent baru.

Jika build, akses situs, atau migrasi tertentu terhalang lingkungan, catat
perintah, error, dan modul terdampak secara spesifik. Selesaikan pekerjaan lain
 yang masih memungkinkan; jangan mengklaim seluruh tugas selesai atau seluruh
provider berfungsi sebelum ada buktinya.

Ringkasan akhir harus menyebutkan provider yang dimigrasikan/digabung,
library ekstraktor yang ditambah atau diperbaiki, keputusan deduplikasi,
pembersihan donation, hasil build/test, dan kendala yang tersisa.

<codex>
