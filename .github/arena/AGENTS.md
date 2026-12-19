# Panduan Arena Agent — moviro-extension

Instruksi khusus untuk Arena Agent yang mengerjakan repository ini. Ikuti juga `../../AGENTS.md` untuk konteks arsitektur, build, dan aturan khusus project. Jika ada konflik, instruksi user dan kebijakan branch Arena yang aktif menjadi prioritas.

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
