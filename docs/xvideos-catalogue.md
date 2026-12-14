# XVideos preview and pagination audit (2026-12-13)

## Active contracts

Audited initial clean HEAD `161982c`, its only available history entry for this
module, root `xvideos-toolkit.js`, all four library files and three existing test
suites, provider/plugin/preferences and dependency call sites. The actual provider
path is `src/all/xvideos`, not the capitalized path in the task. Only this provider
depends on `:lib:xvideosextractor` (which depends on `core`); no other provider
artifact changes. In this follow-up its actual version advances **6 → 7**.

Playback remains page-owned HLS master plus relative/signed variants, MP4 high
360p/low 240p, independent Referer/User-Agent, without leaking site cookies to CDN.
Detail metadata, tags, title precedence (`tf` before `t` in related items), cookie
scope/expiry, persistence, orientation switch retry and epoch behavior are retained.
No extractor was replaced and no toolkit code was installed as runtime tooling.

## Source comparison and live evidence

Toolkit `parseThumbBlock` reads `data-pvv`, then `data-video.previewVideo`;
`parseListing` is called by session `listing`, which is called by home/search/tag/
best and CLI/dispatcher. `parseRelated` reads `video_related[].ipu` from the video
parser/session video route and recommendation action. The 14 Dec re-audit aligned
the toolkit with Kotlin: validate explicit preview candidates as HTTP(S) URLs with
`.mp4`/`.webm` paths, then use the JSON candidate if the HTML candidate is an image
or otherwise invalid. Related `ipu` follows the same rule. `i`/`ia` are posters
and `mu` is mosaic metadata. Player `setThumbSlide*`, `setVideoHLS`, and
`setVideoUrlHigh/Low` remain separate contracts. Both implementations preserve
signed queries and relative/protocol-relative candidates; unknown formats and
non-video image/sprite values remain null. No per-card detail requests are added.

Public Chromium inspection using the system `/usr/bin/chromium` and a temporary
Python Playwright harness (outside the repository) reached HTTP 200 home, search,
search page 2 and a detail page. No login, age/access-wall bypass or private
credentials were used. Observed home 32 cards, search 4, page 2 12; these counts
are observations, never pagination heuristics. DOM supplied `data-pvv` on home
and search. Detail `var video_related` contained 40 entries with `ipu` ending in
`/preview.mp4`. Direct requests for actual home, search/page 2 and recommendation
preview URLs returned **200 video/mp4**, with MP4 `ftyp` signature in response
bytes. Home/search probes succeeded both without a Referer override and with
site-root Referer, using the browser request context's User-Agent. Pointer hover
was attempted on all three listing pages; no preview network response appeared
in the 2.5-second observation window; the same attempt on related cards also
produced no preview response or video element. Thus hover playback itself is unverified.
Live payloads/URLs/cookies were kept out of committed fixtures.

`data-video.previewVideo`, WebM, relative URLs and malformed/image candidates
are compatibility paths covered by synthetic offline fixtures, not claimed as
observed live formats. Extensionless preview formats and minimum UA requirements
remain unverified. Preview headers use the existing site's root Referer and
provider User-Agent, independently of poster headers; no cookies are attached.

## App boundary

All home, paged search and recommendation cards use the provider's same mapper.
When preview exists it wraps the ordinary card in `XvideosPreviewSearchResponse`,
with public `getVideoPreview()` and `getVideoPreviewHeaders()` getters, following
the active Xhamster convention. SearchResponse delegation preserves provider/API
identity, detail URL, poster/headers, quality, type and mutable card properties;
`getYear()` preserves concrete movie metadata. Preview never enters poster,
trailer or loadLinks. Tests exercise reflection across the SearchResponse ABI.

**`../Freepi-Agent` is absent in this environment.** App mapping, cache and UI
cannot be audited or tested here. The consumer must read these optional getters
generically before mapping each of home/search/recommendations, retain nullable
preview and separate headers in card/cache DTOs, and feed them to its preview
player. Cached records lacking metadata must continue to mean no preview. The
search cursor must preserve provider identity, original query and next 1-based
page, reset on query/provider/mode changes, and honor `hasNext`. Do not add
XVideos-specific parsing to the app. No claim of display or playback in Moviro
or a device is made.

## Pagination

The resolved CloudStream JAR was inspected with javap: MainAPI exposes both
`search(query)` and `search(query, page)`, and SearchResponseList exposes items
and hasNext. The provider now implements both using newSearchResponseList;
legacy search delegates to page 1. Each call fetches exactly its requested page.
Existing session URL construction was already correct and is preserved:

| Route | Page 1 | Page 2 |
| --- | --- | --- |
| Straight home | `/` | `/new/1` |
| Gay / trans | `/gay`, `/trans` | `/gay/1`, `/trans/1` |
| Lesbian home | `/tags/lesbian` | `/tags/lesbian/1` |
| Tag / best | `/tags/<slug>`, `/best/<month>` | append `/1` |
| Search | `/?k=<encoded query>` | `/?k=<encoded query>&p=1` |

Live DOM confirmed home next `/new/1`, search next `p=1`, second search next `p=2`.
Toolkit buildListingUrl and MODES use the same indexes. Toolkit optionally fetches
multiple pages; Kotlin intentionally fetches one per API call. Source next-page
links determine hasNext, not card counts. The parser additionally supports the
toolkit's explicit zero-based data-page successor when an active page is present,
and reads both pagination containers. It does not infer continuation from an
arbitrary first data-page entry. Terminal pages remain terminal with cards present.

Mode rows and pages never change the saved preference or POST orientation.
Lesbian remains a tag; search follows the last straight/gay/trans session cookie.
Offline interceptor tests cover exact request count, URLs/encoding, pages 1/2,
all modes/cookies, home/tag/best indexes, terminal metadata and HTTP/challenge/
empty-body failures, in addition to existing cookie/orientation concurrency tests.

## Verification

Results are recorded after execution below. Offline fixtures are synthetic and
sanitized; they do not establish live availability or device playback.

- `./gradlew --no-daemon :lib:xvideosextractor:testDebugUnitTest :all:xvideos:make`
  passed; provider package generated.
- Final `./gradlew --no-daemon :lib:xvideosextractor:testDebugUnitTest` passed:
  28 tests, zero failures/errors, including the final section-route regression.
- `./gradlew --no-daemon make makePluginsJson` passed in 3m 49s:
  130 root `.cs3` packages and a valid array of 130 provider entries whose
  internalName set exactly matches active provider modules; XVideos version 6.
- Final `git diff --check` passed. No commits, workflow or prompt changes.

## Follow-up re-audit (14 Dec 2026)

The active checkout was clean at the task start. Rechecked `AGENTS.md`, the root
JS toolkit, active provider, extractor/session, fixtures, call sites and the
existing catalogue audit. The toolkit had been returning arbitrary `data-pvv`,
`previewVideo`, and recommendation `ipu` strings without validation; the Kotlin
parser already rejected image/sprite-like and unverified formats. The toolkit
now validates only explicit candidates, rejects non-HTTP(S), credential-bearing,
image and extensionless values, preserves signed query encoding, and falls back
to `previewVideo` when `data-pvv` is present but invalid. Kotlin also rejects
credential-bearing preview URLs and ignores off-site pagination links. Pagination
indexes remain toolkit-equivalent: straight home `/new/<page-1>`, mode/tag/best
path suffixes, and search `p=<page-1>`. Provider search continues requesting one
specific page and uses explicit pagination links, not result count.

Offline `node --test tests/xvideos-toolkit-preview.test.mjs` exercises listing,
recommendation preview extraction, poster separation and validation. Kotlin tests
were updated for URL credential and off-site next-link cases. This environment
has no `java`, JDK directory, or Chromium executable, so Gradle tests/full build
and fresh live-page/network verification could not run locally. The new hosted
verification workflow ran for PR #4 and passed the selected XVideos library test,
provider build, and offline Node tests. The earlier Dec 13 live observations above
remain historical evidence, not a fresh validation of this follow-up. The adjacent `../Freepi-Agent` checkout is absent; app mapper,
cache, preview UI, and device playback cannot be independently confirmed in this
workspace. Parser/provider getters are implemented, but display in Moviro should
not be claimed from this repository alone.

The new `.github/workflows/verify.yml` runs for pull requests to `main`, branch
pushes, and manual dispatch. Its selector builds only changed providers plus
providers that transitively depend on changed libraries, runs tests for changed
library modules, and switches to `make makePluginsJson` when root Gradle config
or a module declaration is changed/deleted. Changes to the JS toolkits or `.mjs`
tests also run the offline Node test suite. The release workflow `build.yml` is
untouched.
