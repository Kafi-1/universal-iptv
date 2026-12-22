package com.universal.iptv.provider.m3u

import com.universal.iptv.core.model.AccountSummary
import com.universal.iptv.core.model.Category
import com.universal.iptv.core.model.Channel
import com.universal.iptv.core.model.ContentKind
import com.universal.iptv.core.model.EpisodeInfo
import com.universal.iptv.core.model.EpgDocument
import com.universal.iptv.core.model.M3uConfig
import com.universal.iptv.core.model.PlaylistType
import com.universal.iptv.core.model.ProviderException
import com.universal.iptv.core.model.SeriesInfo
import com.universal.iptv.core.model.SourceConfig
import com.universal.iptv.core.model.SourceProvider
import com.universal.iptv.core.model.XmltvParser
import com.universal.iptv.core.network.HttpEngine

class M3uProvider(private val http: HttpEngine) : SourceProvider {

    override val type: PlaylistType = PlaylistType.M3U

    private fun requireM3u(config: SourceConfig): M3uConfig =
        config as? M3uConfig ?: throw ProviderException("M3U provider requires an M3U configuration")

    private suspend fun loadText(config: M3uConfig): String {
        val headers = buildMap {
            config.userAgent?.takeIf { it.isNotBlank() }?.let { put("User-Agent", it) }
            config.referer?.takeIf { it.isNotBlank() }?.let { put("Referer", it) }
        }
        val content = config.content
        if (content != null) return content
        val url = config.url?.trim().orEmpty()
        if (url.isBlank()) throw ProviderException("Playlist URL is empty")
        return http.getText(url, headers)
    }

    private suspend fun parse(config: M3uConfig, onProgress: ((Int) -> Unit)? = null): M3uParser.ParseResult {
        val text = loadText(config)
        if (M3uParser.isHlsMediaPlaylist(text) && !M3uParser.isPlaylist(text)) {
            throw ProviderException("This URL is an HLS media stream, not an M3U channel playlist")
        }
        if (!M3uParser.isPlaylist(text)) {
            throw ProviderException("Source is not a valid M3U playlist — no #EXTM3U header found")
        }
        return M3uParser.parse(text, onProgress)
    }

    override suspend fun validate(config: SourceConfig): AccountSummary {
        val parsed = parse(requireM3u(config))
        if (parsed.channels.isEmpty()) throw ProviderException("Playlist contains no channels")
        return AccountSummary(
            provider = "M3U",
            status = "OK",
            accountId = requireM3u(config).url ?: "local file",
            extra = buildMap {
                put("channels", parsed.channels.size.toString())
                parsed.epgUrl?.let { put("epgUrl", it) }
            }
        )
    }

    /** M3U is flat: categories are derived from group-title by the repository. */
    override suspend fun fetchCategories(config: SourceConfig, kind: ContentKind): List<Category> = emptyList()

    override suspend fun fetchLive(config: SourceConfig, onProgress: (Int) -> Unit): List<Channel> =
        parse(requireM3u(config), onProgress).channels

    override suspend fun fetchMovies(config: SourceConfig, onProgress: (Int) -> Unit): List<Channel> = emptyList()

    override suspend fun fetchSeries(config: SourceConfig, onProgress: (Int) -> Unit): List<SeriesInfo> = emptyList()

    override suspend fun fetchEpisodes(config: SourceConfig, series: SeriesInfo): List<EpisodeInfo> = emptyList()

    override suspend fun fetchEpg(config: SourceConfig): EpgDocument? {
        val m3u = requireM3u(config)
        val epgUrl = m3u.epgUrl?.takeIf { it.isNotBlank() }
            ?: parse(m3u).epgUrl?.takeIf { it.isNotBlank() }
            ?: return null
        val headers = buildMap {
            m3u.userAgent?.takeIf { it.isNotBlank() }?.let { put("User-Agent", it) }
            m3u.referer?.takeIf { it.isNotBlank() }?.let { put("Referer", it) }
        }
        return XmltvParser.parse(http.getText(epgUrl, headers))
    }
}
