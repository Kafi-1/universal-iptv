package com.universal.iptv.core.model

enum class PlaylistType(val label: String) {
    XTREAM("Xtream Codes"),
    M3U("M3U / M3U8"),
    MAC_PORTAL("MAC Portal"),
    JSON("JSON"),
    LOCAL_FILE("Local File"),
    CUSTOM("Custom")
}

enum class ContentKind { LIVE, MOVIE, SERIES }

enum class AutoUpdateMode(val label: String) {
    MANUAL("Manual only"),
    EVERY_5_MIN("Every 5 min"),
    EVERY_30_MIN("Every 30 min"),
    DAILY("Daily")
}

data class AccountSummary(
    val provider: String,
    val status: String,
    val accountId: String? = null,
    val expiresAtEpochSec: Long? = null,
    val maxConnections: Int? = null,
    val activeConnections: Int? = null,
    val extra: Map<String, String> = emptyMap()
)

data class Category(
    val id: String,
    val name: String,
    val kind: ContentKind
)

data class Channel(
    val externalId: String? = null,
    val name: String,
    val streamUrl: String,
    val logoUrl: String? = null,
    val categoryId: String? = null,
    val categoryName: String? = null,
    val channelNumber: Int? = null,
    val tvgId: String? = null,
    val tvgName: String? = null,
    val description: String? = null,
    val rating: Double? = null,
    val year: Int? = null,
    val durationSec: Long? = null,
    val extraAttrs: Map<String, String> = emptyMap()
)

data class SeriesInfo(
    val externalId: String,
    val name: String,
    val coverUrl: String? = null,
    val categoryId: String? = null,
    val categoryName: String? = null,
    val description: String? = null,
    val rating: Double? = null,
    val year: Int? = null,
    val extraAttrs: Map<String, String> = emptyMap()
)

data class EpisodeInfo(
    val externalId: String,
    val seasonNumber: Int,
    val episodeNumber: Int,
    val title: String,
    val streamUrl: String,
    val durationSec: Long? = null,
    val description: String? = null,
    val logoUrl: String? = null,
    val extraAttrs: Map<String, String> = emptyMap()
)

data class EpgChannelInfo(
    val id: String,
    val name: String,
    val iconUrl: String? = null
)

data class EpgProgram(
    val channelId: String,
    val startMs: Long,
    val endMs: Long,
    val title: String,
    val description: String? = null,
    val category: String? = null
)

data class EpgDocument(
    val channels: List<EpgChannelInfo>,
    val programs: List<EpgProgram>
)

sealed interface SourceConfig {
    val epgUrl: String?
}

data class XtreamConfig(
    val server: String,
    val username: String,
    val password: String,
    val includeMovies: Boolean = true,
    val includeSeries: Boolean = true,
    override val epgUrl: String? = null
) : SourceConfig

data class M3uConfig(
    val url: String? = null,
    val content: String? = null,
    override val epgUrl: String? = null,
    val userAgent: String? = null,
    val referer: String? = null
) : SourceConfig

data class StalkerConfig(
    val portalUrl: String,
    val mac: String,
    override val epgUrl: String? = null
) : SourceConfig

data class JsonConfig(
    val url: String,
    val content: String? = null,
    override val epgUrl: String? = null,
    val headers: Map<String, String> = emptyMap(),
    val apiKey: String? = null,
    val bearerToken: String? = null,
    val schema: JsonSchema = JsonSchema.DEFAULT
) : SourceConfig

/**
 * Configurable mapping for generic JSON playlists. Paths use dot notation
 * (`data.channels`) and `[]` marks an array root; `items` is the root array
 * when the document itself is an array.
 */
data class JsonSchema(
    val items: String = "",
    val name: String = "name",
    val url: String = "url",
    val logo: String = "logo",
    val category: String = "category",
    val group: String = "group",
    val description: String = "description"
) {
    companion object {
        val DEFAULT = JsonSchema()
    }
}

data class LocalFileConfig(
    val fileName: String,
    val content: String,
    override val epgUrl: String? = null
) : SourceConfig
