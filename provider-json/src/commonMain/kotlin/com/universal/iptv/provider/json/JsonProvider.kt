package com.universal.iptv.provider.json

import com.universal.iptv.core.model.AccountSummary
import com.universal.iptv.core.model.Category
import com.universal.iptv.core.model.Channel
import com.universal.iptv.core.model.ContentKind
import com.universal.iptv.core.model.EpisodeInfo
import com.universal.iptv.core.model.JsonConfig
import com.universal.iptv.core.model.JsonSchema
import com.universal.iptv.core.model.PlaylistType
import com.universal.iptv.core.model.ProviderException
import com.universal.iptv.core.model.SeriesInfo
import com.universal.iptv.core.model.SourceConfig
import com.universal.iptv.core.model.SourceProvider
import com.universal.iptv.core.model.UrlUtils
import com.universal.iptv.core.model.XmltvParser
import com.universal.iptv.core.network.HttpEngine
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * Generic JSON playlist adapter. Plays any REST endpoint that returns a JSON
 * array (or an object containing an array) of stream entries, mapped through
 * a configurable [JsonSchema] path map.
 */
class JsonProvider(private val http: HttpEngine) : SourceProvider {

    override val type: PlaylistType = PlaylistType.JSON

    private fun require(config: SourceConfig): JsonConfig =
        config as? JsonConfig ?: throw ProviderException("JSON provider requires a JSON configuration")

    private fun headers(c: JsonConfig): Map<String, String> = buildMap {
        putAll(c.headers)
        c.apiKey?.takeIf { it.isNotBlank() }?.let { put("X-API-Key", it) }
        c.bearerToken?.takeIf { it.isNotBlank() }?.let { put("Authorization", "Bearer $it") }
    }

    private suspend fun loadText(c: JsonConfig): String {
        c.content?.takeIf { it.isNotBlank() }?.let { return it }
        if (!UrlUtils.isValidHttpUrl(c.url)) throw ProviderException("Enter a valid JSON playlist URL")
        return http.getText(c.url, headers(c))
    }

    private fun parseRoot(text: String): JsonElement {
        val trimmed = text.trim().removePrefix("\uFEFF")
        if (trimmed.isEmpty()) throw ProviderException("JSON playlist response was empty")
        return runCatching { Json.parseToJsonElement(trimmed) }
            .getOrElse { throw ProviderException("Response is not valid JSON") }
    }

    private fun itemsOf(root: JsonElement, schema: JsonSchema): List<JsonObject> {
        val node = navigate(root, schema.items)
        val arr = when (node) {
            is JsonArray -> node
            is JsonObject -> {
                // Common fallback when the configured path is absent.
                firstArray(node) ?: JsonArray(emptyList())
            }
            null -> firstArrayDeep(root) ?: JsonArray(emptyList())
            else -> JsonArray(emptyList())
        }
        return arr.mapNotNull { it as? JsonObject }
    }

    private fun firstArray(obj: JsonObject): JsonArray? =
        obj.values.firstOrNull { it is JsonArray && it.isNotEmpty() } as? JsonArray

    private fun firstArrayDeep(el: JsonElement): JsonArray? = when (el) {
        is JsonObject -> firstArray(el) ?: el.values.firstNotNullOfOrNull { firstArrayDeep(it) }
        is JsonArray -> el
        else -> null
    }

    private fun navigate(root: JsonElement, path: String): JsonElement? {
        val clean = path.trim().removePrefix("$.").removeSuffix("[]").trim('.')
        if (clean.isEmpty()) return root
        var current: JsonElement? = root
        for (part in clean.split('.')) {
            if (part.isEmpty()) continue
            val key = part.removeSuffix("[]")
            current = when (val c = current) {
                is JsonObject -> c[key]
                is JsonArray -> c.firstOrNull()?.let { (it as? JsonObject)?.get(key) }
                else -> null
            } ?: return null
        }
        return current
    }

    private fun JsonObject.field(path: String): String? {
        if (path.isBlank()) return null
        return when (val el = navigate(this, path)) {
            is JsonPrimitive -> el.contentOrNull?.takeIf { it.isNotBlank() && it != "null" }
            else -> null
        }
    }

    private fun resolveUrl(baseUrl: String, raw: String?): String? {
        val v = raw?.trim().orEmpty()
        if (v.isEmpty()) return null
        if (v.startsWith("http://", ignoreCase = true) || v.startsWith("https://", ignoreCase = true)) return v
        if (v.startsWith("//")) return baseUrl.substringBefore("//") + v
        val base = UrlUtils.normalizeBase(baseUrl)
        return if (v.startsWith("/")) "$base$v" else "$base/$v"
    }

    private fun lookup(obj: JsonObject, primary: String, vararg fallbacks: String): String? =
        obj.field(primary) ?: fallbacks.firstNotNullOfOrNull { obj.field(it) }

    private suspend fun loadEntries(c: JsonConfig): List<JsonObject> {
        val root = parseRoot(loadText(c))
        return itemsOf(root, c.schema)
    }

    private fun toChannel(c: JsonConfig, obj: JsonObject, index: Int): Channel? {
        val s = c.schema
        val name = lookup(obj, s.name, "title", "channel_name", "label")
            ?: return null
        val url = resolveUrl(c.url, lookup(obj, s.url, "stream_url", "link", "source", "file"))
            ?: return null
        val category = lookup(obj, s.category, "category_name") ?: lookup(obj, s.group, "group_title")
        val logo = resolveUrl(c.url, lookup(obj, s.logo, "logo_url", "icon", "image", "poster"))
        val id = lookup(obj, "id", "stream_id", "external_id")
        return Channel(
            externalId = id ?: url,
            name = name,
            streamUrl = url,
            logoUrl = logo,
            categoryId = category,
            categoryName = category,
            channelNumber = lookup(obj, "number", "channel_number", "num")?.toIntOrNull(),
            tvgId = lookup(obj, "tvg_id", "epg_channel_id", "xmltv_id"),
            tvgName = lookup(obj, "tvg_name") ?: name,
            description = lookup(obj, s.description, "plot", "desc", "overview"),
            rating = lookup(obj, "rating", "vote_average")?.toDoubleOrNull(),
            year = lookup(obj, "year", "release_year")?.take(4)?.toIntOrNull(),
            extraAttrs = buildMap {
                lookup(obj, "type", "kind", "content_type")?.let { put("contentType", it.uppercase()) }
            }
        )
    }

    private fun channelKind(obj: JsonObject): ContentKind {
        val t = lookup(obj, "type", "kind", "content_type", "media_type")?.uppercase().orEmpty()
        return when {
            t.contains("MOVIE") || t.contains("VOD") || t == "FILM" -> ContentKind.MOVIE
            t.contains("SERIES") || t.contains("SHOW") -> ContentKind.SERIES
            else -> ContentKind.LIVE
        }
    }

    // ---- SourceProvider ----------------------------------------------------

    override suspend fun validate(config: SourceConfig): AccountSummary {
        val c = require(config)
        val entries = loadEntries(c)
        return AccountSummary(
            provider = "JSON Playlist",
            status = "OK",
            accountId = c.url.takeIf { it.isNotBlank() }?.let { hostOf(it) },
            extra = buildMap {
                put("items", entries.size.toString())
                put("source", if (c.content != null) "local" else "remote")
            }
        )
    }

    override suspend fun fetchCategories(config: SourceConfig, kind: ContentKind): List<Category> {
        val c = require(config)
        val entries = loadEntries(c)
        val names = entries
            .filter { channelKind(it) == kind }
            .mapNotNull { lookup(it, c.schema.category, "category_name") ?: lookup(it, c.schema.group, "group_title") }
            .filter { it.isNotBlank() }
            .distinct()
        return names.map { Category(id = it, name = it, kind = kind) }
    }

    override suspend fun fetchLive(config: SourceConfig, onProgress: (Int) -> Unit): List<Channel> {
        val c = require(config)
        val entries = loadEntries(c)
        val out = ArrayList<Channel>(entries.size)
        for ((i, obj) in entries.withIndex()) {
            if (channelKind(obj) != ContentKind.LIVE) continue
            toChannel(c, obj, i)?.let { out.add(it) }
            if (out.size % 200 == 0) onProgress(out.size)
        }
        onProgress(out.size)
        return out
    }

    override suspend fun fetchMovies(config: SourceConfig, onProgress: (Int) -> Unit): List<Channel> {
        val c = require(config)
        val entries = loadEntries(c)
        val out = ArrayList<Channel>()
        for ((i, obj) in entries.withIndex()) {
            if (channelKind(obj) != ContentKind.MOVIE) continue
            toChannel(c, obj, i)?.let { out.add(it) }
        }
        onProgress(out.size)
        return out
    }

    override suspend fun fetchSeries(config: SourceConfig, onProgress: (Int) -> Unit): List<SeriesInfo> {
        val c = require(config)
        val entries = loadEntries(c)
        val out = ArrayList<SeriesInfo>()
        for ((i, obj) in entries.withIndex()) {
            if (channelKind(obj) != ContentKind.SERIES) continue
            val s = c.schema
            val name = lookup(obj, s.name, "title") ?: continue
            val id = lookup(obj, "id", "series_id", "external_id") ?: name
            out.add(
                SeriesInfo(
                    externalId = id,
                    name = name,
                    coverUrl = resolveUrl(c.url, lookup(obj, s.logo, "poster", "image", "cover")),
                    categoryId = lookup(obj, s.category, "category_name"),
                    categoryName = lookup(obj, s.category, "category_name"),
                    description = lookup(obj, s.description, "plot", "overview"),
                    rating = lookup(obj, "rating", "vote_average")?.toDoubleOrNull(),
                    year = lookup(obj, "year", "release_year")?.take(4)?.toIntOrNull()
                )
            )
        }
        onProgress(out.size)
        return out
    }

    override suspend fun fetchEpisodes(config: SourceConfig, series: SeriesInfo): List<EpisodeInfo> {
        val c = require(config)
        val entries = loadEntries(c)
        val match = entries.firstOrNull {
            (lookup(it, "id", "series_id", "external_id") ?: lookup(it, c.schema.name, "title")) == series.externalId
        } ?: return emptyList()
        val eps = match["episodes"] as? JsonArray ?: return emptyList()
        return eps.mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            val url = resolveUrl(c.url, lookup(obj, c.schema.url, "stream_url", "url", "link"))
                ?: return@mapNotNull null
            val epNum = lookup(obj, "episode", "episode_number", "episode_num")?.toIntOrNull() ?: return@mapNotNull null
            EpisodeInfo(
                externalId = lookup(obj, "id", "episode_id") ?: "${series.externalId}-$epNum",
                seasonNumber = lookup(obj, "season", "season_number")?.toIntOrNull() ?: 1,
                episodeNumber = epNum,
                title = lookup(obj, "title", "name") ?: "Episode $epNum",
                streamUrl = url,
                durationSec = lookup(obj, "duration", "duration_sec")?.toLongOrNull(),
                description = lookup(obj, c.schema.description, "plot", "overview"),
                logoUrl = resolveUrl(c.url, lookup(obj, c.schema.logo, "still", "image"))
            )
        }.sortedWith(compareBy({ it.seasonNumber }, { it.episodeNumber }))
    }

    override suspend fun fetchEpg(config: SourceConfig): com.universal.iptv.core.model.EpgDocument? {
        val c = require(config)
        val url = c.epgUrl?.takeIf { it.isNotBlank() } ?: return null
        val xml = http.getText(url, headers(c), maxBytes = 64 * 1024 * 1024)
        if (!xml.contains("<tv", ignoreCase = true)) return null
        return XmltvParser.parse(xml)
    }

    private fun hostOf(url: String): String {
        val noScheme = url.substringAfter("://", url)
        return noScheme.substringBefore('/').substringBefore('?')
    }
}
