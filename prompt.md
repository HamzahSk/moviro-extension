# Tugas Codex: tambahkan video preview dan pagination XVideos

Lanjutkan dukungan katalog XVideos agar kartu dapat meneruskan video preview
opsional dan pencarian dapat berpindah halaman seperti provider Xhamster. Audit
terlebih dahulu xvideos-toolkit.js di root sebagai sumber pembanding perilaku,
lalu cocokkan dengan parser/session/provider Kotlin aktif. Implementasikan sampai
semua jalur yang dapat diverifikasi selesai; jangan berhenti pada rencana.

## Audit sebelum mengubah

- Baca AGENTS.md, lib/README.md, dan lib/MIGRATION.md; periksa status Git
  di setiap repo yang disentuh. Pertahankan perubahan lokal pengguna dan jangan
  memasukkannya ke scope tugas.
- Tinjau xvideos-toolkit.js, src/all/XVideos, seluruh
  lib/xvideosextractor, fixture/test yang ada, sejarah Git yang relevan,
  dependency serta semua call site. Catat perilaku aktif yang harus dipertahankan.
- Telusuri toolkit secara spesifik: parser kartu/listing, field preview atau
  atribut preview, rekomendasi, fungsi URL listing/pencarian, rute /?k=&p=,
  halaman /new/<n>, mode (straight/gay/lesbian/trans), dan pemanggil setiap
  fungsi. Gunakan rg untuk menemukan implementasi; jangan mengasumsikan nama
  fungsi berdasarkan tugas ini.
- Bedakan video preview dari poster, sprite/thumbnail animasi, trailer detail,
  dan stream penuh. Jangan menerima field hanya berdasarkan nama atau akhiran
  ekstensi URL. Pertahankan URL absolut, query bertanda tangan, dan header yang
  benar-benar diperlukan.

## Pastikan preview dari situs sampai ke kartu aplikasi

- Periksa apakah listing publik beranda, pencarian, dan rekomendasi memang
  menyediakan URL video preview, dari HTML/atribut, JSON awal, atau API. Catat
  sumber field dan perbedaan antar jalur.
- Jika sumber tidak ditemukan atau bukti belum cukup, periksa situs publik
  dengan Chromium: DOM, data JavaScript/JSON, dan Network saat kartu diarahkan
  pointer atau preview dipicu. Uji beranda, pencarian, dan rekomendasi. Periksa
  respons media serta Referer/User-Agent/header yang diperlukan. Jangan
  menyimpulkan preview tidak ada hanya dari HTML awal atau halaman challenge;
  jangan memakai login pribadi atau melewati age/access wall.
- Verifikasi kandidat dengan respons media aktual bila akses memungkinkan.
  Format tanpa ekstensi .mp4/.webm tetap dapat diterima bila MIME/protokol
  membuktikan itu video. Jika situs membatasi inspeksi, pertahankan fallback
  kompatibel, catat batas bukti, dan jangan mengarang URL.
- Ikuti metadata secara terpisah dari judul, poster, URL detail, dan playback:
  gunakan metadata opsional videoPreview (dan header preview terpisah jika
  perlu), hanya untuk video valid. Tanpa preview harus tetap null/tidak ada.
  Jangan menaruh preview di poster/header poster, URL detail, trailer detail,
  atau sumber loadLinks.
- Telusuri apakah aplikasi Moviro yang tersedia di ../Freepi-Agent menerima
  getter ekstensi getVideoPreview() dan, jika diperlukan,
  getVideoPreviewHeaders(). Periksa mapper kartu, model/cache, serta UI preview
  yang sudah ada. Sambungkan melalui kontrak generik yang kompatibel dengan
  provider lain; jangan menambahkan parsing XVideos ke aplikasi. Jika repo
  aplikasi tidak tersedia atau kontraknya berbeda, dokumentasikan batas dan
  perubahan konkret yang diperlukan. Jangan klaim preview tampil di aplikasi
  hanya karena parser/provider menghasilkan field.

## Implementasikan pagination tanpa merusak katalog

- Bandingkan kontrak pagination toolkit dengan implementasi Kotlin untuk
  beranda/section dan pencarian. Tujuannya setara dengan pagination Xhamster:
  search(query, page) harus meminta halaman yang benar, mempertahankan query,
  mode dan state cookie, melaporkan hasNext berdasarkan bukti sumber, dan
  mengembalikan hanya halaman yang diminta tanpa mengunduh semua halaman.
- Gunakan API resmi CloudStream yang ada di dependency aktual, termasuk
  MainAPI.search(query, page) dan pembungkus newSearchResponseList(...) jika
  sesuai. Pertahankan pencarian lama halaman pertama. Jangan menghitung hasNext
  hanya dari jumlah kartu bila metadata pagination tersedia.
- Pertahankan aturan rute XVideos yang berbeda: beranda/mode memakai indeks
  path yang sesuai, sementara pencarian memakai parameter p yang indeksnya
  mungkin 0-based. Verifikasi terhadap toolkit, fixture, dan respons; jangan
  menyamakan rute pencarian dengan /new/<n> tanpa bukti.
- Pastikan cursor aplikasi atau pemanggil berikutnya membawa page, query, mode,
  serta identitas provider secara benar; tidak ada halaman terduplikasi atau
  dilewati. Pertahankan mode lesbian melalui tag listing sesuai perilaku aktif,
  dan jangan mengubah preferensi/cookie akibat permintaan halaman lain.
- Isi preview pada kartu beranda, hasil pencarian semua halaman, dan rekomendasi
  lewat mapper bersama bila kontraknya setara. Jangan membuat request detail
  tambahan untuk setiap kartu.

## Regresi dan verifikasi

- Tambahkan fixture offline tersanitasi dan test Kotlin untuk sumber preview
  valid, tanpa preview, kandidat gambar/sprite, URL relatif/protocol-relative,
  query encoding, header dan rekomendasi. Test parser/session harus mencakup
  request pagination: URL/query yang tepat, page pertama dan berikutnya,
  terminal page, mode/cookie, response pagination eksplisit, serta kegagalan.
  Tambahkan test app untuk mapping ketiga jalur bila repo aplikasi dapat diedit.
- Jangan menyimpan cookie, kredensial, URL aktif bertanda tangan, atau data
  pribadi. Jangan mengandalkan situs live untuk regression test.
- Pertahankan kualitas playback HLS/MP4, varian, referer, cookies/orientation,
  pencarian, rekomendasi dan filter/tag yang sudah berfungsi. Jangan menyalin
  toolkit lama seluruhnya ke atas implementasi aktif atau menghapus fallback
  sebelum seluruh kontrak dan pemakainya teruji.
- Jika library bersama berubah, audit semua consumer/transitif dan naikkan versi
  provider XVideos (saat ini cek nilai aktual di build.gradle.kts), serta versi
  provider lain yang artefaknya ikut berubah. Jangan mengubah versi berdasarkan
  angka contoh atau snapshot lama.
- Jalankan test modul yang terdampak dan ./gradlew --no-daemon make
  makePluginsJson sesuai AGENTS.md, kecuali instruksi sesi pengguna melarang
  build. Dalam keadaan itu jangan build; sebutkan perintah yang tidak dijalankan
  dan alasannya. Selalu jalankan git diff --check dan tinjau status/diff akhir.
- Jangan mengubah workflow, prompt.md, file prompt lain, atau menambahkan
  marker pemicu sesi. Jangan commit.

## Laporan akhir

Jelaskan sumber preview yang ditemukan, pemetaan sampai kartu aplikasi, cakupan
pagination dan rute yang diuji, perubahan versi provider, hasil Chromium bila
dilakukan, test/build yang benar-benar dijalankan, dan keterbatasan yang tersisa.
Bedakan dengan jelas bukti fixture, hasil parser, respons media live, dan
playback di aplikasi/perangkat.

<freebuff>