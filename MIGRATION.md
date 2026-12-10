# Migrasi ekstensi source ke Moviro

Inventaris awal: **38 modul ekstensi**, 460 file, termasuk 76 file donation.
Git awal bersih. Bahan `source/` dipertahankan selain komponen donation dan dependency yang hanya dipakainya.
Lihat [inventaris file dan deklarasi](MIGRATION-INVENTORY.md) untuk audit seluruh bahan, termasuk wrapper dan Maven lokal yang tidak diimpor.

## Pemetaan provider

Semua modul baru menggunakan versi 2 dan status 3 (beta: pemutaran perangkat belum diverifikasi).
Bahasa `hi` dan `th` dipertahankan; sumber multibahasa ditempatkan pada `all`.
Katalog, pencarian, detail, episode, pagination, pilihan server, subtitle dan preferensi dipindahkan dari sumber, tanpa stub.

| Asal | Modul tujuan | Hasil / alasan |
| --- | --- | --- |
| `source/AniChan` | `src/en/ani-chan` | Dimigrasikan; playback diteruskan ke library, belum diuji pada perangkat. |
| `source/AniHosts` | `src/en/ani-hosts` | Dimigrasikan; playback diteruskan ke library, belum diuji pada perangkat. |
| `source/AniKotoAnime` | `src/en/ani-koto-anime` | Dimigrasikan; playback diteruskan ke library, belum diuji pada perangkat. |
| `source/AniLight` | `src/en/ani-light` | Dimigrasikan; playback diteruskan ke library, belum diuji pada perangkat. |
| `source/AniPM` | `src/en/ani-pm` | Dimigrasikan; playback diteruskan ke library, belum diuji pada perangkat. |
| `source/AniSuge` | `src/en/ani-suge` | Dimigrasikan; playback diteruskan ke library, belum diuji pada perangkat. |
| `source/AniWaves` | `src/en/ani-waves` | Dimigrasikan; playback diteruskan ke library, belum diuji pada perangkat. |
| `source/Anidap` | `src/en/anidap` | Dimigrasikan; playback diteruskan ke library, belum diuji pada perangkat. |
| `source/AnimeInWeb` | `src/id/anime-in-web` | Katalog Indonesia dan alur login/settings asal dipertahankan. Tidak diuji menggunakan akun pribadi. |
| `source/AnimeTH` | `src/th/anime-th` | Dimigrasikan; playback diteruskan ke library, belum diuji pada perangkat. |
| `source/AnimeWorldIndia` | `src/hi/anime-world-india` | Dimigrasikan; playback diteruskan ke library, belum diuji pada perangkat. |
| `source/Anv` | `src/en/anv` | Dimigrasikan; playback diteruskan ke library, belum diuji pada perangkat. |
| `source/DamiTVProvider` | `src/en/dami-tv` | Dimigrasikan; playback diteruskan ke library, belum diuji pada perangkat. |
| `source/EliteStreams` | `src/hi/elite-streams` | Dimigrasikan; playback diteruskan ke library, belum diuji pada perangkat. |
| `source/GoTaku` | `src/en/go-taku` | Dimigrasikan; playback diteruskan ke library, belum diuji pada perangkat. |
| `source/HDHub4u` | `src/hi/hdhub4u` | Dimigrasikan; playback diteruskan ke library, belum diuji pada perangkat. |
| `source/HiCine` | `src/hi/hi-cine` | Dimigrasikan; playback diteruskan ke library, belum diuji pada perangkat. |
| `source/JustPlay` | `src/all/just-play` | Dimigrasikan; playback diteruskan ke library, belum diuji pada perangkat. |
| `source/Kdesa` | `src/en/kdesa` | Dimigrasikan; playback diteruskan ke library, belum diuji pada perangkat. |
| `source/LIVETVProvider` | `src/en/live-tv` | Dimigrasikan; playback diteruskan ke library, belum diuji pada perangkat. |
| `source/LiveTGTV + M3U PLAYER` | `src/hi/live-tg-tv` | Dimigrasikan; playback diteruskan ke library, belum diuji pada perangkat. |
| `source/Movy` | `src/all/movy` | Digabung dengan Movy yang ada, versi 3 → 4; lane lama tetap ada, Tampa/Orlando + retry seed + judul Jerman ditambahkan. |
| `source/Multimovies` | `src/all/multimovies` | Dimigrasikan; playback diteruskan ke library, belum diuji pada perangkat. |
| `source/Nepu` | `src/en/nepu` | Dimigrasikan; playback diteruskan ke library, belum diuji pada perangkat. |
| `source/NetNaija` | `src/all/net-naija` | Dimigrasikan; playback diteruskan ke library, belum diuji pada perangkat. |
| `source/NetNaija-box` | `src/all/net-naija-box` | Dimigrasikan; playback diteruskan ke library, belum diuji pada perangkat. |
| `source/NineAnime` | `src/en/nine-anime` | Dimigrasikan; playback diteruskan ke library, belum diuji pada perangkat. |
| `source/Play4u` | `src/all/play4u` | Dimigrasikan; playback diteruskan ke library, belum diuji pada perangkat. |
| `source/RaghavAnime` | `src/en/raghav-anime` | Katalog AniList; resolver gabungan tetap internal, bukan plugin duplikat untuk setiap backend. |
| `source/RaghavAnimeKitsu` | `src/en/raghav-anime` | Katalog Kitsu kedua di plugin RaghavAnime yang sama; rekomendasi/riwayat memakai namespace Kitsu terpisah; resolver dibagi. |
| `source/RareAnimesIndia` | `src/hi/rare-animes-india` | Dimigrasikan; playback diteruskan ke library, belum diuji pada perangkat. |
| `source/ReAnime` | `src/en/re-anime` | Dimigrasikan; playback diteruskan ke library, belum diuji pada perangkat. |
| `source/TheMoviesFlix` | `src/en/the-movies-flix` | Dimigrasikan; playback diteruskan ke library, belum diuji pada perangkat. |
| `source/Toonix` | `src/hi/toonix` | Dimigrasikan; playback diteruskan ke library, belum diuji pada perangkat. |
| `source/TorrentsV1` | `src/all/torrents-v1` | Dimigrasikan; playback diteruskan ke library, belum diuji pada perangkat. |
| `source/TwoDHive` | `src/en/two-d-hive` | Dimigrasikan; playback diteruskan ke library, belum diuji pada perangkat. |
| `source/VegaMovies` | `src/en/vega-movies` | Dimigrasikan; playback diteruskan ke library, belum diuji pada perangkat. |
| `source/Xanime` | `src/en/xanime` | Dimigrasikan; playback diteruskan ke library, belum diuji pada perangkat. |

## Struktur dan dependency

- Provider/entry point berada pada paket `com.moviro`, resolver dan kontrak payload pada `com.moviro.lib.*`.
- `source/gradle` dan `source/local-repo` adalah tooling proyek asal, tidak diterbitkan sebagai provider dan tidak disalin ke konfigurasi root.
- Android Material/AppCompat tetap hanya pada modul dengan settings/WebView dialog yang memakainya. Gson hanya `compileOnly` untuk parser asal; runtime disediakan aplikasi CloudStream. Tidak ada dependency aplikasi asal yang dibawa.
- Resource XML settings LiveTV dan NetNaija-box menggunakan namespace `com.moviro` dan `requiresResources = true`. Aset library memakai pengemasan transitif root yang sudah ada.
- Penyedia agregat memakai beberapa strategi host; implementasi protokol yang berbeda tetap dipisahkan. Keputusan rinci: [lib/MIGRATION.md](lib/MIGRATION.md).

## Verifikasi

Hasil build/test dan pemeriksaan artefak dicatat setelah verifikasi akhir. Pemutaran di perangkat Android belum diuji.
