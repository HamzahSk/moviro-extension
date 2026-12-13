# Tugas FreePI: metadata opsional `videoPreview` dan pagination pencarian

Tambahkan dukungan metadata baru bernama **`videoPreview`** pada item/kartu
thumbnail provider Moviro / CloudStream 3. Metadata ini berisi sumber video
preview untuk kartu di **beranda, hasil pencarian, dan rekomendasi**, hanya
jika situs memang menyediakan link video preview untuk item tersebut. Ini
adalah penambahan field metadata terpisah: judul, thumbnail, dan URL tetap
seperti sebelumnya, kemudian tambahkan `videoPreview` jika ada. Jangan
menggabungkan preview dengan thumbnail atau mengganti metadata lama. Jika
situs/item tidak memiliki preview, jangan isi atau kirim field tersebut
(biarkan null jika model API mewajibkan properti nullable). Jangan membuat
preview sendiri atau mengisinya dengan string kosong/URL pengganti.

Contoh konseptual metadata kartu (sesuaikan nama field lama dengan API aktual):

```json
{
  "judul": "Judul video",
  "thumbnail": "https://example.com/thumb.jpg",
  "url": "https://example.com/video/123",
  "videoPreview": "https://example.com/preview/123.mp4"
}
```

Jika tidak ada preview, metadata tetap hanya berisi field lama. Aturan ini
berlaku per item di ketiga konteks tersebut. Kerjakan implementasi, pengujian, dan build hingga
selesai; jangan berhenti pada usulan atau contoh kode.

## Persiapan dan kontrak metadata

- Baca `AGENTS.md`, `lib/README.md`, dan `lib/MIGRATION.md`. Periksa status Git
  awal dan pertahankan perubahan pengguna.
- **Periksa ulang scraper `xhamster-toolkit.js` di root repo**, terutama
  `parseCard`, `parseListing`, `mapThumbItem`, dan pemanggilnya pada pencarian
  serta rekomendasi. `parseCard` membaca `data-previewvideo` dan mengeluarkan
  `preview: absoluteUrl(preview)`; `mapThumbItem` mengeluarkan
  `preview: absoluteUrl(item.previewThumbURL)`. Telusuri output `preview` itu
  sampai ke kartu provider Xhamster dan petakan link video preview yang valid
  ke metadata baru `videoPreview`. Jangan melewatkan data yang sudah diekstrak
  toolkit atau hanya menambah field tanpa mengisinya dari scraper.
- Toolkit juga memiliki `preview_thumbnail` dan `animation_preview` pada detail.
  Periksa isi/jenis medianya; jangan menyamakan semuanya hanya karena namanya
  mengandung preview. Khusus `previewThumbURL`, pastikan nilainya benar-benar
  video, bukan gambar/sprite. Prioritaskan jalur `preview` kartu yang terverifikasi.
  Toolkit adalah referensi: cocokkan dengan implementasi Kotlin aktif dan
  pertahankan perbaikan yang sudah ada. Jangan mengubah/menghapus toolkit.
- Audit model kartu/`SearchResponse`, builder, dependency API CloudStream yang
  benar-benar digunakan, serta jalur metadata ke aplikasi Moviro. Pastikan
  nama field persis `videoPreview`, tipe nilainya, dan cara aplikasi membacanya
  berdasarkan kontrak aktual; jangan menebak properti API atau membuat field
  lokal yang tidak pernah diterima aplikasi.
- Jika API sudah menyediakan field tersebut, gunakan langsung. Jika belum,
  periksa mekanisme metadata tambahan yang memang didukung aplikasi. Jangan
  menyisipkannya ke judul, `posterUrl`, URL detail, atau data playback sebagai
  jalan pintas. Bila diperlukan perubahan di repo aplikasi/API yang tidak
  tersedia, jelaskan lokasi dan kontrak perubahan yang dibutuhkan serta
  batas implementasi di repo ini; jangan mengklaim integrasi selesai.

## Implementasi

1. Audit seluruh provider aktif di `src/` dan identifikasi situs yang memang
   menyediakan video preview pada HTML, atribut kartu, JSON, atau API publik.
   Catat provider yang didukung, tidak menyediakan preview, dan belum dapat
   diverifikasi. Jangan mengarang URL preview atau menganggap semua situs
   memiliki format yang sama.
2. Pada provider yang mendukungnya, ekstrak sumber preview yang benar dan isi
   `videoPreview` pada setiap jalur pembuatan kartu berikut:
   - beranda: item dalam respons `getMainPage`, termasuk halaman berikutnya;
   - pencarian: item dalam respons `search`;
   - rekomendasi: item dalam `LoadResponse.recommendations`.
3. Gunakan parser/builder kartu yang sama jika sumber datanya setara agar
   ketiga jalur konsisten. Periksa jalur rekomendasi yang memakai parser atau
   endpoint berbeda; jangan hanya memperbaiki kartu beranda.
4. Gunakan URL video preview dari situs, bukan URL halaman detail/embed,
   gambar, sprite sheet, iklan, atau stream video penuh. Normalisasi URL relatif
   dan protocol-relative dengan utilitas URL repo; pertahankan query, encoding,
   serta token bertanda tangan.
5. Pertahankan referer/header/cookie yang dibutuhkan sesuai kemampuan kontrak
   metadata aplikasi. Jangan membuang persyaratan akses agar nilainya terlihat
   terisi, membocorkan cookie ke domain lain, atau mencetak token/kredensial.
6. Bila preview tidak tersedia, kosong, rusak, atau formatnya tidak didukung,
   jangan tambahkan nilai `videoPreview`; biarkan tidak ada/null sesuai kontrak,
   tanpa string kosong atau URL pengganti. Kartu tetap muncul dengan poster,
   judul, URL detail, dan metadata lama yang utuh. Kegagalan preview tidak boleh
   menggagalkan satu halaman katalog.
7. Hindari request halaman detail per kartu hanya untuk preview. Utamakan
   data yang sudah ada pada listing/API dan pertahankan pola coroutine repo.
   Jangan menambahkan pemutaran otomatis atau UI player ke kode provider;
   tugas provider adalah mengirim metadata yang dapat dikonsumsi aplikasi.
8. Naikkan `version` integer setiap provider yang berubah perilaku/artefaknya,
   termasuk pengguna dependency bersama yang terdampak. Gunakan library yang
   sudah tersedia sebelum menambah abstraksi/dependency baru.

## Pagination pencarian

- Tambahkan dukungan meminta halaman berikutnya pada pencarian, terutama
  provider Xhamster. Audit ekstensi lain untuk referensi kontrak pagination
  yang sudah dipakai, khususnya
  **`src/ar/YouTube/src/main/kotlin/com/moviro/YoutubeProvider.kt`**. YouTube
  sudah mengimplementasikan `search(query, page): SearchResponseList?` dan
  mengembalikan `newSearchResponseList(results, !savedContinuationToken.isNullOrBlank())`.
  Pemanggil lama `search(query)` diteruskan ke `search(query, 1)?.items`.
  Gunakan pola kontrak pencarian ini sebagai referensi utama, termasuk
  penerusan hasil dan indikator halaman berikutnya.
- Periksa ulang `buildSearchUrl`, `xhamsterSearch`, dan `parseListing` di
  `xhamster-toolkit.js`: pencarian mendukung parameter `page` dan menghasilkan
  informasi `pagination`. Cocokkan dengan `XhamsterSession.search(query, page,
  mode)` dan parser Kotlin aktif. Provider saat ini memanggil pencarian dengan
  halaman `1`; teruskan halaman yang diminta aplikasi sampai ke request situs,
  jangan selalu mengambil halaman pertama.
- Verifikasi signature API dependency saat build, lalu gunakan overload
  `search(query, page): SearchResponseList?` dan builder `newSearchResponseList`
  seperti YouTube. `search(query): List<SearchResponse>` saja belum membawa
  pagination. Jangan membuat format respons alternatif jika kontrak yang
  dipakai YouTube sudah tersedia; jika ditemukan ketidakcocokan dependency,
  laporkan bukti dan perubahan integrasi yang diperlukan.
- Target kontrak pencarian adalah request `search(query, page)` dan respons
  `SearchResponseList` yang membawa item serta indikator halaman berikutnya
  sesuai API aktual. Nomor halaman dikelola pemanggil; jangan menganggap
  respons memiliki field `page` tanpa memeriksa modelnya. Dokumentasikan
  bentuk final agar aplikasi mudah disesuaikan. Metadata pagination berada
  pada respons kumpulan hasil,
  terpisah dari metadata kartu `videoPreview`. Pertahankan kompatibilitas
  pemanggil `search(query)` lama sebagai halaman pertama.
- Tentukan `hasNext` dari next link, cursor, `hasNextPage`, atau informasi
  pagination aktual situs; jangan selalu `true` atau hanya menebak dari jumlah
  item jika sumber menyediakan indikator eksplisit. Jika situs memakai cursor,
  pertahankan cursor sesuai kontrak dan jangan mengarang nomor halaman.
- YouTube memakai continuation token untuk halaman lanjutan; Xhamster memakai
  parameter halaman sesuai scraper. Ikuti kontrak API YouTube, lalu sesuaikan
  mekanisme request dengan situs masing-masing. Jangan menyalin state token
  global atau penanganan error secara mentah: isolasi state per query/mode
  dan bedakan error dari akhir hasil.
- Jaga query, encoding, mode, dan session konsisten antarhalaman. Hentikan
  pagination saat sumber menunjukkan halaman terakhir. Situs yang tidak
  mendukung pagination mengembalikan `hasNext = false`. Kegagalan jaringan
  harus dibedakan dari akhir hasil; jangan menyamarkan error sebagai halaman
  terakhir atau mengambil semua halaman sekaligus dalam satu pencarian.
- Setiap halaman pencarian tetap membawa metadata kartu lama serta
  `videoPreview` hanya jika tersedia pada item tersebut.

## Verifikasi dan kriteria selesai

- Tambahkan fixture offline tersanitasi dan pengujian yang menjalankan parser
  produksi: preview valid, tidak ada preview, nilai rusak, URL relatif,
  protocol-relative, serta query bertanda tangan. Periksa field yang benar-benar
  diterima konsumen metadata, bukan hanya variabel lokal hasil parsing.
- Buktikan `videoPreview` diteruskan pada beranda, pencarian, dan rekomendasi,
  hanya untuk item yang memiliki link preview video valid. Periksa pemetaan
  `preview` dari scraper Xhamster ke `videoPreview`, serta kasus situs/item
  tanpa preview: tidak ada nilai preview yang dikarang dan metadata lama utuh.
- Jika akses situs tersedia, lakukan smoke test pada provider yang diubah:
  pastikan sumber preview menghasilkan media yang sesuai, bukan HTML/challenge.
  Jika aplikasi/emulator tersedia, periksa preview kartu pada ketiga konteks
  beserta fallback poster. Bedakan hasil parser, akses media, dan pengujian UI;
  laporkan bagian yang belum bisa dijalankan.
- Tambahkan test pagination dengan fixture halaman pertama, kedua, terakhir,
  hasil kosong, dan error. Periksa request halaman/query/mode, nilai `hasNext`,
  serta metadata preview per item. Buktikan permintaan halaman kedua benar-benar
  mengambil halaman kedua, bukan mengulang halaman pertama. Jika aplikasi/API
  tersedia, verifikasi alur memuat halaman berikutnya dan berhenti pada akhir
  hasil; laporkan kendala bila kontraknya belum tersedia.
- Jalankan test library terkait bila terdampak, lalu build penuh:
  `./gradlew --no-daemon make makePluginsJson`. Pastikan `.cs3` dihasilkan dan
  `build/plugins.json` valid berupa JSON array yang hanya berisi provider.
- Jalankan `git diff --check` dan tinjau diff/status akhir. Jangan memasukkan
  artefak build, cache, kredensial, atau konfigurasi SDK lokal.
- Jangan mengubah workflow, `.github/free-pi/**`, `.github/freebuff/**`, atau
  `settings.gradle.kts`. Jangan menghapus/mengganti `prompt.md` atau menambahkan
  marker pemicu sesi.
- Ringkasan akhir wajib menyebut kontrak `videoPreview` yang digunakan, provider
  dan jalur yang diperbarui, provider tanpa dukungan preview, hasil test/build,
  kontrak pagination pencarian dan referensi YouTube yang digunakan, serta kendala
  integrasi/API atau verifikasi yang masih ada.
