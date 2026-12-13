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
| `xvideosextractor` / XvideosSession | www.xvideos.com | HLS / kualitas, MP4/direct, cookie mode, parser listing/detail |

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


## Migrasi bahan source (Desember 2026)

Inventaris seluruh bahan: [MIGRATION-INVENTORY.md](../MIGRATION-INVENTORY.md).
Provider baru dan penggabungan Movy/RaghavAnime dicatat di [MIGRATION.md](../MIGRATION.md).
Kode `source/` tetap sebagai bahan audit; hanya donation yang dibuang. Implementasi
runtime baru memakai namespace `com.moviro.lib.*` dan tidak mempunyai entry point plugin.

### Keputusan penggabungan

| Sumber / keluarga host | Implementasi akhir dan kemampuan yang dipertahankan |
| --- | --- |
| MegaPlayCipher pada AniKoto, AniPM, AniSuge, AniWaves, NineAnime, TwoDHive, kedua Raghav | `megaplay/MegaPlay.kt`: satu AES/CBC decoder, key/IV dinamis per host + seed fallback; token HMAC CDN; URL lama dan domain alternatif tetap didukung adapter. |
| MegaPlayResolver / MegaPlayHelper | Satu `megaplay.MegaPlayHelper`; basis aggregate mempunyai audio-aware master, varian kualitas, subtitle/header dan pilihan dub/sub; fallback master dari AniKoto dipertahankan. URL varian `../` dan `/` diselesaikan dengan URI, iframe playlist diabaikan. |
| AniPM MegaPlayBackup | Memakai cipher bersama. Kebijakan ranking 720p/single-link dan dedup `seenLinks` tetap adapter AniPM karena bukan kebijakan semua provider. |
| NineAnime MegaPlay/Vidmoly/Moon | Cipher memakai `megaplay`; migrasi CDN legacy dan parser iframe/plain player tetap pada `nineanime`, bukan ditimpa parser host lain. |
| AniWaves echo/filemoon/myvidplay (standalone/aggregate) | `animehosts`: satu set adapter; WebView dibatasi semaphore, HLS dan MP4 dipertahankan. Filemoon modern pada `filemoonextractor` tetap berbeda protokol challenge API, sehingga tidak dibuang. |
| AniSuge mapper dan Pahe redirector | `anisuge/AniSugeResolver.kt`; aggregate mengimpor implementasi yang sama. Payload sub/dub dan download per kualitas tetap ada. |
| Kwik lokal AniSuge/Raghav dan library Kwik | `kwikextractor/KwikExtractor.kt`: parser Cloudflare/packed/HLS lama tetap prioritas; ditambah source plain dan form `_token`/redirect dengan retry 419. Registrasi mengarah pada satu kelas global. |
| GoTaku API, crypto dan proxy | `gotaku`: file standalone/aggregate identik setelah normalisasi package, sehingga aggregate memakai dependency ini. Dekripsi manifest, segment bytes, proxy lokal dan header tetap ada. |
| FlixCloud ReAnime/aggregate | `flixcloud/FlixDownload.kt`: download IP-bound, progress, signed token, ukuran/kualitas dan host balasan; implementasi aggregate mandiri menggantikan dependency balik ke ReAnimeApi. |
| HDHub4u / JustPlay HDHub4uSources | `hdhub4u.HdhubSources` dan DTO `HdhubEntry`/`HdhubResolved`: file berbeda hanya penamaan dan domain Firebase; versi dengan Firebase + status-host fallback dipakai kedua pemanggil. Parser katalog masing-masing tetap ada. |
| FirebaseDomainHelper identik | `remotedomains`: satu cache TTL dan fallback key `_url`/`_domain`. Varian helper berbeda pada aggregate/Multimovies/TwoDHive dipertahankan karena perilaku atau key cache berbeda. |
| Movy source dan modul Movy yang sudah ada | `movy`: 18 lane lama tetap ada + Tampa/Orlando; retry 401/429/decrypt marker, eviksi seed, judul Jerman Berlin. `MovyCipher` menyimpan algoritme mvm1; DTO legacy playlist/map dan semua alias subtitle tidak diganti versi source yang lebih sempit. Duplikat resolver provider yang tidak dipakai dibuang. |

Wrapper source lama yang masih diperlukan untuk memilih server tidak disatukan
hanya karena nama host serupa: adapter MMFilemoon/Byse, Vidhawk, Kiwi, VCloud,
GDFlix, proxy GoTaku/Senshi, serta DRM IPTV memiliki kontrak/protokol sendiri.
Header, referer, cookie, subtitle, kualitas, audio, DRM dan server fallback tetap
mengikuti sumber. Library tidak bergantung pada project provider.

### Modul baru menurut pemakai

| Provider / sumber | Library langsung |
| --- | --- |
| `AniChan` | `anichan` |
| `AniHosts` | `anihosts` |
| `AniKotoAnime` | `anikotoanime` |
| `AniLight` | `anilight` |
| `AniPM` | `anipm` |
| `AniSuge` | `anisuge` |
| `AniWaves` | `aniwaves` |
| `Anidap` | `anidap` |
| `AnimeInWeb` | `animeinweb` |
| `AnimeTH` | `animeth` |
| `AnimeWorldIndia` | `animeworldindia` |
| `Anv` | `anv` |
| `DamiTVProvider` | `damitv` |
| `EliteStreams` | `elitestreams` |
| `GoTaku` | `gotaku` |
| `HDHub4u` | `hdhub4u` |
| `HiCine` | `hicine` |
| `JustPlay` | `justplay` |
| `Kdesa` | `kdesa` |
| `LIVETVProvider` | `livetv` |
| `LiveTGTV + M3U PLAYER` | `livetgtv` |
| `Multimovies` | `multimovies` |
| `Nepu` | `nepu` |
| `NetNaija` | `netnaija` |
| `NetNaija-box` | `netnaijabox` |
| `NineAnime` | `nineanime` |
| `Play4u` | `play4u` |
| `RaghavAnime` | `raghavanime` |
| `RareAnimesIndia` | `rareanimesindia` |
| `ReAnime` | `reanime` |
| `TheMoviesFlix` | `themoviesflix` |
| `Toonix` | `toonix` |
| `TorrentsV1` | `torrentsv1` |
| `TwoDHive` | `twodhive` |
| `VegaMovies` | `vegamovies` |
| `Xanime` | `xanime` |

Dependency Material/AppCompat dipertahankan hanya bila UI settings/challenge memang
menggunakannya. Gson memakai `compileOnly` (API/runtime CloudStream). Tidak ada
wrapper atau Maven lokal asal yang dipakai. Library resources tetap dikemas secara
transitif oleh root; setting XML provider LiveTV/NetNaija-box memakai resource plugin.
`RuntimeConfig.kt` library LiveTV/Torrents menyimpan konfigurasi publik sebagai Kotlin
agar ikut DEX; tidak bergantung pada output Java BuildConfig yang tidak dipaketkan task root.

Unit test baru `megaplay` mencakup AES token, signature HMAC, varian HLS, URL bertanda
tangan relatif dan iframe. Test `movy` membandingkan wire format dengan implementasi
asal sebagai fixture oracle di source set test saja. Tidak ada kredensial pribadi.

## Snapshot source Arab (10 Desember 2026)

Bahan `source/` saat ini berisi 12 provider Arab dan satu template; daftar 38
provider pada bagian sebelumnya adalah riwayat snapshot lama. Inventaris file,
hash, deklarasi, metadata dan import: [MIGRATION-SOURCE-INVENTORY.md](../MIGRATION-SOURCE-INVENTORY.md).
Seluruh 12 katalog/entry point baru memakai paket `com.moviro` di `src/ar`.
Tidak ada MainAPI atau plugin kosong yang diterbitkan dari modul library.

| Sumber | Implementasi akhir / keputusan |
| --- | --- |
| ArabicToons | `arabictoons/ArabicToonsPlayback`: source/video, URL video_url dan endpoint download. |
| Cartoony dan Carateen | `cartoony/CartoonyPlayback` dan `carateen/CarateenPlayback` menyimpan pemilihan SP, VOD, Pegasus dan legacy. AES/CBC/PKCS5Padding dengan input hex serta envelope plain/encrypted identik digabung menjadi `spacetoongo/SpaceToonEnvelope`. Kunci protokol publik berasal dari kedua implementasi sumber, bukan kredensial pribadi. Katalog dan playback berbagi helper request yang sama; tidak ada decoder runtime di provider. |
| ConanAraby | `conanaraby/ConanArabyPlayback`: request, iframe parameter dan player source; helper fetch dipakai katalog melalui instance yang sama. |
| CleanWatch / DriveM3UProvider | `cleanwatch/CleanWatchProviderPlayback`: payload cw, direct MP4/HLS dan registry extractor Dood/myvidplay. Tidak menyalin implementasi Dood lain. Parsing playlist M3U sebagai katalog tetap pada provider. |
| PGMED | `googledriveextractor/DrivePlaybackResolver`: get_video_info, hlsvp/player_response, cipher URL, pemilihan muxed, UUID dan fallback direct. `DriveVideoInfo` mendekode form tepat sekali agar signature query tidak rusak oleh double URL decode sumber. Memanggil GoogleDriveExtractor global agar cookie/form hidden tidak disalin. Fallback /uc yang bisa menyimpan UUID dalam teks tetap tersedia. GoogleDrivePlayer dan GdrivePlayer tetap berbeda protokol. |
| QFilm / VidMoly | `vidmolyextractor/VidMolySources`: parser tunggal file/source, single/double quote, escaped URL dan array multiline tanpa trailing comma. `VidMolyExtractor.resolvePage` mempertahankan mirror input, header, referer dan generator HLS QFilm. Jalur canonical lama tetap memakai PlaylistUtils; `qfilm` hanya memegang pemilihan server dan scan generik/fallback. Tidak ada provider lama dalam closure dependency VidMoly yang perlu dinaikkan versinya. |
| Shahid4u / FastVid / FastVed | `shahid4u/Shahid4uPlayback` mempertahankan ranking server, header, referer akhir, Cloudflare, inline player dan WebView. Host adapter berada di `earnvids`: FastVid/FastVed berbagi satu kelas, protokol fdewsdc tetap mempunyai referer khusus. Parser hls4/hls/hls2/hls3/file menerima relative/protocol-relative URL dan signed query. Packer lokal diganti `unpacker.autoUnpacker` dengan maksimal empat lapisan. VidHide tetap terpisah karena protokol/header dan playlist/subtitle berbeda. |
| FaselHDX | `faselhdx/FaselHDXPlayback`: sesi Cloudflare tunggal untuk katalog dan playback, mutex, cookie cache TTL, prewarm, retry, modern UA dan player WebView. Katalog memanggil helper sesi yang sama agar tidak membuat clearance kedua. |
| EgyBest | `egibest/EgibestPlayback`: onclick loadIframe, iframe source, registry dan WebView. URL relatif memakai fixUrl global bersama; katalog tetap memakai fixUrl API provider. |
| StarDima | `stardima/StarDimaPlayback`: Hyperwatching GET/POST, HTML/JS player source, referer/UA, raw MP4/HLS dan host fallback. Tidak disamakan dengan Topcima hanya karena bentuk helpernya mirip. |
| Topcima | `topcima/TopcimaPlayback`: Vidtube, Cloudflare, WebView dan pemilihan server. Parser Packer Vidtube yang toleran terhadap count/dictionary tidak cocok tetap dipertahankan; shared JsUnpacker sengaja menolak mismatch itu, sehingga menggantinya langsung akan menghilangkan fallback asal. |

Semua resolver memakai callback CloudStream. URL/nama provider dibaca melalui
getter constructor agar perubahan domain runtime tidak mengunci host lama.
Request helper katalog yang dipakai playback dipindahkan ke library dan diakses
melalui satu instance. Library tidak mempunyai dependency balik ke provider.
Tidak ada dependency eksternal runtime baru; test menggunakan JUnit yang sudah
tersedia di suite lain. Library resources transitif tetap dikemas root.

Perubahan artefak `googledriveextractor` ikut mengubah provider pemakai transitif:
Anichin versi 3 → 4, CA3D 2 → 3, Yunshan-ID 2 → 3. Tidak ada versi provider lama
yang diturunkan. Provider Arab baru tetap versi 2/status beta.

Tidak ditemukan donation pada bahan source Arab atau runtime. Bahan source,
atribusi, contoh resource dan Gradle Wrapper asal dipertahankan tanpa dipakai
build Moviro. Perintah build/test, pemeriksaan DEX dan keterbatasan HTTP/perangkat
dicatat pada bagian verifikasi snapshot saat ini di [MIGRATION.md](../MIGRATION.md).


## Snapshot source 44 provider

Inventaris [file sumber](../MIGRATION-CURRENT-INVENTORY.md) dan
[pemetaan provider/verifikasi](../MIGRATION.md) merujuk snapshot 219 file saat ini.
Snapshot Arab 13 modul di atas tetap sebagai riwayat.

| Keluarga / sumber | Keputusan runtime dan kemampuan yang dipertahankan |
| --- | --- |
| UniversalExtractor Anime4up/Egydead/LarozaTv/Shahid4u, Extractor MyCima/Cimalight/Wecima | Satu `arabichosts`: versi dengan kualitas hint-priority, normalisasi URL, base64 whitespace dan invalid hex yang aman, semua domain/alias. Legacy Packer count/dictionary mismatch dari versi lama digabung sebagai fallback; bukan dihapus demi parser yang lebih ketat. |
| Dood/Playmogo/MyVidPlay | `doodextractor` global: redirect/referer/cookie, title quality dan subtitle lama tetap; pass_md5 single/double quote dan request XHR/UA sumber digabung. Adapter nama/domain tidak menyimpan parser duplikat. Playmogo nekopoi tetap mempunyai protokol/token berbeda dan tidak diganti. |
| OK.ru | `okruextractor` global: metadata object/string, semua kualitas MP4/HLS/DASH lama; videoembed, elemen data-options umum dan hlsMasterPlaylistUrl sumber ditambahkan. |
| StreamTape | `streamtapeextractor`: mirror input dipertahankan; robotlink/ideoolink single/double quote, concat/substring, query &stream, header dan subtitle dipertahankan. Parser pure diuji fixture. |
| MixDrop | `mixdropextractor`: packed/plain, single/double quote, URL relatif/protocol-relative dan remote subtitles; header dan subtitle eksternal lama tetap. |
| Mp4Upload | `mp4uploadextractor`: embed normalisasi, player.src kedua jenis quote/direct fallback, kualitas HEIGHT, signature dan referer input/embed. |
| MEGA Anime4up/Witanime | Dua proxy/socket AES CTR duplikat dibuang dari runtime baru. `arabicmega` menormalisasi file/embed/hash domain .nz/.co.nz dan raw AES 16-byte menjadi wire key 32-byte ekuivalen dengan nonce nol. Server `megaextractor` bersama mempertahankan Range/HEAD/CTR, media dimuat saat player membaca; test server 9 kasus dan adapter 3 kasus. |
| EarnVids Animerco/Lodynet/Replaymatch | Parser global `earnvids`, API langsung `EarnVidsResolver.extract`; header khusus fdewsdc, ranking hls4/hls/hls2/hls3/file, relative signed query dan unpack empat lapis tetap. Dua salinan yang tidak dipakai tidak dikemas lagi. |
| Mail.ru Animerco/Witanime | `arabichosts/MailruExtractor`: metadata nullable, id tanpa query, video_key cookie, HLS/MP4 dan kualitas. |
| Videa Animerco/Witanime/Universal | `ArabicVideaExtractor`: nonce/RC4 portable, XML plain/encrypted, single/double quote nonce, semua kualitas, signed md5/expiry, referer. Parser malformed ditolak, bukan mengakses indeks tidak valid. |
| Videas/4Shared/GoFile Witanime/Universal | `arabichosts/WitAnimeHosts`: Videas opening/config, domain .fr/.com, semua asset HLS/MP4 dan subtitle; 4Shared lebih banyak bentuk URL dan protocol-relative; GoFile dynamic token serta static token fallback, children object/array/file, cookie dan pemilahan arsip. |
| Google Drive Witanime | Memakai `googledriveextractor.GoogleDriveExtractor` global dengan form confirmation/cookie, menggantikan direct URL tunggal tanpa pemeriksaan. |
| Videoland TukTukcima/Universal | Parser shared `arabichosts` dengan HLS .txt/.m3u8 dan MP4; adapter TukTuk tetap menambah header Android/client-hints/CDN sumber. |
| YonaPlay | Legacy `_E` + sources/api AES-GCM dan session/init-session API Witanime tetap dua jalur karena kontrak server/kunci berbeda. DotPlay dipakai bersama, bukan menyalin parser lain. |
| Vidstack/UPNShare/StreamP2P/RPM, MegaMax, Byse | Tetap adapter khusus `arabichosts` karena protokol API, key derivation, Inertia/subtitle, leech/mirror, POW dan alias berbeda dari resolver lama. Implementasi library lama tetap tersedia untuk pemakai lama; tidak ditimpa versi yang lebih sempit. |
| Cloudflare solver per-situs | Dipindah ke library pemakai; variasi cookies/finalUrl, UA, UI WebView, mutex/prewarm dan persist-domain mengikuti kontrak masing-masing. FaselHDX lama tetap tersedia dalam modul gabungan yang sama. |
| YouTube | Pakai `youtubeextractor` yang sudah ada, tanpa NewPipe app internals. Adaptive DASH/audio, HLS, progressive dan subtitle global dipertahankan; katalog/settings/Shorts asal tetap di provider. |
| Carateen AES envelope | Memakai `spacetoongo.SpaceToonEnvelope`, termasuk JSON array/plain dan ciphertext hex, sehingga tidak ada decoder AES duplikat pada provider baru. |

Seluruh import, callback, registry dan dependency pemakai diperbarui. Provider
lama pemakai transitif Dood/OK.ru naik versinya (Anichin, CA3D, Yunshan-ID);
pengemasan library/resources root tetap utuh. Library baru tidak mempunyai plugin
entry point, release metadata atau dependency ke project provider.


## Snapshot Bangladesh / India — 11 Desember 2026

Inventaris lengkap: [MIGRATION-BD-INVENTORY.md](../MIGRATION-BD-INVENTORY.md).
Pemetaan seluruh 14 modul / 20 provider: [MIGRATION.md](../MIGRATION.md).
Basis audit aktif: commit 0293b94, implementasi saat ini, registrasi, dependency
transitif dan suite test; clone lokal tidak mempunyai commit sebelum snapshot itu.

| Host/protokol | Perbandingan sumber dan keputusan |
| --- | --- |
| GDFlix Mlsbd/CineDoze/TheMoviesFlix | Source berbeda penamaan/helper PixelDrain dan parameter callback yang tidak terpakai; request goto/token GET, R2, Workers Location, PixelDrain, Fast Cloud dan DriveBot sama. Satu `bdhosts.GDFlix`, semua alias tetap terdaftar. |
| GDFlix 9kMovies | Parser dasar sama, tetapi hanya menerima link seekable: GET Range bytes=64-127 harus 206, JSON/HTML ditolak; PixelDrain probe bytes=0-15 boleh 200/206. `SeekableGDFlix` adalah konfigurasi parser bersama, bukan salinan parser. Instant DL, UA, DriveBot token/POST/session cookie dan label kualitas tetap. Registrasi alias 9k memakai policy yang sama. |
| GDFlix BanglaPlex | Memakai selector div.text-center, speed-dl/mxgserver, request perantara R2/Pixeldrain dan loadExtractor pada host akhir. `BanglaGDFlix` tetap adapter terpisah karena kontrak/seleksi host berbeda. Semua domain io/vip/dev/cfd/new1–4/new10 tetap. |
| HubCloud source 9k dan TheMoviesFlix | Satu parser gamerxyt/#download, Fast/10Gbps/PixelDrain; requireRange hanya pada adapter 9k. Source TheMoviesFlix tetap dapat mengembalikan direct tanpa probe, 10Gbps memakai Location. Signed URL/quality dipertahankan. |
| MultiCloudLinks / GDxFiles Mlsbd + CineDoze | Satu implementasi `bdhosts.MultiCloud`: Turbo R2/Location + GDFlix fallback; GDx R2 completionUrl dan status completed/active. |
| SaveLinks / FilePress iframe API | `bdhosts.DownloadNavigation`: GET/unlock text/plain POST dengan cookie/Host lama; FilePress /api/file/alternativeSource → iframe → registry. Bukan pengganti TmfSources/FilePress lama yang mempunyai kontrak lain. |
| PasteURL/PasteTot dan StreamHG/Vibuxer | Satu per keluarga di bdhosts; form input POST, recursive registry, packed/plain MP4/HLS, subtitle, mirror rewriting dan referer tetap. Logging URL/payload asal tidak dimigrasikan agar signed token tidak masuk log. |
| ECloud | Protokol /stream + /file, proxies gdmax/toxcloud/gofile, worker session ready, direct server dan Lulu fallback dipertahankan. Kebijakan unknown quality Googleusercontent tetap prioritas rendah, bukan disamakan dengan mirror seekable. |
| BBUpload | Satu AJAX getdownload berdasarkan query v di authority input; XHR/referer, FileName quality dan URL download lengkap. |
| Dood / StreamTape / MixDrop aliases | Adapter komposisi ke library global yang sudah aktif; tidak menyalin parser built-in/versi source. Alias input dipertahankan. Movearnpre/Morencius tetap turunan API VidHidePro sumber, karena library VidHide aktif hanya packed playlist. |
| UploadFlix / WatchOnline | Form POST/cookie, title quality, direct Range probe, subtitle VTT; WatchOnline memverifikasi master/variant/TS sync byte, dengan HLS type dan UA/referer asli. |
| CircleFTP | Pemetaan domain → IP, kedua callback domain/direct-IP dan header Connection close/Accept-Encoding identity berada di circleftp. |
| BDIX live / Dflix / DhakaFlix | Player iframe/base64 → fmp4 M3U di bdix, liveServer fallback tetap; callback live M3U8 berbeda dari direct VIDEO Dflix/Dhaka. Katalog channel/season/search tetap di provider. |
| RoarZone Emby | Satu instance sesi dipakai katalog dan resolver: public guest (tanpa password pribadi), mutex, retry 401, PlaybackInfo POST + fallback item, HLS/direct container/MediaSourceId/token, subtitle text stream dan label kualitas/ukuran. DTO ada di library; tidak ada dependency balik. |

Implementasi aktif TheMoviesFlix mfx/drive pages serta TmfNet/TmfSources dan host
FastDL/VCloud/VegaDrive/FilePress dipertahankan. Katalog Hindi ditambahkan ke plugin
sama tanpa mengubah payload episode lama (pipe/newline). Versi provider 2 → 3;
path berubah en → all agar metadata bahasa sesuai kedua katalog. Tidak ada pemakai
lain dari library themoviesflix; provider lama lain tidak berubah artefaknya.

Build root tetap memasukkan DEX library transitif dan resources. Tidak ada library
baru yang mempunyai MainAPI, @CloudstreamPlugin, metadata provider atau task rilis.


Perbandingan terhadap resolver aktif lain juga mempertahankan perbedaannya:
`vegamovies.VegaSources`/`justplay.VegaMoviesSite` memakai tombol Generate dan
filter arsip; `hdhub4u.HdhubSources` memakai label FSL/T3/Buzz/Instant dan fallback
scope; `rareanimesindia` memakai fslv2 + redirect pixel.hubcloud.ist, kualitas unknown
dan UA khusus. Jalur source gamerxyt/#download + Range probe tidak membuktikan
kontrak-kontrak itu setara, sehingga resolver lama beserta seluruh pemakainya tetap.
`arabichosts.StreamHgExtractor` memakai origin headers, ranking hls4/hls2/hls3/hls,
satu HLS melalui generator, dan fallback MP4 720p. Varian Bangla memerlukan mirror
rewriting, seluruh MP4/HLS + VTT dan referer halaman embed; keduanya dipertahankan
sebagai adapter protokol berbeda tanpa mengubah artefak provider Arab lama.

Fixture offline baru menguji request dan hasil callback untuk GDFlix/direct +
DriveBot cookie/token, Range 206/200/HTML/relative redirect, UploadFlix form/cookie,
WatchOnline master/variant/segment + subtitle, SaveLinks text POST, BBUpload AJAX,
Bangla indirect R2/Speed-DL, StreamHG HLS+MP4+VTT, MultiCloud/GDx status, ECloud
proxy/worker/priority, CloudTV base64, CircleFTP IP/header, dan RoarZone 401 session
refresh/PlaybackInfo fallback/subtitle/direct+HLS. Test runtime serialization dan
cryptography hanya dipakai API CloudStream dalam JVM, bukan dependency plugin.


## XVideos dan perbaikan artefak ganda — 11 Desember 2026

### XVideos

| Aspek | Keputusan |
| --- | --- |
| Sumber perilaku | `xvideos-toolkit.js` di root (bukan dependency runtime) diport ke `lib/xvideosextractor`; tidak ada Node/Chromium atau npm di build Android. |
| Katalog | Beranda `/` + `/new/<n>`, best bulanan `/best/<YYYY-MM>[/n]`, tag `/tags/<slug>[/n]`, pencarian `/?k=&p=` (indeks `p` 0-based, berbeda dari beranda), detail `/video.<eid>/<slug>`, rekomendasi dari `var video_related`. |
| Mode | Preferensi disimpan di `SharedPreferences` provider; sesi memakai cookie `session_token`. POST `/switch-sexual-orientation/<mode>/<from>` terverifikasi 302 untuk straight/gay/trans dan 404 untuk lesbian, sehingga lesbian memakai `/tags/lesbian` tanpa POST. Cookie `Set-Cookie` dipecah per baris (bukan koma; `Expires` mengandung koma) dan menyimpan domain/path/expiry/secure/HttpOnly. Respons dari mode lama dibuang lewat penghitung epoch; preferensi diterapkan ulang bila `session_token` hilang. |
| Playback | `setVideoHLS` (master + varian relative), `setVideoUrlHigh` (360p), `setVideoUrlLow` (240p). Query bertanda tangan dipertahankan; referer/UA dikirim ke CDN tanpa cookie situs. Tidak ada URL halaman HTML yang dikembalikan. |
| Konten | Seluruh metadata, katalog, pencarian, rekomendasi, dan detail memakai `TvType.NSFW`; provider `src/all/XVideos` versi 2. |

Probe manual terhadap situs publik (harness sementara, tidak dikomit): beranda 48 item,
halaman 2 berbeda 27 item, pencarian 27, best 26, gay 47, trans 48, lesbian 24;
master HLS 200 dengan varian 360p/480p/1080p, media playlist 66 segmen, satu segmen
`video/mp2t` 200 dengan sync byte `0x47`; MP4 `Range: bytes=0-1023` menjawab 206
`video/mp4` dengan `ftyp`. Playback di player Moviro belum diuji dalam sesi ini.

Batasan: sesi lesbian memakai tag listing; pencarian tetap mengikuti orientasi
cookie terakhir (straight/gay/trans), karena situs tidak menyediakan orientasi
lesbian pada endpoint switch. Komentar dan unduhan toolkit tidak diport karena
API CloudStream tidak menampilkan keduanya sebagai katalog.

### Artefak `.cs3` ganda (dilaporkan sebagai kegagalan Okru)

Build root gagal pada `:make` dengan `Entry the-movies-flix.cs3 is a duplicate
but no duplicate handling strategy has been set`. Penyebabnya bukan Okru:
`src/en/the-movies-flix` masih ada sebagai sisa migrasi path en → all, dengan
`TheMoviesFlix.kt` identik byte-per-byte dan nama artefak yang sama. Modul `all`
(kelas yang sama + `TheMoviesFlixHindi` + registrasi `bdhosts`) adalah penerusnya,
sesuai catatan migrasi Bangladesh. Modul en yang basi dihapus; tidak ada provider
lain yang dihapus atau di-stub.

`lib/okruextractor`, `lib/core`, `lib/playlistutils`, seluruh call site
(`embedded`, `omniembedextractor`, `arabichosts`, CA3D/Yunshan), dan registrasi
plugin dikompilasi tanpa error signature/constructor; `OkruExtractor` tetap
`StreamExtractor` dengan `getUrl(...)` dan `resolveStreams(...)` yang sama, dan
file `OkruExtractor.kt` duplikat di root repo sudah tidak ada pada HEAD. Karena
perilaku Okru tidak berubah, tidak ada versi provider pemakai yang dinaikkan dan
tidak ada fixture Okru baru; suite Okru memang belum memiliki test sendiri.

## Dailymotion: audio fMP4 pada player CloudStream

Perbandingan dilakukan terhadap kode aktif, riwayat `c38c624`/`a9efb59`, dan
salinan Aniyomi di `dailymotionextractor/`. Alur fMP4 Aniyomi mengandalkan FFmpeg:
manifest DASH hasil adapter hanya mencantumkan `audio/mp4`/`video/mp4`, tanpa
`codecs`. Player CloudStream memerlukan codec untuk mengenali sample MIME type
rendition audio sebelum memilih decoder. Karena itu adapter sekarang membaca
`CODECS` dan `RESOLUTION` dari varian master yang dipilih, menulis codec audio
serta video secara terpisah, dan menambahkan `contentType` pada adaptation set.
Codec AAC-LC dan HE-AAC mengikuti playlist, bukan diasumsikan sama.

| Varian / kontrak aktif | Perilaku yang dipertahankan atau diperbaiki |
| --- | --- |
| Metadata publik, URL video/embed/short dan query `video=` | Jalur metadata cepat serta fallback HTML tetap tersedia. |
| Video berpassword | OAuth/GraphQL, cookie dan header khusus diteruskan ke master, media playlist dan segmen seperti sebelumnya. |
| fMP4 dengan audio terpisah | HLS master `Auto` ditawarkan pertama untuk audio default/pilihan bahasa native. Pilihan DASH per kualitas/bahasa tetap tersedia dengan codec asli agar dikenali player CloudStream. |
| MPEG-TS / metadata format campuran | Jalur HLS dan daftar kualitas/audio lama dipertahankan. |
| Audio embedded / tanpa rendition terpisah | Tetap HLS; tidak membuat adaptation set audio palsu. |
| Codec master tidak tersedia/tidak dikenal | Pilihan HLS Auto tetap tersedia; permintaan DASH memberi error bermakna dan tidak mengarang codec. |
| Header, URL bertanda tangan, subtitle, range dan seek | Header master/media/segmen, query encoding, subtitle semua varian, dan adapter range/seek lama dipertahankan. DASH membaca master sekali lagi saat manifest lokal diminta. |

Pemakai langsung/transitif yang dinaikkan versinya: Anichin, CA3D, Donghub,
YunshanID (`embedded` → `dailymotionextractor` → `hlsdash`). Resolver
`QesehDailymotionExtractor` memiliki kontrak terpisah dan tidak diganti.

Fixture offline baru pada `:lib:hlsdash:testDebugUnitTest` memeriksa codec
AAC-LC/HE-AAC, dimensi, adaptation set audio, URL bertanda tangan, header/cookie,
init segment, byte range upstream/downstream, serta video tanpa audio terpisah.
Build dan suite Gradle tidak dijalankan karena instruksi pengguna melarang build
serta unduhan modul lokal; playback di aplikasi belum diverifikasi.

## xHamster (library baru, 12 Desember 2026)

`lib/xhamsterextractor` dibuat baru untuk provider `src/all/Xhamster`; tidak ada
implementasi xHamster aktif sebelumnya di repo, jadi tidak ada kode lama yang
digabung atau dihapus. Toolkit `xhamster-toolkit.js` tetap dipertahankan sebagai
referensi dan tidak dipakai saat runtime.

Perbandingan kontrak toolkit dengan respons situs aktual (diperiksa 12 Des 2026):

| Kontrak toolkit | Temuan live | Keputusan implementasi |
| --- | --- | --- |
| Sumber diacak sebagai **hex** dengan tabel algoritma di kode (`BYTE_ALGORITHMS`) | Halaman mengirim string **base64** (`xplayerSettings.sources.hls.h264.url`, ±183 karakter) dengan layout `ciphertext || int32_le(header)` | `XhamsterCipher` memakai decoder base64 tabel kunci + generator `of()` yang diekstrak dari bundle player dan diverifikasi lewat vector offline; `decipherFormatUrl` hex toolkit tidak dipakai untuk jalur playback. |
| HLS utama dibuka dari `xplayerSettings.sources.hls.h264.url` | Decoder sumber terenkripsi belum berhasil direproduksi penuh untuk korpus live (semua kandidat checksum/printable gagal), sedangkan halaman detail selalu mem-preload master HLS yang sama secara **tidak terenkripsi** | Provider memakai `<link rel="preload" … as="fetch">` (master yang benar-benar dipakai player di browser) sebagai sumber HLS pertama; sumber terenkripsi tetap di-decode dan dipakai bila valid, kalau tidak dilewati. Prelaod diuji live: master 200 `application/vnd.apple.mpegurl`, varian 200, segmen 206 `video/MP2T` dengan sync byte TS. |
| Pagination straight `/new/N` | `/new/2` menjawab 404; `/newest?page=2` mengembalikan halaman 1; `/newest/2` memberi kartu berbeda | Pagination memakai suffix path (`/newest/<n>`, `/gay/newest/<n>`, `/shemale/newest/<n>`). |
| Kartu listing dari HTML | Kartu di atas lipatan dirender sebagai skeleton dengan teks bertopeng (`***`) | Kartu diambil dari `window.initials` (`layoutPage`/`searchResult` → `videoThumbProps`), HTML dipakai sebagai fallback; nama uploader bertopeng tidak ditampilkan. |
| Mode lewat cookie `x_content_preference_index` | `/search/<q>` mengikuti cookie, tetapi `/gay`/`/shemale` hanya tersedia di bawah prefix path | Mode dikirim sebagai cookie sekaligus prefix path; perubahan mode menaikkan epoch agar respons lama tidak menimpa cookie jar. |

Variasi yang belum dapat diverifikasi: varian MP4 (`videoModel.sources`) dan
jalur `/api/front/player/video-list/<id>` untuk rekomendasi. Keduanya dipertahankan
sebagai jalur opsional dengan fallback (rekomendasi dari `relatedVideosComponent`,
atau kosong) dan tidak diklaim berfungsi hanya karena kode tersedia.

## Xhamster catalogue metadata and search pagination (2026-12-12)

Compared the active parser/session/provider, initial Git snapshot and root
`xhamster-toolkit.js` without replacing the production playback implementation.
HTML `data-previewvideo` is a video; `previewThumbURL` in existing JSON fixtures
is a WebP image. Related `trailerURL` is a WebM preview. These variants remain
separate: only validated video fields populate internal catalogue metadata;
trailers/previews never become full playback sources. JSON title/poster wins,
with missing preview filled from the matching HTML card. Xhamster is the only
consumer of xhamsterextractor and its provider version advances to 3.

The resolved CloudStream API supports official paged search but does not expose
`videoPreview` on SearchResponse or supported extra metadata. Preview delivery
therefore remains blocked at that external API boundary. See
[the contract, inventory and verification limits](../docs/catalogue-metadata.md).
Offline regression tests cover preview variants and real session page/query/mode
requests. Pagination now requires explicit source evidence rather than card count.

## Xhamster preview recheck (2026-12-13)

Follow-up: the version 4 provider transports parsed preview metadata through a
delegating SearchResponse with public getVideoPreview/getVideoPreviewHeaders
getters. The sibling Moviro app reads these generically before mapping cards;
getYear preserves concrete movie metadata. Shared CloudStream ABI, parser,
session, playback, query encoding and cookie contracts remain unchanged. Only
Xhamster consumes this library. Preview headers explicitly carry Referer/UA,
independently of poster metadata. No local Gradle build/test or device playback
was performed, per the user’s instruction; see docs/catalogue-metadata.md.

Audited the active snapshot `d461c7b`, Kotlin parser/model/session, provider and
all dependency call sites before editing. No extractor implementation was
replaced. The standalone toolkit's `mapThumbItem` incorrectly exposed image
`previewThumbURL` as `preview`; it now prioritizes the captured `trailerURL`
video candidate and applies the same conservative MP4/WebM URL check as Kotlin.
HTML `data-previewvideo` uses that check too. Image thumbnails, detail URLs,
full playback, mode/cookies and pagination retain their separate contracts.

Chromium inspection of home, search and recommendation detail pages reached a
regional age-verification wall (HTTP 200), without cards or video responses.
Actual preview bytes, headers and extensionless formats remain unverified;
existing captures are not proof of live media availability. Do not remove
compatibility fallbacks or infer absence of previews from this result.
See `docs/catalogue-metadata.md` for observations and the still-missing upstream
SearchResponse/builder/DTO/UI contract. Shared sanitized fixtures cover all
three parser routes and toolkit recommendations. Only toolkit/tests/docs change;
no provider runtime artifact or version changes in this recheck.

## XVideos catalogue preview and paged search — 13 Desember 2026

Audited clean `161982c`, toolkit parser/listing/related callers, active session,
provider/preferences/plugin and all dependencies before editing. Only
`src/all/xvideos` consumes `xvideosextractor`; provider version 5 → 6. HLS/MP4,
signed query/variant handling, cookie/orientation and lesbian tag semantics stay
intact. Preview is independent optional catalogue metadata from `data-pvv`,
`data-video.previewVideo` or related `ipu`, never poster/sprite/trailer/playback.
Chromium public DOM and actual HTTP 200 video/mp4 bytes (`ftyp`) verified data-pvv
on home/search and ipu on related items. JSON previewVideo, WebM and relative URL
variants remain fixture-only; unknown extensionless media stays absent.

Provider uses official paged search with 0-based `p` and explicit next-page
metadata, retaining legacy first-page search. Parser adds the toolkit's explicit
active data-page successor fallback without count heuristics. Generic optional
getVideoPreview/getVideoPreviewHeaders getters follow the Xhamster convention.
Sibling `../Freepi-Agent` is absent, so application mapping/cache/cursor/UI and
device playback cannot be verified. No existing compatibility route was removed.
See [audit, live evidence and consumer requirements](../docs/xvideos-catalogue.md).
