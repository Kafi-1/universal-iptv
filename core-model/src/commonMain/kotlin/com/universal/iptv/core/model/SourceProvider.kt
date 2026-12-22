package com.universal.iptv.core.model

/**
 * One adapter per source type. New providers plug into the registry without
 * touching the core app: implement [SourceProvider], register it, done.
 * Each provider validates its own [SourceConfig] subtype.
 */
interface SourceProvider {
    val type: PlaylistType

    /** Validates credentials / connectivity and returns account details. */
    suspend fun validate(config: SourceConfig): AccountSummary

    suspend fun fetchCategories(config: SourceConfig, kind: ContentKind): List<Category>

    suspend fun fetchLive(config: SourceConfig, onProgress: (Int) -> Unit = {}): List<Channel>

    suspend fun fetchMovies(config: SourceConfig, onProgress: (Int) -> Unit = {}): List<Channel>

    suspend fun fetchSeries(config: SourceConfig, onProgress: (Int) -> Unit = {}): List<SeriesInfo>

    suspend fun fetchEpisodes(config: SourceConfig, series: SeriesInfo): List<EpisodeInfo>

    /** Turns a stored channel stream URL / cmd into a directly playable URL. */
    suspend fun resolveStream(config: SourceConfig, channel: Channel): String = channel.streamUrl

    /** Turns a stored episode URL into a directly playable URL. */
    suspend fun resolveEpisodeUri(config: SourceConfig, rawUri: String): String = rawUri

    /** Returns null when the source has no EPG of its own. */
    suspend fun fetchEpg(config: SourceConfig): EpgDocument? = null
}

class ProviderException(message: String, cause: Throwable? = null) : Exception(message, cause)
