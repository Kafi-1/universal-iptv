# Universal IPTV Player

A lightweight, source-agnostic IPTV player built with Kotlin Multiplatform and Compose Multiplatform.
Milestone 1 targets **Android** (phone, tablet, Android TV, TV box); desktop (Windows / Linux / macOS)
is planned for Milestone 2 using the same core modules.

## Features (Milestone 1 — Android)

- **Universal sources**: Xtream Codes, M3U/M3U8 (remote URL or local file), MAC Portal (Stalker),
  JSON playlists (custom schema, headers, API key / Bearer token).
- **Live TV**: category filter, search, sorting, favorites, one-tap playback.
- **Movies**: poster grid, category filter, search, details, resume playback.
- **Series**: library → series → seasons → episodes, continue watching, auto-next episode.
- **EPG**: XMLTV parser (import by URL or from the playlist's EPG URL), now/+4h guide,
  program search, live indicator, automatic periodic refresh of the "now" marker.
- **Player**: Media3 ExoPlayer (HLS, DASH, progressive MP4/MKV/TS), OkHttp data source with
  per-source User-Agent / Referer headers, audio & subtitle track picker, playback speed,
  aspect ratio modes, seek, resume position, watch history.
- **Security**: credentials (Xtream password, MAC, local file contents, JSON options) are stored in
  an Android Keystore AES/GCM–encrypted vault — never in the Room database or logs.
- **Themes**: dark (default) and light, Televizo-inspired gold-accent Material 3 design.
- **File association**: opening `.m3u` / `.m3u8` files from other apps offers Universal IPTV.

## Module layout

| Module | Purpose |
|---|---|
| `core-model` | Domain models, provider contract, URL helpers, XMLTV parser |
| `core-network` | Ktor HTTP engine with timeouts/retries, connection tester |
| `core-database` | Room KMP database, entities, DAOs |
| `core-player` | Platform-independent `PlayerEngine` contract and playback models |
| `core-ui` | Theme, shared components, formatting helpers |
| `provider-m3u` | M3U/M3U8 parser + provider |
| `provider-xtream` | Xtream Codes provider |
| `provider-stalker` | MAC Portal (Stalker) provider |
| `provider-json` | Configurable JSON playlist provider |
| `core` | Repositories, credential vault, settings, provider registry, `AppGraph` |
| `feature-home`, `feature-live-tv`, `feature-movies`, `feature-series`, `feature-epg`, `feature-playlists`, `feature-settings` | Compose UI screens |
| `app` | Android app, `MainActivity`, Media3 `ExoPlayerEngine`, `PlayerScreen` |

See [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md), [docs/PROVIDERS.md](docs/PROVIDERS.md) and
[docs/BUILD.md](docs/BUILD.md).

## Download

CI builds every push and publishes the latest debug APK to the rolling `apk-latest` release:

```
https://github.com/Kafi-1/universal-iptv/releases/download/apk-latest/universal-iptv-debug.apk
```

## Known limitations (Milestone 1)

- Audio/subtitle delay settings exist on the player contract and state but have no UI yet;
  ExoPlayer does not expose them natively.
- External subtitle files can be attached through `PlayerEngine.addExternalSubtitle`, but there is
  no file-picker UI yet (local `content://` URIs are not handled by the OkHttp data source).
- Picture-in-picture and background audio playback are not implemented yet.
- Desktop platforms are not built yet (Milestone 2).
- A few stream codecs supported by libmpv (desktop) are not supported by ExoPlayer (Android).
