# Google Drive Player Extractor

CloudStream extractor for Google Drive player streams. A WebView intercepts the
player API and preserves progressive streams, adaptive video with separate audio,
quality choices and subtitles. `GoogleDriveExtractor` remains available for the
separate direct-download/confirmation flow.

Add `implementation(project(":lib:googledriveplayerextractor"))` to the provider.

```kotlin
import com.moviro.lib.googledriveplayerextractor.GoogleDrivePlayerExtractor

GoogleDrivePlayerExtractor().getUrl(url, referer, subtitleCallback, callback)
```

Alternatively register `GoogleDrivePlayerExtractor()` with `registerExtractorAPI`.
The WebView requires the Android app context; private account login is unsupported.
