# Tugas Codex: periksa ulang sumber video preview Xhamster

Periksa ulang implementasi Xhamster dan scraper `xhamster-toolkit.js` di root
repo. Seharusnya scraper sudah memiliki field `preview` yang berisi link video
preview. Temukan sumber aslinya dan pastikan link tersebut dipetakan menjadi
metadata opsional `videoPreview` pada kartu beranda, pencarian, dan rekomendasi.

- Baca `AGENTS.md`, periksa status Git, dan pertahankan perubahan pengguna.
  Pelajari toolkit, parser/model/session Kotlin, serta `toSearchResponse()`
  provider aktif sebelum mengubah apa pun.
- Telusuri `parseCard`, atribut `data-previewvideo`, `mapThumbItem`,
  `previewThumbURL`, `trailerURL`, serta output `preview` dan pemanggilnya.
  Bedakan video preview dari gambar thumbnail/sprite dan video penuh. Jangan
  menganggap nama field atau ekstensi URL saja membuktikan jenis medianya.
- Jika sumber preview belum ditemukan, hasilnya kosong, atau bukti yang ada
  belum cukup, **lakukan scraping ulang situs menggunakan Chromium**. Periksa
  DOM, data JavaScript/JSON, dan DevTools Network saat kartu diarahkan pointer
  atau preview dipicu. Periksa beranda, pencarian, dan rekomendasi; temukan
  request media preview, respons, serta referer/header yang diperlukan.
  Jangan menyimpulkan situs tidak memiliki preview hanya dari HTML awal atau
  halaman yang terkena challenge. Gunakan halaman publik tanpa login pribadi.
- Verifikasi URL kandidat dengan respons media sebenarnya. Jika preview video
  yang valid tidak berekstensi `.mp4`/`.webm`, jangan menolaknya hanya karena
  ekstensi; sesuaikan parser berdasarkan bukti protokol/format aktual.
- Pisahkan dua pemeriksaan: apakah situs menyediakan link preview, dan apakah
  API kartu meneruskannya ke aplikasi. Adanya `preview` di toolkit tidak otomatis
  berarti `SearchResponse` memiliki field `videoPreview`. Periksa dependency/API
  yang benar-benar dipakai dan telusuri data sampai kartu aplikasi. Bila API
  belum mendukung field tersebut, dokumentasikan perubahan model/builder/DTO
  aplikasi yang diperlukan dan batas implementasi repo ini secara konkret.
- `videoPreview` adalah field tambahan terpisah dari judul, thumbnail, dan URL
  detail. Isi hanya jika item memang menyediakan video preview valid; jika
  tidak, biarkan tidak ada/null. Jangan mengganti thumbnail, mengarang URL,
  memasukkan preview ke field lain, atau memakai preview sebagai playback penuh.
- Pertahankan pagination pencarian, mode, cookie, metadata, dan playback yang
  sudah bekerja. Jangan menambah request detail per kartu untuk preview.
  Perbaiki scraper/parser dan pemetaan yang diperlukan berdasarkan temuan.
  Jika library berubah, ikuti audit migrasi dan bump versi provider terdampak
  sesuai `AGENTS.md`. Jangan menimpa toolkit dengan implementasi lama.
- Tambahkan fixture tersanitasi dan regression test untuk sumber preview yang
  ditemukan, kasus tanpa preview, serta ketiga jalur kartu. Jangan menyimpan
  cookie, token, atau URL bertanda tangan aktif di Git. Untuk perubahan kode,
  jalankan test terkait dan `./gradlew --no-daemon make makePluginsJson`.
- Jangan mengubah workflow atau file prompt, menambahkan marker pemicu sesi,
  atau mengklaim berhasil tanpa bukti. Laporkan sumber field, alur pemetaan,
  hasil inspeksi Chromium, hasil test/build, dan kendala API/aplikasi. Jika
  Chromium tidak tersedia atau akses situs gagal, jelaskan keterbatasannya;
  jangan menganggapnya bukti bahwa preview tidak ada.

<codex>