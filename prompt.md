# Tugas Freebuff: perbaiki pengaturan source XVideos yang sederhana

## Konteks dan batas pekerjaan

Tugas pada prompt sebelumnya sudah selesai. Jangan membuat ulang provider
XVideos atau mengulang pekerjaan Okru. Pekerjaan lanjutan ini khusus membuat
pengaturan source XVideos benar-benar bisa dibuka dan dipakai di Moviro /
CloudStream 3 untuk memilih preferensi konten default beserta cookie sesinya.

Baca `AGENTS.md`, periksa status Git awal dan riwayat perubahan terkait, lalu
pertahankan seluruh perubahan pengguna. Kerjakan implementasi sampai selesai,
bukan hanya rencana. Jangan commit, push, mengubah workflow, atau menambahkan
marker aktivasi sesi. Jangan mengembalikan file source yang sudah dihapus pengguna.

## Pelajari contoh IndStream terlebih dahulu

Baca implementasi di folder `source/IndStream/`, terutama:

- `src/main/kotlin/com/indstream/IndStreamPlugin.kt`: inisialisasi settings dan
  pemasangan callback `openSettings` pada plugin.
- `src/main/kotlin/com/indstream/Settings.kt`: penyimpanan privat aplikasi,
  pemulihan preferensi, dan penghubung ke UI settings.
- `src/main/kotlin/com/indstream/SettingsUi.kt`: cara membuka dialog pengaturan,
  membuat kontrol pilihan, serta menghubungkan interaksi UI ke preferensi.

Path di atas relatif terhadap `source/IndStream/`. Pelajari juga konfigurasi
build/resource yang relevan jika diperlukan. IndStream hanya referensi pola
integrasi, bukan kode untuk disalin seluruhnya atau provider baru untuk didaftarkan.
Setting IndStream sangat kompleks; buat versi minimal yang sesuai kebutuhan
XVideos. Tidak perlu fitur server, API key, AI, playlist, akun, atau banyak tab.

## Diagnosis kode aktif

Periksa kode produksi berikut sebelum mengedit:

- `src/all/xvideos/src/main/kotlin/com/moviro/XvideosPlugin.kt`
- `src/all/xvideos/src/main/kotlin/com/moviro/XvideosPreferences.kt`
- `src/all/xvideos/src/main/kotlin/com/moviro/Xvideos.kt`
- `lib/xvideosextractor/`, termasuk mode, session, cookie jar, dan test-nya.

Saat prompt ini ditulis, `openSettings` dan dialog pilihan di
`XvideosPreferences.show` sudah ada, tetapi pengguna melaporkan pengaturan source
belum tersedia/berfungsi. Telusuri penyebab sebenarnya: jalur pembukaan dari
aplikasi, context/lifecycle dialog, thread UI, visibilitas kontrol pilihan,
penyimpanan, dan penerapan sesi. Jangan menganggap adanya callback membuktikan
UI sudah berfungsi. Periksa juga kombinasi `setMessage` dan
`setSingleChoiceItems` pada dialog saat ini; pastikan daftar pilihan benar-benar
tampil. Jangan menelan kegagalan hingga pengguna hanya melihat tidak ada respons.

## Hasil yang diminta

1. Pengaturan dapat dibuka lewat tombol settings plugin/source XVideos di
   Moviro / CloudStream. Gunakan mekanisme `openSettings` yang kompatibel dengan
   API proyek, dengan pola integrasi IndStream yang disederhanakan.
2. Cukup satu dialog/halaman kecil bertajuk “Preferensi konten” dengan satu
   pilihan aktif: **Straight**, **Gay**, **Lesbian**, dan **Trans** sesuai mode
   yang sudah ada. Tambahan pilihan hanya jika dukungan situs terbukti.
   Straight menjadi default untuk instalasi baru atau nilai tersimpan tidak valid;
   jangan menimpa preferensi valid pengguna lama saat pembaruan.
3. Pilihan saat ini terlihat jelas. Gunakan radio/list pilihan tunggal atau
   kontrol sederhana sejenis, dengan aksi simpan/tutup yang jelas. Tampilkan
   penjelasan singkat yang mudah dipahami, tanpa detail protokol/cookie teknis.
   Jaga agar mudah dipakai di ponsel maupun navigasi remote Android TV.
4. Simpan preferensi secara persisten di penyimpanan privat aplikasi; pilihan
   tetap sama setelah dialog dibuka ulang, plugin dimuat ulang, dan aplikasi
   dimulai ulang. Pertahankan/migrasikan key preferensi lama jika berubah.
5. Pilihan tersebut menjadi mode default provider dan dasar sesi/cookie untuk
   request selanjutnya. Ini bukan sekadar mengganti label atau memfilter kartu
   hasil secara lokal. Terapkan pada beranda, pencarian, populer, kategori/tag,
   detail dan rekomendasi sejauh kontrak situs mendukungnya.
6. Saat pilihan berubah, perbarui sesi/cookie melalui mekanisme publik situs yang
   sudah ada. Jangan meminta pengguna memasukkan cookie atau login pribadi.
   UI tetap responsif: network di coroutine IO, perubahan UI di main thread,
   dan scope memiliki lifecycle yang jelas. Tampilkan status gagal yang singkat
   bila sinkronisasi gagal dan coba lagi pada request berikutnya menggunakan
   pilihan tersimpan; jangan mengklaim cookie sudah berhasil diperbarui.
7. Pulihkan dan terapkan preferensi sebelum request pertama setelah restart;
   jika sesi kedaluwarsa, bangun kembali sesi sesuai pilihan. Cegah request lama
   atau pergantian pilihan cepat menimpa mode/cookie terbaru. Invalidasi cache
   yang relevan agar mode sebelumnya tidak terus ditampilkan. Periksa section
   `mode:*` yang ada agar request section tidak diam-diam mengubah default
   tersimpan atau meninggalkan sesi dalam mode berbeda untuk request berikutnya.

## Pertahankan kontrak situs dan playback

Gunakan implementasi aktif sebagai sumber perilaku produksi. Periksa toolkit
`xvideos-toolkit.js` bila membutuhkan bukti tambahan; jangan mengarang nama cookie,
endpoint, nilai mode, atau selector.

Kode saat ini membedakan Lesbian sebagai listing tag (`/tags/lesbian`), bukan
mode yang diterima endpoint switch orientation. Verifikasi dan pertahankan
perbedaan ini: simpan pilihan Lesbian di preferensi aplikasi, gunakan jalur
listing dan orientasi sesi dasar yang sesuai implementasi terverifikasi, dan
jangan membuat cookie Lesbian atau memanggil endpoint yang tidak didukung.
Jelaskan batas dukungan untuk pencarian/rekomendasi bila diperlukan; jangan
menjanjikan semua hasil pasti sesuai preferensi jika situs tidak menjaminnya.

Pertahankan cookie sesi lain, aturan domain/path/expiry, redirect, dan parsing
`Set-Cookie` yang benar. Jangan membocorkan cookie ke domain CDN/host lain atau
ke log. Jangan merusak playback HLS/MP4, signed query, kualitas, header, referer,
subtitle/audio, maupun klasifikasi NSFW. Hindari refactor ekstraktor yang tidak
berkaitan; jika library berubah, ikuti aturan migrasi dan kompatibilitas repo.

## Verifikasi dan kriteria selesai

- Tambahkan/perbarui regression test bermakna untuk penerapan mode default,
  pergantian mode, pemulihan sesi, cookie, dan race/fallback yang disentuh.
  Gunakan fixture offline tersanitasi; jangan menambah tooling web atau test
  yang hanya menyalin implementasi.
- Jika lingkungan aplikasi tersedia, uji membuka settings dari plugin, seluruh
  pilihan terlihat, pilihan tersimpan saat dibuka ulang/restart, pergantian cepat,
  dan request berikutnya menggunakan sesi yang sesuai. Bedakan pengujian UI nyata
  dengan inspeksi kode; kompilasi saja bukan bukti UI berfungsi. Bila tidak ada
  perangkat/emulator, laporkan keterbatasan dan langkah uji manual yang tersisa.
- Naikkan integer `version` provider XVideos di `build.gradle.kts`. Jika perubahan
  library memengaruhi artefak provider lain, periksa seluruh dependency transitif
  dan naikkan versi provider terdampak sesuai `AGENTS.md`.
- Jalankan test library terkait, setidaknya
  `./gradlew --no-daemon :lib:xvideosextractor:testDebugUnitTest` bila library
  tersebut disentuh, kemudian build penuh wajib:

  ```sh
  chmod +x gradlew
  ./gradlew --no-daemon make makePluginsJson
  ```

- Pastikan `build/plugins.json` valid dan hanya memuat provider; jangan masukkan
  artefak build, cache, atau konfigurasi SDK lokal ke perubahan.
- Jalankan `git diff --check`, tinjau diff, dan pastikan perubahan tugas hanya
  menyentuh file relevan tanpa menyertakan perubahan pengguna sebelumnya.
- Laporan akhir: penyebab settings sebelumnya tidak berfungsi yang berhasil
  dibuktikan, file yang diubah, cara membuka/memakai settings, perilaku preferensi
  dan cookie termasuk batas Lesbian, hasil test/build, serta kendala verifikasi.
  Jangan mengklaim test/build/UI berhasil tanpa hasil eksekusi.

<freebuff>