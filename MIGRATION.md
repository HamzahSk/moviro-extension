# Migrasi snapshot Bangladesh / India — 11 Desember 2026

Snapshot `source/` saat ini **103 file, 14 modul ekstensi, 20 class provider** (termasuk
subclass varian domain/server), bukan snapshot Arab/38 modul pada riwayat di bawah.
Inventaris lengkap file, SHA-256, class/import, metadata dan dependency ada di
[MIGRATION-BD-INVENTORY.md](MIGRATION-BD-INVENTORY.md). Git awal bersih;
riwayat lokal hanya berisi commit `0293b94`, sehingga audit perubahan historis
lebih lama tidak tersedia. Kode aktif dan seluruh call site diperiksa terlebih dahulu.

## Pemetaan snapshot saat ini

| Asal | Modul tujuan | Hasil / perilaku yang dipertahankan |
| --- | --- | --- |
| `source/9kMovies` | `src/hi/9KMovies` | Info + Org dalam satu plugin; pagination, season/episode, Linkszilla, MobileJSR CSRF/cookie, UploadFlix, WatchOnline dan kebijakan seekable HTTP 206 dipertahankan. |
| `source/BanglaPlex` | `src/bn/BanglaPlex` | Katalog movie/serial, metadata/trailer, PasteURL/PasteTot, StreamHG/Vibuxer serta jalur GDFlix indirect R2/Pixeldrain dipertahankan. |
| `source/BdixBdipTV` | `src/bn/BDIXBDIPTV` | Dua provider BDIPTV + IPTVIDN, kategori live, pemeriksaan M3U, fallback liveServer dan payload JSON/legacy. |
| `source/BdixCircleftp` | `src/bn/BDIXCircleFTP` | API domain/IP fallback, pencarian/pagination, episode/anime; playback domain + Direct IP dan header identity/Connection tetap. |
| `source/BdixCloudTV` | `src/bn/BDIXCloudTV` | Katalog base64, filter channel aktif, pencarian fuzzy; decoder player base64 dan pemeriksaan M3U di library. Status down asal tetap 0. |
| `source/BdixDflix` | `src/bn/BDIXDflix` | Dua katalog movie/serial, season, pemeran/rekomendasi dan direct VIDEO. Status down asal tetap 0. |
| `source/BdixDhakaFlix` | `src/bn/BDIXDhakaFlix` | Empat varian server 14/7/9/12 dalam satu plugin; penelusuran direktori/episode/search dan VIDEO. Status down asal tetap 0. |
| `source/BdixRoarZone` | `src/bn/BDIXRoarZone` | Satu sesi Emby public guest untuk katalog/playback, mutex dan retry 401; PlaybackInfo/item fallback, direct + HLS, subtitle/kualitas dan format media tetap. |
| `source/CineDoze` | `src/bn/CineDoze` | Kategori, poster, series/episode, /links redirect, SaveLinks text POST/cookie, GDFlix/MultiCloud/GDx/FilePress. |
| `source/EmwBD` | `src/bn/EMWBD` | WordPress API/cache single-flight, kategori/detail/episode mediaData; ECloud stream+file, ToxCloud, Pixeldrain worker, Lulu fallback dan Instant prioritas rendah. |
| `source/Mlsbd` | `src/bn/MLSBD` | WordPress API/cache + HTML fallback, kategori/detail/episode; SaveLinks, GDFlix/MultiCloud/GDx/FilePress. |
| `source/MoviPK` | `src/en/MoviPK` | Katalog movie/serial, kualitas dan server; BBUpload AJAX/download alias dengan referer dan signed URL. |
| `source/Mp4Moviez` | `src/hi/MP4Moviez` | Katalog, pencarian/detail, direct FastxMp4 dan links4mad POST/extractor; alias StreamTape .site/.to dan Dood. |
| `source/TheMoviesFlix` | `src/all/TheMoviesFlix` | Digabung dalam artefak yang sudah ada; katalog Inggris TheMoviesFlix dan Hindi TheMoviesFlixHindi tetap dua MainAPI untuk domain/layout berbeda. Modul pindah en → all, versi 2 → 3. Parser mfx/drive/FastDL/VCloud/VegaDrive/FilePress lama tidak ditimpa; varian Hindi MobileJSR/veryfastdownload/GDFlix/HubCloud ikut library yang sama. |

Provider baru versi 2, authors ExtremeBoy; status 3/beta kecuali tiga modul BDIX
berstatus down pada sumber yang tetap 0. Bahasa bn/hi/en mengikuti metadata dan
isi sumber. TheMoviesFlix menjadi all karena mengemas katalog en dan hi; tidak ada
plugin rilis kedua untuk situs yang sama. Nama kelas plugin lama dipertahankan.
Provider lama lain tidak ditimpa atau dinaikkan tanpa perubahan artefak.

## Struktur, deduplikasi dan donation

Library baru: `bdhosts`, `bdix`, `ninekmovies`, `banglaplex`, `circleftp`,
`roarzone`, `cinedoze`, `emwbd`, `mlsbd`, `movipk`, `mp4moviez`.
`themoviesflix` diperluas dengan adapter katalog Hindi. Katalog tetap di `src/`,
playback/player parsing di `lib/`; model Emby ikut library agar tidak ada dependency
balik ke provider. Semua package runtime baru memakai com.moviro/com.moviro.lib.*.
Keputusan host dan perbedaan kontrak: [lib/MIGRATION.md](lib/MIGRATION.md).

Tidak ditemukan komponen/referensi donation, payment donation, dialog, resource
atau dependency donation di seluruh snapshot source. Tidak ada file bahan yang
perlu dihapus. Seluruh source, atribusi, manifest, icon, wrapper dan test asal
dipertahankan untuk audit. `source/gradle` adalah tooling asal, bukan provider dan
tidak dipakai build Moviro. Icon sumber tidak dibutuhkan runtime; metadata baru
menggunakan favicon sesuai konvensi repository. Tidak ada aset runtime lain dalam
snapshot. Test asal yang memanggil situs live tidak dipakai sebagai bukti migrasi;
fixture offline menguji kontrak resolver pengganti.

Tidak menambahkan dependency runtime eksternal baru. Alias Dood/StreamTape/MixDrop
memakai library global; VidHidePro alias memakai API CloudStream yang diwarisi
sumber karena berbeda dari library VidHide packed-only. Parser GDFlix dan HubCloud
lama dalam library/provider aktif lain tetap tersedia karena protokol/policy belum
terbukti setara; tidak diganti diam-diam oleh salinan source.

## Verifikasi snapshot saat ini

Perintah akhir berikut **lulus** dengan JDK 17, Android SDK 33 dan Gradle Wrapper 8.5:

```bash
./gradlew --no-daemon make makePluginsJson \
  :lib:bdhosts:testDebugUnitTest :lib:bdix:testDebugUnitTest \
  :lib:circleftp:testDebugUnitTest :lib:roarzone:testDebugUnitTest \
  :lib:core:testDebugUnitTest :lib:doodextractor:testDebugUnitTest \
  :lib:streamtapeextractor:testDebugUnitTest :lib:mixdropextractor:testDebugUnitTest \
  :lib:unpacker:testDebugUnitTest --max-workers=2
```

Hasil: **128 provider `.cs3`**, `build/plugins.json` JSON array dengan 128 entry
unik (tanpa library), dan **150 test, 0 gagal / error / skipped** pada sembilan suite.
Semua library, termasuk yang belum dipakai provider, terkompilasi oleh task root.

| Suite library | Test lulus |
| --- | --- |
| `bdhosts` | 12 |
| `bdix` | 2 |
| `circleftp` | 1 |
| `roarzone` | 1 |
| `core` | 3 |
| `doodextractor` | 1 |
| `streamtapeextractor` | 1 |
| `mixdropextractor` | 1 |
| `unpacker` | 128 |

Audit arsip dan DEX memeriksa setiap entry point, 20 class provider dari source,
katalog Inggris TheMoviesFlix yang sudah ada, resolver langsung, serta dependency
transitif Dood/StreamTape/MixDrop. Seluruh artefak modul sama byte-for-byte dengan
salinannya di build root; tidak ditemukan namespace com.redowan dalam DEX.
Tidak ada aset runtime baru yang perlu dikemas; pengemasan resources root tetap.

| Source | Artefak | Entry point | Provider source tercakup | Library DEX |
| --- | --- | --- | --- | --- |
| 9kMovies | `build/9k-movies.cs3` | `com.moviro.NineKMoviesPlugin` | 2 | 192 class |
| BanglaPlex | `build/bangla-plex.cs3` | `com.moviro.BanglaPlexPlugin` | 1 | 187 class |
| BdixBdipTV | `build/bdix-bdip-tv.cs3` | `com.moviro.BdixBdipTVPlugin` | 2 | 9 class |
| BdixCircleftp | `build/bdix-circleftp.cs3` | `com.moviro.CircleFtpPlugin` | 1 | 4 class |
| BdixCloudTV | `build/bdix-cloud-tv.cs3` | `com.moviro.BDIXCloudTVPlugin` | 1 | 9 class |
| BdixDflix | `build/bdix-dflix.cs3` | `com.moviro.DflixPlugin` | 2 | 9 class |
| BdixDhakaFlix | `build/bdix-dhaka-flix.cs3` | `com.moviro.BdixDhakaFlixPlugin` | 4 | 9 class |
| BdixRoarZone | `build/bdix-roar-zone.cs3` | `com.moviro.RoarZonePlugin` | 1 | 29 class |
| CineDoze | `build/cine-doze.cs3` | `com.moviro.CineDozePlugin` | 1 | 190 class |
| EmwBD | `build/emw-bd.cs3` | `com.moviro.EmwBDPlugin` | 1 | 188 class |
| Mlsbd | `build/mlsbd.cs3` | `com.moviro.MlsbdPlugin` | 1 | 188 class |
| MoviPK | `build/movi-pk.cs3` | `com.moviro.MoviPKPlugin` | 1 | 188 class |
| Mp4Moviez | `build/mp4-moviez.cs3` | `com.moviro.Mp4MoviezPlugin` | 1 | 187 class |
| TheMoviesFlix | `build/the-movies-flix.cs3` | `com.moviro.TheMoviesFlixPlugin` | 1 | 234 class |

Pemeriksaan namespace/registrasi/dependency, metadata bahasa/path, inventaris source,
referensi donation, whitespace file baru, serta `git diff --check` lulus. Source
103 file dan katalog Inggris TheMoviesFlix terbukti tetap byte-for-byte. Tidak
mengubah AGENTS.md, settings Gradle, workflow rilis, marker prompt, atau file sesi
free-pi/freebuff. Artefak/cache tetap diabaikan Git; tidak melakukan commit/push.
Peringatan SDK XML/deprecation/annotation Kotlin yang sudah ada tidak menggagalkan
build/test. Tidak ada kendala toolchain tersisa.

Tidak ada pengujian pemutaran Android atau akses login pribadi. Provider BDIX
memerlukan jaringan ISP Bangladesh; CloudTV bahkan memakai IP privat. Keberhasilan
kompilasi/fixture tidak membuktikan stream live dapat diakses dari runner.

---

# Riwayat migrasi snapshot source — 10 Desember 2026

Status Git awal bersih. Snapshot aktual berisi **45 modul ekstensi, 219 file**:
**44 provider** dan utilitas UI penilaian `Rate`; direktori `source/gradle`
adalah wrapper asal. Inventaris file/hashes/deklarasi/metadata sebelum perubahan:
[MIGRATION-CURRENT-INVENTORY.md](MIGRATION-CURRENT-INVENTORY.md).
Snapshot Arab 13 modul dan snapshot 38 modul di bawah merupakan riwayat, bukan
inventaris bahan saat ini. `source/` dipertahankan; hanya donation OscarTV dibersihkan.

Hasil: **40 provider baru + 4 penggabungan** ke modul yang sudah ada, sehingga
terdapat **115 modul provider**. Replaymatch mengikuti bahasa `en`; 43 provider
sumber lainnya `ar`. Modul baru versi 2, author ExtremeBoy, status beta 3;
Cimatn dan OscarTV tetap status broken 0 sesuai sumber. Empat modul gabungan naik
2 → 3. Metadata tipe media mengikuti `supportedTypes`, termasuk gabungan tipe
lama; icon memakai favicon situs. Tidak ada perubahan settings, build root,
AGENTS, prompt, atau workflow rilis.

| Asal | Tujuan | Status / kemampuan |
| --- | --- | --- |
| `source/5TV` | `src/ar/5TV` | Baru, versi 2; katalog, AJAX episode, pemilihan server dan callback stream. |
| `source/Aflaam` | `src/ar/Aflaam` | Baru, versi 2; kartu film/serial, kualitas, halaman watch dan iframe. |
| `source/Aia2tv 2` | `src/ar/Asia2TV` | Baru, versi 2; katalog drama Asia, episode dan server. |
| `source/Akwam` | `src/ar/Akwam` | Baru, versi 2; domain redirect, season/episode, kualitas dan download. |
| `source/Alooytv` | `src/ar/AlooyTV` | Baru, versi 2; discovery domain, homepage paralel, episode dan video/source. |
| `source/Anim3rb` | `src/ar/Anime3rb` | Baru, versi 2; sesi Cloudflare, vid3rb player, kualitas dan header; builder link diperbaiki agar header/referer benar-benar diterapkan. |
| `source/Anime-Phoenix` | `src/ar/AnimePhoenix` | Baru, versi 2; katalog anime, solver Cloudflare, pergantian domain dan pemilihan player. |
| `source/Anime4up` | `src/ar/Anime4up` | Baru, versi 2; katalog anime, AJAX, MegaMax/Share4Max, server paralel dan MEGA. |
| `source/AnimeRift` | `src/ar/AnimeRift` | Baru, versi 2; registrasi publik Firebase/perangkat, cache, katalog dan API stream. |
| `source/Animerco` | `src/ar/Animerco` | Baru, versi 2; AJAX server, subtitle, Videa/Mail.ru/YonaPlay, EarnVids dan fallback; callback channel tanpa runBlocking. |
| `source/Animewitcher` | `src/ar/AnimeWitcher` | Baru, versi 2; Algolia/Firestore, episode, server words, redirect dan settings. |
| `source/Bristege` | `src/ar/Bristege` | Baru, versi 2; katalog serial, episode dan server. |
| `source/Carateen` | `src/ar/Carateen` | Digabung, versi 3; API SP/TG/live baru + katalog/deep-link SP/VOD/Pegasus lama dalam satu plugin. |
| `source/Cee` | `src/ar/Cee` | Baru, versi 2; katalog Cinemana, aktor/season dan transcoddedFiles. |
| `source/CimaClub` | `src/ar/CimaClub` | Baru, versi 2; katalog film/serial, episode dan iframe. |
| `source/Cimalight` | `src/ar/Cimalight` | Baru, versi 2; katalog, sesi challenge dan dispatcher host bersama. |
| `source/Cimatn` | `src/ar/Cimatn` | Baru, versi 2; katalog/API dan server; status broken 0 sumber tetap dipertahankan. |
| `source/Egy` | `src/ar/EgyWatch` | Baru, versi 2; host config, katalog, season/episode dan API video. |
| `source/Egydead` | `src/ar/EgyDead` | Baru, versi 2; sesi Cloudflare, katalog/episode, MegaMax dan dispatcher. |
| `source/Elif` | `src/ar/Elif` | Baru, versi 2; katalog, solver Cloudflare dan stream. |
| `source/Faselhd` | `src/ar/FaselHDX` | Digabung, versi 3; katalog/paginasi/settings sumber + FaselHDX lama, prewarm/Cloudflare/WebView, timeout dan saved-link lama. |
| `source/Krmzy` | `src/ar/Krmzy` | Baru, versi 2; katalog, referer fallback dan player Packer. |
| `source/LarozaTv` | `src/ar/LarozaTV` | Baru, versi 2; katalog/paginasi pencarian, parser player dan dispatcher. |
| `source/Lodynet` | `src/ar/LodyNet` | Baru, versi 2; katalog, Inertia/StreamP2P dan server. |
| `source/MyCimaProvider` | `src/ar/MyCima` | Baru, versi 2; katalog, season/episode, server, domain redirect dan dispatcher. |
| `source/OscarTv` | `src/ar/OscarTV` | Baru, versi 2; katalog IPTV, payload, kualitas dan header; status 0 tetap; donation dibuang. |
| `source/Replaymatch` | `src/en/ReplayMatch` | Baru, versi 2; katalog replay olahraga, pagination, preferensi dan player. |
| `source/Shahid4u` | `src/ar/Shahid4U` | Digabung, versi 3; domain/katalog/server baru + katalog Anime dan parser lama; registry FastVid/FastVed tetap. |
| `source/Shahidwbas` | `src/ar/ShahidWBas` | Baru, versi 2; katalog, episode dan iframe. |
| `source/Syria-live` | `src/ar/SyriaLive` | Baru, versi 2; jadwal pertandingan, channel, cache dan stream. |
| `source/TVgarden` | `src/ar/TVGarden` | Baru, versi 2; negara/channel/sumber, live langsung dan registry YouTube. |
| `source/Topcinema` | `src/ar/TopCima` | Digabung, versi 3; katalog/player sumber + Topcima lama, Vidtube/Packer dan WebView dalam satu plugin. |
| `source/TukTukcima` | `src/ar/TukTukCima` | Baru, versi 2; katalog, Inertia/StreamP2P, Videoland dengan header Android/CDN asal. |
| `source/TuniflexBlog` | `src/ar/TuniflexBlog` | Baru, versi 2; Blogger feed, season, episode dan player. |
| `source/Tuniflix` | `src/ar/Tuniflix` | Baru, versi 2; katalog, Inertia dan iframe. |
| `source/Viu` | `src/ar/Viu` | Baru, versi 2; token aplikasi publik, katalog, detail, subtitle dan kualitas. |
| `source/Vodu` | `src/ar/Vodu` | Baru, versi 2; katalog, API kualitas dan subtitle. |
| `source/Wecima` | `src/ar/WeCima` | Baru, versi 2; katalog, season/episode, AJAX dan dispatcher. |
| `source/Witanime` | `src/ar/WitAnime` | Baru, versi 2; sesi engine/cookie, gate/token server, MEGA dan host tambahan. |
| `source/Yacintv` | `src/ar/YacineTV` | Baru, versi 2; Firebase/public installation, settings dan API channel. |
| `source/Youtube` | `src/all/youtube` | Dipindah dari `src/ar/youtube`, versi 5; katalog global, playlist/Shorts, pagination, settings berpalet baru dan preferensi asal; playback memakai YouTube bersama dengan HLS/DASH/audio/subtitle. |
| `source/cinemana` | `src/ar/Cinemana` | Baru, versi 2; katalog/aktor/season, dynamic host cache, preferensi dan transcoddedFiles. |
| `source/dima-toon` | `src/ar/DimaToon` | Baru, versi 2; katalog, template/load-more, episode dan player. |
| `source/eseek` | `src/ar/Qeseh` | Baru, versi 2; katalog drama, payload server dan Dailymotion. |
| `source/Rate` | Tidak diterbitkan | UI penilaian plugin yang membuka dialog dan mengembalikan homepage kosong; tidak menyediakan film, episode atau stream. Dipertahankan sebagai utilitas sumber, bukan provider kosong. |
| `source/gradle` | Tidak diimpor | Wrapper/toolchain asal, bukan runtime provider/library. |

FaselHD/FaselHDX dan TopCinema/Topcima adalah keluarga situs/domain yang sama;
varian katalog dipertahankan di **satu** plugin per keluarga. Pilihan kategori
meneruskan pagination/request ke implementasi asal, pencarian mencakup kedua
katalog, detail menerima URL lama, dan playback mencoba resolver alternatif bila
belum ada callback. Pengaturan FaselHD tetap mengatur implementasi sumbernya.
Carateen menyediakan kategori arsip, SP/TG/live dan kedua bentuk payload lama;
Shahid4u mempertahankan Anime, kategori arsip serta fallback lama. Dima-Toon dan
StarDima adalah domain/katalog berbeda sehingga tetap terpisah.

## Library, deduplikasi dan dependency

Seluruh ekstraksi player/host/payload sumber berada di `lib/`; provider menyimpan
katalog dan meneruskan `loadLinks`. Sesi/cookie/request helper yang dibagi katalog
serta playback memakai instance library yang sama. URL/nama provider diteruskan
melalui getter; redirect domain memakai setter kembali ke provider. Constructor
preferensi/konteks tetap menerima instance asli. Tidak ada dependency library ke
provider, entry point plugin library, atau framework/build system asal.

Keputusan per-host lengkap: [lib/MIGRATION.md](lib/MIGRATION.md#snapshot-source-44-provider).
`arabichosts` menggabungkan tujuh salinan keluarga dispatcher, metadata kualitas,
AES dan parser host; `arabicmega` memakai server MEGA bersama, termasuk adapter
kunci raw AES lama. Dood, OK.ru, MixDrop, StreamTape dan Mp4Upload memakai library
global setelah kemampuan sumber digabung; Mail.ru, Videa, Videas/4Shared/GoFile
serta EarnVids juga tidak disalin per-provider. Algoritme/protokol berbeda
(legacy YonaPlay vs session API, Vidstack vs Byse, atau challenge per-situs)
tetap sebagai jalur berbeda dengan alasan teknis, bukan dipilih berdasarkan
panjang file. Semua sumber tetap dapat diaudit di `source/`.

Provider lama yang ikut berubah karena library transitif: Anichin **4 → 5**,
CA3D **3 → 4**, Yunshan-ID **3 → 4**. Shahid4u sudah naik **2 → 3** sebagai
penggabungan dan pemakai EarnVids. Tidak ada versi lama diturunkan.

Dependency Android UI Material/AppCompat/Preference hanya pada pemakai settings
atau challenge. Serialization JSON memakai `compileOnly`, karena runtime/API
CloudStream sudah menyediakannya dan sumber memakai parser JSON eksplisit,
bukan serializer plugin. NewPipe internals pada Yextractor sumber diganti API
YouTube Moviro yang sudah tersedia (adaptive audio/MPD/HLS/subtitle), sehingga
tidak menambah dependency aplikasi/NewPipe. Tidak ada dependency eksternal runtime
baru selain keluarga UI yang sudah digunakan modul repo lain. Wrapper, aset logo
icon lokal, dan manifest asal tidak dipakai sebagai build system Moviro.

## Donation dan preservasi sumber

OscarTV mempunyai satu konstanta `DONATE`, tombol pembayaran `creators.sa`, dan
caption khusus dukungan donation. Ketiganya dibuang dari source dan runtime;
dialog atribusi pengembang dan tautan Telegram tetap tersedia. Tidak ada file
bahan migrasi lain, LICENSE/NOTICE/atribusi, atau wrapper asal yang dihapus.
Logging debug yang dapat membawa URL bertanda tangan/cookie/token di hasil
migrasi dibuang. Tidak digunakan akun atau kredensial pribadi.

## Verifikasi snapshot 44 provider

HASIL_VERIFIKASI

### Pemeriksaan HTTP publik

GET tanpa akun, User-Agent browser, timeout 12 detik dan sampel respons paling
banyak 4096 byte dilakukan pada URL utama literal sumber. **22 HTTP 200,
15 HTTP 403, satu 404, satu 301**, empat kegagalan transport/DNS dan satu URL
utama yang dihitung saat runtime sehingga tidak diminta langsung. Status 200
hanya menunjukkan server merespons; halaman bisa berupa challenge/landing page.
Tidak dilakukan login, tes perangkat, atau pemutaran video.

| Sumber | HTTP / kendala |
| --- | --- |
| `5TV` | 200 |
| `Aflaam` | 200 |
| `Aia2tv 2` | 200 |
| `Akwam` | 200 |
| `Alooytv` | 200 |
| `Anim3rb` | 403 |
| `Anime-Phoenix` | 403 |
| `Anime4up` | 200 |
| `AnimeRift` | 404 |
| `Animerco` | 403 |
| `Animewitcher` | 200 |
| `Bristege` | 200 |
| `Carateen` | 403 |
| `Cee` | URLError: <urlopen error timed out> |
| `CimaClub` | 200 |
| `Cimalight` | 403 |
| `Cimatn` | 200 |
| `Egy` | mainUrl dihitung saat runtime; tidak diminta langsung |
| `Egydead` | 403 |
| `Elif` | 403 |
| `Faselhd` | 200 |
| `Krmzy` | 200 |
| `LarozaTv` | 301 |
| `Lodynet` | 200 |
| `MyCimaProvider` | 403 |
| `OscarTv` | 200 |
| `Replaymatch` | 200 |
| `Shahid4u` | 403 |
| `Shahidwbas` | 403 |
| `Syria-live` | 200 |
| `TVgarden` | 200 |
| `Topcinema` | 403 |
| `TukTukcima` | 403 |
| `TuniflexBlog` | 200 |
| `Tuniflix` | 403 |
| `Viu` | 200 |
| `Vodu` | URLError: <urlopen error [Errno 101] Network is unreachable> |
| `Wecima` | 403 |
| `Witanime` | 403 |
| `Yacintv` | URLError: <urlopen error [Errno -2] Name or service not known> |
| `Youtube` | 200 |
| `cinemana` | URLError: <urlopen error timed out> |
| `dima-toon` | 200 |
| `eseek` | 200 |

---

# Riwayat snapshot Arab 13 modul

# Migrasi ekstensi source ke Moviro

## Bahan saat ini: provider Arab

Snapshot `source/` yang dikerjakan pada 10 Desember 2026 berisi **13 modul,
70 file: 12 provider nyata dan satu template ExampleProvider**, berbeda dari
38 modul pada riwayat di bawah. Status Git awal bersih. Seluruh 70 file sumber
dipertahankan. Inventaris berdasarkan penelusuran file, deklarasi, metadata dan
dependency tersedia di [MIGRATION-SOURCE-INVENTORY.md](MIGRATION-SOURCE-INVENTORY.md).
Inventaris lama tetap disimpan sebagai riwayat, bukan bukti isi source saat ini.

Semua provider baru memakai paket `com.moviro`, versi **2**, bahasa **ar** dan
status **3 (beta)**. Folder `ar` mengikuti bahasa sumber; auto-discovery sudah
mendukungnya tanpa perubahan settings Gradle. Tidak ada provider Arab yang sama
pada 63 modul lama, sehingga hasil akhir memuat 75 modul provider. Tidak ada
wrapper, Maven lokal, framework asal, atau dependency aplikasi baru yang diimpor.

| Asal | Modul tujuan | Resolver / fitur yang dipertahankan |
| --- | --- | --- |
| `source/ArabicToons` | `src/ar/ArabicToons` | `arabictoons`: video/source, iframe video_url, dan endpoint download. |
| `source/Carateen` | `src/ar/Carateen` | `carateen` + `spacetoongo`: katalog SP, AES envelope, SP episode/link, VOD dan Pegasus. |
| `source/Cartoony` | `src/ar/Cartoony` | `cartoony` + `spacetoongo`: gabungan katalog SP/legacy, episode, AES, VOD, Pegasus dan fallback legacy. |
| `source/ConanAraby` | `src/ar/ConanAraby` | `conanaraby`: katalog/episode, iframe video_url dan sumber player. |
| `source/DriveM3UProvider` | `src/ar/CleanWatch` | `cleanwatch`: playlist M3U publik, Movie/Series/Live, metadata TMDB opsional dan Dood/myvidplay melalui registry. |
| `source/Egibest` | `src/ar/EgyBest` | `egibest`: katalog, loadIframe onclick, iframe, registry host dan WebView fallback. |
| `source/FaselHDX` | `src/ar/FaselHDX` | `faselhdx`: satu sesi Cloudflare, prewarm, retry, AJAX search, episode dan player WebView. |
| `source/PGMED` | `src/ar/PGMED` | `googledriveextractor/DrivePlaybackResolver`: katalog Drive sumber, Cinemeta, get_video_info/HLS, kualitas muxed, cookie/form global, UUID /uc dan direct fallback. |
| `source/QFilm` | `src/ar/QFilm` | `qfilm` + `vidmolyextractor`: katalog, server, VidMoly mirror asli, registry dan scan MP4/HLS. |
| `source/Shahid4u` | `src/ar/Shahid4U` | `shahid4u` + `earnvids`: katalog, server ranking, Cloudflare, WebView dan FastVid/FastVed. |
| `source/StarDima` | `src/ar/StarDima` | `stardima`: season/episode, Hyperwatching GET/POST, server/iframe dan stream fallback. |
| `source/Topcima` | `src/ar/TopCima` | `topcima`: Cloudflare, Vidtube, unpacking, WebView-first dan pilihan server. |
| `source/ExampleProvider` | Tidak diterbitkan | Template `example.com`, pencarian kosong dan UI BlankFragment; tidak menyediakan katalog/stream nyata. Seluruh sumber dan resource dipertahankan untuk contoh. |
| `source/gradle` | Tidak diimpor | Wrapper/toolchain proyek asal; bukan provider atau library runtime. |

Katalog, pencarian, detail, episode, pagination dan tipe media mengikuti sumber.
Pemilihan server, referer, cookie, header, HLS/MP4 dan fallback berada di library;
callback subtitle diteruskan ke extractor terdaftar. Tidak ditambahkan stub atau
TODO agar kompilasi lolos. Resolver menerima URL/nama provider melalui getter
supaya perubahan domain runtime tidak membuat sesi/cache lain.

### Deduplikasi dan donation

- AES/CBC envelope Cartoony dan Carateen identik dan dipusatkan di `spacetoongo`;
  alur SP/legacy serta ranking/fallback masing-masing tetap dipertahankan.
- PGMED memakai modul Google Drive yang sudah ada, dengan API playback tambahan
  untuk get_video_info/HLS dan fallback UUID. Parser cookie/form global digunakan
  kembali. Versi pemakai transitif Google Drive naik: Anichin **3 → 4**, CA3D
  **2 → 3**, Yunshan-ID **2 → 3**, karena DEX library yang dikemas berubah.
- Parser VidMoly QFilm digabung ke `vidmolyextractor`: mirror input dan referer
  QFilm dipertahankan; jalur canonical `vidmoly.biz` lama tetap tersedia. Tidak
  ada provider lama yang memakai library ini, termasuk melalui dependency transitif.
- EarnVids/FastVid/FastVed mempertahankan referer khusus `fdewsdc`, resolusi URL
  terhadap halaman akhir, ranking hls4/hls/hls2/hls3/file dan unpack bertingkat.
  Decoder Packer lokal diganti `unpacker` yang sudah ada. Tidak disatukan paksa
  dengan VidHide, yang kontrak request dan parser playlist/subtitle-nya berbeda.
- Pencarian donation/DonationManager/DonationDialogFragment/PayPal/BuyMeACoffee/
  ko-fi pada source dan kode runtime tidak menemukan komponen donation aktif.
  Tidak ada file sumber, lisensi, atribusi, resource atau dependency yang dihapus.
  Logging payload/URL stream di kode hasil migrasi dibuang agar token tidak dicatat.

Keputusan ekstraktor dan integrasi: [lib/MIGRATION.md](lib/MIGRATION.md).

### Verifikasi snapshot saat ini

Verifikasi dieksekusi dengan JDK 17 dan Android SDK yang tersedia pada runner:

```bash
chmod +x gradlew
./gradlew --no-daemon make makePluginsJson
./gradlew --no-daemon :lib:spacetoongo:testDebugUnitTest :lib:earnvids:testDebugUnitTest :lib:vidmolyextractor:testDebugUnitTest :lib:unpacker:testDebugUnitTest :lib:core:testDebugUnitTest :lib:playlistutils:testDebugUnitTest :lib:bloggerextractor:testDebugUnitTest :lib:dailymotionextractor:testDebugUnitTest :lib:megaextractor:testDebugUnitTest :lib:synchrony:testDebugUnitTest :lib:megaplay:testDebugUnitTest :lib:movy:testDebugUnitTest
./gradlew --no-daemon make makePluginsJson :lib:googledriveextractor:testDebugUnitTest
```

Perintah build dan test digabung dalam eksekusi verifikasi pertama (BUILD
SUCCESSFUL, 1m 28s). Sesudah perbaikan decoding signature URL Google Drive,
build penuh dan suite Google Drive kembali SUCCESSFUL (52s). Build penuh akhir
setelah pemeriksaan whitespace juga SUCCESSFUL (41s). Total **160 tes,
13 library, 0 failure/error/skip**. Suite baru: SpaceToon 3, EarnVids 3,
VidMoly 2, Google Drive 3; 149 tes lain mencakup parser dan runtime bersama.

- `build/plugins.json` valid sebagai JSON array dengan **75 provider**, sama
  persis dengan modul `src/`; 12 entry baru berbahasa ar/versi 2/status 3.
  Tidak ada template atau library dalam daftar rilis. Seluruh 75 arsip ZIP
  cocok dengan ukuran dan SHA-256 metadata rilis.
- Semua **129 library** dikompilasi melalui task root make, termasuk yang tidak
  digunakan provider. Seluruh 75 modul provider menghasilkan `.cs3` di root.
- Dua belas arsip baru lolos pemeriksaan ZIP, manifest dan SHA-256 metadata,
  dan identik dengan salinan modulnya. Tabel class_defs DEX diperiksa langsung:
  class provider, plugin, dan resolver playback ditemukan pada setiap artefak.
  Cartoony/Carateen memuat SpaceToonEnvelope; QFilm memuat VidMolySources,
  VidMolyExtractor dan PlaylistUtils; Shahid4u memuat kedua adapter EarnVids dan
  JsUnpacker; PGMED memuat DrivePlaybackResolver.
- Snapshot source baru tidak mempunyai aset runtime tambahan. Audit dependency
  transitif seluruh provider tidak menemukan resource library yang perlu
  dikemas oleh provider saat ini; resource Synchrony hanya berada pada library
  yang belum dipakai provider. Mekanisme pengemasan root tetap utuh.
- Inventaris member dibandingkan dengan hasil: semua member sumber mempunyai
  padanan; empat helper AES dipusatkan ke SpaceToonEnvelope, dan parser cipher
  PGMED menjadi DriveVideoInfo. Form URL didekode tepat sekali agar query
  bertanda tangan (%2F, +, %25) tidak berubah; fixture memverifikasinya.
- Hash seluruh 70 file source cocok dengan inventaris awal. Pemeriksaan donation
  dan namespace asal pada runtime tidak menemukan referensi aktif; git diff
  --check lulus. Tidak ada workflow rilis atau konfigurasi settings yang diubah.

Peringatan build yang tersisa: deprecation API CloudStream/Gradle, anotasi
nullable Kotlin, dan versi XML SDK lokal; tidak menggagalkan build/test.
Pengujian perangkat Android dan pemutaran stream belum dilakukan.

### Pemeriksaan HTTP terbatas (10 Desember 2026)

Request GET tanpa akun dilakukan dari runner, hanya untuk halaman utama dan
playlist M3U publik. Ini tidak membuktikan pemutaran atau parsing detail berhasil.

| Target | Hasil |
| --- | --- |
| `arabic-toons` | HTTP Error 403: Forbidden |
| `carateen` | HTTP Error 403: Forbidden |
| `cartoony` | HTTP Error 403: Forbidden |
| `clean-watch` | 200; redirect ke https://github.com/ |
| `conan-araby` | 200; judul HTML sesuai situs |
| `egibest` | 200; judul HTML sesuai situs; redirect ke https://egybesttv.net/ |
| `fasel-hdx` | 200; judul HTML sesuai situs |
| `pgmed` | 200; redirect ke login Google, tidak memakai akun |
| `qfilm` | HTTP Error 403: Forbidden |
| `shahid4u` | HTTP Error 403: Forbidden |
| `star-dima` | HTTP Error 403: Forbidden |
| `topcima` | 200; judul HTML sesuai situs; redirect ke https://topcineema.com/ |
| `clean-watch-playlist` | 200; isi dimulai #EXTM3U |

Metadata TMDB CleanWatch masih memakai placeholder key bawaan sumber; metadata
opsional itu belum dapat diverifikasi. Playlist publik dan fallback metadata
asal tetap ada. PGMED hanya mempunyai satu film dalam katalog sumber; daftar
serial sumber kosong, bukan fitur yang diganti stub saat migrasi. Homepage Drive
mengarah ke login; akses file video publik tertentu belum diuji. Tidak ada akun
atau kredensial pribadi yang dipakai.

---

# Riwayat migrasi sebelumnya (38 modul)

Inventaris awal: **38 modul ekstensi**, 460 file, termasuk 76 file donation.
Git awal bersih. Bahan `source/` dipertahankan selain komponen donation dan dependency yang hanya dipakainya.
Lihat [inventaris file dan deklarasi](MIGRATION-INVENTORY.md) untuk audit seluruh bahan, termasuk wrapper dan Maven lokal yang tidak diimpor.

## Pemetaan provider

Semua modul baru menggunakan versi 2 dan status 3 (beta: pemutaran perangkat belum diverifikasi).
Bahasa `hi` dan `th` dipertahankan; sumber multibahasa ditempatkan pada `all`.
Katalog, pencarian, detail, episode, pagination, pilihan server, subtitle dan preferensi dipindahkan dari sumber, tanpa stub.

| Asal | Modul tujuan | Hasil / alasan |
| --- | --- | --- |
| `source/AniChan` | `src/en/AniChan` | Dimigrasikan; playback diteruskan ke library, belum diuji pada perangkat. |
| `source/AniHosts` | `src/en/AniHosts` | Dimigrasikan; playback diteruskan ke library, belum diuji pada perangkat. |
| `source/AniKotoAnime` | `src/en/AniKotoAnime` | Dimigrasikan; playback diteruskan ke library, belum diuji pada perangkat. |
| `source/AniLight` | `src/en/AniLight` | Dimigrasikan; playback diteruskan ke library, belum diuji pada perangkat. |
| `source/AniPM` | `src/en/AniPM` | Dimigrasikan; playback diteruskan ke library, belum diuji pada perangkat. |
| `source/AniSuge` | `src/en/AniSuge` | Dimigrasikan; playback diteruskan ke library, belum diuji pada perangkat. |
| `source/AniWaves` | `src/en/AniWaves` | Dimigrasikan; playback diteruskan ke library, belum diuji pada perangkat. |
| `source/Anidap` | `src/en/Anidap` | Dimigrasikan; playback diteruskan ke library, belum diuji pada perangkat. |
| `source/AnimeInWeb` | `src/id/AnimeInWeb` | Katalog Indonesia dan alur login/settings asal dipertahankan. Tidak diuji menggunakan akun pribadi. |
| `source/AnimeTH` | `src/th/AnimeTH` | Dimigrasikan; playback diteruskan ke library, belum diuji pada perangkat. |
| `source/AnimeWorldIndia` | `src/hi/AnimeWorldIndia` | Dimigrasikan; playback diteruskan ke library, belum diuji pada perangkat. |
| `source/Anv` | `src/en/ANV` | Dimigrasikan; playback diteruskan ke library, belum diuji pada perangkat. |
| `source/DamiTVProvider` | `src/en/DamiTV` | Dimigrasikan; playback diteruskan ke library, belum diuji pada perangkat. |
| `source/EliteStreams` | `src/hi/EliteStreams` | Dimigrasikan; playback diteruskan ke library, belum diuji pada perangkat. |
| `source/GoTaku` | `src/en/GoTaku` | Dimigrasikan; playback diteruskan ke library, belum diuji pada perangkat. |
| `source/HDHub4u` | `src/hi/HDHub4U` | Dimigrasikan; playback diteruskan ke library, belum diuji pada perangkat. |
| `source/HiCine` | `src/hi/HiCine` | Dimigrasikan; playback diteruskan ke library, belum diuji pada perangkat. |
| `source/JustPlay` | `src/all/JustPlay` | Dimigrasikan; playback diteruskan ke library, belum diuji pada perangkat. |
| `source/Kdesa` | `src/en/Kdesa` | Dimigrasikan; playback diteruskan ke library, belum diuji pada perangkat. |
| `source/LIVETVProvider` | `src/en/LiveTV` | Dimigrasikan; playback diteruskan ke library, belum diuji pada perangkat. |
| `source/LiveTGTV + M3U PLAYER` | `src/hi/LiveTGTV` | Dimigrasikan; playback diteruskan ke library, belum diuji pada perangkat. |
| `source/Movy` | `src/all/Movy` | Digabung dengan Movy yang ada, versi 3 → 4; lane lama tetap ada, Tampa/Orlando + retry seed + judul Jerman ditambahkan. |
| `source/Multimovies` | `src/all/MultiMovies` | Dimigrasikan; playback diteruskan ke library, belum diuji pada perangkat. |
| `source/Nepu` | `src/en/Nepu` | Dimigrasikan; playback diteruskan ke library, belum diuji pada perangkat. |
| `source/NetNaija` | `src/all/NetNaija` | Dimigrasikan; playback diteruskan ke library, belum diuji pada perangkat. |
| `source/NetNaija-box` | `src/all/NetNaijaBox` | Dimigrasikan; playback diteruskan ke library, belum diuji pada perangkat. |
| `source/NineAnime` | `src/en/NineAnime` | Dimigrasikan; playback diteruskan ke library, belum diuji pada perangkat. |
| `source/Play4u` | `src/all/Play4U` | Dimigrasikan; playback diteruskan ke library, belum diuji pada perangkat. |
| `source/RaghavAnime` | `src/en/RaghavAnime` | Katalog AniList; resolver gabungan tetap internal, bukan plugin duplikat untuk setiap backend. |
| `source/RaghavAnimeKitsu` | `src/en/RaghavAnime` | Katalog Kitsu kedua di plugin RaghavAnime yang sama; rekomendasi/riwayat memakai namespace Kitsu terpisah; resolver dibagi. |
| `source/RareAnimesIndia` | `src/hi/RareAnimesIndia` | Dimigrasikan; playback diteruskan ke library, belum diuji pada perangkat. |
| `source/ReAnime` | `src/en/ReAnime` | Dimigrasikan; playback diteruskan ke library, belum diuji pada perangkat. |
| `source/TheMoviesFlix` | `src/en/the-movies-flix` | Dimigrasikan; playback diteruskan ke library, belum diuji pada perangkat. |
| `source/Toonix` | `src/hi/Toonix` | Dimigrasikan; playback diteruskan ke library, belum diuji pada perangkat. |
| `source/TorrentsV1` | `src/all/TorrentsV1` | Dimigrasikan; playback diteruskan ke library, belum diuji pada perangkat. |
| `source/TwoDHive` | `src/en/TwoDHive` | Dimigrasikan; playback diteruskan ke library, belum diuji pada perangkat. |
| `source/VegaMovies` | `src/en/VegaMovies` | Dimigrasikan; playback diteruskan ke library, belum diuji pada perangkat. |
| `source/Xanime` | `src/en/XAnime` | Dimigrasikan; playback diteruskan ke library, belum diuji pada perangkat. |

## Struktur dan dependency

- Provider/entry point berada pada paket `com.moviro`, resolver dan kontrak payload pada `com.moviro.lib.*`.
- `source/gradle` dan `source/local-repo` adalah tooling proyek asal, tidak diterbitkan sebagai provider dan tidak disalin ke konfigurasi root.
- Android Material/AppCompat tetap hanya pada modul dengan settings/WebView dialog yang memakainya. Gson hanya `compileOnly` untuk parser asal; runtime disediakan aplikasi CloudStream. Tidak ada dependency aplikasi asal yang dibawa.
- Resource XML settings LiveTV dan NetNaija-box menggunakan namespace `com.moviro` dan `requiresResources = true`. Aset library memakai pengemasan transitif root yang sudah ada.
- Penyedia agregat memakai beberapa strategi host; implementasi protokol yang berbeda tetap dipisahkan. Keputusan rinci: [lib/MIGRATION.md](lib/MIGRATION.md).

## Verifikasi

Hasil build/test dan pemeriksaan artefak dicatat setelah verifikasi akhir. Pemutaran di perangkat Android belum diuji.
