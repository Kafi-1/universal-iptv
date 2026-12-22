package com.universal.iptv.core.provider

import com.universal.iptv.core.model.PlaylistType
import com.universal.iptv.core.model.ProviderException
import com.universal.iptv.core.model.SourceProvider
import com.universal.iptv.core.network.HttpEngine
import com.universal.iptv.provider.json.JsonProvider
import com.universal.iptv.provider.m3u.M3uProvider
import com.universal.iptv.provider.stalker.StalkerProvider
import com.universal.iptv.provider.xtream.XtreamProvider

/** Maps a playlist type to its provider; new providers register here only. */
class ProviderRegistry(private val providers: Map<PlaylistType, SourceProvider>) {

    fun forType(type: PlaylistType): SourceProvider =
        providers[type] ?: throw ProviderException("Unsupported playlist type: ${type.label}")

    fun types(): Set<PlaylistType> = providers.keys
}

fun defaultProviderRegistry(http: HttpEngine): ProviderRegistry {
    val m3u = M3uProvider(http)
    return ProviderRegistry(
        mapOf(
            PlaylistType.XTREAM to XtreamProvider(http),
            PlaylistType.M3U to m3u,
            PlaylistType.LOCAL_FILE to m3u,
            PlaylistType.MAC_PORTAL to StalkerProvider(http),
            PlaylistType.JSON to JsonProvider(http),
            PlaylistType.CUSTOM to m3u
        )
    )
}
