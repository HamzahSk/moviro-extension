# Tugas: buat ekstensi CloudStream baru — Bilibili.tv

Repo ini kumpulan ekstensi CloudStream 3 (Kotlin + Gradle). Tugasmu membuat
**satu modul baru** untuk `https://www.bilibili.tv` berdasarkan scraper
referensi `bilibili-toolkit.js` (ada di root repo, **jangan diubah**, hanya
dibaca). Ekstensi harus benar-benar berfungsi, bukan sekadar compile.

Baca dulu `AGENTS.md` (aturan struktur + konvensi). Bentuk modul lain sebagai
contoh gaya kode: `src/id/anichin/`.

## 1. Struktur yang harus dibuat

```
src/all/bilibili-tv/build.gradle.kts
src/all/bilibili-tv/src/main/AndroidManifest.xml
src/all/bilibili-tv/src/main/kotlin/com/indo/BilibiliTv.kt
src/all/bilibili-tv/src/main/kotlin/com/indo/BilibiliTvPlugin.kt
```

- Folder lang `all` (situs multi-bahasa; locale default `id_ID`).
- `build.gradle.kts`:
  ```kotlin
  version = 1

  cloudstream {
      language = "all"
      authors = listOf("ExtremeBoy")
      status = 1
      tvTypes = listOf("Anime", "AnimeMovie", "OVA", "Movie", "TvSeries")
      iconUrl = "https://www.google.com/s2/favicons?domain=https://www.bilibili.tv&sz=%size%"
  }
  ```
- `BilibiliTvPlugin.kt` = pola `@CloudstreamPlugin` + `registerMainAPI(BilibiliTv())`.
- Paket selalu `com.indo`. Jangan menambah dependency Gradle baru
  (jsoup, NiceHttp, jackson, kotlinx-coroutines, rhino sudah tersedia global).

## 2. Kontrak API yang harus direplikasi

Semua endpoint di bawah diambil dari `bilibili-toolkit.js`. Basis:
`https://api.bilibili.tv/intl/gateway/web/` dengan query wajib
`s_locale=id_ID&platform=web` plus `Referer: https://www.bilibili.tv/` dan
`User-Agent` browser modern. Respons berbentuk
`{ code, message, data }`; `code != 0` = error (jangan anggap sukses).

| Aksi CloudStream | Endpoint | Field penting |
|---|---|---|
| bootstrap sesi | `https://api.bilibili.com/x/frontend/finger/spi` | `data.b_3` → cookie `buvid3`, `data.b_4` → cookie `buvid4` |
| home | `v2/home/recommend?pn=&ps=50` | `cards[]` (`season_id` = ogv/film-series, `aid` = video ugc) |
| search | `v2/search_v2?keyword=&highlight=1&pn=&ps=20&sort=0&duration_type=0` | `modules[].items[]`, `has_next`, `suggestions[]` |
| suggest (opsional) | `v2/search_v2/suggest?keyword=` | `items[].keyword` |
| detail film/series | `v2/ogv/play/season_info?season_id=` | `season.title`, `vertical_cover`, `horizontal_cover`, `description`, `release_text`, `styles[]`, `area_names`, `total_episodes_text`, `season_type`, `is_finished` |
| daftar episode | `v2/ogv/play/episodes?season_id=` | `sections[].episodes[]` → `episode_id`, `title_display`, `cover`, `long_title`, `duration` |
| rekomendasi/tab | `v2/ogv/play/series?season_id=` | `cards[]`, `series[]` |
| skip intro/outro | `v2/ogv/play/episode?episode_id=` | `skip.opening_start_time`, `ending_start_time` |
| link stream episode | `playurl?ep_id=&qn=` | `video[]` (`resource.video[].url`, `quality`, `codecs`, `height`, `bandwidth`), `audio[]`, `dash.duration`, `durl[]`, `is_preview`, `pay` |
| video UGC | `v2/ugc/play/info?aid=` + `playurl?aid=&qn=&type=0&device=wap&tf=0` | `archive.title/cover/desc/duration`, lalu decode `video[]`/`audio[]`/`durl[]` |
| jelajah anime | `v2/anime/page?page_type=4&pn=&ps=&request_id=` | `modules[].cards[]`, `has_next` |

Aturan decode stream (lihat `decodeStream()` di toolkit):

- Pilih `video[]` dengan `quality` tertinggi yang `url`-nya **tidak kosong**.
  URL kosong = terkunci premium/region → **lewati**, jangan crash.
- `audio[]` dipisah dari `video[]` (DASH). Untuk CloudStream: bila stream
  butuh video+audio terpisah, pakai mekanisme yang didukung
  (`ExtractorLink` + `M3u8Helper`, atau ambil `durl[]` bila tersedia);
  jangan mengembalikan link tanpa audio tanpa menjelaskannya di komentar kode.
- Peta kualitas: 5/6/16/32/64/74/80/112/116/120/125/126/127 →
  `Qualities.P144/P240/P360/P480/P720/P720/P1080/P1080/P1080/P2160/...`
  (pakai konstanta `Qualities.*` yang tersedia; sisanya `Qualities.Unknown`).
- Bila `code` = risk control / 429 / 403: refresh cookie `buvid3`/`buvid4`
  sekali, lalu ulangi request satu kali sebelum menyerah.

Perilaku provider:

- `mainPage` = minimal 3 section dari `v2/home/recommend` (mis. "Film & Series",
  "Rekomendasi Video", "Anime" dari `v2/anime/page`).
- `search` = `v2/search_v2`, hasil `ogv` → `newAnimeSearchResponse`/
  `newMovieSearchResponse`, hasil `ugc` → video.
- `load(url)` = `season_info` + `episodes`; episode memakai `episode_id`
  (`$mainUrl/id/play/$seasonId?ep_id=$episodeId`). Untuk `aid`:
  `$mainUrl/id/video/$aid` lewat `v2/ugc/play/info`.
- `loadLinks` = `playurl` untuk episode atau aid; bungkus lewat
  `newExtractorLink(...)` + `name = "Bilibili.tv ${qualityLabel}"`.
- Semua request lewat `app.get(...)` CloudStream (cookie jar otomatis) —
  jangan pakai library HTTP baru.

## 3. Verifikasi wajib (tidak boleh dilewati)

Environment runner sudah menyiapkan Node.js 22, JDK 17, Android SDK, dan
Gradle. Lakukan berurutan dan laporkan hasilnya:

1. **Compile modul**
   ```bash
   ./gradlew --no-daemon :all:bilibili-tv:make
   ```
   Lalu pastikan seluruh repo tetap hijau:
   ```bash
   ./gradlew --no-daemon make makePluginsJson
   ```

2. **Scraping ulang untuk verifikasi** — pakai scraper referensi langsung
   sebagai oracle. Toolkit adalah ES module, bisa dipanggil tanpa dependency:
   ```bash
   cat > "$RUNNER_TEMP/bili-check.mjs" <<'EOF'
   import { bilibiliTvToolkit } from '$GITHUB_WORKSPACE/bilibili-toolkit.js';
   const out = {};
   out.home = await bilibiliTvToolkit({ action: 'home', size: 10 });
   out.search = await bilibiliTvToolkit({ action: 'search', keyword: 'one piece' });
   const seasonId = out.search.result.videos.find(v => v.season_id)?.season_id;
   out.media = await bilibiliTvToolkit({ action: 'media', seasonId });
   const epId = out.media.result.episodes[0]?.episode_id;
   out.episode = await bilibiliTvToolkit({ action: 'episode', epId });
   console.log(JSON.stringify(out, null, 2));
   EOF
   node "$RUNNER_TEMP/bili-check.mjs" > "$RUNNER_TEMP/bili-oracle.json"
   ```
   Bandingkan dengan hasil ekstensimu: setiap field yang di-parse Kotlin
   harus ada di `bili-oracle.json` dengan tipe yang sama (string vs number,
   `season_id` string, dll). Bila salah satu endpoint berubah/menolak request
   (HTTP 4xx, `code != 0`, field hilang), **lakukan scraping ulang** dengan
   langkah di atas, sesuaikan mapping Kotlin, dan ulangi sampai cocok. Kalau
   workflow menyediakan emulator (input `with_emulator`), boleh dipakai untuk
   memastikan request dari device tidak diblokir risk control.

3. **Uji link nyata**: untuk minimal 3 episode berbeda (termasuk video `ugc`),
   pastikan `loadLinks` mengembalikan URL `https://…` yang bisa di-`HEAD`
   HTTP 200/206 dengan header `Referer: https://www.bilibili.tv/`. Kalau 403,
   perbaiki header/cookie lalu ulangi.

4. **Tulis ringkasan bukti** di akhir jawabanmu: tabel
   `endpoint → field yang dipakai → OK/gagal`, modul yang berhasil di-build,
   dan jumlah link yang terverifikasi. Simpan hasil scrape mentah di
   `$RUNNER_TEMP`, **bukan** di repo.

## 4. Larangan

- Jangan mengubah `bilibili-toolkit.js`, `.github/workflows/*`,
  `settings.gradle.kts`, atau modul lain.
- Jangan menambah `package.json`, npm dependency, atau file scrape/JSON besar
  ke repo.
- Jangan hardcode token, cookie, atau URL bertanda tangan.
- Jangan meninggalkan build merah: kalau satu bagian belum berhasil, matikan
  fitur itu (hapus/handle) supaya `./gradlew make` tetap hijau, dan tulis
  alasannya di ringkasan.
- Jangan commit ke branch `builds`.

## 5. Dokumentasi

Setelah kode berfungsi:

- Tambahkan baris Bilibili.tv di tabel plugin `README.md` (bagian yang sesuai).
- Tambahkan `bilibili-tv` ke daftar modul `src/all/` di `AGENTS.md`.

<freebuff>
