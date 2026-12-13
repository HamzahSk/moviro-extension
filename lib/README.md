# Ekstraktor CloudStream bersama

Library stream berada di `lib/<modul>/src/main/kotlin/com/moviro/lib/<paket>/`.
Modul Android ini memakai API CloudStream sebagai `compileOnly`; modul library
bukan plugin dan tidak masuk `plugins.json`. Auto-discovery provider tetap sama.

Tambahkan dependency pada provider yang memakai ekstraktor:

```kotlin
dependencies {
    implementation(project(":lib:kwikextractor"))
}
```

Lalu import dan daftarkan ekstraktor melalui entry point plugin:

```kotlin
import com.moviro.lib.kwikextractor.KwikExtractor

registerExtractorAPI(KwikExtractor())
```

Ekstraktor juga dapat dipanggil langsung dengan
`KwikExtractor().getUrl(url, referer, subtitleCallback, callback)`. Dispatcher
`EmbeddedExtractors`, `ExtraHosts`, serta resolver `HydraxResolver`,
`KotakAjaibResolver`, `ByseResolver`, dan `UpnShareResolver` menyediakan fungsi
`resolve(...)`. `MovyExtractor` tetap menyediakan payload dan katalog servernya.
Resolver generik OmniEmbed, Universal, dan MegaMax digunakan langsung, karena
mereka tidak mempunyai satu domain registrasi. DopeFlix memerlukan alamat API
dekripsi dari pemanggil. Savefile menerima `subtitleLanguage` (default `eng`,
string kosong untuk semua subtitle), serta opsional `SharedPreferences` lama.

`StreamExtractor` meneruskan link, kualitas, subtitle, audio terpisah, dan header
ke callback CloudStream. `StreamResult`/`MediaTrack` merupakan hasil parsing
internal bersama; tidak bergantung pada model maupun jaringan aplikasi sumber.
HTTP memakai OkHttp standar dari client CloudStream dan parsing DTO memakai
Jackson. Cookie jar dan header khusus host dipertahankan; referer pemanggil
menjadi default untuk request yang belum mempunyai referer sendiri.

Task `compileDex` memasukkan seluruh dependency library transitif, beserta
NanoHTTPD yang diperlukan adapter MEGA/fMP4. Task `make` menyalin artefak provider
ke `build/` dan mengompilasi seluruh library, termasuk yang belum dipakai provider.
Aset JavaScript library ikut dikemas dalam arsip `.cs3`.

Lihat [inventaris dan keputusan deduplikasi](MIGRATION.md).

## Verifikasi

```bash
./gradlew --no-daemon make makePluginsJson
./gradlew --no-daemon :lib:core:testDebugUnitTest :lib:playlistutils:testDebugUnitTest :lib:bloggerextractor:testDebugUnitTest :lib:dailymotionextractor:testDebugUnitTest :lib:synchrony:testDebugUnitTest :lib:unpacker:testDebugUnitTest :lib:megaextractor:testDebugUnitTest
```

Pengujian fixture mencakup konversi callback, URL bertanda tangan, subtitle/audio,
header, rendition HLS, bentuk subtitle Dailymotion, Blogger modern, dan Synchrony.
Regresi audio Dailymotion fMP4 (codec DASH, header, URL signed dan byte range)
dicakup oleh `./gradlew --no-daemon :lib:hlsdash:testDebugUnitTest`.
Pengujian unpacker dan server range/dekripsi MEGA dari sumber lama ikut dipindahkan.
Dependency serialization/cryptography pada `core` hanya untuk runtime pengujian
API CloudStream di JVM, karena inisialisasi registry host memerlukannya; keduanya
tidak ditambahkan ke dependency runtime plugin.

Sumber dan tes Aniyomi/Keiyoushi lama sudah dihapus setelah padanannya di
`src/main` dan `src/test` diperiksa. Modul katalog/metadata, preferensi, dan gambar
lama yang tidak dipakai provider maupun library Moviro juga sudah dihapus.
Seluruh kode Kotlin library menggunakan paket `com.moviro.lib.*`.


## Adapter hasil migrasi source

Provider hasil migrasi memanggil kelas `*Playback` atau resolver khusus melalui
library langsung yang tercantum di build.gradle.kts masing-masing. Katalog dan
entry point plugin tetap di `src/`; model payload bersama ikut library agar tidak
ada dependency library ke provider. Plugin meneruskan konteks ke resolver WebView
(Miruro, LiveTV) dan preferensi NetNaija-box melalui constructor.

MegaPlay dipakai melalui `com.moviro.lib.megaplay.MegaPlayHelper` dan
`MegaPlayCipher`; AniKoto/AniSuge mengimpor alias `MegaPlayResolver`. Untuk host
baru, pilih resolver bersama sebelum membuat parser lokal. Embed AniWaves ada di
`animehosts`, FlixCloud di `flixcloud`, GoTaku di `gotaku`, dan HDHub4u di `hdhub4u`.
Kwik global kini mempunyai `resolve(url, referer)` untuk alur form/download selain
`ExtractorApi.getUrl(...)` dan `resolveStreams(...)` lama.

Test tambahan:

```bash
./gradlew --no-daemon :lib:megaplay:testDebugUnitTest :lib:movy:testDebugUnitTest
```

## Resolver provider Arab

Lihat [pemetaan snapshot source Arab](MIGRATION.md#snapshot-source-arab-10-desember-2026).
Provider di `src/ar` meneruskan payload ke `*Playback` library masing-masing;
helper request bersama dipakai kembali untuk katalog dan playback melalui satu
instance. Constructor menerima `() -> String` untuk URL/nama provider saat ini.
`FaselHDXPlayback` menyediakan prewarm dan sesi Cloudflare bersama.

`SpaceToonEnvelope.decode(raw)` pada `spacetoongo` menggabungkan decoder AES
Cartoony/Carateen. PGMED memakai `googledriveextractor.DrivePlaybackResolver`
serta extractor cookie/form yang sudah ada. QFilm memakai
`VidMolyExtractor.resolvePage(url, referer, sourceName, headers, callback)` agar
mirror dan referer tidak diganti canonical host. Adapter EarnVids/FastVid/FastVed
menggunakan unpacker global dan didaftarkan oleh plugin Shahid4u.

Test fixture tambahan, tanpa akun atau kredensial pribadi:

```bash
./gradlew --no-daemon :lib:spacetoongo:testDebugUnitTest :lib:earnvids:testDebugUnitTest :lib:vidmolyextractor:testDebugUnitTest :lib:googledriveextractor:testDebugUnitTest
```

Fixture memeriksa AES envelope/plain/invalid, metadata Arab, signed query,
prioritas server, relative URL, escaped player sources, Packer lama dan parser
VidMoly single/double quote/multiline.


## Snapshot source 44 provider

Pemetaan terbaru tersedia di [MIGRATION.md root](../MIGRATION.md). `arabichosts`
menyediakan `UniversalExtractor.extract(url, referer, subtitleCallback, callback,
serverName)` serta adapter host/alias bersama. `arabicmega.ArabicMegaNzExtractor`
memakai server `megaextractor`; `MegaPublicLink.normalize` mempertahankan format
kunci lama. `earnvids.EarnVidsResolver.extract(pageUrl, mainReferer)` adalah adapter
URL langsung untuk katalog yang memerlukan hasil tunggal; callback extractor
normal tetap tersedia.

Provider baru memanggil `*Playback` library masing-masing. UI settings yang
membutuhkan model katalog tetap di provider, dan UI bersama tanpa dependency
balik berada di library. Library mengembalikan domain hasil redirect melalui
setter provider; katalog dan playback berbagi sesi yang sama.

Test snapshot ini:

```bash
./gradlew --no-daemon :lib:arabichosts:testDebugUnitTest :lib:arabicmega:testDebugUnitTest :lib:doodextractor:testDebugUnitTest :lib:mixdropextractor:testDebugUnitTest :lib:streamtapeextractor:testDebugUnitTest :lib:mp4uploadextractor:testDebugUnitTest :lib:earnvids:testDebugUnitTest :lib:megaextractor:testDebugUnitTest :lib:spacetoongo:testDebugUnitTest :lib:core:testDebugUnitTest :lib:playlistutils:testDebugUnitTest :lib:googledriveextractor:testDebugUnitTest
```


## Snapshot Bangladesh / India

`bdhosts` berisi GDFlix/HubCloud dengan policy seekable adapter 9kMovies,
SaveLinks/FilePress iframe, MultiCloud/GDx, ECloud, BBUpload, PasteURL/StreamHG dan
alias Dood/StreamTape/MixDrop. `bdix` menyimpan parser live BDIP/CloudTV dan callback
VIDEO/M3U8; `roarzone` menyediakan sesi/catalog request dan playback Emby bersama.
Library katalog lainnya menyediakan `*Playback.resolve(...)`, dengan getter domain
agar perubahan domain runtime tetap diikuti. Pemetaan ada di MIGRATION.md root.

Fixture offline snapshot ini:

```bash
./gradlew --no-daemon :lib:bdhosts:testDebugUnitTest :lib:bdix:testDebugUnitTest :lib:circleftp:testDebugUnitTest :lib:roarzone:testDebugUnitTest
```


## Xhamster

`xhamsterextractor` berisi parser halaman publik xhamster.com, cookie jar ber-scope
domain/path, `XhamsterSession`, dan port decoder `xplayerRev`.
Provider `src/all/Xhamster` memakainya langsung; tidak ada `ExtractorApi` karena
URL HLS berasal dari halaman detail sendiri.

```kotlin
val session = XhamsterSession(app.baseClient, XhamsterMode.STRAIGHT, storedCookies)
session.ensureMode(XhamsterMode.SHEMALE)     // cookie mode + prefix path /shemale
val listing = session.listing(page = 1, mode = XhamsterMode.SHEMALE, path = "/newest")
val detail = session.video(url)              // metadata, tag, rekomendasi, sumber HLS
```

Mode konten dikirim dua kali: cookie `x_content_preference_index` dan prefix path
(`/gay`, `/shemale`). `/search/<q>` mengikuti cookie, sedangkan listing gay/trans
hanya tersedia di bawah prefix-nya. `XhamsterSession` menaikkan epoch saat mode
berubah sehingga respons mode lama tidak menimpa cookie jar, dan cookie hanya
dikirim ke host `xhamster.com` (tidak pernah ke `xhcdn.com`).

Listing di atas lipatan dirender sebagai skeleton berisi teks bertopeng, sehingga
kartu diambil dari `window.initials` (`layoutPage`/`searchResult` →
`videoThumbProps`) dengan HTML sebagai fallback. Pagination mengikuti template
situs berbentuk path (`/newest/2`); `?page=N` diabaikan server.

Sumber playback: halaman detail mem-preload master HLS yang bertanda tangan
(`<link rel="preload" … as="fetch">`), dan `XhamsterCipher` membuka nilai
`xplayerSettings.sources` yang diacak. Format ciphertext:
`ciphertext || int32_le(header)`; `header` adalah state generator dan
`seed = header ^ key` memilih algoritma dari `order`, dengan checksum byte
terakhir sebagai validasi. Nilai yang gagal decode dilewati, bukan ditebak
(lihat `lib/MIGRATION.md` untuk batasan yang sudah terverifikasi).

Test fixture:

```bash
./gradlew --no-daemon :lib:xhamsterextractor:testDebugUnitTest
```

## XVideos

`xvideosextractor` berisi parser halaman publik xvideos.com, cookie jar, dan
`XvideosSession`. Provider `src/all/xvideos` memakainya langsung; tidak ada
`ExtractorApi` yang perlu didaftarkan karena URL HLS/MP4 berasal dari halaman
detail sendiri.

```kotlin
val session = XvideosSession(app.baseClient, XvideosMode.STRAIGHT, storedCookies)
session.ensureMode(preferredMode)          // POST switch hanya untuk straight/gay/trans
val listing = session.listing(XvideosListingKind.HOME, page = 1)
val detail = session.video(url)            // metadata, HLS variants, MP4 high/low
```

`XvideosMode.LESBIAN` adalah tautan tag `/tags/lesbian`; endpoint
`switch-sexual-orientation` menjawab 404 untuk mode itu, sehingga session tidak
mengirim POST dan preferensi lesbian hanya mengubah bagian katalog yang
memang berbasis tag. `XvideosCookieJar` menyimpan nama, domain, path, expiry,
`secure`, dan `HttpOnly`, memecah `Set-Cookie` per baris (bukan per koma) dan
dapat diserialisasi untuk `SharedPreferences` provider.

Test fixture:

```bash
./gradlew --no-daemon :lib:xvideosextractor:testDebugUnitTest
```

XVideos catalogue items now expose optional `videoPreview` from explicit preview
fields, independently of posters and full playback. The provider passes this via
public `getVideoPreview()` / `getVideoPreviewHeaders()` getters on a delegating
SearchResponse, matching Xhamster. Consumer applications must retain those values
in their generic card/cache mapping. Paged search uses the official CloudStream
API: page 2 maps to `/?k=<query>&p=1`, while straight home uses `/new/1`.
See [the XVideos audit and verification limits](../docs/xvideos-catalogue.md).
