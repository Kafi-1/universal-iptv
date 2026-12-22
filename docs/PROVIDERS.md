# Providers

Every provider implements `SourceProvider` and is registered in
`core/src/commonMain/kotlin/com/universal/iptv/core/provider/ProviderRegistry.kt`.

## Xtream Codes (`provider-xtream`)

- Auth/validation: `player_api.php?username=&password=` → user info / server info.
- Categories: `get_live_categories`, `get_vod_categories`, `get_series_categories`.
- Streams: `get_live_streams`, `get_vod_streams`, `get_series` (+ paging, on progress).
- Episodes: `get_series_info&series_id=`.
- EPG: `xmltv.php` parsed by `XmltvParser`, or the playlist's explicit EPG URL.
- Stored stream URL is a placeholder resolved at play time:
  `xtream://live/{stream_id}`, `xtream://movie/{stream_id}.{container_extension}`,
  `xtream://episode/{episode_id}.{container_extension}`.
- Password lives only in the encrypted vault (`xtream_password_<playlistId>`).

## M3U / M3U8 (`provider-m3u`)

- Streaming line parser (`M3uParser`): `#EXTM3U` header attributes (`url-tvg`, `x-tvg-url`),
  `#EXTINF` attributes (`tvg-id`, `tvg-name`, `tvg-logo`, `group-title`, `tvg-chno`),
  `#EXTGRP`, `#EXTVLCOPT` (`http-user-agent`, `http-referrer`).
- Distinguishes a playlist file from an HLS media playlist (`isHlsMediaPlaylist`).
- Remote URL or local file content (stored encrypted in the vault as `local_content_<id>`).
- Optional per-playlist User-Agent and Referer (vault: `m3u_ua_<id>`, `m3u_ref_<id>`), plus
  per-channel `#EXTVLCOPT` headers.

## MAC Portal / Stalker (`provider-stalker`)

- Handshake (`handshake2`) over candidate portal endpoints, session token cached per
  `portalUrl|mac`; account validation via `get_profile` + `get_main_info`.
- Lists: `get_genres` / `get_categories`, `get_ordered_list` with parallel paging
  (12 concurrent pages, up to 500 pages / 10 000 items) and per-page retry.
- Lazy `create_link` resolution at playback time, with sibling load-balancer endpoints and
  localized `cmd` cleanup.
- MAC address is normalized and stored only in the vault (`stalker_mac_<id>`).

## JSON playlist (`provider-json`)

- Extensible adapter with an optional schema: root items path, field paths for id, name, url,
  logo, category, type, description, plus an `episodes` array.
- Without a schema it falls back to `navigate`/deep array discovery and common field names.
- Supports custom headers, `X-API-Key`, and `Authorization: Bearer <token>`; options are stored as
  encrypted JSON (`json_options_<id>`). Inline JSON content is stored as `json_content_<id>`.
- Item `type`/`kind`/`content_type` decides LIVE vs MOVIE vs SERIES; relative URLs resolve against
  the playlist URL.

## Local files

Handled by the M3U provider with `LOCAL_FILE` type; content comes from the file picker
(`OpenDocument`) or an incoming `VIEW` intent for `.m3u`/`.m3u8` files and is stored encrypted in
the vault.

## Adding a provider

1. Create a `provider-<name>` module (KMP + Android library, depends on `core-model` and
   `core-network`) and add it to `settings.gradle.kts`.
2. Add a `SourceConfig` data class in `core-model`.
3. Implement `SourceProvider`; keep secrets out of stream URLs and the database.
4. Register it in `defaultProviderRegistry` and map credentials in `PlaylistRepository.configFor`.
5. Add a `PlaylistType` entry and an add-playlist form in `feature-playlists`.
