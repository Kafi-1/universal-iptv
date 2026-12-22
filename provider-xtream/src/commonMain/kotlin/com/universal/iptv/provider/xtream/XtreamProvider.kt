package com.universal.iptv.provider.xtream

import com.universal.iptv.core.model.AccountSummary
import com.universal.iptv.core.model.Category
import com.universal.iptv.core.model.Channel
import com.universal.iptv.core.model.ContentKind
import com.universal.iptv.core.model.EpisodeInfo
import com.universal.iptv.core.model.EpgDocument
import com.universal.iptv.core.model.PlaylistType
import com.universal.iptv.core.model.ProviderException
import com.universal.iptv.core.model.SeriesInfo
import com.universal.iptv.core.model.SourceConfig
import com.universal.iptv.core.model.SourceProvider
import com.universal.iptv.core.model.UrlUtils
import com.universal.iptv.core.model.XmltvParser
import com.universal.iptv.core.model.XtreamConfig
import com.universal.iptv.core.network.HttpEngine
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

class XtreamProvider(private val http: HttpEngine) : SourceProvider {

    override val type: PlaylistType = PlaylistType.XTREAM

    private fun require(config: SourceConfig): XtreamConfig =
        config as? XtreamConfig ?: throw ProviderException("Xtream provider requires an Xtream configuration")

    private fun base(c: XtreamConfig): String = UrlUtils.normalizeBase(c.server)

    private fun authQuery(c: XtreamConfig): String =
        "username=${UrlUtils.encodeComponent(c.username)}&password=${UrlUtils.encodeComponent(c.password)}"

    private fun api(c: XtreamConfig, extra: String = ""): String =
        "${base(c)}/player_api.php?${authQuery(c)}$extra"

    private suspend fun fetchJson(c: XtreamConfig, extra: String = ""): JsonElement? {
        val text = http.getText(api(c, extra))
        return parseJson(text)
    }

    private fun parseJson(text: String): JsonElement? {
        val trimmed = text.trim().removePrefix("\uFEFF")
        if (trimmed.isEmpty()) return null
        return runCatching { Json.parseToJsonElement(trimmed) }.getOrNull()
    }

    // ---- attribute helpers ----------------------------------------------

    private fun JsonElement?.str(field: String): String? {
        val obj = this as? JsonObject ?: return null
        return when (val el = obj[field]) {
            is JsonPrimitive -> el.contentOrNull?.takeIf { it.isNotBlank() && it != "null" }
            else -> null
        }
    }

    private fun JsonElement?.int(field: String): Int? = str(field)?.trim()?.toIntOrNull()
    private fun JsonElement?.long(field: String): Long? = str(field)?.trim()?.toLongOrNull()
    private fun JsonElement?.dbl(field: String): Double? = str(field)?.trim()?.toDoubleOrNull()

    private suspend fun arrayFrom(c: XtreamConfig, action: String, categoryId: String? = null): List<JsonElement> {
        val extra = buildString {
            append("&action=$action")
            if (!categoryId.isNullOrBlank()) append("&category_id=${UrlUtils.encodeComponent(categoryId)}")
        }
        val json = fetchJson(c, extra) ?: return emptyList()
        return (json as? JsonArray)?.toList() ?: emptyList()
    }

    private suspend fun categories(c: XtreamConfig, action: String, kind: ContentKind): List<Category> =
        arrayFrom(c, action).mapNotNull { el ->
            val id = el.str("category_id") ?: return@mapNotNull null
            Category(id = id, name = el.str("category_name") ?: "Uncategorized", kind = kind)
        }

    // ---- SourceProvider --------------------------------------------------

    override suspend fun validate(config: SourceConfig): AccountSummary {
        val c = require(config)
        if (c.server.isBlank() || c.username.isBlank()) {
            throw ProviderException("Enter the server URL and username")
        }
        val json = fetchJson(c) ?: throw ProviderException("Server did not return a valid Xtream response")
        val userInfo = (json as? JsonObject)?.get("user_info") as? JsonObject
            ?: throw ProviderException("Unexpected Xtream response — not an Xtream Codes API endpoint")
        val auth = userInfo.str("auth")
        val status = userInfo.str("status")
        if (auth == "0" || status.equals("Disabled", ignoreCase = true) || status.equals("Expired", ignoreCase = true)) {
            throw ProviderException("Xtream login failed — account is ${status ?: "not authorized"}")
        }
        val serverInfo = (json as? JsonObject)?.get("server_info") as? JsonObject
        return AccountSummary(
            provider = "Xtream Codes",
            status = status ?: "Active",
            accountId = userInfo.str("username") ?: c.username,
            expiresAtEpochSec = userInfo.long("exp_date"),
            maxConnections = userInfo.int("max_connections"),
            activeConnections = userInfo.int("active_cons"),
            extra = buildMap {
                serverInfo.str("timezone")?.let { put("timezone", it) }
                serverInfo.str("url")?.let { put("server", it) }
                userInfo.str("created_at")?.let { put("created", it) }
            }
        )
    }

    override suspend fun fetchCategories(config: SourceConfig, kind: ContentKind): List<Category> {
        val c = require(config)
        val action = when (kind) {
            ContentKind.LIVE -> "get_live_categories"
            ContentKind.MOVIE -> "get_vod_categories"
            ContentKind.SERIES -> "get_series_categories"
        }
        return categories(c, action, kind)
    }

    override suspend fun fetchLive(config: SourceConfig, onProgress: (Int) -> Unit): List<Channel> {
        val c = require(config)
        val catNames = categories(c, "get_live_categories", ContentKind.LIVE).associate { it.id to it.name }
        val items = arrayFrom(c, "get_live_streams")
        val out = ArrayList<Channel>(items.size)
        for (el in items) {
            val id = el.str("stream_id") ?: continue
            val name = el.str("name") ?: continue
            out.add(
                Channel(
                    externalId = id,
                    name = name,
                    streamUrl = "xtream://live/$id",
                    logoUrl = el.str("stream_icon"),
                    categoryId = el.str("category_id"),
                    categoryName = el.str("category_id")?.let { catNames[it] },
                    channelNumber = el.int("num"),
                    tvgId = el.str("epg_channel_id"),
                    tvgName = name,
                    extraAttrs = buildMap {
                        el.str("tv_archive")?.let { put("tvArchive", it) }
                        el.str("stream_type")?.let { put("streamType", it) }
                    }
                )
            )
            if (out.size % 500 == 0) onProgress(out.size)
        }
        onProgress(out.size)
        return out
    }

    override suspend fun fetchMovies(config: SourceConfig, onProgress: (Int) -> Unit): List<Channel> {
        val c = require(config)
        val catNames = categories(c, "get_vod_categories", ContentKind.MOVIE).associate { it.id to it.name }
        val items = arrayFrom(c, "get_vod_streams")
        val out = ArrayList<Channel>(items.size)
        for (el in items) {
            val id = el.str("stream_id") ?: el.str("vod_id") ?: continue
            val name = el.str("name") ?: continue
            val ext = el.str("container_extension")?.takeIf { it.isNotBlank() } ?: "mp4"
            out.add(
                Channel(
                    externalId = id,
                    name = name,
                    streamUrl = "xtream://movie/$id.$ext",
                    logoUrl = el.str("stream_icon"),
                    categoryId = el.str("category_id"),
                    categoryName = el.str("category_id")?.let { catNames[it] },
                    rating = el.dbl("rating"),
                    extraAttrs = mapOf("container" to ext)
                )
            )
            if (out.size % 500 == 0) onProgress(out.size)
        }
        onProgress(out.size)
        return out
    }

    override suspend fun fetchSeries(config: SourceConfig, onProgress: (Int) -> Unit): List<SeriesInfo> {
        val c = require(config)
        val catNames = categories(c, "get_series_categories", ContentKind.SERIES).associate { it.id to it.name }
        val items = arrayFrom(c, "get_series")
        val out = ArrayList<SeriesInfo>(items.size)
        for (el in items) {
            val id = el.str("series_id") ?: continue
            val name = el.str("name") ?: continue
            out.add(
                SeriesInfo(
                    externalId = id,
                    name = name,
                    coverUrl = el.str("cover"),
                    categoryId = el.str("category_id"),
                    categoryName = el.str("category_id")?.let { catNames[it] },
                    description = el.str("plot"),
                    rating = el.dbl("rating"),
                    year = el.str("releaseDate")?.take(4)?.toIntOrNull()
                )
            )
            if (out.size % 500 == 0) onProgress(out.size)
        }
        onProgress(out.size)
        return out
    }

    override suspend fun fetchEpisodes(config: SourceConfig, series: SeriesInfo): List<EpisodeInfo> {
        val c = require(config)
        val json = fetchJson(c, "&action=get_series_info&series_id=${UrlUtils.encodeComponent(series.externalId)}")
            ?: return emptyList()
        val episodesObj = (json as? JsonObject)?.get("episodes") as? JsonObject ?: return emptyList()
        val out = ArrayList<EpisodeInfo>()
        for ((seasonKey, seasonEl) in episodesObj) {
            val seasonNumber = seasonKey.toIntOrNull() ?: 0
            val eps = seasonEl as? JsonArray ?: continue
            for (ep in eps) {
                val id = ep.str("id") ?: continue
                val epNum = ep.int("episode_num") ?: ep.int("episode") ?: continue
                val ext = ep.str("container_extension")?.takeIf { it.isNotBlank() } ?: "mp4"
                val info = (ep as? JsonObject)?.get("info")
                out.add(
                    EpisodeInfo(
                        externalId = id,
                        seasonNumber = ep.int("season") ?: seasonNumber,
                        episodeNumber = epNum,
                        title = ep.str("title")?.takeIf { it.isNotBlank() } ?: "Episode $epNum",
                        streamUrl = "xtream://episode/$id.$ext",
                        durationSec = info.long("duration_sec"),
                        description = info.str("plot"),
                        logoUrl = info.str("movie_image"),
                        extraAttrs = mapOf("container" to ext)
                    )
                )
            }
        }
        return out.sortedWith(compareBy({ it.seasonNumber }, { it.episodeNumber }))
    }

    override suspend fun resolveStream(config: SourceConfig, channel: Channel): String {
        val c = require(config)
        return resolveRaw(c, channel.streamUrl)
    }

    override suspend fun resolveEpisodeUri(config: SourceConfig, rawUri: String): String {
        val c = require(config)
        return resolveRaw(c, rawUri)
    }

    private fun resolveRaw(c: XtreamConfig, rawUri: String): String {
        val base = base(c)
        val user = UrlUtils.encodeComponent(c.username)
        val pass = UrlUtils.encodeComponent(c.password)
        return when {
            rawUri.startsWith("xtream://live/") ->
                "$base/live/$user/$pass/${rawUri.removePrefix("xtream://live/")}.ts"
            rawUri.startsWith("xtream://movie/") ->
                "$base/movie/$user/$pass/${rawUri.removePrefix("xtream://movie/")}"
            rawUri.startsWith("xtream://episode/") ->
                "$base/series/$user/$pass/${rawUri.removePrefix("xtream://episode/")}"
            else -> rawUri
        }
    }

    override suspend fun fetchEpg(config: SourceConfig): EpgDocument? {
        val c = require(config)
        val url = "${base(c)}/xmltv.php?${authQuery(c)}"
        val xml = http.getText(url, maxBytes = 64 * 1024 * 1024)
        if (!xml.contains("<tv", ignoreCase = true)) return null
        return XmltvParser.parse(xml)
    }
}
