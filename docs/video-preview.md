# Video preview pada kartu ekstensi

Dokumen ini menjelaskan metadata opsional `videoPreview`: video pratinjau
pendek yang ditampilkan aplikasi MoviRo pada kartu katalog (beranda, hasil
pencarian, dan rekomendasi) bila situs sumber memang menyediakannya untuk
item tersebut.

## Kontrak dengan aplikasi

Aplikasi membaca dua properti opsional dari objek `SearchResponse` yang
dikembalikan ekstensi:

| Properti | Tipe | Keterangan |
| --- | --- | --- |
| `videoPreview` | `String?` | URL langsung file video preview (MP4/WebM/HLS pendek). |
| `videoPreviewHeaders` | `Map<String, String>` | Header khusus preview, misalnya `Referer`/`User-Agent`, bila CDN membutuhkannya. |

Aturan validasi aplikasi:

- URL wajib `http`/`https`, punya host, dan tanpa user-info
  (`https://user:pass@host/...` ditolak).
- Header harus map string-ke-string; bentuk lain membuat preview dibuang.
- Header poster tidak dipakai ulang untuk preview. Bila preview butuh
  header, sediakan eksplisit lewat `videoPreviewHeaders`.
- Bila properti tidak ada, bernilai `null`, atau tidak valid, kartu tampil
  seperti biasa dengan poster. Preview tidak pernah wajib.

`SearchResponse` dari library CloudStream tidak membawa field ini, jadi
ekstensi menyediakannya lewat subclass kartu sendiri, contoh:

```kotlin
class PreviewSearchResponse(
    override val name: String,
    override val url: String,
    override val apiName: String,
    override val type: TvType?,
    override val posterUrl: String?,
    override val posterHeaders: Map<String, String>? = null,
    override val id: Int? = null,
    override val quality: SearchQuality? = null,
    override val score: Score? = null,
    val videoPreview: String? = null,
    val videoPreviewHeaders: Map<String, String> = emptyMap(),
) : SearchResponse
```

Nama properti harus persis `videoPreview` dan `videoPreviewHeaders`;
aplikasi membacanya berdasarkan nama tersebut.

## Yang bisa dipakai sebagai sumber preview

Hanya URL video preview asli dari situs, misalnya:

- Atribut kartu pada HTML listing, seperti `data-previewvideo`,
  `data-preview`, atau `data-video-preview`.
- Field JSON/API publik situs, seperti `preview`, `previewUrl`,
  `trailerURL`, atau `previewVideo`.
- URL trailer resmi yang memang disediakan situs untuk item itu.

Normalisasi URL relatif dan protocol-relative (`//cdn.example/...`)
menjadi absolut, dan pertahankan query string apa adanya — token bertanda
tangan dan parameter kedaluwarsa sering menentukan apakah file bisa diputar.

## Yang tidak boleh dipakai

- URL halaman detail, embed, atau iframe — bukan file video langsung.
- Gambar, sprite sheet, atau thumbnail animasi yang bukan video.
- Stream video penuh dari `loadLinks`; preview adalah klip pendek terpisah,
  bukan jalan pintas memutar konten utama dari kartu.
- URL karangan atau pola tebakan. Bila situs/item tidak menyediakan
  preview, biarkan `null`; jangan isi string kosong atau URL pengganti.
- Cookie/kredensial di dalam URL atau header yang bocor ke domain lain.
  Header preview hanya untuk host preview itu sendiri.

## Di mana mengisinya

Isi `videoPreview` pada setiap jalur pembuatan kartu agar konsisten:

1. Beranda — item dalam respons `getMainPage`, termasuk halaman berikutnya.
2. Pencarian — item dalam respons `search`, termasuk pagination.
3. Rekomendasi — item dalam `LoadResponse.recommendations`.

Pakai parser/builder kartu yang sama bila sumber datanya setara. Jalur
rekomendasi sering memakai parser atau endpoint berbeda, jadi periksa
terpisah — jangan hanya memperbaiki kartu beranda.

## Checklist sebelum rilis ekstensi

- [ ] Preview hanya terisi bila situs benar-benar menyediakannya per item.
- [ ] URL absolut `http(s)`, query/token utuh, tanpa user-info.
- [ ] `videoPreviewHeaders` hanya berisi header yang dibutuhkan host
      preview (biasanya `Referer` dan/atau `User-Agent`).
- [ ] Item tanpa preview tetap tampil normal dengan poster.
- [ ] Ketiga jalur kartu (beranda, pencarian, rekomendasi) konsisten.
- [ ] Tidak ada stream penuh, embed, atau gambar yang menyamar jadi preview.
