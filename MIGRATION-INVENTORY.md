# Inventaris file bahan migrasi

Dihasilkan dari seluruh isi `source/` sebelum pembersihan donation.
Setiap kelas asal dicatat; source wrapper/repository Maven tetap hanya bahan migrasi.

| File asal | Klasifikasi / tujuan | Deklarasi asal |
| --- | --- | --- |
| `source/AniChan/build.gradle.kts` | src/en/ani-chan/build.gradle.kts (metadata baru) |  |
| `source/AniChan/src/main/AndroidManifest.xml` | src/en/ani-chan/src/main/AndroidManifest.xml |  |
| `source/AniChan/src/main/kotlin/com/csksy/anichan/AniChanApi.kt` | `lib/anichan/src/main/kotlin/com/moviro/lib/anichan/AniChanApi.kt` | AniChanApi  |
| `source/AniChan/src/main/kotlin/com/csksy/anichan/AniChanModels.kt` | `lib/anichan/src/main/kotlin/com/moviro/lib/anichan/AniChanModels.kt` | CatalogEnvelope(; CatalogItem(; StartDate(; Selfhost(; EpMeta(; WatchInfo(; WatchSource(; ServersEnvelope(; Server(; Subtitle(; VidhawkRace(; VidhawkServer(; VidhawkPlay(; VidhawkTrack( |
| `source/AniChan/src/main/kotlin/com/csksy/anichan/AniChanPlugin.kt` | `src/en/ani-chan/src/main/kotlin/com/moviro/AniChanPlugin.kt` | AniChanPlugin : Plugin()  |
| `source/AniChan/src/main/kotlin/com/csksy/anichan/AniChanProvider.kt` | `src/en/ani-chan/src/main/kotlin/com/moviro/AniChanProvider.kt` | AniChanProvider : MainAPI()  |
| `source/AniChan/src/main/kotlin/com/csksy/anichan/AniChanWebView.kt` | `lib/anichan/src/main/kotlin/com/moviro/lib/anichan/AniChanWebView.kt` | AniChanWebView  |
| `source/AniChan/src/main/kotlin/com/csksy/anichan/FirebaseDomainHelper.kt` | `lib/multimovies/src/main/kotlin/com/moviro/lib/multimovies/FirebaseDomainHelper.kt`, `lib/remotedomains/src/main/kotlin/com/moviro/lib/remotedomains/FirebaseDomainHelper.kt`, `lib/justplay/src/main/kotlin/com/moviro/lib/justplay/FirebaseDomainHelper.kt`, `lib/twodhive/src/main/kotlin/com/moviro/lib/twodhive/FirebaseDomainHelper.kt` | FirebaseDomainHelper  |
| `source/AniChan/src/main/kotlin/com/csksy/anichan/KiwiDownloadResolver.kt` | `lib/anichan/src/main/kotlin/com/moviro/lib/anichan/KiwiDownloadResolver.kt` | KiwiDownloadResolver  |
| `source/AniChan/src/main/kotlin/com/csksy/anichan/VidhawkResolver.kt` | `lib/anichan/src/main/kotlin/com/moviro/lib/anichan/VidhawkResolver.kt` | VidhawkLink(val label: String, val src: String); VidhawkResolver  |
| `source/AniChan/src/main/kotlin/com/raghav/donation/DonationDialogFragment.kt` | Donation dihapus | DonationDialogFragment : DialogFragment()  |
| `source/AniChan/src/main/kotlin/com/raghav/donation/DonationManager.kt` | Donation dihapus | DonationManager  |
| `source/AniChan/src/main/res/values/strings.xml` | src/en/ani-chan/src/main/res/values/strings.xml |  |
| `source/AniHosts/build.gradle.kts` | src/en/ani-hosts/build.gradle.kts (metadata baru) |  |
| `source/AniHosts/src/main/AndroidManifest.xml` | src/en/ani-hosts/src/main/AndroidManifest.xml |  |
| `source/AniHosts/src/main/kotlin/com/anihosts/AniHostsApi.kt` | `lib/anihosts/src/main/kotlin/com/moviro/lib/anihosts/AniHostsApi.kt` | AniHostsApi  |
| `source/AniHosts/src/main/kotlin/com/anihosts/AniHostsPlugin.kt` | `src/en/ani-hosts/src/main/kotlin/com/moviro/AniHostsPlugin.kt` | AniHostsPlugin : Plugin()  |
| `source/AniHosts/src/main/kotlin/com/anihosts/AniHostsProvider.kt` | `src/en/ani-hosts/src/main/kotlin/com/moviro/AniHostsProvider.kt` | AniHostsProvider : MainAPI()  |
| `source/AniHosts/src/main/kotlin/com/anihosts/AniHostsSources.kt` | `lib/anihosts/src/main/kotlin/com/moviro/lib/anihosts/AniHostsSources.kt` | AniHostsSources  |
| `source/AniHosts/src/main/kotlin/com/raghav/donation/DonationDialogFragment.kt` | Donation dihapus | DonationDialogFragment : DialogFragment()  |
| `source/AniHosts/src/main/kotlin/com/raghav/donation/DonationManager.kt` | Donation dihapus | DonationManager  |
| `source/AniKotoAnime/build.gradle.kts` | src/en/ani-koto-anime/build.gradle.kts (metadata baru) |  |
| `source/AniKotoAnime/src/main/AndroidManifest.xml` | src/en/ani-koto-anime/src/main/AndroidManifest.xml |  |
| `source/AniKotoAnime/src/main/kotlin/com/anikoto/AnikotoExtractors.kt` | `lib/anikotoanime/src/main/kotlin/com/moviro/lib/anikotoanime/AnikotoExtractors.kt` | Vidwish : MegaPlay() ; Vidtube : MegaPlay() ; MegaPlay : ExtractorApi()  |
| `source/AniKotoAnime/src/main/kotlin/com/anikoto/AnikotoPlugin.kt` | `src/en/ani-koto-anime/src/main/kotlin/com/moviro/AnikotoPlugin.kt` | AnikotoPlugin : Plugin()  |
| `source/AniKotoAnime/src/main/kotlin/com/anikoto/AnikotoProvider.kt` | `src/en/ani-koto-anime/src/main/kotlin/com/moviro/AnikotoProvider.kt` | AnikotoProvider : MainAPI()  |
| `source/AniKotoAnime/src/main/kotlin/com/anikoto/FirebaseDomainHelper.kt` | `src/en/ani-koto-anime/src/main/kotlin/com/moviro/FirebaseDomainHelper.kt`, `lib/multimovies/src/main/kotlin/com/moviro/lib/multimovies/FirebaseDomainHelper.kt`, `lib/remotedomains/src/main/kotlin/com/moviro/lib/remotedomains/FirebaseDomainHelper.kt`, `lib/justplay/src/main/kotlin/com/moviro/lib/justplay/FirebaseDomainHelper.kt` | FirebaseDomainHelper  |
| `source/AniKotoAnime/src/main/kotlin/com/anikoto/MegaPlayResolver.kt` | Digabung ke library bersama / adapter; lihat MIGRATION.md dan lib/MIGRATION.md | MegaPlayCipher ; MegaPlayResolver  |
| `source/AniKotoAnime/src/main/kotlin/com/raghav/donation/DonationDialogFragment.kt` | Donation dihapus | DonationDialogFragment : DialogFragment()  |
| `source/AniKotoAnime/src/main/kotlin/com/raghav/donation/DonationManager.kt` | Donation dihapus | DonationManager  |
| `source/AniKotoAnime/src/main/res/drawable/ic_android_24dp.xml` | src/en/ani-koto-anime/src/main/res/drawable/ic_android_24dp.xml |  |
| `source/AniKotoAnime/src/main/res/layout/fragment_blank.xml` | src/en/ani-koto-anime/src/main/res/layout/fragment_blank.xml |  |
| `source/AniKotoAnime/src/main/res/values/strings.xml` | src/en/ani-koto-anime/src/main/res/values/strings.xml |  |
| `source/AniKotoAnime/src/main/res/values-pl/strings.xml` | src/en/ani-koto-anime/src/main/res/values-pl/strings.xml |  |
| `source/AniLight/build.gradle.kts` | src/en/ani-light/build.gradle.kts (metadata baru) |  |
| `source/AniLight/src/main/kotlin/com/anilight/AniLightApi.kt` | `lib/anilight/src/main/kotlin/com/moviro/lib/anilight/AniLightApi.kt` | AniLightApi  |
| `source/AniLight/src/main/kotlin/com/anilight/AniLightModels.kt` | `lib/anilight/src/main/kotlin/com/moviro/lib/anilight/AniLightModels.kt` | Titles(; CoverImage(; AnimeMedia(; FuzzyDate(; Trailer(; MediaSection(; HomepageResponse(; PageInfo(; FilterResponse(; WatchResponse(; EpisodeEntry(; SourcesResponse(; CaptionTrack(; SourceEntry(; SubtitleLabels ; SessionResponse(; AniLightEpisodeData( |
| `source/AniLight/src/main/kotlin/com/anilight/AniLightPlugin.kt` | `src/en/ani-light/src/main/kotlin/com/moviro/AniLightPlugin.kt` | AniLightPlugin : Plugin()  |
| `source/AniLight/src/main/kotlin/com/anilight/AniLightProvider.kt` | `src/en/ani-light/src/main/kotlin/com/moviro/AniLightProvider.kt` | AniLightProvider : MainAPI()  |
| `source/AniLight/src/main/kotlin/com/anilight/FirebaseDomainHelper.kt` | `lib/multimovies/src/main/kotlin/com/moviro/lib/multimovies/FirebaseDomainHelper.kt`, `lib/remotedomains/src/main/kotlin/com/moviro/lib/remotedomains/FirebaseDomainHelper.kt`, `lib/justplay/src/main/kotlin/com/moviro/lib/justplay/FirebaseDomainHelper.kt`, `lib/twodhive/src/main/kotlin/com/moviro/lib/twodhive/FirebaseDomainHelper.kt` | FirebaseDomainHelper  |
| `source/AniLight/src/main/kotlin/com/raghav/donation/DonationDialogFragment.kt` | Donation dihapus | DonationDialogFragment : DialogFragment()  |
| `source/AniLight/src/main/kotlin/com/raghav/donation/DonationManager.kt` | Donation dihapus | DonationManager  |
| `source/AniPM/build.gradle.kts` | src/en/ani-pm/build.gradle.kts (metadata baru) |  |
| `source/AniPM/src/main/kotlin/com/laddu100/AniPMApi.kt` | `lib/anipm/src/main/kotlin/com/moviro/lib/anipm/AniPMApi.kt` | AniPMApi  |
| `source/AniPM/src/main/kotlin/com/laddu100/AniPMModels.kt` | `lib/anipm/src/main/kotlin/com/moviro/lib/anipm/AniPMModels.kt` | AniPMSearchResponse(; AniPMBrowseResponse(; AniPMLatestResponse(; AniPMLatestItem(; AniPMTitle(; AniPMSeries(; AniPMEpisode(; AniPMFillerRanges(; AniPMFillerList(; AniPMBootstrap(; AniPMBackupEmbed(; AniPMPackageEpisode(; AniPMPackages(; AniPMEmbedSession(; SettlarStream(; SettlarSubtitle(; AniPMBetaServer( |
| `source/AniPM/src/main/kotlin/com/laddu100/AniPMPlugin.kt` | `src/en/ani-pm/src/main/kotlin/com/moviro/AniPMPlugin.kt` | AniPMPlugin : Plugin()  |
| `source/AniPM/src/main/kotlin/com/laddu100/AniPMProvider.kt` | `src/en/ani-pm/src/main/kotlin/com/moviro/AniPMProvider.kt` | AniPMProvider : MainAPI()  |
| `source/AniPM/src/main/kotlin/com/laddu100/FirebaseDomainHelper.kt` | `lib/multimovies/src/main/kotlin/com/moviro/lib/multimovies/FirebaseDomainHelper.kt`, `lib/remotedomains/src/main/kotlin/com/moviro/lib/remotedomains/FirebaseDomainHelper.kt`, `lib/justplay/src/main/kotlin/com/moviro/lib/justplay/FirebaseDomainHelper.kt`, `lib/twodhive/src/main/kotlin/com/moviro/lib/twodhive/FirebaseDomainHelper.kt` | FirebaseDomainHelper  |
| `source/AniPM/src/main/kotlin/com/laddu100/MegaPlayBackup.kt` | `lib/anipm/src/main/kotlin/com/moviro/lib/anipm/MegaPlayBackup.kt` | MegaPlayCipher ; MegaPlayBackup  |
| `source/AniPM/src/main/kotlin/com/raghav/donation/DonationDialogFragment.kt` | Donation dihapus | DonationDialogFragment : DialogFragment()  |
| `source/AniPM/src/main/kotlin/com/raghav/donation/DonationManager.kt` | Donation dihapus | DonationManager  |
| `source/AniSuge/build.gradle.kts` | src/en/ani-suge/build.gradle.kts (metadata baru) |  |
| `source/AniSuge/src/main/kotlin/com/laddu100/AniSugePlugin.kt` | `src/en/ani-suge/src/main/kotlin/com/moviro/AniSugePlugin.kt` | AniSugePlugin : BasePlugin()  |
| `source/AniSuge/src/main/kotlin/com/laddu100/AniSugeProvider.kt` | `src/en/ani-suge/src/main/kotlin/com/moviro/AniSugeProvider.kt` | AniSugeProvider : MainAPI()  |
| `source/AniSuge/src/main/kotlin/com/laddu100/AniSugeResolver.kt` | `lib/anisuge/src/main/kotlin/com/moviro/lib/anisuge/AniSugeResolver.kt` | MegaPlayCipher ; MegaPlayResolver ; AniSugeMapper ; PaheDownloadResolver ; KwikExtractor : ExtractorApi()  |
| `source/AniSuge/src/main/kotlin/com/laddu100/FirebaseDomainHelper.kt` | `lib/multimovies/src/main/kotlin/com/moviro/lib/multimovies/FirebaseDomainHelper.kt`, `lib/remotedomains/src/main/kotlin/com/moviro/lib/remotedomains/FirebaseDomainHelper.kt`, `lib/justplay/src/main/kotlin/com/moviro/lib/justplay/FirebaseDomainHelper.kt`, `lib/twodhive/src/main/kotlin/com/moviro/lib/twodhive/FirebaseDomainHelper.kt` | FirebaseDomainHelper  |
| `source/AniSuge/src/main/kotlin/com/raghav/donation/DonationDialogFragment.kt` | Donation dihapus | DonationDialogFragment : DialogFragment()  |
| `source/AniSuge/src/main/kotlin/com/raghav/donation/DonationManager.kt` | Donation dihapus | DonationManager  |
| `source/AniWaves/build.gradle.kts` | src/en/ani-waves/build.gradle.kts (metadata baru) |  |
| `source/AniWaves/src/main/kotlin/com/laddu100/AniWaves.kt` | `src/en/ani-waves/src/main/kotlin/com/moviro/AniWaves.kt` | AniWaves : MainAPI()  |
| `source/AniWaves/src/main/kotlin/com/laddu100/AniWavesExtractor.kt` | Digabung ke library bersama / adapter; lihat MIGRATION.md dan lib/MIGRATION.md | AniWavesWebView(private val sourceName: String, private val baseUrl: String) : ExtractorApi() ; AniWavesEchoVideo : ExtractorApi() ; AniWavesFilemoon : ExtractorApi() ; AniWavesMyVidPlay : ExtractorApi()  |
| `source/AniWaves/src/main/kotlin/com/laddu100/AniWavesPlugin.kt` | `src/en/ani-waves/src/main/kotlin/com/moviro/AniWavesPlugin.kt` | AniWavesPlugin : BasePlugin()  |
| `source/AniWaves/src/main/kotlin/com/laddu100/FirebaseDomainHelper.kt` | `src/en/ani-waves/src/main/kotlin/com/moviro/FirebaseDomainHelper.kt`, `lib/multimovies/src/main/kotlin/com/moviro/lib/multimovies/FirebaseDomainHelper.kt`, `lib/remotedomains/src/main/kotlin/com/moviro/lib/remotedomains/FirebaseDomainHelper.kt`, `lib/justplay/src/main/kotlin/com/moviro/lib/justplay/FirebaseDomainHelper.kt` | FirebaseDomainHelper  |
| `source/AniWaves/src/main/kotlin/com/laddu100/MegaPlayHelper.kt` | Digabung ke library bersama / adapter; lihat MIGRATION.md dan lib/MIGRATION.md | MegaPlayCipher ; MegaPlayHelper  |
| `source/AniWaves/src/main/kotlin/com/raghav/donation/DonationDialogFragment.kt` | Donation dihapus | DonationDialogFragment : DialogFragment()  |
| `source/AniWaves/src/main/kotlin/com/raghav/donation/DonationManager.kt` | Donation dihapus | DonationManager  |
| `source/Anidap/build.gradle.kts` | src/en/anidap/build.gradle.kts (metadata baru) |  |
| `source/Anidap/src/main/kotlin/com/laddu100/AnidapCloudflare.kt` | `lib/anidap/src/main/kotlin/com/moviro/lib/anidap/AnidapCloudflare.kt`, `lib/raghavanime/src/main/kotlin/com/moviro/lib/raghavanime/AnidapCloudflare.kt` | AnidapCFStore ; AnidapCFDialog( |
| `source/Anidap/src/main/kotlin/com/laddu100/AnidapPlugin.kt` | `src/en/anidap/src/main/kotlin/com/moviro/AnidapPlugin.kt` | AnidapPlugin : Plugin()  |
| `source/Anidap/src/main/kotlin/com/laddu100/AnidapProvider.kt` | `src/en/anidap/src/main/kotlin/com/moviro/AnidapProvider.kt` | AnidapProvider : MainAPI()  |
| `source/Anidap/src/main/kotlin/com/laddu100/AnidapUrl.kt` | `lib/anidap/src/main/kotlin/com/moviro/lib/anidap/AnidapUrl.kt`, `lib/raghavanime/src/main/kotlin/com/moviro/lib/raghavanime/AnidapUrl.kt` | AnidapUrl  |
| `source/Anidap/src/main/kotlin/com/laddu100/FirebaseDomainHelper.kt` | `lib/multimovies/src/main/kotlin/com/moviro/lib/multimovies/FirebaseDomainHelper.kt`, `lib/remotedomains/src/main/kotlin/com/moviro/lib/remotedomains/FirebaseDomainHelper.kt`, `lib/justplay/src/main/kotlin/com/moviro/lib/justplay/FirebaseDomainHelper.kt`, `lib/twodhive/src/main/kotlin/com/moviro/lib/twodhive/FirebaseDomainHelper.kt` | FirebaseDomainHelper  |
| `source/Anidap/src/main/kotlin/com/raghav/donation/DonationDialogFragment.kt` | Donation dihapus | DonationDialogFragment : DialogFragment()  |
| `source/Anidap/src/main/kotlin/com/raghav/donation/DonationManager.kt` | Donation dihapus | DonationManager  |
| `source/AnimeInWeb/build.gradle.kts` | src/id/anime-in-web/build.gradle.kts (metadata baru) |  |
| `source/AnimeInWeb/src/main/kotlin/com/laddu100/animeinweb/AnimeInWebAuth.kt` | `lib/animeinweb/src/main/kotlin/com/moviro/lib/animeinweb/AnimeInWebAuth.kt` | AnimeInWebLoginRequired(message: String = "Login required. Open AnimeInWeb settings to sign in.") :; AnimeInWebTokens(; AnimeInWebAuthUser(; AnimeInWebAuthData(; AnimeInWebAuthEnvelope(; AnimeInWebProfileUser(; AnimeInWebProfileData(val user: AnimeInWebProfileUser? = null); AnimeInWebProfileEnvelope(; AnimeInWebSession(; AnimeInWebAuth  |
| `source/AnimeInWeb/src/main/kotlin/com/laddu100/animeinweb/AnimeInWebLoginWeb.kt` | `lib/animeinweb/src/main/kotlin/com/moviro/lib/animeinweb/AnimeInWebLoginWeb.kt` | AnimeInWebLoginWeb  |
| `source/AnimeInWeb/src/main/kotlin/com/laddu100/animeinweb/AnimeInWebPlugin.kt` | `src/id/anime-in-web/src/main/kotlin/com/moviro/AnimeInWebPlugin.kt` | AnimeInWebPlugin : Plugin()  |
| `source/AnimeInWeb/src/main/kotlin/com/laddu100/animeinweb/AnimeInWebPosters.kt` | `lib/animeinweb/src/main/kotlin/com/moviro/lib/animeinweb/AnimeInWebPosters.kt` | AnimeInWebPosters  |
| `source/AnimeInWeb/src/main/kotlin/com/laddu100/animeinweb/AnimeInWebProvider.kt` | `src/id/anime-in-web/src/main/kotlin/com/moviro/AnimeInWebProvider.kt` | AnimeInWebProvider : MainAPI()  |
| `source/AnimeInWeb/src/main/kotlin/com/laddu100/animeinweb/AnimeInWebSettings.kt` | `lib/animeinweb/src/main/kotlin/com/moviro/lib/animeinweb/AnimeInWebSettings.kt` | AnimeInWebSettings  |
| `source/AnimeInWeb/src/main/kotlin/com/laddu100/animeinweb/FirebaseDomainHelper.kt` | `lib/multimovies/src/main/kotlin/com/moviro/lib/multimovies/FirebaseDomainHelper.kt`, `lib/remotedomains/src/main/kotlin/com/moviro/lib/remotedomains/FirebaseDomainHelper.kt`, `lib/justplay/src/main/kotlin/com/moviro/lib/justplay/FirebaseDomainHelper.kt`, `lib/twodhive/src/main/kotlin/com/moviro/lib/twodhive/FirebaseDomainHelper.kt` | FirebaseDomainHelper  |
| `source/AnimeInWeb/src/main/kotlin/com/raghav/donation/DonationDialogFragment.kt` | Donation dihapus | DonationDialogFragment : DialogFragment()  |
| `source/AnimeInWeb/src/main/kotlin/com/raghav/donation/DonationManager.kt` | Donation dihapus | DonationManager  |
| `source/AnimeTH/build.gradle.kts` | src/th/anime-th/build.gradle.kts (metadata baru) |  |
| `source/AnimeTH/src/main/kotlin/com/laddu100/AnimeTHPlugin.kt` | `src/th/anime-th/src/main/kotlin/com/moviro/AnimeTHPlugin.kt` | AnimeTHPlugin : BasePlugin()  |
| `source/AnimeTH/src/main/kotlin/com/laddu100/AnimeTHProvider.kt` | `src/th/anime-th/src/main/kotlin/com/moviro/AnimeTHProvider.kt` | AnimeTHProvider : MainAPI()  |
| `source/AnimeTH/src/main/kotlin/com/laddu100/FirebaseDomainHelper.kt` | `lib/multimovies/src/main/kotlin/com/moviro/lib/multimovies/FirebaseDomainHelper.kt`, `lib/remotedomains/src/main/kotlin/com/moviro/lib/remotedomains/FirebaseDomainHelper.kt`, `lib/justplay/src/main/kotlin/com/moviro/lib/justplay/FirebaseDomainHelper.kt`, `lib/twodhive/src/main/kotlin/com/moviro/lib/twodhive/FirebaseDomainHelper.kt` | FirebaseDomainHelper  |
| `source/AnimeTH/src/main/kotlin/com/raghav/donation/DonationDialogFragment.kt` | Donation dihapus | DonationDialogFragment : DialogFragment()  |
| `source/AnimeTH/src/main/kotlin/com/raghav/donation/DonationManager.kt` | Donation dihapus | DonationManager  |
| `source/AnimeWorldIndia/build.gradle.kts` | src/hi/anime-world-india/build.gradle.kts (metadata baru) |  |
| `source/AnimeWorldIndia/src/main/AndroidManifest.xml` | src/hi/anime-world-india/src/main/AndroidManifest.xml |  |
| `source/AnimeWorldIndia/src/main/kotlin/com/laddu100/animeworldindia/AnimeWorldCFBypass.kt` | `lib/animeworldindia/src/main/kotlin/com/moviro/lib/animeworldindia/AnimeWorldCFBypass.kt` | AnimeWorldCFStore ; CursorPosHolder ; AnimeWorldCFDialog( |
| `source/AnimeWorldIndia/src/main/kotlin/com/laddu100/animeworldindia/AnimeWorldPlugin.kt` | `src/hi/anime-world-india/src/main/kotlin/com/moviro/AnimeWorldPlugin.kt` | AnimeWorldPlugin : Plugin()  |
| `source/AnimeWorldIndia/src/main/kotlin/com/laddu100/animeworldindia/AnimeWorldProvider.kt` | `src/hi/anime-world-india/src/main/kotlin/com/moviro/AnimeWorldProvider.kt` | AnimeWorldProvider : MainAPI()  |
| `source/AnimeWorldIndia/src/main/kotlin/com/laddu100/animeworldindia/AnimeWorldSettingsFragment.kt` | `src/hi/anime-world-india/src/main/kotlin/com/moviro/AnimeWorldSettingsFragment.kt` | AnimeWorldSettingsFragment(private val plugin: Plugin) : BottomSheetDialogFragment()  |
| `source/AnimeWorldIndia/src/main/kotlin/com/laddu100/animeworldindia/FirebaseDomainHelper.kt` | `lib/multimovies/src/main/kotlin/com/moviro/lib/multimovies/FirebaseDomainHelper.kt`, `lib/remotedomains/src/main/kotlin/com/moviro/lib/remotedomains/FirebaseDomainHelper.kt`, `lib/justplay/src/main/kotlin/com/moviro/lib/justplay/FirebaseDomainHelper.kt`, `lib/twodhive/src/main/kotlin/com/moviro/lib/twodhive/FirebaseDomainHelper.kt` | FirebaseDomainHelper  |
| `source/AnimeWorldIndia/src/main/kotlin/com/raghav/donation/DonationDialogFragment.kt` | Donation dihapus | DonationDialogFragment : DialogFragment()  |
| `source/AnimeWorldIndia/src/main/kotlin/com/raghav/donation/DonationManager.kt` | Donation dihapus | DonationManager  |
| `source/AnimeWorldIndia/src/main/res/values/strings.xml` | src/hi/anime-world-india/src/main/res/values/strings.xml |  |
| `source/Anv/build.gradle.kts` | src/en/anv/build.gradle.kts (metadata baru) |  |
| `source/Anv/src/main/kotlin/com/laddu100/Anv.kt` | `src/en/anv/src/main/kotlin/com/moviro/Anv.kt` | AnvEpData(; Anv : MainAPI()  |
| `source/Anv/src/main/kotlin/com/laddu100/AnvApi.kt` | `lib/anv/src/main/kotlin/com/moviro/lib/anv/AnvApi.kt` | AnvTitle(; AnvCover(; AnvAiring(val episode: Int? = null); AnvNamed(val name: String? = null); AnvStudios(val nodes: List<AnvNamed>? = null); AnvStreamEp(val title: String? = null, val thumbnail: String? = null); AnvPageInfo(val hasNextPage: Boolean? = null); AnvCatalogPage(; AnvCatalogData(; AnvCatalogResponse(val data: AnvCatalogData? = null); AnvMedia(; AnvRecMedia(; AnvRecNode(val mediaRecommendation: AnvRecMedia? = null); AnvRecommendations(val nodes: List<AnvRecNode>? = null); AnvSchedule(; AnvRecentResponse(val schedules: List<AnvSchedule>? = null); AnvTrack(; AnvSource(; AnvVariant(; AnvEpisodeResponse(; AnvSession ; AnvApi  |
| `source/Anv/src/main/kotlin/com/laddu100/AnvPlugin.kt` | `src/en/anv/src/main/kotlin/com/moviro/AnvPlugin.kt` | AnvPlugin : Plugin()  |
| `source/Anv/src/main/kotlin/com/laddu100/FirebaseDomainHelper.kt` | `lib/multimovies/src/main/kotlin/com/moviro/lib/multimovies/FirebaseDomainHelper.kt`, `lib/remotedomains/src/main/kotlin/com/moviro/lib/remotedomains/FirebaseDomainHelper.kt`, `lib/justplay/src/main/kotlin/com/moviro/lib/justplay/FirebaseDomainHelper.kt`, `lib/twodhive/src/main/kotlin/com/moviro/lib/twodhive/FirebaseDomainHelper.kt` | FirebaseDomainHelper  |
| `source/Anv/src/main/kotlin/com/raghav/donation/DonationDialogFragment.kt` | Donation dihapus | DonationDialogFragment : DialogFragment()  |
| `source/Anv/src/main/kotlin/com/raghav/donation/DonationManager.kt` | Donation dihapus | DonationManager  |
| `source/DamiTVProvider/build.gradle.kts` | src/en/dami-tv/build.gradle.kts (metadata baru) |  |
| `source/DamiTVProvider/src/main/kotlin/com/laddu100/DamiTVPlugin.kt` | `src/en/dami-tv/src/main/kotlin/com/moviro/DamiTVPlugin.kt` | DamiTVPlugin : Plugin()  |
| `source/DamiTVProvider/src/main/kotlin/com/laddu100/DamiTVProvider.kt` | `src/en/dami-tv/src/main/kotlin/com/moviro/DamiTVProvider.kt` | DamiTVProvider : MainAPI()  |
| `source/DamiTVProvider/src/main/kotlin/com/laddu100/FirebaseDomainHelper.kt` | `src/en/dami-tv/src/main/kotlin/com/moviro/FirebaseDomainHelper.kt`, `lib/multimovies/src/main/kotlin/com/moviro/lib/multimovies/FirebaseDomainHelper.kt`, `lib/remotedomains/src/main/kotlin/com/moviro/lib/remotedomains/FirebaseDomainHelper.kt`, `lib/justplay/src/main/kotlin/com/moviro/lib/justplay/FirebaseDomainHelper.kt` | FirebaseDomainHelper  |
| `source/DamiTVProvider/src/main/kotlin/com/raghav/donation/DonationDialogFragment.kt` | Donation dihapus | DonationDialogFragment : DialogFragment()  |
| `source/DamiTVProvider/src/main/kotlin/com/raghav/donation/DonationManager.kt` | Donation dihapus | DonationManager  |
| `source/EliteStreams/build.gradle.kts` | src/hi/elite-streams/build.gradle.kts (metadata baru) |  |
| `source/EliteStreams/src/main/AndroidManifest.xml` | src/hi/elite-streams/src/main/AndroidManifest.xml |  |
| `source/EliteStreams/src/main/kotlin/com/elitestreams/EliteStreams.kt` | `src/hi/elite-streams/src/main/kotlin/com/moviro/EliteStreams.kt` | EliteStreams : MainAPI()  |
| `source/EliteStreams/src/main/kotlin/com/elitestreams/EliteStreamsPlugin.kt` | `src/hi/elite-streams/src/main/kotlin/com/moviro/EliteStreamsPlugin.kt` | EliteStreamsPlugin : Plugin()  |
| `source/EliteStreams/src/main/kotlin/com/elitestreams/EsFeeds.kt` | `lib/elitestreams/src/main/kotlin/com/moviro/lib/elitestreams/EsFeeds.kt` | EsFeeds  |
| `source/EliteStreams/src/main/kotlin/com/elitestreams/FirebaseDomainHelper.kt` | `lib/multimovies/src/main/kotlin/com/moviro/lib/multimovies/FirebaseDomainHelper.kt`, `lib/remotedomains/src/main/kotlin/com/moviro/lib/remotedomains/FirebaseDomainHelper.kt`, `lib/justplay/src/main/kotlin/com/moviro/lib/justplay/FirebaseDomainHelper.kt`, `lib/twodhive/src/main/kotlin/com/moviro/lib/twodhive/FirebaseDomainHelper.kt` | FirebaseDomainHelper  |
| `source/EliteStreams/src/main/kotlin/com/raghav/donation/DonationDialogFragment.kt` | Donation dihapus | DonationDialogFragment : DialogFragment()  |
| `source/EliteStreams/src/main/kotlin/com/raghav/donation/DonationManager.kt` | Donation dihapus | DonationManager  |
| `source/GoTaku/build.gradle.kts` | src/en/go-taku/build.gradle.kts (metadata baru) |  |
| `source/GoTaku/src/main/kotlin/com/gotaku/FirebaseDomainHelper.kt` | `lib/multimovies/src/main/kotlin/com/moviro/lib/multimovies/FirebaseDomainHelper.kt`, `lib/remotedomains/src/main/kotlin/com/moviro/lib/remotedomains/FirebaseDomainHelper.kt`, `lib/justplay/src/main/kotlin/com/moviro/lib/justplay/FirebaseDomainHelper.kt`, `lib/twodhive/src/main/kotlin/com/moviro/lib/twodhive/FirebaseDomainHelper.kt` | FirebaseDomainHelper  |
| `source/GoTaku/src/main/kotlin/com/gotaku/GoTaku.kt` | `src/en/go-taku/src/main/kotlin/com/moviro/GoTaku.kt` | GoTaku : MainAPI() ; GoTakuEpisodeData( |
| `source/GoTaku/src/main/kotlin/com/gotaku/GoTakuApi.kt` | `lib/gotaku/src/main/kotlin/com/moviro/lib/gotaku/GoTakuApi.kt` | GoTakuApi  |
| `source/GoTaku/src/main/kotlin/com/gotaku/GoTakuCrypto.kt` | `lib/gotaku/src/main/kotlin/com/moviro/lib/gotaku/GoTakuCrypto.kt` | GoTakuCrypto  |
| `source/GoTaku/src/main/kotlin/com/gotaku/GoTakuPlugin.kt` | `src/en/go-taku/src/main/kotlin/com/moviro/GoTakuPlugin.kt` | GoTakuPlugin : Plugin()  |
| `source/GoTaku/src/main/kotlin/com/gotaku/GoTakuProxy.kt` | `lib/gotaku/src/main/kotlin/com/moviro/lib/gotaku/GoTakuProxy.kt` | GoTakuProxy  |
| `source/GoTaku/src/main/kotlin/com/raghav/donation/DonationDialogFragment.kt` | Donation dihapus | DonationDialogFragment : DialogFragment()  |
| `source/GoTaku/src/main/kotlin/com/raghav/donation/DonationManager.kt` | Donation dihapus | DonationManager  |
| `source/HDHub4u/build.gradle.kts` | src/hi/hdhub4u/build.gradle.kts (metadata baru) |  |
| `source/HDHub4u/src/main/AndroidManifest.xml` | src/hi/hdhub4u/src/main/AndroidManifest.xml |  |
| `source/HDHub4u/src/main/kotlin/com/hdhub4u/HDHub4uPages.kt` | `lib/hdhub4u/src/main/kotlin/com/moviro/lib/hdhub4u/HDHub4uPages.kt` | HdhubCard(; HdhubEntry(; HdhubDetail(; HdhubPages  |
| `source/HDHub4u/src/main/kotlin/com/hdhub4u/HDHub4uPlugin.kt` | `src/hi/hdhub4u/src/main/kotlin/com/moviro/HDHub4uPlugin.kt` | HDHub4uPlugin : Plugin()  |
| `source/HDHub4u/src/main/kotlin/com/hdhub4u/HDHub4uProvider.kt` | `src/hi/hdhub4u/src/main/kotlin/com/moviro/HDHub4uProvider.kt` | HDHub4uProvider : MainAPI()  |
| `source/HDHub4u/src/main/kotlin/com/hdhub4u/HDHub4uSources.kt` | `lib/hdhub4u/src/main/kotlin/com/moviro/lib/hdhub4u/HDHub4uSources.kt` | HdhubResolved(; HdhubTarget(; HdhubSources  |
| `source/HDHub4u/src/main/kotlin/com/hdhub4u/HdhubFirebase.kt` | `lib/hdhub4u/src/main/kotlin/com/moviro/lib/hdhub4u/HdhubFirebase.kt` | HdhubFirebase  |
| `source/HDHub4u/src/main/kotlin/com/raghav/donation/DonationDialogFragment.kt` | Donation dihapus | DonationDialogFragment : DialogFragment()  |
| `source/HDHub4u/src/main/kotlin/com/raghav/donation/DonationManager.kt` | Donation dihapus | DonationManager  |
| `source/HiCine/build.gradle.kts` | src/hi/hi-cine/build.gradle.kts (metadata baru) |  |
| `source/HiCine/src/main/AndroidManifest.xml` | src/hi/hi-cine/src/main/AndroidManifest.xml |  |
| `source/HiCine/src/main/kotlin/com/hicine/FirebaseDomainHelper.kt` | `src/hi/hi-cine/src/main/kotlin/com/moviro/FirebaseDomainHelper.kt`, `lib/multimovies/src/main/kotlin/com/moviro/lib/multimovies/FirebaseDomainHelper.kt`, `lib/remotedomains/src/main/kotlin/com/moviro/lib/remotedomains/FirebaseDomainHelper.kt`, `lib/justplay/src/main/kotlin/com/moviro/lib/justplay/FirebaseDomainHelper.kt` | FirebaseDomainHelper  |
| `source/HiCine/src/main/kotlin/com/hicine/HiCine.kt` | `src/hi/hi-cine/src/main/kotlin/com/moviro/HiCine.kt` | HiCine : MainAPI()  |
| `source/HiCine/src/main/kotlin/com/hicine/HiCinePlugin.kt` | `src/hi/hi-cine/src/main/kotlin/com/moviro/HiCinePlugin.kt` | HiCinePlugin : Plugin()  |
| `source/HiCine/src/main/kotlin/com/raghav/donation/DonationDialogFragment.kt` | Donation dihapus | DonationDialogFragment : DialogFragment()  |
| `source/HiCine/src/main/kotlin/com/raghav/donation/DonationManager.kt` | Donation dihapus | DonationManager  |
| `source/JustPlay/build.gradle.kts` | src/all/just-play/build.gradle.kts (metadata baru) |  |
| `source/JustPlay/src/main/AndroidManifest.xml` | src/all/just-play/src/main/AndroidManifest.xml |  |
| `source/JustPlay/src/main/kotlin/com/justplay/FirebaseDomainHelper.kt` | `lib/multimovies/src/main/kotlin/com/moviro/lib/multimovies/FirebaseDomainHelper.kt`, `lib/remotedomains/src/main/kotlin/com/moviro/lib/remotedomains/FirebaseDomainHelper.kt`, `lib/justplay/src/main/kotlin/com/moviro/lib/justplay/FirebaseDomainHelper.kt`, `lib/twodhive/src/main/kotlin/com/moviro/lib/twodhive/FirebaseDomainHelper.kt` | FirebaseDomainHelper  |
| `source/JustPlay/src/main/kotlin/com/justplay/HdHub4uPages.kt` | `lib/justplay/src/main/kotlin/com/moviro/lib/justplay/HdHub4uPages.kt` | HdHub4uEntry(; HdHub4uDetail(; HdHub4uPages  |
| `source/JustPlay/src/main/kotlin/com/justplay/HdHub4uSite.kt` | `lib/justplay/src/main/kotlin/com/moviro/lib/justplay/HdHub4uSite.kt` | HdHub4uSite  |
| `source/JustPlay/src/main/kotlin/com/justplay/HdHub4uSources.kt` | Digabung ke library bersama / adapter; lihat MIGRATION.md dan lib/MIGRATION.md | HdHub4uResolved(; HdHub4uTarget(; HdHub4uSources  |
| `source/JustPlay/src/main/kotlin/com/justplay/HiCineSite.kt` | `lib/justplay/src/main/kotlin/com/moviro/lib/justplay/HiCineSite.kt` | HiCineSite  |
| `source/JustPlay/src/main/kotlin/com/justplay/HindMoviezSite.kt` | `lib/justplay/src/main/kotlin/com/moviro/lib/justplay/HindMoviezSite.kt` | HindMoviezSite  |
| `source/JustPlay/src/main/kotlin/com/justplay/JustPlay.kt` | `src/all/just-play/src/main/kotlin/com/moviro/JustPlay.kt` | PlayLinkData(; PlayTmdbData(; HomeRow(; JustPlay : MainAPI()  |
| `source/JustPlay/src/main/kotlin/com/justplay/JustPlayDiscovery.kt` | `lib/justplay/src/main/kotlin/com/moviro/lib/justplay/JustPlayDiscovery.kt` | PlayTmdb ; PlayDiscovery  |
| `source/JustPlay/src/main/kotlin/com/justplay/JustPlayExtractors.kt` | `lib/justplay/src/main/kotlin/com/moviro/lib/justplay/JustPlayExtractors.kt` | PlayHubCloud : ExtractorApi() ; PlayInstantCloud : ExtractorApi() ; PlayVCloud : ExtractorApi() ; PlayVegaDrive : ExtractorApi() ; PlayFilePress : ExtractorApi() ; PlayDirectStub ; PlayFastDl : ExtractorApi() ; PlayHubCdn : ExtractorApi() ; PlayHblinks : ExtractorApi() ; PlayHubdrive : ExtractorApi() ; PlayHdStream4u : VidHidePro() ; PlayGofile : ExtractorApi() ; PlayCrypto ; PlayGDFlix : ExtractorApi() ; PlayGDLink : PlayGDFlix() ; PlayNxsha ; PlayVidout  |
| `source/JustPlay/src/main/kotlin/com/justplay/JustPlayLiveSports.kt` | `lib/justplay/src/main/kotlin/com/moviro/lib/justplay/JustPlayLiveSports.kt` | LiveInfo(; LiveFormat(; LiveEvent(; LiveLoadData(; LiveStreamUrl(; LiveStreamResponse(; LiveCrypto ; RemoteDomain(; StaleDomainInterceptor(private val domain: RemoteDomain) : okhttp3.Interceptor ; LiveSports  |
| `source/JustPlay/src/main/kotlin/com/justplay/JustPlayMultimovies.kt` | `lib/justplay/src/main/kotlin/com/moviro/lib/justplay/JustPlayMultimovies.kt` | MmSite ; MmNet ; MmCrypto ; MmJsPacker ; MmCineverse ; MmVidara ; MmByse ; MmByseBridge ; MmGdMirror ; MmXvid ; MmVidout ; MmVidsync ; MmVidrift ; MmBingr ; MmFilmu ; MmVidbolt  |
| `source/JustPlay/src/main/kotlin/com/justplay/JustPlayNet.kt` | `lib/justplay/src/main/kotlin/com/moviro/lib/justplay/JustPlayNet.kt` | PlayNet  |
| `source/JustPlay/src/main/kotlin/com/justplay/JustPlayPlugin.kt` | `src/all/just-play/src/main/kotlin/com/moviro/JustPlayPlugin.kt` | JustPlayPlugin : Plugin()  |
| `source/JustPlay/src/main/kotlin/com/justplay/JustPlaySettings.kt` | `src/all/just-play/src/main/kotlin/com/moviro/JustPlaySettings.kt` | JustPlaySettings  |
| `source/JustPlay/src/main/kotlin/com/justplay/JustPlaySites.kt` | `lib/justplay/src/main/kotlin/com/moviro/lib/justplay/JustPlaySites.kt` | DrivePages ; FourKhdHubSite ; Movies4uSite ; TmfSite ; MultimoviesSite  |
| `source/JustPlay/src/main/kotlin/com/justplay/JustPlayTmf.kt` | `lib/justplay/src/main/kotlin/com/moviro/lib/justplay/JustPlayTmf.kt` | PlayTmfNet ; PlayTmfSources  |
| `source/JustPlay/src/main/kotlin/com/justplay/MoviesDriveSite.kt` | `lib/justplay/src/main/kotlin/com/moviro/lib/justplay/MoviesDriveSite.kt` | MoviesDriveSite  |
| `source/JustPlay/src/main/kotlin/com/justplay/MoviesLinkBdSite.kt` | `lib/justplay/src/main/kotlin/com/moviro/lib/justplay/MoviesLinkBdSite.kt` | MoviesLinkBdSite  |
| `source/JustPlay/src/main/kotlin/com/justplay/MovySite.kt` | `lib/justplay/src/main/kotlin/com/moviro/lib/justplay/MovySite.kt` | MovySeedReply(; MovySource(; MovySubtitle(; MovySourcesReply(; MovyCrypto ; MovySite  |
| `source/JustPlay/src/main/kotlin/com/justplay/NetMirrorSite.kt` | `lib/justplay/src/main/kotlin/com/moviro/lib/justplay/NetMirrorSite.kt` | NetMirrorSite  |
| `source/JustPlay/src/main/kotlin/com/justplay/NetNaijaSite.kt` | `lib/justplay/src/main/kotlin/com/moviro/lib/justplay/NetNaijaSite.kt` | NetNaijaSite  |
| `source/JustPlay/src/main/kotlin/com/justplay/Play4uSite.kt` | `lib/justplay/src/main/kotlin/com/moviro/lib/justplay/Play4uSite.kt` | Play4uSearchPage(; Play4uSearchItem(; Play4uPlayPayload(; Play4uMovieMeta(; Play4uPlayStream(; Play4uAudioLang(; Play4uQuality(; Play4uSeriesPayload(; Play4uSeasonInfo(; Play4uEpisodeInfo(; Play4uSite  |
| `source/JustPlay/src/main/kotlin/com/justplay/PlayLabels.kt` | `lib/justplay/src/main/kotlin/com/moviro/lib/justplay/PlayLabels.kt` | PlayLabels  |
| `source/JustPlay/src/main/kotlin/com/justplay/PlaySourceFilter.kt` | `lib/justplay/src/main/kotlin/com/moviro/lib/justplay/PlaySourceFilter.kt` | PlaySourceFilter  |
| `source/JustPlay/src/main/kotlin/com/justplay/VegaMoviesSite.kt` | `lib/justplay/src/main/kotlin/com/moviro/lib/justplay/VegaMoviesSite.kt` | VegaMoviesSite  |
| `source/JustPlay/src/main/kotlin/com/raghav/donation/DonationDialogFragment.kt` | Donation dihapus | DonationDialogFragment : DialogFragment()  |
| `source/JustPlay/src/main/kotlin/com/raghav/donation/DonationManager.kt` | Donation dihapus | DonationManager  |
| `source/Kdesa/build.gradle.kts` | src/en/kdesa/build.gradle.kts (metadata baru) |  |
| `source/Kdesa/src/main/kotlin/com/kdesa/FirebaseDomainHelper.kt` | `src/en/kdesa/src/main/kotlin/com/moviro/FirebaseDomainHelper.kt`, `lib/multimovies/src/main/kotlin/com/moviro/lib/multimovies/FirebaseDomainHelper.kt`, `lib/remotedomains/src/main/kotlin/com/moviro/lib/remotedomains/FirebaseDomainHelper.kt`, `lib/justplay/src/main/kotlin/com/moviro/lib/justplay/FirebaseDomainHelper.kt` | FirebaseDomainHelper  |
| `source/Kdesa/src/main/kotlin/com/kdesa/KdesaPlugin.kt` | `src/en/kdesa/src/main/kotlin/com/moviro/KdesaPlugin.kt` | KdesaPlugin : Plugin()  |
| `source/Kdesa/src/main/kotlin/com/kdesa/KdesaProvider.kt` | `src/en/kdesa/src/main/kotlin/com/moviro/KdesaProvider.kt` | DiscoverItem(; DiscoverResp(val items: List<DiscoverItem>? = null); SearchResp(val results: List<DiscoverItem>? = null); DetailGenre(val name: String? = null); DetailSeason(; DetailJson(; EpisodeListSeason(; EpisodeMeta(; EpisodesResp(; KdesaProvider : MainAPI()  |
| `source/Kdesa/src/main/kotlin/com/kdesa/KdesaSources.kt` | `lib/kdesa/src/main/kotlin/com/moviro/lib/kdesa/KdesaSources.kt` | TokenResp(val token: String? = null); SubTrack(; OrionRung(val width: Int? = null, val height: Int? = null); OrionStream(; BootMeta(; BootShell(val subtitles: List<SubTrack>? = null); BootResp(val meta: BootMeta? = null, val shell: BootShell? = null); SubtitleListResp(val tracks: List<SubTrack>? = null); ProviderStream(; SourceResp(; KdesaSources(private val parent: String)  |
| `source/Kdesa/src/main/kotlin/com/raghav/donation/DonationDialogFragment.kt` | Donation dihapus | DonationDialogFragment : DialogFragment()  |
| `source/Kdesa/src/main/kotlin/com/raghav/donation/DonationManager.kt` | Donation dihapus | DonationManager  |
| `source/LIVETVProvider/build.gradle.kts` | src/en/live-tv/build.gradle.kts (metadata baru) |  |
| `source/LIVETVProvider/src/main/AndroidManifest.xml` | src/en/live-tv/src/main/AndroidManifest.xml |  |
| `source/LIVETVProvider/src/main/kotlin/com/laddu100/HeaderReplacementInterceptor.kt` | `lib/livetv/src/main/kotlin/com/moviro/lib/livetv/HeaderReplacementInterceptor.kt` | HeaderReplacementInterceptor( |
| `source/LIVETVProvider/src/main/kotlin/com/laddu100/IptvPlaylistParser.kt` | `lib/livetgtv/src/main/kotlin/com/moviro/lib/livetgtv/IptvPlaylistParser.kt`, `lib/livetv/src/main/kotlin/com/moviro/lib/livetv/IptvPlaylistParser.kt` | IptvPlaylistParser  |
| `source/LIVETVProvider/src/main/kotlin/com/laddu100/LIVETV.kt` | `src/en/live-tv/src/main/kotlin/com/moviro/LIVETV.kt` | LIVETV(; Playlist(; PlaylistItem( |
| `source/LIVETVProvider/src/main/kotlin/com/laddu100/LIVETVCryptoUtils.kt` | `lib/livetv/src/main/kotlin/com/moviro/lib/livetv/LIVETVCryptoUtils.kt` | LIVETVCryptoUtils  |
| `source/LIVETVProvider/src/main/kotlin/com/laddu100/LIVETVFirebaseFetcher.kt` | `lib/livetv/src/main/kotlin/com/moviro/lib/livetv/LIVETVFirebaseFetcher.kt` | LIVETVFirebaseFetcher  |
| `source/LIVETVProvider/src/main/kotlin/com/laddu100/LIVETVLiveEventsProvider.kt` | `src/en/live-tv/src/main/kotlin/com/moviro/LIVETVLiveEventsProvider.kt` | LIVETVLiveEventsProvider( |
| `source/LIVETVProvider/src/main/kotlin/com/laddu100/LIVETVPlugin.kt` | `src/en/live-tv/src/main/kotlin/com/moviro/LIVETVPlugin.kt` | LIVETVPlugin : Plugin()  |
| `source/LIVETVProvider/src/main/kotlin/com/laddu100/LIVETVProviderManager.kt` | `lib/livetv/src/main/kotlin/com/moviro/lib/livetv/LIVETVProviderManager.kt` | LIVETVCategoryData(; LIVETVEventInfo(; LIVETVChannel(; LIVETVCatFilter(; LIVETVChannelListResponse(; LIVETVStreamEntry(; LIVETVProviderManager  |
| `source/LIVETVProvider/src/main/kotlin/com/laddu100/LIVETVSettings.kt` | `src/en/live-tv/src/main/kotlin/com/moviro/LIVETVSettings.kt` | LIVETVSettings( |
| `source/LIVETVProvider/src/main/kotlin/com/laddu100/RemoteDomainCache.kt` | `lib/livetv/src/main/kotlin/com/moviro/lib/livetv/RemoteDomainCache.kt` | ExpiringRemoteValue(; StaleDomainInterceptor(private val domain: ExpiringRemoteValue) : okhttp3.Interceptor  |
| `source/LIVETVProvider/src/main/kotlin/com/raghav/donation/DonationDialogFragment.kt` | Donation dihapus | DonationDialogFragment : DialogFragment()  |
| `source/LIVETVProvider/src/main/kotlin/com/raghav/donation/DonationManager.kt` | Donation dihapus | DonationManager  |
| `source/LIVETVProvider/src/main/res/drawable/outline.xml` | src/en/live-tv/src/main/res/drawable/outline.xml |  |
| `source/LIVETVProvider/src/main/res/drawable/save_icon.xml` | src/en/live-tv/src/main/res/drawable/save_icon.xml |  |
| `source/LIVETVProvider/src/main/res/layout/settings.xml` | src/en/live-tv/src/main/res/layout/settings.xml |  |
| `source/LIVETVProvider/src/main/res/values/strings.xml` | src/en/live-tv/src/main/res/values/strings.xml |  |
| `source/LiveTGTV + M3U PLAYER/build.gradle.kts` | src/hi/live-tg-tv/build.gradle.kts (metadata baru) |  |
| `source/LiveTGTV + M3U PLAYER/src/main/kotlin/com/livetgtv/FirebaseDomainHelper.kt` | `lib/multimovies/src/main/kotlin/com/moviro/lib/multimovies/FirebaseDomainHelper.kt`, `lib/remotedomains/src/main/kotlin/com/moviro/lib/remotedomains/FirebaseDomainHelper.kt`, `lib/justplay/src/main/kotlin/com/moviro/lib/justplay/FirebaseDomainHelper.kt`, `lib/twodhive/src/main/kotlin/com/moviro/lib/twodhive/FirebaseDomainHelper.kt` | FirebaseDomainHelper  |
| `source/LiveTGTV + M3U PLAYER/src/main/kotlin/com/livetgtv/IptvPlaylistParser.kt` | `lib/livetgtv/src/main/kotlin/com/moviro/lib/livetgtv/IptvPlaylistParser.kt`, `lib/livetv/src/main/kotlin/com/moviro/lib/livetv/IptvPlaylistParser.kt` | IptvPlaylistParser  |
| `source/LiveTGTV + M3U PLAYER/src/main/kotlin/com/livetgtv/LiveTgTvPlugin.kt` | `src/hi/live-tg-tv/src/main/kotlin/com/moviro/LiveTgTvPlugin.kt` | LiveTgTvPlugin : Plugin()  |
| `source/LiveTGTV + M3U PLAYER/src/main/kotlin/com/livetgtv/LiveTgTvProvider.kt` | `src/hi/live-tg-tv/src/main/kotlin/com/moviro/LiveTgTvProvider.kt` | LiveTgTvProvider( |
| `source/LiveTGTV + M3U PLAYER/src/main/kotlin/com/livetgtv/LiveTgTvSettingsFragment.kt` | `src/hi/live-tg-tv/src/main/kotlin/com/moviro/LiveTgTvSettingsFragment.kt` | LiveTgTvSettingsFragment : BottomSheetDialogFragment()  |
| `source/LiveTGTV + M3U PLAYER/src/main/kotlin/com/livetgtv/PlaylistEntry.kt` | `src/hi/live-tg-tv/src/main/kotlin/com/moviro/PlaylistEntry.kt` | PlaylistEntry(val name: String, val url: String) |
| `source/LiveTGTV + M3U PLAYER/src/main/kotlin/com/livetgtv/PlaylistItem.kt` | `lib/livetgtv/src/main/kotlin/com/moviro/lib/livetgtv/PlaylistItem.kt` | PlaylistItem( |
| `source/LiveTGTV + M3U PLAYER/src/main/kotlin/com/raghav/donation/DonationDialogFragment.kt` | Donation dihapus | DonationDialogFragment : DialogFragment()  |
| `source/LiveTGTV + M3U PLAYER/src/main/kotlin/com/raghav/donation/DonationManager.kt` | Donation dihapus | DonationManager  |
| `source/Movy/build.gradle.kts` | src/all/movy/build.gradle.kts (metadata baru) |  |
| `source/Movy/src/main/kotlin/com/movy/FirebaseDomainHelper.kt` | src/all/movy + lib/movy (digabung) | FirebaseDomainHelper  |
| `source/Movy/src/main/kotlin/com/movy/MovyApi.kt` | src/all/movy + lib/movy (digabung) | MovyApi  |
| `source/Movy/src/main/kotlin/com/movy/MovyCrypto.kt` | src/all/movy + lib/movy (digabung) | MovyCrypto  |
| `source/Movy/src/main/kotlin/com/movy/MovyModels.kt` | src/all/movy + lib/movy (digabung) | MovyTmdbPage(; MovyTmdbItem(; MovyGenre(; MovyExternalIds(; MovyTranslationData(; MovyTranslation(; MovyTranslations(; MovyMovieDetails(; MovySeasonSummary(; MovyTvDetails(; MovyEpisodeEntry(; MovySeasonDetails(; MovySeedReply(; MovySource(; MovySubtitle(; MovySourcesReply( |
| `source/Movy/src/main/kotlin/com/movy/MovyPlugin.kt` | src/all/movy + lib/movy (digabung) | MovyPlugin : Plugin()  |
| `source/Movy/src/main/kotlin/com/movy/MovyProvider.kt` | src/all/movy + lib/movy (digabung) | MovyProvider : MainAPI()  |
| `source/Movy/src/main/kotlin/com/raghav/donation/DonationDialogFragment.kt` | Donation dihapus | DonationDialogFragment : DialogFragment()  |
| `source/Movy/src/main/kotlin/com/raghav/donation/DonationManager.kt` | Donation dihapus | DonationManager  |
| `source/Multimovies/build.gradle.kts` | src/all/multimovies/build.gradle.kts (metadata baru) |  |
| `source/Multimovies/src/main/AndroidManifest.xml` | src/all/multimovies/src/main/AndroidManifest.xml |  |
| `source/Multimovies/src/main/kotlin/com/laddu100/FirebaseDomainHelper.kt` | `lib/multimovies/src/main/kotlin/com/moviro/lib/multimovies/FirebaseDomainHelper.kt`, `lib/remotedomains/src/main/kotlin/com/moviro/lib/remotedomains/FirebaseDomainHelper.kt`, `lib/justplay/src/main/kotlin/com/moviro/lib/justplay/FirebaseDomainHelper.kt`, `lib/twodhive/src/main/kotlin/com/moviro/lib/twodhive/FirebaseDomainHelper.kt` | FirebaseDomainHelper  |
| `source/Multimovies/src/main/kotlin/com/laddu100/JsPacker.kt` | `lib/multimovies/src/main/kotlin/com/moviro/lib/multimovies/JsPacker.kt`, `lib/raghavanime/src/main/kotlin/com/moviro/lib/raghavanime/JsPacker.kt` | JsPacker  |
| `source/Multimovies/src/main/kotlin/com/laddu100/MMCFBypass.kt` | `lib/multimovies/src/main/kotlin/com/moviro/lib/multimovies/MMCFBypass.kt` | MMCFStore ; CursorPosHolder ; MMCFDialog( |
| `source/Multimovies/src/main/kotlin/com/laddu100/MMCrypto.kt` | `lib/multimovies/src/main/kotlin/com/moviro/lib/multimovies/MMCrypto.kt` | MMCrypto  |
| `source/Multimovies/src/main/kotlin/com/laddu100/MMFilemoon.kt` | `lib/multimovies/src/main/kotlin/com/moviro/lib/multimovies/MMFilemoon.kt` | MMFilemoon  |
| `source/Multimovies/src/main/kotlin/com/laddu100/MMIqsmart.kt` | `lib/multimovies/src/main/kotlin/com/moviro/lib/multimovies/MMIqsmart.kt` | MMIqsmart ; MMXvidStyle  |
| `source/Multimovies/src/main/kotlin/com/laddu100/MMModiplay.kt` | `lib/multimovies/src/main/kotlin/com/moviro/lib/multimovies/MMModiplay.kt` | MMCineverse ; MMFilemoonBridge  |
| `source/Multimovies/src/main/kotlin/com/laddu100/MMNet.kt` | `lib/multimovies/src/main/kotlin/com/moviro/lib/multimovies/MMNet.kt` | MMSite ; MMNet  |
| `source/Multimovies/src/main/kotlin/com/laddu100/MMSettingsFragment.kt` | `src/all/multimovies/src/main/kotlin/com/moviro/MMSettingsFragment.kt` | MMSettingsFragment(private val plugin: Plugin) : BottomSheetDialogFragment()  |
| `source/Multimovies/src/main/kotlin/com/laddu100/MMSources.kt` | `lib/multimovies/src/main/kotlin/com/moviro/lib/multimovies/MMSources.kt` | MMVidout ; MMVidsync ; MMVidrift ; MMBingr ; MMFilmu ; MMVidbolt  |
| `source/Multimovies/src/main/kotlin/com/laddu100/Multimovies.kt` | `src/all/multimovies/src/main/kotlin/com/moviro/Multimovies.kt` | Multimovies : Plugin()  |
| `source/Multimovies/src/main/kotlin/com/laddu100/MultimoviesProvider.kt` | `src/all/multimovies/src/main/kotlin/com/moviro/MultimoviesProvider.kt` | MultimoviesProvider : MainAPI()  |
| `source/Multimovies/src/main/kotlin/com/raghav/donation/DonationDialogFragment.kt` | Donation dihapus | DonationDialogFragment : DialogFragment()  |
| `source/Multimovies/src/main/kotlin/com/raghav/donation/DonationManager.kt` | Donation dihapus | DonationManager  |
| `source/Nepu/build.gradle.kts` | src/en/nepu/build.gradle.kts (metadata baru) |  |
| `source/Nepu/src/main/AndroidManifest.xml` | src/en/nepu/src/main/AndroidManifest.xml |  |
| `source/Nepu/src/main/kotlin/com/csksy/nepu/FirebaseDomainHelper.kt` | `lib/multimovies/src/main/kotlin/com/moviro/lib/multimovies/FirebaseDomainHelper.kt`, `lib/remotedomains/src/main/kotlin/com/moviro/lib/remotedomains/FirebaseDomainHelper.kt`, `lib/justplay/src/main/kotlin/com/moviro/lib/justplay/FirebaseDomainHelper.kt`, `lib/twodhive/src/main/kotlin/com/moviro/lib/twodhive/FirebaseDomainHelper.kt` | FirebaseDomainHelper  |
| `source/Nepu/src/main/kotlin/com/csksy/nepu/NepuCF.kt` | `lib/nepu/src/main/kotlin/com/moviro/lib/nepu/NepuCF.kt` | NepuSession ; AnubisPage(; AnubisChallenge(; AnubisRules(; PowResult(val hashHex: String, val nonce: Long); CursorPos ; NepuSolverDialog( |
| `source/Nepu/src/main/kotlin/com/csksy/nepu/NepuPlugin.kt` | `src/en/nepu/src/main/kotlin/com/moviro/NepuPlugin.kt` | NepuPlugin : Plugin()  |
| `source/Nepu/src/main/kotlin/com/csksy/nepu/NepuProvider.kt` | `src/en/nepu/src/main/kotlin/com/moviro/NepuProvider.kt` | SearchPayload(; SearchItem(; SubtitlePayload(; SubtitleItem(; Nepu : MainAPI()  |
| `source/Nepu/src/main/kotlin/com/csksy/nepu/NepuSettings.kt` | `src/en/nepu/src/main/kotlin/com/moviro/NepuSettings.kt` | NepuSettingsFragment(private val plugin: Plugin) : BottomSheetDialogFragment()  |
| `source/Nepu/src/main/kotlin/com/raghav/donation/DonationDialogFragment.kt` | Donation dihapus | DonationDialogFragment : DialogFragment()  |
| `source/Nepu/src/main/kotlin/com/raghav/donation/DonationManager.kt` | Donation dihapus | DonationManager  |
| `source/NetNaija/build.gradle.kts` | src/all/net-naija/build.gradle.kts (metadata baru) |  |
| `source/NetNaija/src/main/AndroidManifest.xml` | src/all/net-naija/src/main/AndroidManifest.xml |  |
| `source/NetNaija/src/main/kotlin/com/netnaija/FirebaseDomainHelper.kt` | `lib/multimovies/src/main/kotlin/com/moviro/lib/multimovies/FirebaseDomainHelper.kt`, `lib/remotedomains/src/main/kotlin/com/moviro/lib/remotedomains/FirebaseDomainHelper.kt`, `lib/justplay/src/main/kotlin/com/moviro/lib/justplay/FirebaseDomainHelper.kt`, `lib/twodhive/src/main/kotlin/com/moviro/lib/twodhive/FirebaseDomainHelper.kt` | FirebaseDomainHelper  |
| `source/NetNaija/src/main/kotlin/com/netnaija/NetNaija.kt` | `src/all/net-naija/src/main/kotlin/com/moviro/NetNaija.kt` | NetNaija : MainAPI() ; NetNaijaDub(; NetNaijaEpisodeData(; NetNaijaCover(; NetNaijaSubject(; NetNaijaTrailer(; NetNaijaTrailerVideo(; NetNaijaStaff(; NetNaijaPager(; NetNaijaTrendingData(; NetNaijaTrendingResponse(; NetNaijaHomeSection(; NetNaijaHomeData(; NetNaijaHomeResponse(; NetNaijaListData(; NetNaijaListResponse(; NetNaijaRankingData(; NetNaijaRankingResponse(; NetNaijaResolution(; NetNaijaSeason(; NetNaijaResource(; NetNaijaDetailData(; NetNaijaDetailResponse(; NetNaijaStream(; NetNaijaPlayData(; NetNaijaPlayResponse(; NetNaijaCaption(; NetNaijaCaptionData(; NetNaijaCaptionResponse( |
| `source/NetNaija/src/main/kotlin/com/netnaija/NetNaijaPlugin.kt` | `src/all/net-naija/src/main/kotlin/com/moviro/NetNaijaPlugin.kt` | NetNaijaPlugin : Plugin()  |
| `source/NetNaija/src/main/kotlin/com/netnaija/NetNaijaSources.kt` | `lib/netnaija/src/main/kotlin/com/moviro/lib/netnaija/NetNaijaSources.kt` | NetNaijaSources  |
| `source/NetNaija/src/main/kotlin/com/netnaija/donation/DonationDialogFragment.kt` | Donation dihapus | DonationDialogFragment : DialogFragment()  |
| `source/NetNaija/src/main/kotlin/com/netnaija/donation/DonationManager.kt` | Donation dihapus | DonationManager  |
| `source/NetNaija/src/main/kotlin/com/netnaija/settings/SourceSettingsFragment.kt` | `src/all/net-naija/src/main/kotlin/com/moviro/SourceSettingsFragment.kt` | SourceSettingsFragment : DialogFragment()  |
| `source/NetNaija-box/build.gradle.kts` | src/all/net-naija-box/build.gradle.kts (metadata baru) |  |
| `source/NetNaija-box/src/main/AndroidManifest.xml` | src/all/net-naija-box/src/main/AndroidManifest.xml |  |
| `source/NetNaija-box/src/main/kotlin/com/netnaija/app/FirebaseDomainHelper.kt` | `lib/multimovies/src/main/kotlin/com/moviro/lib/multimovies/FirebaseDomainHelper.kt`, `lib/remotedomains/src/main/kotlin/com/moviro/lib/remotedomains/FirebaseDomainHelper.kt`, `lib/justplay/src/main/kotlin/com/moviro/lib/justplay/FirebaseDomainHelper.kt`, `lib/twodhive/src/main/kotlin/com/moviro/lib/twodhive/FirebaseDomainHelper.kt` | FirebaseDomainHelper  |
| `source/NetNaija-box/src/main/kotlin/com/netnaija/app/NetNaijaApp.kt` | `src/all/net-naija-box/src/main/kotlin/com/moviro/NetNaijaApp.kt` | NetNaijaApp(private val sharedPref: SharedPreferences?) : MainAPI()  |
| `source/NetNaija-box/src/main/kotlin/com/netnaija/app/NetNaijaAppHelpers.kt` | `lib/netnaijabox/src/main/kotlin/com/moviro/lib/netnaijabox/NetNaijaAppHelpers.kt` | SportPlaySource(; SportClip(; SportVideoData(; SportMatchData( |
| `source/NetNaija-box/src/main/kotlin/com/netnaija/app/NetNaijaAppPlugin.kt` | `src/all/net-naija-box/src/main/kotlin/com/moviro/NetNaijaAppPlugin.kt` | NetNaijaAppPlugin : Plugin()  |
| `source/NetNaija-box/src/main/kotlin/com/netnaija/app/NetNaijaAppSources.kt` | `lib/netnaijabox/src/main/kotlin/com/moviro/lib/netnaijabox/NetNaijaAppSources.kt` | NetNaijaAppSources  |
| `source/NetNaija-box/src/main/kotlin/com/netnaija/app/donation/DonationDialogFragment.kt` | Donation dihapus | DonationDialogFragment : DialogFragment()  |
| `source/NetNaija-box/src/main/kotlin/com/netnaija/app/donation/DonationManager.kt` | Donation dihapus | DonationManager  |
| `source/NetNaija-box/src/main/kotlin/com/netnaija/app/settings/NetNaijaAppSectionsFragment.kt` | `src/all/net-naija-box/src/main/kotlin/com/moviro/NetNaijaAppSectionsFragment.kt` | NetNaijaAppSectionsFragment(private val sharedPref: SharedPreferences) : DialogFragment()  |
| `source/NetNaija-box/src/main/kotlin/com/netnaija/app/settings/NetNaijaAppSettingsFragment.kt` | `src/all/net-naija-box/src/main/kotlin/com/moviro/NetNaijaAppSettingsFragment.kt` | NetNaijaAppSettingsFragment( |
| `source/NetNaija-box/src/main/kotlin/com/netnaija/app/settings/NetNaijaAppSourcesFragment.kt` | `lib/netnaijabox/src/main/kotlin/com/moviro/lib/netnaijabox/NetNaijaAppSourcesFragment.kt` | NetNaijaAppSourcesFragment : DialogFragment()  |
| `source/NetNaija-box/src/main/res/drawable/dialog_background.xml` | src/all/net-naija-box/src/main/res/drawable/dialog_background.xml |  |
| `source/NetNaija-box/src/main/res/drawable/ic_chevron.xml` | src/all/net-naija-box/src/main/res/drawable/ic_chevron.xml |  |
| `source/NetNaija-box/src/main/res/drawable/save_button_background.xml` | src/all/net-naija-box/src/main/res/drawable/save_button_background.xml |  |
| `source/NetNaija-box/src/main/res/drawable/save_icon.xml` | src/all/net-naija-box/src/main/res/drawable/save_icon.xml |  |
| `source/NetNaija-box/src/main/res/drawable/settings_item_background.xml` | src/all/net-naija-box/src/main/res/drawable/settings_item_background.xml |  |
| `source/NetNaija-box/src/main/res/layout/fragment_netnaija_app_settings.xml` | src/all/net-naija-box/src/main/res/layout/fragment_netnaija_app_settings.xml |  |
| `source/NineAnime/build.gradle.kts` | src/en/nine-anime/build.gradle.kts (metadata baru) |  |
| `source/NineAnime/src/main/kotlin/com/laddu100/FirebaseDomainHelper.kt` | `src/en/nine-anime/src/main/kotlin/com/moviro/FirebaseDomainHelper.kt`, `lib/multimovies/src/main/kotlin/com/moviro/lib/multimovies/FirebaseDomainHelper.kt`, `lib/remotedomains/src/main/kotlin/com/moviro/lib/remotedomains/FirebaseDomainHelper.kt`, `lib/justplay/src/main/kotlin/com/moviro/lib/justplay/FirebaseDomainHelper.kt` | FirebaseDomainHelper  |
| `source/NineAnime/src/main/kotlin/com/laddu100/NineAnime.kt` | `src/en/nine-anime/src/main/kotlin/com/moviro/NineAnime.kt` | NineAnime : MainAPI()  |
| `source/NineAnime/src/main/kotlin/com/laddu100/NineAnimeExtractors.kt` | `lib/nineanime/src/main/kotlin/com/moviro/lib/nineanime/NineAnimeExtractors.kt` | MegaPlayCipher ; MegaPlayBaseExtractor(; NineAnimeMegaPlay : MegaPlayBaseExtractor("MegaPlay", "https://megaplay.buzz"); NineAnimeVidmoly : ExtractorApi() ; NineAnimeMoon : ExtractorApi()  |
| `source/NineAnime/src/main/kotlin/com/laddu100/NineAnimePlugin.kt` | `src/en/nine-anime/src/main/kotlin/com/moviro/NineAnimePlugin.kt` | NineAnimePlugin : BasePlugin()  |
| `source/NineAnime/src/main/kotlin/com/raghav/donation/DonationDialogFragment.kt` | Donation dihapus | DonationDialogFragment : DialogFragment()  |
| `source/NineAnime/src/main/kotlin/com/raghav/donation/DonationManager.kt` | Donation dihapus | DonationManager  |
| `source/Play4u/build.gradle.kts` | src/all/play4u/build.gradle.kts (metadata baru) |  |
| `source/Play4u/src/main/AndroidManifest.xml` | src/all/play4u/src/main/AndroidManifest.xml |  |
| `source/Play4u/src/main/kotlin/com/play4u/FirebaseDomainHelper.kt` | `lib/multimovies/src/main/kotlin/com/moviro/lib/multimovies/FirebaseDomainHelper.kt`, `lib/remotedomains/src/main/kotlin/com/moviro/lib/remotedomains/FirebaseDomainHelper.kt`, `lib/justplay/src/main/kotlin/com/moviro/lib/justplay/FirebaseDomainHelper.kt`, `lib/twodhive/src/main/kotlin/com/moviro/lib/twodhive/FirebaseDomainHelper.kt` | FirebaseDomainHelper  |
| `source/Play4u/src/main/kotlin/com/play4u/Play4uApi.kt` | `lib/play4u/src/main/kotlin/com/moviro/lib/play4u/Play4uApi.kt` | Play4uApi  |
| `source/Play4u/src/main/kotlin/com/play4u/Play4uModels.kt` | `lib/play4u/src/main/kotlin/com/moviro/lib/play4u/Play4uModels.kt` | SearchPage(; SearchItem(; PlayPayload(; PlayItem(; Person(; PlayStream(; AudioLang(; StreamQuality(; SeriesPayload(; SeasonInfo(; EpisodeInfo(; EpisodeRef( |
| `source/Play4u/src/main/kotlin/com/play4u/Play4uPlugin.kt` | `src/all/play4u/src/main/kotlin/com/moviro/Play4uPlugin.kt` | Play4uPlugin : Plugin()  |
| `source/Play4u/src/main/kotlin/com/play4u/Play4uProvider.kt` | `src/all/play4u/src/main/kotlin/com/moviro/Play4uProvider.kt` | Play4uProvider : MainAPI()  |
| `source/Play4u/src/main/kotlin/com/raghav/donation/DonationDialogFragment.kt` | Donation dihapus | DonationDialogFragment : DialogFragment()  |
| `source/Play4u/src/main/kotlin/com/raghav/donation/DonationManager.kt` | Donation dihapus | DonationManager  |
| `source/RaghavAnime/build.gradle.kts` | src/en/raghav-anime/build.gradle.kts (metadata baru) |  |
| `source/RaghavAnime/src/main/kotlin/com/laddu100/raghavanime/AniDbUtils.kt` | `lib/raghavanime/src/main/kotlin/com/moviro/lib/raghavanime/AniDbUtils.kt` | ImageData(; MetaEpisode(; MetaMappings(; MetaAnimeData( |
| `source/RaghavAnime/src/main/kotlin/com/laddu100/raghavanime/AniSugeProvider.kt` | `src/en/raghav-anime/src/main/kotlin/com/moviro/AniSugeProvider.kt` | AniSugeProvider : MainAPI()  |
| `source/RaghavAnime/src/main/kotlin/com/laddu100/raghavanime/AniSugeResolver.kt` | `lib/anisuge/src/main/kotlin/com/moviro/lib/anisuge/AniSugeResolver.kt` | AniSugeMapper ; PaheDownloadResolver ; KwikExtractor : ExtractorApi()  |
| `source/RaghavAnime/src/main/kotlin/com/laddu100/raghavanime/AniWaves.kt` | `src/en/raghav-anime/src/main/kotlin/com/moviro/AniWaves.kt` | AniWaves : MainAPI()  |
| `source/RaghavAnime/src/main/kotlin/com/laddu100/raghavanime/AniWavesExtractor.kt` | Digabung ke library bersama / adapter; lihat MIGRATION.md dan lib/MIGRATION.md | AniWavesWebView(private val sourceName: String, private val baseUrl: String) : ExtractorApi() ; AniWavesEchoVideo : ExtractorApi() ; AniWavesFilemoon : ExtractorApi() ; AniWavesMyVidPlay : ExtractorApi()  |
| `source/RaghavAnime/src/main/kotlin/com/laddu100/raghavanime/AnidapCloudflare.kt` | `lib/anidap/src/main/kotlin/com/moviro/lib/anidap/AnidapCloudflare.kt`, `lib/raghavanime/src/main/kotlin/com/moviro/lib/raghavanime/AnidapCloudflare.kt` | AnidapCFStore ; AnidapCFDialog( |
| `source/RaghavAnime/src/main/kotlin/com/laddu100/raghavanime/AnidapUrl.kt` | `lib/anidap/src/main/kotlin/com/moviro/lib/anidap/AnidapUrl.kt`, `lib/raghavanime/src/main/kotlin/com/moviro/lib/raghavanime/AnidapUrl.kt` | AnidapUrl  |
| `source/RaghavAnime/src/main/kotlin/com/laddu100/raghavanime/AnikotoProvider.kt` | `src/en/raghav-anime/src/main/kotlin/com/moviro/AnikotoProvider.kt` | RaghavAnikoto : MainAPI()  |
| `source/RaghavAnime/src/main/kotlin/com/laddu100/raghavanime/CustomPosters.kt` | `src/en/raghav-anime/src/main/kotlin/com/moviro/CustomPosters.kt` | CustomPosters  |
| `source/RaghavAnime/src/main/kotlin/com/laddu100/raghavanime/FirebaseDomainHelper.kt` | `lib/multimovies/src/main/kotlin/com/moviro/lib/multimovies/FirebaseDomainHelper.kt`, `lib/remotedomains/src/main/kotlin/com/moviro/lib/remotedomains/FirebaseDomainHelper.kt`, `lib/justplay/src/main/kotlin/com/moviro/lib/justplay/FirebaseDomainHelper.kt`, `lib/twodhive/src/main/kotlin/com/moviro/lib/twodhive/FirebaseDomainHelper.kt` | FirebaseDomainHelper  |
| `source/RaghavAnime/src/main/kotlin/com/laddu100/raghavanime/FlixDownload.kt` | `lib/flixcloud/src/main/kotlin/com/moviro/lib/flixcloud/FlixDownload.kt` | FlixDownload  |
| `source/RaghavAnime/src/main/kotlin/com/laddu100/raghavanime/GoTakuApi.kt` | `lib/gotaku/src/main/kotlin/com/moviro/lib/gotaku/GoTakuApi.kt` | GoTakuApi  |
| `source/RaghavAnime/src/main/kotlin/com/laddu100/raghavanime/GoTakuCrypto.kt` | `lib/gotaku/src/main/kotlin/com/moviro/lib/gotaku/GoTakuCrypto.kt` | GoTakuCrypto  |
| `source/RaghavAnime/src/main/kotlin/com/laddu100/raghavanime/GoTakuProxy.kt` | `lib/gotaku/src/main/kotlin/com/moviro/lib/gotaku/GoTakuProxy.kt` | GoTakuProxy  |
| `source/RaghavAnime/src/main/kotlin/com/laddu100/raghavanime/JsPacker.kt` | `lib/multimovies/src/main/kotlin/com/moviro/lib/multimovies/JsPacker.kt`, `lib/raghavanime/src/main/kotlin/com/moviro/lib/raghavanime/JsPacker.kt` | JsPacker  |
| `source/RaghavAnime/src/main/kotlin/com/laddu100/raghavanime/MegaPlayHelper.kt` | Digabung ke library bersama / adapter; lihat MIGRATION.md dan lib/MIGRATION.md | MegaPlayCipher ; MegaPlayHelper  |
| `source/RaghavAnime/src/main/kotlin/com/laddu100/raghavanime/Miruro.kt` | `src/en/raghav-anime/src/main/kotlin/com/moviro/Miruro.kt` | Miruro : MainAPI()  |
| `source/RaghavAnime/src/main/kotlin/com/laddu100/raghavanime/MiruroExtractor.kt` | `lib/raghavanime/src/main/kotlin/com/moviro/lib/raghavanime/MiruroExtractor.kt` | MiruroVidWish(sourceName: String = "VidWish") : MiruroMegaPlay(sourceName) ; MiruroMegaPlay(private val sourceName: String = "MegaPlay") : ExtractorApi() ; MiruroWebView(private val sourceName: String, private val baseUrl: String) : ExtractorApi()  |
| `source/RaghavAnime/src/main/kotlin/com/laddu100/raghavanime/MiruroUtils.kt` | `lib/raghavanime/src/main/kotlin/com/moviro/lib/raghavanime/MiruroUtils.kt` | MiruroCloudflare ; AniListResponse(@JsonProperty("data") val data: AniListData? = null); AniListData(; AniListPage(@JsonProperty("media") val media: List<AniListMedia>? = null); AniListMedia(; AniListNextAiring(; AniListTitle(; AniListCoverImage(; AniListStudios(@JsonProperty("nodes") val nodes: List<AniListStudio>? = null); AniListStudio(; AniListRecommendations(@JsonProperty("nodes") val nodes: List<AniListRecNode>? = null); AniListRecNode(@JsonProperty("mediaRecommendation") val mediaRecommendation: AniListMedia? = null); AniListRelations(@JsonProperty("edges") val edges: List<AniListRelationEdge>? = null); AniListRelationEdge(; MiruroEpisodesResponse(; MiruroProvider(; MiruroEpisodeCategories(; MiruroEpisode(; MiruroMappings(; MiruroSourcesResponse(; MiruroStream(; MiruroResolution(; MiruroSubtitle(; MiruroSkipTime( |
| `source/RaghavAnime/src/main/kotlin/com/laddu100/raghavanime/RaghavAniChan.kt` | `lib/raghavanime/src/main/kotlin/com/moviro/lib/raghavanime/RaghavAniChan.kt` | RaghavAniChan : MainAPI() ; ServersEnvelope(; Server(; Subtitle(; RaghavAniChanVidhawk ; RaghavAniChanKiwi  |
| `source/RaghavAnime/src/main/kotlin/com/laddu100/raghavanime/RaghavAniChanWeb.kt` | `lib/raghavanime/src/main/kotlin/com/moviro/lib/raghavanime/RaghavAniChanWeb.kt` | RaghavAniChanWeb  |
| `source/RaghavAnime/src/main/kotlin/com/laddu100/raghavanime/RaghavAniKage.kt` | `src/en/raghav-anime/src/main/kotlin/com/moviro/RaghavAniKage.kt` | RaghavAniKage : MainAPI()  |
| `source/RaghavAnime/src/main/kotlin/com/laddu100/raghavanime/RaghavAniLight.kt` | `src/en/raghav-anime/src/main/kotlin/com/moviro/RaghavAniLight.kt` | RaghavAniLight : MainAPI() ; RaghavAniLightApi ; AniLightTitles(; AniLightCover(; AniLightMedia(; AniLightTrailer(; AniLightWatch(; AniLightEpisode(; AniLightSources(; AniLightCaption(; AniLightSourceEntry(; AniLightSession(; AniLightEpisodeData( |
| `source/RaghavAnime/src/main/kotlin/com/laddu100/raghavanime/RaghavAniNami.kt` | `src/en/raghav-anime/src/main/kotlin/com/moviro/RaghavAniNami.kt` | RaghavAniNami : MainAPI()  |
| `source/RaghavAnime/src/main/kotlin/com/laddu100/raghavanime/RaghavAniPM.kt` | `lib/raghavanime/src/main/kotlin/com/moviro/lib/raghavanime/RaghavAniPM.kt` | RaghavAniPM : MainAPI()  |
| `source/RaghavAnime/src/main/kotlin/com/laddu100/raghavanime/RaghavAnidap.kt` | `src/en/raghav-anime/src/main/kotlin/com/moviro/RaghavAnidap.kt` | RaghavAnidap : MainAPI()  |
| `source/RaghavAnime/src/main/kotlin/com/laddu100/raghavanime/RaghavAnime.kt` | `src/en/raghav-anime/src/main/kotlin/com/moviro/RaghavAnime.kt` | RaghavAnime : MainAPI() ; KitsuResponse(; KitsuSingleResponse(; KitsuMeta(; KitsuMedia(; KitsuAttributes(; KitsuTitles(; KitsuImage(; KitsuCategory(; KitsuCategoryAttrs( |
| `source/RaghavAnime/src/main/kotlin/com/laddu100/raghavanime/RaghavAnimeFeatures.kt` | `src/en/raghav-anime/src/main/kotlin/com/moviro/RaghavAnimeFeatures.kt` | RaghavAnimeFeatures  |
| `source/RaghavAnime/src/main/kotlin/com/laddu100/raghavanime/RaghavAnimePlugin.kt` | `src/en/raghav-anime/src/main/kotlin/com/moviro/RaghavAnimePlugin.kt` | RaghavAnimePlugin : Plugin()  |
| `source/RaghavAnime/src/main/kotlin/com/laddu100/raghavanime/RaghavAnimeSettings.kt` | `src/en/raghav-anime/src/main/kotlin/com/moviro/RaghavAnimeSettings.kt` | RaghavAnimeSettings  |
| `source/RaghavAnime/src/main/kotlin/com/laddu100/raghavanime/RaghavAnv.kt` | `lib/raghavanime/src/main/kotlin/com/moviro/lib/raghavanime/RaghavAnv.kt` | AnvSession ; RaghavAnv : MainAPI()  |
| `source/RaghavAnime/src/main/kotlin/com/laddu100/raghavanime/RaghavEmbeds.kt` | `lib/raghavanime/src/main/kotlin/com/moviro/lib/raghavanime/RaghavEmbeds.kt` | RaghavEmbeds  |
| `source/RaghavAnime/src/main/kotlin/com/laddu100/raghavanime/RaghavGoTaku.kt` | `src/en/raghav-anime/src/main/kotlin/com/moviro/RaghavGoTaku.kt` | RaghavGoTaku : MainAPI() ; GoTakuEpisodeData( |
| `source/RaghavAnime/src/main/kotlin/com/laddu100/raghavanime/RaghavKyren.kt` | `lib/raghavanime/src/main/kotlin/com/moviro/lib/raghavanime/RaghavKyren.kt` | RaghavKyren : MainAPI()  |
| `source/RaghavAnime/src/main/kotlin/com/laddu100/raghavanime/RaghavPerf.kt` | `lib/raghavanime/src/main/kotlin/com/moviro/lib/raghavanime/RaghavPerf.kt` | RaghavPerf ; RaghavSourceStats  |
| `source/RaghavAnime/src/main/kotlin/com/laddu100/raghavanime/RaghavReAnime.kt` | `lib/raghavanime/src/main/kotlin/com/moviro/lib/raghavanime/RaghavReAnime.kt` | RaghavReAnime : MainAPI()  |
| `source/RaghavAnime/src/main/kotlin/com/laddu100/raghavanime/RaghavSenshi.kt` | `src/en/raghav-anime/src/main/kotlin/com/moviro/RaghavSenshi.kt` | RaghavSenshi : MainAPI()  |
| `source/RaghavAnime/src/main/kotlin/com/laddu100/raghavanime/RaghavSenshiCloudflare.kt` | `lib/raghavanime/src/main/kotlin/com/moviro/lib/raghavanime/RaghavSenshiCloudflare.kt` | SenshiCookieStore ; SenshiCFDialog( |
| `source/RaghavAnime/src/main/kotlin/com/laddu100/raghavanime/RaghavSenshiCrypt.kt` | `lib/raghavanime/src/main/kotlin/com/moviro/lib/raghavanime/RaghavSenshiCrypt.kt` | RaghavSenshiCrypt  |
| `source/RaghavAnime/src/main/kotlin/com/laddu100/raghavanime/RaghavSenshiProxy.kt` | `lib/raghavanime/src/main/kotlin/com/moviro/lib/raghavanime/RaghavSenshiProxy.kt` | RaghavSenshiProxy  |
| `source/RaghavAnime/src/main/kotlin/com/laddu100/raghavanime/RaghavSenshiVhost.kt` | `lib/raghavanime/src/main/kotlin/com/moviro/lib/raghavanime/RaghavSenshiVhost.kt` | RaghavSenshiVhost  |
| `source/RaghavAnime/src/main/kotlin/com/laddu100/raghavanime/RaghavXanime.kt` | `src/en/raghav-anime/src/main/kotlin/com/moviro/RaghavXanime.kt` | RaghavXanime : MainAPI() ; RaghavXanimeApi  |
| `source/RaghavAnime/src/main/kotlin/com/laddu100/raghavanime/SourceCache.kt` | `src/en/raghav-anime/src/main/kotlin/com/moviro/SourceCache.kt` | SourceCache  |
| `source/RaghavAnime/src/main/kotlin/com/laddu100/raghavanime/TmdbArtwork.kt` | `src/en/raghav-anime/src/main/kotlin/com/moviro/TmdbArtwork.kt` | TmdbArtwork  |
| `source/RaghavAnime/src/main/kotlin/com/laddu100/raghavanime/TwoDHiveProvider.kt` | `src/en/raghav-anime/src/main/kotlin/com/moviro/TwoDHiveProvider.kt` | RaghavTwoDHive : MainAPI()  |
| `source/RaghavAnime/src/main/kotlin/com/laddu100/raghavanime/VidTubeExtractor.kt` | `lib/raghavanime/src/main/kotlin/com/moviro/lib/raghavanime/VidTubeExtractor.kt` | VidTubeExtractor(private val sourceName: String = "VidTube") : ExtractorApi()  |
| `source/RaghavAnime/src/main/kotlin/com/raghav/donation/DonationDialogFragment.kt` | Donation dihapus | DonationDialogFragment : DialogFragment()  |
| `source/RaghavAnime/src/main/kotlin/com/raghav/donation/DonationManager.kt` | Donation dihapus | DonationManager  |
| `source/RaghavAnimeKitsu/build.gradle.kts` | src/en/raghav-anime/build.gradle.kts (metadata baru) |  |
| `source/RaghavAnimeKitsu/src/main/kotlin/com/laddu100/raghavanime/AniDbUtils.kt` | `lib/raghavanime/src/main/kotlin/com/moviro/lib/raghavanime/AniDbUtils.kt` | ImageData(; MetaEpisode(; MetaMappings(; MetaAnimeData( |
| `source/RaghavAnimeKitsu/src/main/kotlin/com/laddu100/raghavanime/AniSugeProvider.kt` | `src/en/raghav-anime/src/main/kotlin/com/moviro/AniSugeProvider.kt` | AniSugeProvider : MainAPI()  |
| `source/RaghavAnimeKitsu/src/main/kotlin/com/laddu100/raghavanime/AniSugeResolver.kt` | `lib/anisuge/src/main/kotlin/com/moviro/lib/anisuge/AniSugeResolver.kt` | AniSugeMapper ; PaheDownloadResolver ; KwikExtractor : ExtractorApi()  |
| `source/RaghavAnimeKitsu/src/main/kotlin/com/laddu100/raghavanime/AniWaves.kt` | `src/en/raghav-anime/src/main/kotlin/com/moviro/AniWaves.kt` | AniWaves : MainAPI()  |
| `source/RaghavAnimeKitsu/src/main/kotlin/com/laddu100/raghavanime/AniWavesExtractor.kt` | Digabung ke library bersama / adapter; lihat MIGRATION.md dan lib/MIGRATION.md | AniWavesWebView(private val sourceName: String, private val baseUrl: String) : ExtractorApi() ; AniWavesEchoVideo : ExtractorApi() ; AniWavesFilemoon : ExtractorApi() ; AniWavesMyVidPlay : ExtractorApi()  |
| `source/RaghavAnimeKitsu/src/main/kotlin/com/laddu100/raghavanime/AnidapCloudflare.kt` | `lib/anidap/src/main/kotlin/com/moviro/lib/anidap/AnidapCloudflare.kt`, `lib/raghavanime/src/main/kotlin/com/moviro/lib/raghavanime/AnidapCloudflare.kt` | AnidapCFStore ; AnidapCFDialog( |
| `source/RaghavAnimeKitsu/src/main/kotlin/com/laddu100/raghavanime/AnidapUrl.kt` | `lib/anidap/src/main/kotlin/com/moviro/lib/anidap/AnidapUrl.kt`, `lib/raghavanime/src/main/kotlin/com/moviro/lib/raghavanime/AnidapUrl.kt` | AnidapUrl  |
| `source/RaghavAnimeKitsu/src/main/kotlin/com/laddu100/raghavanime/AnikotoProvider.kt` | `src/en/raghav-anime/src/main/kotlin/com/moviro/AnikotoProvider.kt` | RaghavAnikoto : MainAPI()  |
| `source/RaghavAnimeKitsu/src/main/kotlin/com/laddu100/raghavanime/CustomPosters.kt` | `src/en/raghav-anime/src/main/kotlin/com/moviro/CustomPosters.kt` | CustomPosters  |
| `source/RaghavAnimeKitsu/src/main/kotlin/com/laddu100/raghavanime/FirebaseDomainHelper.kt` | `lib/multimovies/src/main/kotlin/com/moviro/lib/multimovies/FirebaseDomainHelper.kt`, `lib/remotedomains/src/main/kotlin/com/moviro/lib/remotedomains/FirebaseDomainHelper.kt`, `lib/justplay/src/main/kotlin/com/moviro/lib/justplay/FirebaseDomainHelper.kt`, `lib/twodhive/src/main/kotlin/com/moviro/lib/twodhive/FirebaseDomainHelper.kt` | FirebaseDomainHelper  |
| `source/RaghavAnimeKitsu/src/main/kotlin/com/laddu100/raghavanime/FlixDownload.kt` | `lib/flixcloud/src/main/kotlin/com/moviro/lib/flixcloud/FlixDownload.kt` | FlixDownload  |
| `source/RaghavAnimeKitsu/src/main/kotlin/com/laddu100/raghavanime/GoTakuApi.kt` | `lib/gotaku/src/main/kotlin/com/moviro/lib/gotaku/GoTakuApi.kt` | GoTakuApi  |
| `source/RaghavAnimeKitsu/src/main/kotlin/com/laddu100/raghavanime/GoTakuCrypto.kt` | `lib/gotaku/src/main/kotlin/com/moviro/lib/gotaku/GoTakuCrypto.kt` | GoTakuCrypto  |
| `source/RaghavAnimeKitsu/src/main/kotlin/com/laddu100/raghavanime/GoTakuProxy.kt` | `lib/gotaku/src/main/kotlin/com/moviro/lib/gotaku/GoTakuProxy.kt` | GoTakuProxy  |
| `source/RaghavAnimeKitsu/src/main/kotlin/com/laddu100/raghavanime/JsPacker.kt` | `lib/multimovies/src/main/kotlin/com/moviro/lib/multimovies/JsPacker.kt`, `lib/raghavanime/src/main/kotlin/com/moviro/lib/raghavanime/JsPacker.kt` | JsPacker  |
| `source/RaghavAnimeKitsu/src/main/kotlin/com/laddu100/raghavanime/MegaPlayHelper.kt` | Digabung ke library bersama / adapter; lihat MIGRATION.md dan lib/MIGRATION.md | MegaPlayCipher ; MegaPlayHelper  |
| `source/RaghavAnimeKitsu/src/main/kotlin/com/laddu100/raghavanime/Miruro.kt` | `src/en/raghav-anime/src/main/kotlin/com/moviro/Miruro.kt` | Miruro : MainAPI()  |
| `source/RaghavAnimeKitsu/src/main/kotlin/com/laddu100/raghavanime/MiruroExtractor.kt` | `lib/raghavanime/src/main/kotlin/com/moviro/lib/raghavanime/MiruroExtractor.kt` | MiruroVidWish(sourceName: String = "VidWish") : MiruroMegaPlay(sourceName) ; MiruroMegaPlay(private val sourceName: String = "MegaPlay") : ExtractorApi() ; MiruroWebView(private val sourceName: String, private val baseUrl: String) : ExtractorApi()  |
| `source/RaghavAnimeKitsu/src/main/kotlin/com/laddu100/raghavanime/MiruroUtils.kt` | `lib/raghavanime/src/main/kotlin/com/moviro/lib/raghavanime/MiruroUtils.kt` | MiruroCloudflare ; AniListResponse(@JsonProperty("data") val data: AniListData? = null); AniListData(; AniListPage(@JsonProperty("media") val media: List<AniListMedia>? = null); AniListMedia(; AniListNextAiring(; AniListTitle(; AniListCoverImage(; AniListStudios(@JsonProperty("nodes") val nodes: List<AniListStudio>? = null); AniListStudio(; AniListRecommendations(@JsonProperty("nodes") val nodes: List<AniListRecNode>? = null); AniListRecNode(@JsonProperty("mediaRecommendation") val mediaRecommendation: AniListMedia? = null); AniListRelations(@JsonProperty("edges") val edges: List<AniListRelationEdge>? = null); AniListRelationEdge(; MiruroEpisodesResponse(; MiruroProvider(; MiruroEpisodeCategories(; MiruroEpisode(; MiruroMappings(; MiruroSourcesResponse(; MiruroStream(; MiruroResolution(; MiruroSubtitle(; MiruroSkipTime( |
| `source/RaghavAnimeKitsu/src/main/kotlin/com/laddu100/raghavanime/RaghavAniChan.kt` | `lib/raghavanime/src/main/kotlin/com/moviro/lib/raghavanime/RaghavAniChan.kt` | RaghavAniChan : MainAPI() ; ServersEnvelope(; Server(; Subtitle(; RaghavAniChanVidhawk ; RaghavAniChanKiwi  |
| `source/RaghavAnimeKitsu/src/main/kotlin/com/laddu100/raghavanime/RaghavAniChanWeb.kt` | `lib/raghavanime/src/main/kotlin/com/moviro/lib/raghavanime/RaghavAniChanWeb.kt` | RaghavAniChanWeb  |
| `source/RaghavAnimeKitsu/src/main/kotlin/com/laddu100/raghavanime/RaghavAniKage.kt` | `src/en/raghav-anime/src/main/kotlin/com/moviro/RaghavAniKage.kt` | RaghavAniKage : MainAPI()  |
| `source/RaghavAnimeKitsu/src/main/kotlin/com/laddu100/raghavanime/RaghavAniLight.kt` | `src/en/raghav-anime/src/main/kotlin/com/moviro/RaghavAniLight.kt` | RaghavAniLight : MainAPI() ; RaghavAniLightApi ; AniLightTitles(; AniLightCover(; AniLightMedia(; AniLightTrailer(; AniLightWatch(; AniLightEpisode(; AniLightSources(; AniLightCaption(; AniLightSourceEntry(; AniLightSession(; AniLightEpisodeData( |
| `source/RaghavAnimeKitsu/src/main/kotlin/com/laddu100/raghavanime/RaghavAniNami.kt` | `src/en/raghav-anime/src/main/kotlin/com/moviro/RaghavAniNami.kt` | RaghavAniNami : MainAPI()  |
| `source/RaghavAnimeKitsu/src/main/kotlin/com/laddu100/raghavanime/RaghavAniPM.kt` | `lib/raghavanime/src/main/kotlin/com/moviro/lib/raghavanime/RaghavAniPM.kt` | RaghavAniPM : MainAPI()  |
| `source/RaghavAnimeKitsu/src/main/kotlin/com/laddu100/raghavanime/RaghavAnidap.kt` | `src/en/raghav-anime/src/main/kotlin/com/moviro/RaghavAnidap.kt` | RaghavAnidap : MainAPI()  |
| `source/RaghavAnimeKitsu/src/main/kotlin/com/laddu100/raghavanime/RaghavAnime.kt` | `src/en/raghav-anime/src/main/kotlin/com/moviro/RaghavAnime.kt` | RaghavAnime : MainAPI() ; KitsuResponse(; KitsuSingleResponse(; KitsuMeta(; KitsuMedia(; KitsuAttributes(; KitsuTitles(; KitsuImage(; KitsuCategory(; KitsuCategoryAttrs( |
| `source/RaghavAnimeKitsu/src/main/kotlin/com/laddu100/raghavanime/RaghavAnimeFeatures.kt` | `src/en/raghav-anime/src/main/kotlin/com/moviro/RaghavAnimeFeatures.kt` | RaghavAnimeFeatures  |
| `source/RaghavAnimeKitsu/src/main/kotlin/com/laddu100/raghavanime/RaghavAnimePlugin.kt` | `src/en/raghav-anime/src/main/kotlin/com/moviro/RaghavAnimePlugin.kt` | RaghavAnimePlugin : Plugin()  |
| `source/RaghavAnimeKitsu/src/main/kotlin/com/laddu100/raghavanime/RaghavAnimeSettings.kt` | `src/en/raghav-anime/src/main/kotlin/com/moviro/RaghavAnimeSettings.kt` | RaghavAnimeSettings  |
| `source/RaghavAnimeKitsu/src/main/kotlin/com/laddu100/raghavanime/RaghavAnv.kt` | `lib/raghavanime/src/main/kotlin/com/moviro/lib/raghavanime/RaghavAnv.kt` | AnvSession ; RaghavAnv : MainAPI()  |
| `source/RaghavAnimeKitsu/src/main/kotlin/com/laddu100/raghavanime/RaghavEmbeds.kt` | `lib/raghavanime/src/main/kotlin/com/moviro/lib/raghavanime/RaghavEmbeds.kt` | RaghavEmbeds  |
| `source/RaghavAnimeKitsu/src/main/kotlin/com/laddu100/raghavanime/RaghavGoTaku.kt` | `src/en/raghav-anime/src/main/kotlin/com/moviro/RaghavGoTaku.kt` | RaghavGoTaku : MainAPI() ; GoTakuEpisodeData( |
| `source/RaghavAnimeKitsu/src/main/kotlin/com/laddu100/raghavanime/RaghavKyren.kt` | `lib/raghavanime/src/main/kotlin/com/moviro/lib/raghavanime/RaghavKyren.kt` | RaghavKyren : MainAPI()  |
| `source/RaghavAnimeKitsu/src/main/kotlin/com/laddu100/raghavanime/RaghavPerf.kt` | `lib/raghavanime/src/main/kotlin/com/moviro/lib/raghavanime/RaghavPerf.kt` | RaghavPerf ; RaghavSourceStats  |
| `source/RaghavAnimeKitsu/src/main/kotlin/com/laddu100/raghavanime/RaghavReAnime.kt` | `lib/raghavanime/src/main/kotlin/com/moviro/lib/raghavanime/RaghavReAnime.kt` | RaghavReAnime : MainAPI()  |
| `source/RaghavAnimeKitsu/src/main/kotlin/com/laddu100/raghavanime/RaghavSenshi.kt` | `src/en/raghav-anime/src/main/kotlin/com/moviro/RaghavSenshi.kt` | RaghavSenshi : MainAPI()  |
| `source/RaghavAnimeKitsu/src/main/kotlin/com/laddu100/raghavanime/RaghavSenshiCloudflare.kt` | `lib/raghavanime/src/main/kotlin/com/moviro/lib/raghavanime/RaghavSenshiCloudflare.kt` | SenshiCookieStore ; SenshiCFDialog( |
| `source/RaghavAnimeKitsu/src/main/kotlin/com/laddu100/raghavanime/RaghavSenshiCrypt.kt` | `lib/raghavanime/src/main/kotlin/com/moviro/lib/raghavanime/RaghavSenshiCrypt.kt` | RaghavSenshiCrypt  |
| `source/RaghavAnimeKitsu/src/main/kotlin/com/laddu100/raghavanime/RaghavSenshiProxy.kt` | `lib/raghavanime/src/main/kotlin/com/moviro/lib/raghavanime/RaghavSenshiProxy.kt` | RaghavSenshiProxy  |
| `source/RaghavAnimeKitsu/src/main/kotlin/com/laddu100/raghavanime/RaghavSenshiVhost.kt` | `lib/raghavanime/src/main/kotlin/com/moviro/lib/raghavanime/RaghavSenshiVhost.kt` | RaghavSenshiVhost  |
| `source/RaghavAnimeKitsu/src/main/kotlin/com/laddu100/raghavanime/RaghavXanime.kt` | `src/en/raghav-anime/src/main/kotlin/com/moviro/RaghavXanime.kt` | RaghavXanime : MainAPI() ; RaghavXanimeApi  |
| `source/RaghavAnimeKitsu/src/main/kotlin/com/laddu100/raghavanime/SourceCache.kt` | `src/en/raghav-anime/src/main/kotlin/com/moviro/SourceCache.kt` | SourceCache  |
| `source/RaghavAnimeKitsu/src/main/kotlin/com/laddu100/raghavanime/TmdbArtwork.kt` | `src/en/raghav-anime/src/main/kotlin/com/moviro/TmdbArtwork.kt` | TmdbArtwork  |
| `source/RaghavAnimeKitsu/src/main/kotlin/com/laddu100/raghavanime/TwoDHiveProvider.kt` | `src/en/raghav-anime/src/main/kotlin/com/moviro/TwoDHiveProvider.kt` | RaghavTwoDHive : MainAPI()  |
| `source/RaghavAnimeKitsu/src/main/kotlin/com/laddu100/raghavanime/VidTubeExtractor.kt` | `lib/raghavanime/src/main/kotlin/com/moviro/lib/raghavanime/VidTubeExtractor.kt` | VidTubeExtractor(private val sourceName: String = "VidTube") : ExtractorApi()  |
| `source/RaghavAnimeKitsu/src/main/kotlin/com/raghav/donation/DonationDialogFragment.kt` | Donation dihapus | DonationDialogFragment : DialogFragment()  |
| `source/RaghavAnimeKitsu/src/main/kotlin/com/raghav/donation/DonationManager.kt` | Donation dihapus | DonationManager  |
| `source/RareAnimesIndia/build.gradle.kts` | src/hi/rare-animes-india/build.gradle.kts (metadata baru) |  |
| `source/RareAnimesIndia/src/main/AndroidManifest.xml` | src/hi/rare-animes-india/src/main/AndroidManifest.xml |  |
| `source/RareAnimesIndia/src/main/kotlin/com/laddu100/rareanimes/FirebaseDomainHelper.kt` | `lib/multimovies/src/main/kotlin/com/moviro/lib/multimovies/FirebaseDomainHelper.kt`, `lib/remotedomains/src/main/kotlin/com/moviro/lib/remotedomains/FirebaseDomainHelper.kt`, `lib/justplay/src/main/kotlin/com/moviro/lib/justplay/FirebaseDomainHelper.kt`, `lib/twodhive/src/main/kotlin/com/moviro/lib/twodhive/FirebaseDomainHelper.kt` | FirebaseDomainHelper  |
| `source/RareAnimesIndia/src/main/kotlin/com/laddu100/rareanimes/JuicyCodes.kt` | `lib/rareanimesindia/src/main/kotlin/com/moviro/lib/rareanimesindia/JuicyCodes.kt` | JuicyCodes  |
| `source/RareAnimesIndia/src/main/kotlin/com/laddu100/rareanimes/RAICFBypass.kt` | `lib/rareanimesindia/src/main/kotlin/com/moviro/lib/rareanimesindia/RAICFBypass.kt` | RAICFStore ; CursorPosHolder ; RAICFDialog( |
| `source/RareAnimesIndia/src/main/kotlin/com/laddu100/rareanimes/RAINet.kt` | `lib/rareanimesindia/src/main/kotlin/com/moviro/lib/rareanimesindia/RAINet.kt` | CodedewChainException(message: String) : Exception(message); CodedewResolver  |
| `source/RareAnimesIndia/src/main/kotlin/com/laddu100/rareanimes/RAIResolverPopup.kt` | `lib/rareanimesindia/src/main/kotlin/com/moviro/lib/rareanimesindia/RAIResolverPopup.kt` | RAIResolvedLink(; CursorPos ; RAIResolverDialog( |
| `source/RareAnimesIndia/src/main/kotlin/com/laddu100/rareanimes/RAISettingsFragment.kt` | `src/hi/rare-animes-india/src/main/kotlin/com/moviro/RAISettingsFragment.kt` | RAISettingsFragment(private val plugin: Plugin) : BottomSheetDialogFragment()  |
| `source/RareAnimesIndia/src/main/kotlin/com/laddu100/rareanimes/RareAnimesPlugin.kt` | `src/hi/rare-animes-india/src/main/kotlin/com/moviro/RareAnimesPlugin.kt` | RareAnimesPlugin : Plugin()  |
| `source/RareAnimesIndia/src/main/kotlin/com/laddu100/rareanimes/RareAnimesProvider.kt` | `src/hi/rare-animes-india/src/main/kotlin/com/moviro/RareAnimesProvider.kt` | RAIVariant(; RAIEpisodeData(; JuicyDataInner(; JuicyRoutes(; JuicyDataWrapper(; ArgonQuality(; ArgonLinks(; StreamBetaLink(; GoFileAccountData(; GoFileAccount(; GoFileChild(; GoFileContentData(; GoFileContent(; RareAnimesProvider : MainAPI()  |
| `source/RareAnimesIndia/src/main/kotlin/com/raghav/donation/DonationDialogFragment.kt` | Donation dihapus | DonationDialogFragment : DialogFragment()  |
| `source/RareAnimesIndia/src/main/kotlin/com/raghav/donation/DonationManager.kt` | Donation dihapus | DonationManager  |
| `source/RareAnimesIndia/src/main/res/values/strings.xml` | src/hi/rare-animes-india/src/main/res/values/strings.xml |  |
| `source/ReAnime/build.gradle.kts` | src/en/re-anime/build.gradle.kts (metadata baru) |  |
| `source/ReAnime/src/main/kotlin/com/laddu100/reanime/FirebaseDomainHelper.kt` | `lib/multimovies/src/main/kotlin/com/moviro/lib/multimovies/FirebaseDomainHelper.kt`, `lib/remotedomains/src/main/kotlin/com/moviro/lib/remotedomains/FirebaseDomainHelper.kt`, `lib/justplay/src/main/kotlin/com/moviro/lib/justplay/FirebaseDomainHelper.kt`, `lib/twodhive/src/main/kotlin/com/moviro/lib/twodhive/FirebaseDomainHelper.kt` | FirebaseDomainHelper  |
| `source/ReAnime/src/main/kotlin/com/laddu100/reanime/FlixDownload.kt` | `lib/flixcloud/src/main/kotlin/com/moviro/lib/flixcloud/FlixDownload.kt` | FlixDownload  |
| `source/ReAnime/src/main/kotlin/com/laddu100/reanime/ReAnimeApi.kt` | `lib/reanime/src/main/kotlin/com/moviro/lib/reanime/ReAnimeApi.kt` | ReAnimeApi  |
| `source/ReAnime/src/main/kotlin/com/laddu100/reanime/ReAnimeModels.kt` | `lib/reanime/src/main/kotlin/com/moviro/lib/reanime/ReAnimeModels.kt` | SearchEnvelope(; SearchItem(; Title(; CoverImage(; HomeEnvelope(; AnimeDetail(; ExternalSeasons(; Tag(; EpisodesEnvelope(; EpisodeEntry(; FlixResponse(; FlixServer( |
| `source/ReAnime/src/main/kotlin/com/laddu100/reanime/ReAnimePlugin.kt` | `src/en/re-anime/src/main/kotlin/com/moviro/ReAnimePlugin.kt` | ReAnimePlugin : Plugin()  |
| `source/ReAnime/src/main/kotlin/com/laddu100/reanime/ReAnimeProvider.kt` | `src/en/re-anime/src/main/kotlin/com/moviro/ReAnimeProvider.kt` | ReAnimeProvider : MainAPI()  |
| `source/ReAnime/src/main/kotlin/com/raghav/donation/DonationDialogFragment.kt` | Donation dihapus | DonationDialogFragment : DialogFragment()  |
| `source/ReAnime/src/main/kotlin/com/raghav/donation/DonationManager.kt` | Donation dihapus | DonationManager  |
| `source/TheMoviesFlix/build.gradle.kts` | src/en/the-movies-flix/build.gradle.kts (metadata baru) |  |
| `source/TheMoviesFlix/src/main/AndroidManifest.xml` | src/en/the-movies-flix/src/main/AndroidManifest.xml |  |
| `source/TheMoviesFlix/src/main/kotlin/com/laddu100/Extractors.kt` | `lib/themoviesflix/src/main/kotlin/com/moviro/lib/themoviesflix/Extractors.kt` | FastDlExtractor : ExtractorApi() ; VCloudExtractor : ExtractorApi() ; VegaDriveExtractor : ExtractorApi() ; FilePressExtractor : ExtractorApi()  |
| `source/TheMoviesFlix/src/main/kotlin/com/laddu100/FirebaseDomainHelper.kt` | `lib/multimovies/src/main/kotlin/com/moviro/lib/multimovies/FirebaseDomainHelper.kt`, `lib/remotedomains/src/main/kotlin/com/moviro/lib/remotedomains/FirebaseDomainHelper.kt`, `lib/justplay/src/main/kotlin/com/moviro/lib/justplay/FirebaseDomainHelper.kt`, `lib/twodhive/src/main/kotlin/com/moviro/lib/twodhive/FirebaseDomainHelper.kt` | FirebaseDomainHelper  |
| `source/TheMoviesFlix/src/main/kotlin/com/laddu100/TheMoviesFlix.kt` | `src/en/the-movies-flix/src/main/kotlin/com/moviro/TheMoviesFlix.kt` | TheMoviesFlix : MainAPI()  |
| `source/TheMoviesFlix/src/main/kotlin/com/laddu100/TheMoviesFlixPlugin.kt` | `src/en/the-movies-flix/src/main/kotlin/com/moviro/TheMoviesFlixPlugin.kt` | TheMoviesFlixPlugin : Plugin()  |
| `source/TheMoviesFlix/src/main/kotlin/com/laddu100/TmfNet.kt` | `lib/themoviesflix/src/main/kotlin/com/moviro/lib/themoviesflix/TmfNet.kt` | TmfNet  |
| `source/TheMoviesFlix/src/main/kotlin/com/laddu100/TmfSources.kt` | `lib/themoviesflix/src/main/kotlin/com/moviro/lib/themoviesflix/TmfSources.kt` | TmfSources  |
| `source/TheMoviesFlix/src/main/kotlin/com/raghav/donation/DonationDialogFragment.kt` | Donation dihapus | DonationDialogFragment : DialogFragment()  |
| `source/TheMoviesFlix/src/main/kotlin/com/raghav/donation/DonationManager.kt` | Donation dihapus | DonationManager  |
| `source/Toonix/build.gradle.kts` | src/hi/toonix/build.gradle.kts (metadata baru) |  |
| `source/Toonix/src/main/AndroidManifest.xml` | src/hi/toonix/src/main/AndroidManifest.xml |  |
| `source/Toonix/src/main/kotlin/com/raghav/donation/DonationDialogFragment.kt` | Donation dihapus | DonationDialogFragment : DialogFragment()  |
| `source/Toonix/src/main/kotlin/com/raghav/donation/DonationManager.kt` | Donation dihapus | DonationManager  |
| `source/Toonix/src/main/kotlin/com/toonix/FirebaseDomainHelper.kt` | `lib/multimovies/src/main/kotlin/com/moviro/lib/multimovies/FirebaseDomainHelper.kt`, `lib/remotedomains/src/main/kotlin/com/moviro/lib/remotedomains/FirebaseDomainHelper.kt`, `lib/justplay/src/main/kotlin/com/moviro/lib/justplay/FirebaseDomainHelper.kt`, `lib/twodhive/src/main/kotlin/com/moviro/lib/twodhive/FirebaseDomainHelper.kt` | FirebaseDomainHelper  |
| `source/Toonix/src/main/kotlin/com/toonix/ToonixApi.kt` | `lib/toonix/src/main/kotlin/com/moviro/lib/toonix/ToonixApi.kt` | ToonixCard(; ToonixRailEpisode(; ToonixRailSeason(; ToonixStreamVersion(val label: String? = null, val src: String = ""); ToonixServerStream(; ToonixHydraxQuality(val label: String? = null, val src: String = ""); ToonixPlayer(; ToonixAbyssSource(; ToonixAbyssResult(; ToonixHydraxResult(val qualities: List<ToonixHydraxQuality> = emptyList()); ToonixShowInfo(; ToonixMovieInfo(; ToonixVariant(val url: String, val width: Int?, val height: Int?); ToonixMaster(; ToonixException(message: String) : Exception(message); ToonixApi  |
| `source/Toonix/src/main/kotlin/com/toonix/ToonixPlugin.kt` | `src/hi/toonix/src/main/kotlin/com/moviro/ToonixPlugin.kt` | ToonixPlugin : Plugin()  |
| `source/Toonix/src/main/kotlin/com/toonix/ToonixProvider.kt` | `src/hi/toonix/src/main/kotlin/com/moviro/ToonixProvider.kt` | Toonix : MainAPI()  |
| `source/TorrentsV1/build.gradle.kts` | src/all/torrents-v1/build.gradle.kts (metadata baru) |  |
| `source/TorrentsV1/src/main/kotlin/com/raghav/donation/DonationDialogFragment.kt` | Donation dihapus | DonationDialogFragment : DialogFragment()  |
| `source/TorrentsV1/src/main/kotlin/com/raghav/donation/DonationManager.kt` | Donation dihapus | DonationManager  |
| `source/TorrentsV1/src/main/kotlin/com/torrentsv1/TorrentsSettings.kt` | `lib/torrentsv1/src/main/kotlin/com/moviro/lib/torrentsv1/TorrentsSettings.kt` | TorrentsSettings  |
| `source/TorrentsV1/src/main/kotlin/com/torrentsv1/TorrentsV1.kt` | `src/all/torrents-v1/src/main/kotlin/com/moviro/TorrentsV1.kt` | StremioAddon(val name: String, val url: String, val type: String); StremioStreamResponse(val streams: List<StremioStream>? = null); StremioSubtitleResponse(val subtitles: List<StremioSubtitle>? = null); StremioSubtitle(val url: String? = null, val lang: String? = null, val id: String? = null); StremioStream(; StremioBehaviorHints(; StremioProxyHeaders(val request: StremioRequest? = null); StremioRequest(; AniListMedia(; AniListNextAiring(val episode: Int? = null); TmdbItem(; TmdbDetail(; TmdbSeason(val season_number: Int? = null, val name: String? = null, val episode_count: Int? = null); AnimetoshoEpisodeResponse(val data: AnimetoshoEpisodeData? = null); AnimetoshoEpisodeData(val releases: List<AnimetoshoRelease>? = null); AnimetoshoListResponse(val data: List<AnimetoshoRelease>? = null); AnimetoshoRelease(; LinkData(; TorrentsV1 : MainAPI()  |
| `source/TorrentsV1/src/main/kotlin/com/torrentsv1/TorrentsV1Plugin.kt` | `src/all/torrents-v1/src/main/kotlin/com/moviro/TorrentsV1Plugin.kt` | TorrentsV1Plugin : Plugin()  |
| `source/TorrentsV1/src/main/res/values/strings.xml` | src/all/torrents-v1/src/main/res/values/strings.xml |  |
| `source/TwoDHive/build.gradle.kts` | src/en/two-d-hive/build.gradle.kts (metadata baru) |  |
| `source/TwoDHive/src/main/kotlin/com/laddu100/FirebaseDomainHelper.kt` | `lib/multimovies/src/main/kotlin/com/moviro/lib/multimovies/FirebaseDomainHelper.kt`, `lib/remotedomains/src/main/kotlin/com/moviro/lib/remotedomains/FirebaseDomainHelper.kt`, `lib/justplay/src/main/kotlin/com/moviro/lib/justplay/FirebaseDomainHelper.kt`, `lib/twodhive/src/main/kotlin/com/moviro/lib/twodhive/FirebaseDomainHelper.kt` | FirebaseDomainHelper  |
| `source/TwoDHive/src/main/kotlin/com/laddu100/TwoDHivePlugin.kt` | `src/en/two-d-hive/src/main/kotlin/com/moviro/TwoDHivePlugin.kt` | TwoDHivePlugin : BasePlugin()  |
| `source/TwoDHive/src/main/kotlin/com/laddu100/TwoDHiveProvider.kt` | `src/en/two-d-hive/src/main/kotlin/com/moviro/TwoDHiveProvider.kt` | MegaPlayCipher ; TwoDHiveProvider : MainAPI()  |
| `source/TwoDHive/src/main/kotlin/com/raghav/donation/DonationDialogFragment.kt` | Donation dihapus | DonationDialogFragment : DialogFragment()  |
| `source/TwoDHive/src/main/kotlin/com/raghav/donation/DonationManager.kt` | Donation dihapus | DonationManager  |
| `source/VegaMovies/build.gradle.kts` | src/en/vega-movies/build.gradle.kts (metadata baru) |  |
| `source/VegaMovies/src/main/AndroidManifest.xml` | src/en/vega-movies/src/main/AndroidManifest.xml |  |
| `source/VegaMovies/src/main/kotlin/com/raghav/donation/DonationDialogFragment.kt` | Donation dihapus | DonationDialogFragment : DialogFragment()  |
| `source/VegaMovies/src/main/kotlin/com/raghav/donation/DonationManager.kt` | Donation dihapus | DonationManager  |
| `source/VegaMovies/src/main/kotlin/com/vegamovies/FirebaseDomainHelper.kt` | `src/en/vega-movies/src/main/kotlin/com/moviro/FirebaseDomainHelper.kt`, `lib/multimovies/src/main/kotlin/com/moviro/lib/multimovies/FirebaseDomainHelper.kt`, `lib/remotedomains/src/main/kotlin/com/moviro/lib/remotedomains/FirebaseDomainHelper.kt`, `lib/justplay/src/main/kotlin/com/moviro/lib/justplay/FirebaseDomainHelper.kt` | FirebaseDomainHelper  |
| `source/VegaMovies/src/main/kotlin/com/vegamovies/VegaMovies.kt` | `src/en/vega-movies/src/main/kotlin/com/moviro/VegaMovies.kt` | VegaLinkData(; VegaMovies : MainAPI()  |
| `source/VegaMovies/src/main/kotlin/com/vegamovies/VegaMoviesPlugin.kt` | `src/en/vega-movies/src/main/kotlin/com/moviro/VegaMoviesPlugin.kt` | VegaMoviesPlugin : Plugin()  |
| `source/VegaMovies/src/main/kotlin/com/vegamovies/VegaNet.kt` | `lib/vegamovies/src/main/kotlin/com/moviro/lib/vegamovies/VegaNet.kt` | VegaNet  |
| `source/VegaMovies/src/main/kotlin/com/vegamovies/VegaSites.kt` | `src/en/vega-movies/src/main/kotlin/com/moviro/VegaSites.kt` | VegaSites  |
| `source/VegaMovies/src/main/kotlin/com/vegamovies/VegaSources.kt` | `lib/vegamovies/src/main/kotlin/com/moviro/lib/vegamovies/VegaSources.kt` | VegaSources  |
| `source/Xanime/build.gradle.kts` | src/en/xanime/build.gradle.kts (metadata baru) |  |
| `source/Xanime/src/main/AndroidManifest.xml` | src/en/xanime/src/main/AndroidManifest.xml |  |
| `source/Xanime/src/main/kotlin/com/csksy/xanime/FirebaseDomainHelper.kt` | `lib/multimovies/src/main/kotlin/com/moviro/lib/multimovies/FirebaseDomainHelper.kt`, `lib/remotedomains/src/main/kotlin/com/moviro/lib/remotedomains/FirebaseDomainHelper.kt`, `lib/justplay/src/main/kotlin/com/moviro/lib/justplay/FirebaseDomainHelper.kt`, `lib/twodhive/src/main/kotlin/com/moviro/lib/twodhive/FirebaseDomainHelper.kt` | FirebaseDomainHelper  |
| `source/Xanime/src/main/kotlin/com/csksy/xanime/XanimeApi.kt` | `lib/xanime/src/main/kotlin/com/moviro/lib/xanime/XanimeApi.kt` | XanimeApi  |
| `source/Xanime/src/main/kotlin/com/csksy/xanime/XanimePlugin.kt` | `src/en/xanime/src/main/kotlin/com/moviro/XanimePlugin.kt` | XanimePlugin : Plugin()  |
| `source/Xanime/src/main/kotlin/com/csksy/xanime/XanimeProvider.kt` | `src/en/xanime/src/main/kotlin/com/moviro/XanimeProvider.kt` | Xanime : MainAPI()  |
| `source/Xanime/src/main/kotlin/com/raghav/donation/DonationDialogFragment.kt` | Donation dihapus | DonationDialogFragment : DialogFragment()  |
| `source/Xanime/src/main/kotlin/com/raghav/donation/DonationManager.kt` | Donation dihapus | DonationManager  |
| `source/gradle/wrapper/gradle-wrapper.jar` | Tooling asal, dipertahankan di source/; tidak didaftarkan sebagai provider |  |
| `source/gradle/wrapper/gradle-wrapper.properties` | Tooling asal, dipertahankan di source/; tidak didaftarkan sebagai provider |  |
| `source/local-repo/com/github/recloudstream/gradle/gradle/32895aedb6/gradle-32895aedb6.jar` | Tooling asal, dipertahankan di source/; tidak didaftarkan sebagai provider |  |
| `source/local-repo/com/github/recloudstream/gradle/gradle/32895aedb6/gradle-32895aedb6.pom` | Tooling asal, dipertahankan di source/; tidak didaftarkan sebagai provider |  |
