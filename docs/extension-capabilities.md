# Kemampuan ekstensi MoviRo / CloudStream

Dokumen ini merangkum function dan fitur yang bisa dipakai ekstensi di repo
ini. Ekstensi adalah plugin CloudStream 3 (`.cs3`) berbahasa Kotlin: satu
entry point plugin, satu atau lebih provider (`MainAPI`), dan bila perlu
extractor untuk host video.

## Entry point plugin

Class beranotasi `@CloudstreamPlugin` yang mewarisi `Plugin`:

```kotlin
@CloudstreamPlugin
class ContohPlugin : Plugin() {
    override fun load(context: Context) {
        registerMainAPI(ContohProvider())
        registerExtractorAPI(ContohExtractor()) // bila punya extractor sendiri
    }
}
```

- `registerMainAPI(...)` — mendaftarkan provider katalog. Satu ekstensi
  boleh mendaftarkan lebih dari satu provider.
- `registerExtractorAPI(...)` — mendaftarkan extractor host video agar bisa
  dipanggil provider lain lewat `loadExtractor(...)`.
- `openSettings` — callback opsional untuk layar pengaturan ekstensi
  (lihat bagian Settings).

## Properti provider (`MainAPI`)

| Properti | Keterangan |
| --- | --- |
| `name` | Nama provider yang tampil di aplikasi. |
| `mainUrl` | URL dasar situs sumber. |
| `lang` | Kode bahasa (`id`, `en`, `all`, …), sama dengan folder `src/<lang>/`. |
| `supportedTypes` | Jenis konten: `Movie`, `TvSeries`, `Anime`, `AnimeMovie`, `AsianDrama`, `Live`, `Documentary`, `Cartoon`, dll. |
| `hasMainPage` | `true` bila provider menyediakan beranda/katalog. |
| `hasQuickSearch` | `true` bila provider menyediakan pencarian cepat. |
| `hasDownloadSupport` | `true` bila link dari provider layak diunduh aplikasi. |
| `mainPage` | Daftar section beranda lewat `mainPageOf(...)`. |

## Function utama provider

| Function | Wajib? | Kegunaan |
| --- | --- | --- |
| `getMainPage(page, request)` | Bila `hasMainPage` | Katalog beranda per section, mendukung pagination (`page`). Mengembalikan `HomePageResponse` berisi daftar kartu. |
| `search(query)` / `search(query, page)` | Ya | Pencarian judul; varian dengan `page` untuk hasil berpaginasi. |
| `quickSearch(query)` | Opsional | Pencarian cepat ringan bila `hasQuickSearch`. |
| `load(url)` | Ya | Detail satu judul: sinopsis, poster/backdrop, genre, tahun, rating, pemeran, rekomendasi, dan daftar episode untuk series/anime. Mengembalikan `LoadResponse`. |
| `loadLinks(data, isCasting, subtitleCallback, callback)` | Ya | Mengubah data episode/film menjadi link putar `ExtractorLink` + subtitle `SubtitleFile` lewat callback. |
| `getVideoInterceptor(extractorLink)` | Opsional | Interceptor request video untuk host yang butuh header/cookie khusus saat pemutaran. |

Alur aplikasi: beranda/pencarian menampilkan kartu → `load` membuka detail
→ `loadLinks` menghasilkan server/kualitas untuk diputar atau diunduh.

## Kartu katalog (`SearchResponse`)

Kartu yang dikembalikan `getMainPage`, `search`, dan rekomendasi di
`load` membawa metadata:

- `name`, `url`, `apiName`, `type` — identitas item.
- `posterUrl` + `posterHeaders` — poster beserta header CDN bila perlu
  (`Referer`/`User-Agent`).
- `id`, `quality`, `score` — opsional: id stabil, label kualitas, rating.
- **`videoPreview` + `videoPreviewHeaders`** — opsional, khusus MoviRo:
  URL video pratinjau pendek yang diputar aplikasi pada kartu. Detail
  kontrak, sumber yang boleh dipakai, dan checklist-nya ada di
  [video-preview.md](video-preview.md).

Builder yang umum dipakai: `newMovieSearchResponse`,
`newTvSeriesSearchResponse`, `newAnimeSearchResponse`,
`newLiveSearchResponse`. Bila butuh `videoPreview`, gunakan subclass
`SearchResponse` sendiri seperti contoh di dokumen video preview.

## Detail (`LoadResponse`)

`load` mengembalikan salah satu bentuk detail:

- `newMovieLoadResponse` — film: satu `dataUrl` untuk `loadLinks`.
- `newTvSeriesLoadResponse` / `newAnimeLoadResponse` — series/anime:
  daftar `Episode` (season, episode, nama, poster, deskripsi, data),
  termasuk varian dub/sub dan spesial season 0.
- Metadata bersama: `posterUrl`, `backgroundPosterUrl`, `plot`, `tags`,
  `year`, `score`, `duration`, `actors`, `recommendations`,
  `comingSoon`, trailer bila situs menyediakannya.

Rekomendasi adalah kartu `SearchResponse`, jadi aturan metadata kartu —
termasuk `videoPreview` — berlaku juga di sana.

## Link putar dan subtitle (`loadLinks`)

- `newExtractorLink(source, name, url, type)` — satu pilihan server.
  Sertakan `quality`, `referer`, dan `headers` yang dibutuhkan host;
  pertahankan query/token bertanda tangan apa adanya.
- Tipe link: `VIDEO` (file langsung), `M3U8` (HLS), `DASH`.
- `SubtitleFile(lang, url)` lewat `subtitleCallback` untuk subtitle
  eksternal per bahasa.
- `loadExtractor(url, referer, subtitleCallback, callback)` — menyerahkan
  URL embed/host ke extractor terdaftar (termasuk library `lib/` repo ini)
  alih-alih menulis resolver sendiri.
- Link DRM atau yang butuh interceptor khusus tidak didukung aplikasi;
  jangan mengembalikan link yang tidak bisa diputar.

## Extractor (`ExtractorApi`)

Untuk host video yang dipakai banyak provider, tulis extractor di `lib/`
dan daftarkan dengan `registerExtractorAPI`:

```kotlin
class ContohExtractor : ExtractorApi() {
    override val name = "Contoh"
    override val mainUrl = "https://host.example"
    override val requiresReferer = true

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit,
    ) { /* resolve embed menjadi ExtractorLink */ }
}
```

Sebelum membuat extractor baru, cek library bersama di `lib/` dan panduan
integrasinya di `lib/README.md` — host yang sama sering sudah ditangani.

## Jaringan dan anti-bot

- `app.get(url, headers, cookies)` / `app.post(...)` — HTTP client bersama;
  `.document` untuk parsing HTML (jsoup), `.text` untuk JSON/teks.
- `fixUrl(...)` — normalisasi URL relatif terhadap `mainUrl`.
- `CloudflareKiller` — interceptor untuk situs di balik challenge
  Cloudflare; clearance ditangani aplikasi/host.
- Header, cookie, dan referer yang dibutuhkan situs harus diteruskan
  konsisten dari katalog sampai `loadLinks`, tanpa membocorkan kredensial
  ke domain lain dan tanpa mencatat token di log.

## Settings ekstensi

- `openSettings` pada plugin membuka layar pengaturan (fragment/preference
  Android) untuk opsi seperti pilihan domain mirror, kualitas default,
  atau bahasa subtitle.
- Nilai disimpan di `SharedPreferences` per ekstensi dan dibaca provider
  saat runtime; perubahan domain harus tercermin di `mainUrl`/request
  berikutnya.
- Settings bersifat opsional: ekstensi tanpa pengaturan tetap jalan dengan
  nilai bawaan.

## Metadata rilis (`build.gradle.kts`)

Blok `cloudstream { }` menentukan identitas di repository: `language`,
`authors`, `status`, `tvTypes`, `iconUrl`, dan `version` integer di luar
blok. Naikkan `version` setiap perilaku/artefak provider berubah — termasuk
bila perubahan datang dari library bersama yang dipakainya — agar
pembaruan terdeteksi aplikasi.

## Ringkasan

Ekstensi bisa menyediakan: katalog beranda berpaginasi, pencarian (biasa
dan cepat), detail film/series/anime lengkap dengan episode dan
rekomendasi, video preview pada kartu, link putar multi-server/kualitas
beserta subtitle, extractor host bersama, penanganan Cloudflare/header
khusus, dan layar settings sendiri. Semua bersifat modular: isi hanya
yang situs sumber benar-benar dukung, dan biarkan sisanya kosong/`null`
alih-alih mengarang data.
