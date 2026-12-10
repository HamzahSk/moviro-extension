# Inventaris dan keputusan migrasi

Semua file ekstraktor stream lama pada `lib/*extractor/src/` kini berada pada
source set Android standar dan mempunyai entry point callback `ExtractorApi`
melalui `StreamExtractor`. Resolver khusus provider dipindahkan dari `src/`.
Algoritme dekripsi, challenge/PoW, WebView, header, subtitle, dan fallback disimpan.

## Pembersihan sumber lama

Direktori sumber dan tes `aniyomi`/`keiyoushi` dihapus setelah setiap file Kotlin
pada modul yang dikonversi dicocokkan dengan padanan Moviro di `src/main` atau
`src/test`. Implementasi, tes, dan resource CloudStream tetap dipertahankan.
Salinan aset Synchrony pada `assets/` dihapus karena identik dengan resource
yang dikemas. Lisensi dan dokumentasi upstream JsUnpacker dipertahankan di
`unpacker/JSUNPACKER-LICENSE.md` dan `unpacker/JSUNPACKER-README.md`.

Modul lama tanpa pemakai pada kode aktif dihapus: `anilib`, `bangumiscraper`,
`dataimage`, `googledriveepisodes`, `i18n`, `javcoverfetcher`, `lzstring`,
`randomua`, `seedrandom`, `textinterceptor`, dan `zipinterceptor`. Modul-modul ini
tidak menyediakan extractor stream dan tidak terdaftar dalam build CloudStream.

## Inventaris library

Host di bawah adalah host utama; parser yang menerima mirror tetap menggunakan
host URL input. Implementasi asli pada tiap modul dipertahankan, kecuali gabungan
fitur yang dijelaskan pada bagian deduplikasi.

| Modul / kelas | Host utama | Fitur |
| --- | --- | --- |
| `amazonextractor` / AmazonExtractor | www.amazon.com | HLS / kualitas |
| `bloggerextractor` / BloggerExtractor | www.blogger.com | link langsung / header |
| `burstcloudextractor` / BurstCloudExtractor | www.burstcloud.co | link langsung / header |
| `buzzheavierextractor` / BuzzheavierExtractor | buzzheavier.com | link langsung / header |
| `byse` | Byse / host embed | HLS / kualitas, subtitle/audio, dekripsi |
| `cdaextractor` / CdaExtractor | www.cda.pl | MP4/direct, dekripsi |
| `chillxextractor` / ChillxExtractor | chillx.top | HLS / kualitas, subtitle/audio, WebView |
| `dailymotionextractor` / DailymotionExtractor | www.dailymotion.com | HLS / kualitas, DASH/adaptive, subtitle/audio |
| `doodextractor` / DoodExtractor | doodstream.com | subtitle/audio |
| `dopeflixextractor` / DopeFlixExtractor | megacloud.tv | HLS / kualitas, subtitle/audio, dekripsi, challenge/PoW |
| `embed4meextractor` / Embed4MeExtractor | embed4me.com | HLS / kualitas, dekripsi |
| `embedded` | Dailymotion, OK.ru, Google Drive, VidHide, Rumble, Playmogo, Dood, Rubyvid, DTube, Odysee | HLS / kualitas, MP4/direct, subtitle/audio, dekripsi |
| `extrahosts` | XTWAP, VKSpeed, Upbolt, Blogger | HLS / kualitas, MP4/direct, subtitle/audio, unpacking JS |
| `fastreamextractor` / FastreamExtractor | fastream.to | HLS / kualitas, unpacking JS |
| `filehosts` / KrakenFiles, Berkasdrive, Filedon | krakenfiles.com, dlgan.halahgan.com, filedon.co | HLS / kualitas, MP4/direct, subtitle/audio |
| `filemoonextractor` / FilemoonExtractor | filemoon.sx | HLS / kualitas, dekripsi, challenge/PoW |
| `fireplayerextractor` / FireplayerExtractor | fireplayer.cc | HLS / kualitas, unpacking JS |
| `fusevideoextractor` / FusevideoExtractor | fusevideo.io | HLS / kualitas |
| `gdriveplayerextractor` / GdrivePlayerExtractor | gdriveplayer.to | subtitle/audio, dekripsi, unpacking JS |
| `gogostreamextractor` / GogoStreamExtractor | gogostream.com | HLS / kualitas, dekripsi |
| `goodstreamextractor` / GoodStreamExtractor | goodstream.one | link langsung / header |
| `googledriveextractor` / GoogleDriveExtractor | drive.google.com | link langsung / header |
| `googledriveplayerextractor` / GoogleDrivePlayerExtractor | drive.google.com | DASH/adaptive, subtitle/audio, WebView |
| `hydrax` | playhydrax.com, abyssplayer.com | MP4/direct, subtitle/audio, dekripsi |
| `kodikextractor` / KodikExtractor | kodikplayer.com | MP4/direct, DASH/adaptive, subtitle/audio |
| `kotakajaib` | kotakajaib.me | subtitle/audio, dekripsi |
| `kwikextractor` / KwikExtractor | kwik.cx | HLS / kualitas, subtitle/audio, WebView, challenge/PoW, unpacking JS |
| `luluextractor` / LuluExtractor | luluvdo.com | unpacking JS |
| `lycorisextractor` / LycorisExtractor | www.lycoris.cafe | dekripsi |
| `megaextractor` / MegaExtractor | mega.nz | MP4/direct, dekripsi, challenge/PoW |
| `megamaxmultiserver` / MegaMaxMultiServer | host dinamis | subtitle/audio |
| `mixdropextractor` / MixDropExtractor | mixdrop.ag | subtitle/audio, unpacking JS |
| `movy` | api.wecollege.net | 18 lane, seed/cache, dekripsi mvm1, kualitas, subtitle, header |
| `mp4uploadextractor` / Mp4uploadExtractor | www.mp4upload.com | MP4/direct, unpacking JS |
| `nekopoi` / Playmogo, Streampoi, Vidara | playmogo.com, streampoi.com, vidara.to | HLS / kualitas, subtitle/audio, WebView, unpacking JS |
| `okruextractor` / OkruExtractor | ok.ru | HLS / kualitas, DASH/adaptive |
| `omniembedextractor` / OmniEmbedExtractor | host dinamis | MP4/direct, subtitle/audio |
| `pixeldrainextractor` / PixelDrainExtractor | pixeldrain.com | link langsung / header |
| `rumbleextractor` / RumbleExtractor | rumble.com | HLS / kualitas, subtitle/audio |
| `savefileextractor` / SavefileExtractor | savefile.com | HLS / kualitas, subtitle/audio |
| `sendvidextractor` / SendvidExtractor | sendvid.com | HLS / kualitas |
| `sibnetextractor` / SibnetExtractor | video.sibnet.ru | link langsung / header |
| `streamdavextractor` / StreamDavExtractor | streamdav.com | link langsung / header |
| `streamhubextractor` / StreamHubExtractor | streamhub.gg | HLS / kualitas |
| `streamlareextractor` / StreamlareExtractor | streamlare.com | HLS / kualitas |
| `streamplayextractor` / StreamPlayExtractor | streamplay.to | HLS / kualitas, subtitle/audio, unpacking JS |
| `streamsilkextractor` / StreamSilkExtractor | streamsilk.com | HLS / kualitas, subtitle/audio, challenge/PoW, unpacking JS |
| `streamtapeextractor` / StreamTapeExtractor | streamtape.com | subtitle/audio |
| `streamupextractor` / StreamupExtractor | streamup.cc | dekripsi |
| `streamwishextractor` / StreamWishExtractor | streamwish.to | HLS / kualitas, subtitle/audio, unpacking JS |
| `universalextractor` / UniversalExtractor | host dinamis | HLS / kualitas, DASH/adaptive, WebView |
| `upnshare` | UPNShare / host embed | HLS / kualitas, subtitle/audio, dekripsi |
| `upstreamextractor` / UpstreamExtractor | upstream.to | HLS / kualitas, unpacking JS |
| `uqloadextractor` / UqloadExtractor | uqload.co | HLS / kualitas, MP4/direct, unpacking JS |
| `vidbomextractor` / VidBomExtractor | vidbom.com | link langsung / header |
| `vidguardextractor` / VidGuardExtractor | vidguard.app | HLS / kualitas |
| `vidhideextractor` / VidHideExtractor | vidhide.com | HLS / kualitas, subtitle/audio, unpacking JS |
| `vidlandextractor` / VidLandExtractor | vidland.co | HLS / kualitas, unpacking JS |
| `vidmolyextractor` / VidMolyExtractor | vidmoly.to | HLS / kualitas |
| `vidoextractor` / VidoExtractor | vido.lol | HLS / kualitas |
| `vidsrcextractor` / VidsrcExtractor | vidsrc.to | HLS / kualitas, subtitle/audio, dekripsi |
| `vkextractor` / VkExtractor | vk.com | challenge/PoW |
| `voeextractor` / VoeExtractor | voe.sx | HLS / kualitas, subtitle/audio, dekripsi |
| `vudeoextractor` / VudeoExtractor | vudeo.co | link langsung / header |
| `youruploadextractor` / YourUploadExtractor | www.yourupload.com | link langsung / header |
| `youtubeextractor` / YoutubeExtractor | www.youtube.com | subtitle/audio |

Pustaka pendukung yang ikut dikonversi dan didaftarkan: `cloudflareinterceptor`, `core`, `cryptoaes`, `drivelinkresolver`, `hlsdash`, `hlssegment`, `m3u8server`, `playlistutils`, `synchrony`, `unpacker`.
`drivelinkresolver` mempertahankan resolver redirect/form/cookie ke halaman file;
`megamaxmultiserver` mempertahankan mirror/leech dan menambah callback CloudStream.

## Deduplikasi provider

| Sumber lama | Implementasi yang dipertahankan / digabung |
| --- | --- |
| `Ca3dExtractors.kt`, `YunshanExtractors.kt` | `embedded/EmbeddedExtractors.kt`: dispatcher tunggal. Varian Yunshan mempunyai kualitas OK.ru dan fallback MP4 lebih lengkap. Parsing host kemudian digabung ke kelas global masing-masing. |
| `Nimegamiextractors.kt`, `OtakudesuExtractors.kt` | `filehosts/FileHosts.kt`: satu KrakenFiles, dengan URL view/embed Otakudesu, deteksi kualitas Nimegami, dan referer halaman; Berkasdrive serta Filedon tetap tersedia. |
| `NekopoiExtractors.kt`, `Anichin.extractPlaymogo` | `nekopoi/NekopoiExtractors.kt`: Playmogo dengan deteksi kualitas dan token; Streampoi packed/plain HLS serta Vidara WebView tetap disimpan. Dood host lain memakai `DoodExtractor`. |
| `Anichin.extractOkru`, CA3D/Yunshan OK.ru, library OK.ru | `okruextractor/OkruExtractor.kt`: metadata object/string, HLS, DASH ondemand, MP4 semua kualitas, parser legacy, dan header. |
| `Anichin.extractDailymotion`, `Donghub.extractDailymotion`, CA3D/Yunshan Dailymotion, library Dailymotion | `dailymotionextractor/DailymotionExtractor.kt`: metadata publik dan short/embed URL, subtitle, fallback master, alur password yang sudah ada, audio terpisah, dan adapter fMP4 ke DASH. |
| `Anichin.extractRumble`, library Rumble | `rumbleextractor/RumbleExtractor.kt`: API MP4 multi-kualitas lebih dahulu, lalu HLS. |
| `Anichin.extractVidhide`, library VidHide | `vidhideextractor/VidHideExtractor.kt`: unpacker bersama, seluruh playlist, subtitle, URL relatif, serta header. |
| `Oploverz.handleBloggerUrl`, library Blogger | `bloggerextractor/BloggerExtractor.kt`: googlevideo HTML/Unicode-escaped modern, dedup itag, browser UA, streams legacy, dan RPC. Dispatcher mempertahankan fallback extractor bawaan. |
| `LK21.extractHydrax`, `BlurayUFR.extractAbyss`, `LayarAsia.extractAbyss`, `PusatFilm.extractAbyss` | `hydrax/HydraxResolver.kt`: varian LK21 dengan sanitasi AES/CTR dan retry, ditambah regex const/let/var PusatFilm, kualitas Origin, semua subtitle, sorting kualitas, dan header. |
| Anichin Odysee/DTube/generic HLS | `embedded/EmbeddedExtractors.kt`: signature Odysee, dua host DTube, packed/plain HLS fallback. |
| Oploverz XTWAP/VKSpeed/Upbolt | `extrahosts/ExtraHosts.kt`: source MP4/HLS, packed JS, form POST, referer dan browser UA. |
| LayarAsia Byse/UPNShare, PusatFilm KotakAjaib | Modul `byse`, `upnshare`, `kotakajaib`: AES/GCM, AES/CBC, token/provider fallback; KotakAjaib memanggil Hydrax global. |
| `MovyExtractor.kt` dan DTO stream pada `MovyDtos.kt` | `movy/`: resolusi semua lane, cache seed, keystream, kualitas, subtitle dan DTO dipindah bersama tanpa dependency balik ke provider. |

Google Drive dalam dispatcher menggunakan library GoogleDrive (cookie, halaman
konfirmasi, form hidden). GoogleDrivePlayer dan GdrivePlayer tetap terpisah:
keduanya mempunyai protokol berbeda (WebView/transcode Google dibanding player
pihak ketiga dengan AES), sehingga bukan duplikat yang dapat dihapus.
UPNShare dan Embed4Me juga tetap terpisah: key AES sama, tetapi bentuk ID, API,
header referer dan konfigurasi CDN/token mereka berbeda.
