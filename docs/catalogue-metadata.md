# Catalogue video preview and search pagination audit

## Current plugin transport (2026-12-13, provider version 4)

The sections below describe the earlier API limitation. The provider now returns
`XhamsterPreviewSearchResponse` for cards with parsed video previews. It implements
`SearchResponse` by delegation and exposes a public `getVideoPreview(): String`
getter. Home, search and recommendations all use this mapping. Items without a
preview keep the ordinary MovieSearchResponse. `trailerURL` remains the preferred
JSON source; existing HTML and legacy video preview fallbacks are retained.

The shared SearchResponse interface is unchanged. An application can read the
optional property without depending on the plugin's class at compile time:

```kotlin
fun SearchResponse.previewUrl(): String? = runCatching {
    javaClass.getMethod("getVideoPreview").invoke(this) as? String
}.getOrNull()?.takeIf { it.isNotBlank() }
```

The wrapper also exposes `getVideoPreviewHeaders(): Map<String, String>` with
explicit Referer/User-Agent for preview requests, and `getYear()` to preserve
movie metadata across delegation. Preview metadata never reuses poster headers.

The sibling Moviro app in `../Freepi-Agent` now reads these optional public
getters in `CsCatalogDataSource.card`, preserving the URL (including encoded
query) and independently supplied headers as nullable `MovieCard.videoPreview`.
The common mapper covers home, listing/search continuations and recommendations;
repository caches retain the complete card. Existing press-and-hold preview UI
uses those headers, muted looping playback and poster fallback on failure.
No preview value is placed in poster headers, detail URLs or full playback data.

Regression cases were added for the transport and all app mapping routes.
No Gradle build or Kotlin tests were run in Termux at the user’s request.
Device playback and live preview media remain unverified; this is a source-level
integration, not a claim that an installed APK or plugin has been updated.

## Recheck on 2026-12-13

The root toolkit had two different meanings for `preview`: `parseCard` read
`data-previewvideo`, while `mapThumbItem` returned `previewThumbURL` unchanged.
The latter includes WebP images in the checked-in captures. The toolkit now
matches the Kotlin parser's conservative policy: use `trailerURL` first, then
legacy video-shaped `previewThumbURL`, otherwise null. HTML preview candidates
use the same check. `preview_thumbnail` remains an image and full playback is
unchanged. This fixes a classification inconsistency; it does **not** establish
that these URLs are currently reachable videos.

Chromium was available at `/usr/bin/chromium` and was driven with Playwright
(headless, no personal login). Inspected DOM, `window.initials`, video elements
and browser Network responses after navigation, a six-second settling interval
and scrolling on each public page:

| Requested page | Response | DOM / Network result |
| --- | --- | --- |
| `https://xhamster.com/` | 200 | Regional age wall, zero cards / preview attributes / video elements |
| `https://xhamster.com/search/test` | 200 | Same age wall, zero cards / preview attributes / video elements |
| `https://xhamster.com/videos/xhNZ6AL` (recommendations) | 200 | Same age wall, zero cards / preview attributes / video elements |

Network loaded `age-verification-wall` CSS/JS and no `video/*` responses.
The page referenced Virginia age-verification requirements. `window.initials`
was present, but no accessible catalogue cards were rendered. Hovering up to
three cards per page was prepared, but none existed to hover. Therefore no
preview media request/response, required referer/header, codec, or extensionless
preview could be verified. This is an access limitation, **not evidence that
the site lacks previews**. No wall bypass or private login was attempted.
Existing captured fields establish candidate provenance only; the new shared
fixture uses reserved `.example` hosts and synthetic query values, not active
CDN signatures. Media format/availability and header requirements remain
unverified. Keep the MP4/WebM suffix fallback until actual protocol evidence is
available; no per-card production requests were added.

Re-inspected the actually resolved CloudStream JAR with `javap` (SHA-256
`935f2f554bc4337a63e88e2d75c180e6cdb46a43bf5f060064b623fcccb24255`).
`SearchResponse` still has no `videoPreview` and `MovieSearchResponse` is final.
Home (`listing.items`), paged search (`listing.items`) and recommendations
(`related`) all call `XhamsterListingItem.toSearchResponse()`, which can copy
poster/detail metadata but cannot carry the parsed preview. This repo contains
no app model/DTO/UI implementation to change. The exact required upstream
contract and consumer changes are below; delivery to app cards remains
unimplemented and must not be claimed from parser tests.

The active history available here contains only snapshot `d461c7b` for these
files. Reviewed parser, model, session, provider registration, dependencies and
tests against that snapshot. The only consumer is Xhamster. Runtime Kotlin and
provider artifacts are unchanged, so no provider version bump is needed for
this toolkit/test/documentation correction. Existing pagination, mode/cookies,
JSON-first metadata merging, related API fallback and playback paths are retained.

Recheck validation:

- `node --test tests/xhamster-preview.test.mjs`: 2 tests passed; HTML home/search,
  detail recommendations and related API mappings, image/missing/invalid values,
  URL query preservation and distinct poster/detail fields.
- `./gradlew --no-daemon :lib:xhamsterextractor:testDebugUnitTest`: passed,
  36 tests, zero failures/errors.
- `./gradlew --no-daemon make makePluginsJson`: passed in 4m 1s;
  130 root CS3 files, plugins.json array with 130 entries matching all active
  provider module names.
- `git diff --check`: passed.
- Shared sanitized fixture also exercises Kotlin home/search initials,
  recommendations and related API parser parity. This is parser coverage, not
  application card transport or live-media verification.

## Actual API boundary

The dependency is `com.lagradost:cloudstream3:pre-release`, supplied by
`CloudstreamConfigurationProvider` in the root build. Inspected the resolved
`~/.gradle/caches/cloudstream/cloudstream/cloudstream.jar` using `javap`:

- `SearchResponse` exposes name, url, apiName, type, posterUrl, posterHeaders,
  id, quality and score. It has **no videoPreview or arbitrary extra metadata**.
- `MovieSearchResponse` is final. Its builder produces that API model.
- `MainAPI.search(String, Int)` exists and returns `SearchResponseList`.
  Construct with `newSearchResponseList(items, hasNext)`; direct constructors
  are deprecated at ERROR level. The response has items and hasNext; page is
  the request argument, not a response property.
- Default paged search delegates to legacy search and reports hasNext=false.
  Other active implementations include FaselHDX, Cinemana and YouTube.

Consequently **preview transport to Moviro is not implemented**. A plugin-local
property cannot extend the app's SearchResponse contract. No reflection,
custom SearchResponse wrapper, poster/header/data overloading or synthetic
preview URL is used. Home, search and recommendations continue returning the
existing API cards with their original title, poster and detail URL.

Required upstream work (application/API repository is absent here): add nullable
`videoPreview: String? = null` to `SearchResponse`, its concrete models, builders
and serialization/cache DTOs, with the exact JSON key `videoPreview` and omission
when null. Add separate preview request headers/referer support if media access
requires it; posterHeaders is not an established preview request contract.
Moviro card consumers for home, paged search and LoadResponse.recommendations
must read the field, retain poster fallback, and preserve it through mapping
and caching. Only then can the shared Xhamster card builder assign
`this.videoPreview = item.videoPreview`. A paired app/API release and UI tests
are required. Parser tests here do **not** demonstrate consumer integration.

## Xhamster source comparison and retained behavior

Reviewed the initial Git snapshot (`1486888`), active parser/session/provider,
all xhamsterextractor dependency declarations and existing tests against the
root toolkit (the recheck above updates its preview mapping):

| Source | Toolkit mapping | Active handling |
| --- | --- | --- |
| HTML parseCard data-previewvideo | preview | Valid HTTP(S) WebM/MP4 -> internal item.videoPreview |
| mapThumbItem trailerURL / previewThumbURL | video candidate or null | Usually WebP/JPEG previewThumbURL; conservative video suffix fallback |
| Related thumbnail trailerURL | detail animation_preview / omitted by mapThumbItem | Fixture declares WebM candidate; accepted for related cards |
| Detail preview_thumbnail | previewThumbURL | Image, never promoted to video |
| Detail animation_preview | trailerURL | WebM trailer, never emitted as full playback |

Listing JSON remains preferred for unmasked titles/posters; HTML can fill only
its missing preview on matching IDs. Home and search use parseListing;
recommendations from initial detail JSON and the related API use parseThumbList.
Relative URLs resolve against the listing URL, protocol-relative URLs use HTTPS,
and signed query encoding survives. Unknown extensions, images, empty/invalid
values, unsupported schemes and URL credentials produce null. The validator
only accepts fields designated by the source as previews; it does not probe
full streams or derive URLs. Newest JSON fixture has only WebP previews and
correctly produces null. No per-card detail requests or preview network probes
are added to production. Existing mode/cookie scoping, signed playback streams,
HLS variants, poster headers, API recommendation fallback and metadata remain.
URL validation is conservative, not proof of media availability or header needs.

## Search behavior

Xhamster now overrides the official `search(query, page)` and forwards page,
trimmed query and saved mode to XhamsterSession. Legacy `search(query)` delegates
to page one. Invalid pages are rejected, blank query returns empty/hasNext=false.
Next is determined by explicit initials pagination or HTML next links; an explicit
JSON terminal page wins over HTML and item count. Missing pagination yields
hasNext=false. Relative next links are normalized, next=0 is terminal, and errors
propagate. No eager fetching of all pages. AniPM's provider browsePage/latestPage
and AniPMApi browse/latest DTOs demonstrate passing source hasNextPage into
newHomePageResponse; that home example was not used to infer a search contract.

## Verification limits

Offline fixtures cover valid/missing/malformed preview, images, relative and
protocol-relative URLs, signed query, JSON/HTML merge, related API/detail parity,
first/second/last/empty search pages, query/mode/cookie requests and HTTP errors.
Tests exercise production parsers/session. App preview mapping cannot be tested
until the upstream contract exists. There is no application/emulator checkout.

Live smoke on 2026-12-12: GET /newest returned HTTP 200 and parseable
window.initials, but no data-previewvideo attributes. Sample previewThumbURL
values ended in JPEG, so no video media request could be verified on that page.
No tokens or live pages are stored in repository fixtures. Fixture video suffixes
establish parsing behavior, not live media playback or UI verification.

## Provider inventory

Static audit covered all 130 active module build files and Kotlin sources under
`src/`, plus shared catalogue DTO/parsers under `lib/`. Searched preview, trailer,
animation, data-video attributes and card construction paths. Absence in scraper
code does not prove absence on a live site. Only Xhamster has verified catalogue
video fields in available fixtures. No other provider is asserted to have no
site-level preview without evidence. Detail-only trailers (for example AniLight,
Aflaam, NetNaija, Vodu and Play4U), CA3D review episodes, YouTube preview images
and settings UI previews do not establish a listing video contract.

| Module | Preview audit status |
| --- | --- |
| `all:BilibiliTV` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `all:JustPlay` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `all:NetNaija` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `all:NetNaijaBox` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `all:TheMoviesFlix` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `all:TorrentsV1` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `all:Xhamster` | Source video verified; API transport blocked; items without video remain null |
| `all:movy` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `all:multimovies` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `all:play4u` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `all:xvideos` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `ar:5tv` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `ar:AlooyTV` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `ar:AnimePhoenix` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `ar:AnimeRift` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `ar:AnimeWitcher` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `ar:ArabicToons` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `ar:CimaClub` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `ar:CleanWatch` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `ar:ConanAraby` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `ar:DimaToon` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `ar:EgyBest` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `ar:EgyWatch` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `ar:FaselHDX` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `ar:LarozaTV` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `ar:LodyNet` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `ar:MyCima` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `ar:OscarTV` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `ar:ShahidWBas` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `ar:StarDima` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `ar:SyriaLive` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `ar:TVGarden` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `ar:TukTukCima` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `ar:TuniflexBlog` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `ar:YacineTV` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `ar:aflaam` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `ar:akwam` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `ar:anime3rb` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `ar:anime4up` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `ar:animerco` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `ar:asia2tv` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `ar:bristege` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `ar:carateen` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `ar:cartoony` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `ar:cee` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `ar:cimalight` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `ar:cimatn` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `ar:cinemana` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `ar:egydead` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `ar:elif` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `ar:krmzy` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `ar:pgmed` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `ar:qeseh` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `ar:qfilm` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `ar:shahid4u` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `ar:topcima` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `ar:tuniflix` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `ar:viu` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `ar:vodu` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `ar:wecima` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `ar:witanime` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `ar:youtube` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `bn:BDIXBDIPTV` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `bn:BDIXCircleFTP` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `bn:BDIXCloudTV` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `bn:BDIXDflix` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `bn:BDIXDhakaFlix` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `bn:BDIXRoarZone` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `bn:BanglaPlex` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `bn:CineDoze` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `bn:EMWBD` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `bn:mlsbd` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `en:AniChan` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `en:AniHosts` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `en:AniKotoAnime` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `en:AniLight` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `en:AniPM` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `en:AniSuge` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `en:AniWaves` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `en:ArrowTV` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `en:DamiTV` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `en:GoTaku` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `en:LiveTV` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `en:MoviPK` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `en:NineAnime` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `en:RaghavAnime` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `en:ReAnime` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `en:TwoDHive` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `en:VegaMovies` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `en:anidap` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `en:anv` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `en:hanime` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `en:kdesa` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `en:nepu` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `en:replaymatch` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `en:xanime` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `hi:9KMovies` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `hi:AnimeWorldIndia` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `hi:EliteStreams` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `hi:HiCine` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `hi:LiveTGTV` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `hi:MP4Moviez` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `hi:RareAnimesIndia` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `hi:hdhub4u` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `hi:toonix` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `id:AnimeInWeb` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `id:AnimeIndo` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `id:BlurayUFR` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `id:GfyMultimedx` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `id:LayarAsia` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `id:MovieBox` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `id:PusatFilm` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `id:SemiRebahin` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `id:YunshanID` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `id:anichin` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `id:animasu` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `id:ca3d` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `id:donghub` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `id:idlix` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `id:kuramanime` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `id:kuronime` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `id:lk21` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `id:nekopoi` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `id:nimegami` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `id:oploverz` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `id:otakudesu` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `id:pahe` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `id:rebahin` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `id:sokuja` | Unverified on site; no verified catalogue video source in active scraper; unchanged |
| `th:AnimeTH` | Unverified on site; no verified catalogue video source in active scraper; unchanged |

## Executed checks

- `./gradlew --no-daemon :lib:xhamsterextractor:testDebugUnitTest :all:Xhamster:make`: passed, 35 tests, zero failures; Xhamster.cs3 produced.
- `./gradlew --no-daemon make makePluginsJson`: passed (4m 3s); 130 root .cs3 packages, plugins.json is an array of 130 entries whose internalName set exactly matches active provider modules; Xhamster version 3 verified.
- `git diff --check`: passed.
- No consumer preview/UI or end-to-end app pagination test: application checkout unavailable.
