# MajorPlay stream resolver

`MajorPlayStreamResolver` handles MajorPlay/Pentos path-scoped HLS signatures for CloudStream providers. Register the master playlist together with the source site's renewal metadata, source origin/referer, browser user-agent and cookie; then return `getVideoInterceptor(link)` from the provider's `MainAPI.getVideoInterceptor`.

The resolver carries the master token to HLS descendants across CDN hosts and renews it through the source site's claim/redeem flow when possible. It does not resolve source-page embeds or obtain challenge tokens; the source provider remains responsible for those provider-specific steps.
