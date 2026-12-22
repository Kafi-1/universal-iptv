# Architecture

Universal IPTV Player is a Kotlin Multiplatform project with a shared `commonMain` core and a thin
platform shell. Milestone 1 ships the Android shell (`app`); the same `core`, `provider-*`,
`feature-*` and `core-ui` modules are used by the planned desktop shell.

## Layers

```
app (Android shell)
 ├─ MainActivity  — Compose host, in-memory navigation back stack
 ├─ PlayerScreen  — player controls, progress saving, auto-next episode
 └─ ExoPlayerEngine — Media3 implementation of PlayerEngine
        │
features (feature-home, feature-live-tv, feature-movies, feature-series,
          feature-epg, feature-playlists, feature-settings)
        │  collect repositories from AppGraph, render Compose UI
core (AppGraph, repositories, CredentialVault, SettingsStore, ProviderRegistry)
        │
providers (provider-m3u, provider-xtream, provider-stalker, provider-json)
        │  implement SourceProvider contract from core-model
core-model · core-network · core-database · core-player · core-ui
```

## Dependency injection

No DI framework: `createAppGraph(context)` (Android) builds a single `AppGraph` once and passes it
down through screen parameters. `AppGraph` owns the database, HTTP engine, vault, settings,
provider registry and the three repositories:

- `PlaylistRepository` — CRUD for playlists, credential handling, validation, refresh/sync from a
  provider into Room, EPG document fetch, `refreshAll` for auto-update.
- `ContentRepository` — browsing queries (channels, series, episodes, categories), favorites,
  watch history / resume positions, building `PlaybackRequest`s and resolving them into a
  `MediaSourceSpec` (URL + headers + resume position).
- `EpgRepository` — XMLTV import from URL, per-playlist refresh, program storage and queries.

## Providers

`SourceProvider` (in `core-model`) is the single contract:

```kotlin
interface SourceProvider {
    val type: PlaylistType
    suspend fun validate(config: SourceConfig): AccountSummary
    suspend fun fetchCategories(config: SourceConfig, kind: ContentKind): List<Category>
    suspend fun fetchLive(config: SourceConfig, onProgress: (Int) -> Unit = {}): List<Channel>
    suspend fun fetchMovies(config: SourceConfig, onProgress: (Int) -> Unit = {}): List<Channel>
    suspend fun fetchSeries(config: SourceConfig, onProgress: (Int) -> Unit = {}): List<SeriesInfo>
    suspend fun fetchEpisodes(config: SourceConfig, series: SeriesInfo): List<EpisodeInfo>
    suspend fun resolveStream(config: SourceConfig, channel: Channel): String = channel.streamUrl
    suspend fun resolveEpisodeUri(config: SourceConfig, rawUri: String): String = rawUri
    suspend fun fetchEpg(config: SourceConfig): EpgDocument? = null
}
```

`ProviderRegistry` maps `PlaylistType` to implementation. Adding a provider only requires
implementing `SourceProvider`, registering it, and adding a `SourceConfig` case.

## Credential storage

`CredentialVault` stores secrets encrypted with an AES-256/GCM key held by Android Keystore
(`AndroidCredentialVault`). Secrets live per playlist id under keys such as `xtream_password_<id>`,
`stalker_mac_<id>`, `local_content_<id>`, `m3u_ua_<id>`, `json_options_<id>`.
The database stores only public metadata; provider-specific URLs are saved as placeholders
(`xtream://live/<id>`, `xtream://movie/<id>.ext`, `xtream://episode/<id>.ext`) or as Stalker `cmd`
paths and resolved lazily at playback time. Deleting a playlist removes all of its vault entries.

## Database (Room)

Tables: `playlists`, `categories`, `channels` (live + movies), `series`, `episodes`, `favorites`,
`history` (also holds resume positions), `epg_channels`, `epg_programs`.
Refresh replaces a playlist's categories and content inside a transaction; large inserts are
chunked (500 rows) to stay below SQLite bind limits. `observeEnabled` queries are indexed and
exposed as `Flow`s so the UI updates reactively.

## Playback contract and Android engine

`PlayerEngine` (in `core-player`) is platform-independent: `prepare(MediaSourceSpec)`, transport
controls, track selection, speed, aspect ratio, delay setters, `retry()`, `release()`, and a
`StateFlow<PlayerState>`. `MediaSourceSpec` carries the resolved URL, per-source headers and start
position.

`ExoPlayerEngine` (Android) wraps Media3 `ExoPlayer`:
- chooses `HlsMediaSource` / `DashMediaSource` / `ProgressiveMediaSource` from the MIME hint or URL;
- loads through `OkHttpDataSource` with per-request headers (User-Agent, Referer, etc.);
- exposes audio/text tracks via `TrackSelectionOverride`;
- runs a 500 ms ticker updating position/duration/buffer in `PlayerState`;
- `retry()` re-prepares the last source at the current position.

`PlayerScreen` resolves a `PlaybackRequest` through `ContentRepository.resolvePlayback`, records
history, saves progress every 5 seconds for non-live content, resumes where the user left off,
and automatically advances to the next episode when a series episode ends.

## Navigation

`MainActivity` keeps a Compose `mutableStateListOf<Screen>` back stack; system back is handled
through `BackHandler`. No third-party navigation library is used.

## Milestone 2 (desktop)

Planned: `platform-desktop` Compose Desktop entrypoint, JVM actuals for database/vault/settings
and a libmpv-based `PlayerEngine`. Modules above are platform-neutral by design.
