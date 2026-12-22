package com.universal.iptv.provider.stalker

import com.universal.iptv.core.model.AccountSummary
import com.universal.iptv.core.model.Category
import com.universal.iptv.core.model.Channel
import com.universal.iptv.core.model.ContentKind
import com.universal.iptv.core.model.EpisodeInfo
import com.universal.iptv.core.model.PlaylistType
import com.universal.iptv.core.model.ProviderException
import com.universal.iptv.core.model.SeriesInfo
import com.universal.iptv.core.model.SourceConfig
import com.universal.iptv.core.model.SourceProvider
import com.universal.iptv.core.model.StalkerConfig
import com.universal.iptv.core.model.UrlUtils
import com.universal.iptv.core.network.HttpEngine
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * Best-effort MAG / Stalker middleware client: handshake → token → profile →
 * categories → ordered list (parallel pages) → create_link. Stalker portals
 * vary by provider, so the handshake walks common endpoint paths and the first
 * one that returns a token is reused for the session.
 */
class StalkerProvider(private val http: HttpEngine) : SourceProvider {

    override val type: PlaylistType = PlaylistType.MAC_PORTAL

    private enum class Section(val type: String) {
        LIVE("itv"),
        VOD("vod"),
        SERIES("series")
    }

    private data class Session(val endpoint: String, val mac: String, val token: String)

    private data class PageResult(val items: JsonArray, val totalItems: Int, val maxPageItems: Int)

    private val sessionCache = mutableMapOf<String, Session>()
    private val sessionMutex = Mutex()

    private fun require(config: SourceConfig): StalkerConfig =
        config as? StalkerConfig ?: throw ProviderException("Stalker provider requires a MAC portal configuration")

    fun normalizeMac(mac: String): String {
        val cleaned = mac.trim().uppercase().replace('-', ':').replace(' ', ':')
        val hex = cleaned.replace(":", "").filter { it in '0'..'9' || it in 'A'..'F' }
        return if (hex.length == 12) hex.chunked(2).joinToString(":") else cleaned
    }

    // ---- session / protocol ------------------------------------------------

    private suspend fun session(config: StalkerConfig): Session {
        val mac = normalizeMac(config.mac)
        val key = "${config.portalUrl.trim()}|$mac"
        return sessionMutex.withLock {
            sessionCache[key]?.let { return@withLock it }
            var found: Session? = null
            for (endpoint in candidateLoadUrls(config.portalUrl)) {
                found = handshakeAt(endpoint, mac)
                if (found != null) break
            }
            val s = found
                ?: throw ProviderException("Failed to connect to the portal — check the URL, MAC authorization and network")
            sessionCache[key] = s
            s
        }
    }

    private suspend fun handshakeAt(endpoint: String, mac: String): Session? = runCatching {
        val url = "$endpoint?type=stb&action=handshake&token=&prehash=false&JsHttpRequest=1-xml"
        val json = parseJson(http.getText(url, baseHeaders(mac, endpoint))) ?: return@runCatching null
        val js = (json as? JsonObject)?.get("js") as? JsonObject
        val token = js.str("token").orEmpty()
            .ifBlank { json.str("token").orEmpty() }
            .ifBlank { js.str("auth").orEmpty() }
        if (token.isBlank() || token == "null") return@runCatching null
        val session = Session(endpoint, mac, token)
        // Real MAG clients authorize the token via get_profile before listing.
        runCatching { profileText(session) }
        session
    }.getOrNull()

    private suspend fun profileText(session: Session): String {
        val url = "${session.endpoint}?type=stb&action=get_profile&hd=1&token=${session.token}&JsHttpRequest=1-xml"
        return http.getText(url, authHeaders(session))
    }

    private suspend fun api(session: Session, extraPath: String): String =
        http.getText("${session.endpoint}?$extraPath&token=${session.token}&JsHttpRequest=1-xml", authHeaders(session))

    // ---- SourceProvider ----------------------------------------------------

    override suspend fun validate(config: SourceConfig): AccountSummary {
        val c = require(config)
        val mac = normalizeMac(c.mac)
        if (mac.length != 17) throw ProviderException("Enter a valid MAC address (e.g. 00:1A:79:AA:BB:CC)")
        val s = session(c)
        val profile = parseJson(runCatching { profileText(s) }.getOrDefault("")) as? JsonObject
            ?: throw ProviderException("Portal handshake succeeded but profile request failed")
        val js = (profile["js"] as? JsonObject) ?: profile
        val mainInfo = runCatching {
            parseJson(api(s, "type=account_info&action=get_main_info"))
        }.getOrNull()
        val mainJs = (mainInfo as? JsonObject)?.get("js") as? JsonObject ?: mainInfo as? JsonObject

        fun field(key: String): String =
            (js?.str(key) ?: "").ifBlank { mainJs?.str(key).orEmpty() }

        val blocked = (js?.str("blocked") == "1")
        val expiry = parseEpoch(field("phone").ifBlank { field("expire_billing_date") }.ifBlank { field("end_date") })
        return AccountSummary(
            provider = "MAC Portal",
            status = if (blocked) "Blocked" else field("status").ifBlank { "Active" },
            accountId = mac,
            expiresAtEpochSec = expiry,
            maxConnections = field("max_connections").toIntOrNull(),
            extra = buildMap {
                put("endpoint", s.endpoint)
                field("name").takeIf { it.isNotBlank() }?.let { put("name", it) }
                field("version").takeIf { it.isNotBlank() }?.let { put("portalVersion", it) }
            }
        )
    }

    override suspend fun fetchCategories(config: SourceConfig, kind: ContentKind): List<Category> {
        val c = require(config)
        val s = session(c)
        return when (kind) {
            ContentKind.LIVE -> genres(s).filter { it.first != "*" }
                .ifEmpty { genres(s) }
                .map { (id, name) -> Category(id, name, ContentKind.LIVE) }
            ContentKind.MOVIE -> categories(Section.VOD, s).map { (id, name) -> Category(id, name, ContentKind.MOVIE) }
            ContentKind.SERIES -> categories(Section.SERIES, s).map { (id, name) -> Category(id, name, ContentKind.SERIES) }
        }
    }

    override suspend fun fetchLive(config: SourceConfig, onProgress: (Int) -> Unit): List<Channel> {
        val c = require(config)
        val s = session(c)
        val cats = genres(s)
        val items = collectItems(s, Section.LIVE, preferNamed(cats), MAX_ITEMS, onProgress)
        return items.mapNotNull { (categoryName, item) ->
            val rawCmd = item.str("cmd")
            val id = item.str("id")
            if (rawCmd.isNullOrBlank() && id.isNullOrBlank()) return@mapNotNull null
            val cmd = cleanCmd(rawCmd.orEmpty()).ifBlank {
                if (!id.isNullOrBlank()) "http://localhost/ch/${id}_" else ""
            }
            Channel(
                externalId = id,
                name = item.str("name") ?: item.str("title") ?: "Channel",
                streamUrl = cmd,
                logoUrl = item.str("logo") ?: item.str("favicon") ?: item.str("screenshot_uri"),
                categoryName = categoryName,
                channelNumber = item.str("number")?.toIntOrNull(),
                tvgId = item.str("xmltv_id")?.takeIf { it.isNotBlank() },
                tvgName = item.str("name"),
                extraAttrs = mapOf(
                    "portal" to s.endpoint,
                    "mac" to s.mac,
                    "cmd" to cmd,
                    "contentType" to "LIVE"
                )
            )
        }
    }

    override suspend fun fetchMovies(config: SourceConfig, onProgress: (Int) -> Unit): List<Channel> {
        val c = require(config)
        val s = session(c)
        val cats = categories(Section.VOD, s)
        if (cats.isEmpty()) return emptyList()
        val items = collectItems(s, Section.VOD, cats, MAX_ITEMS, onProgress)
        return items.mapNotNull { (categoryName, item) ->
            val cmd = cleanCmd(item.str("cmd").orEmpty())
            val id = item.str("id")
            if (cmd.isBlank() && id.isNullOrBlank()) return@mapNotNull null
            Channel(
                externalId = id,
                name = item.str("name") ?: item.str("o_name") ?: "Movie",
                streamUrl = cmd.ifBlank { "http://localhost/ch/${id}_" },
                logoUrl = item.str("screenshot_uri") ?: item.str("cover") ?: item.str("pic"),
                categoryName = categoryName,
                description = item.str("description") ?: item.str("descr"),
                rating = item.str("rating_imdb")?.toDoubleOrNull() ?: item.str("rating")?.toDoubleOrNull(),
                year = item.str("year")?.take(4)?.toIntOrNull(),
                durationSec = item.str("time")?.toLongOrNull(),
                extraAttrs = mapOf(
                    "portal" to s.endpoint,
                    "mac" to s.mac,
                    "cmd" to cmd,
                    "contentType" to "VOD"
                )
            )
        }
    }

    override suspend fun fetchSeries(config: SourceConfig, onProgress: (Int) -> Unit): List<SeriesInfo> {
        val c = require(config)
        val s = session(c)
        val cats = categories(Section.SERIES, s)
        if (cats.isEmpty()) return emptyList()
        val items = collectItems(s, Section.SERIES, cats, MAX_ITEMS, onProgress)
        return items.mapNotNull { (categoryName, item) ->
            val id = item.str("id") ?: return@mapNotNull null
            SeriesInfo(
                externalId = id,
                name = item.str("name") ?: item.str("o_name") ?: "Series",
                coverUrl = item.str("screenshot_uri") ?: item.str("cover") ?: item.str("pic"),
                categoryName = categoryName,
                description = item.str("description") ?: item.str("descr"),
                rating = item.str("rating_imdb")?.toDoubleOrNull() ?: item.str("rating")?.toDoubleOrNull(),
                year = item.str("year")?.take(4)?.toIntOrNull(),
                extraAttrs = mapOf("portal" to s.endpoint, "mac" to s.mac)
            )
        }.distinctBy { it.externalId }
    }

    override suspend fun fetchEpisodes(config: SourceConfig, series: SeriesInfo): List<EpisodeInfo> {
        val c = require(config)
        val s = session(c)
        val out = ArrayList<EpisodeInfo>()
        // Stalker exposes series seasons as ordered lists under movie_id; the
        // first page with season_id=0 lists seasons (or episodes directly).
        val firstPage = runCatching {
            orderedPage(s, "type=series&action=get_ordered_list&movie_id=${series.externalId}&season_id=0&episode_id=0&episode_number=0")
        }.getOrNull() ?: return emptyList()

        val firstItems = firstPage.items.mapNotNull { it as? JsonObject }
        if (firstItems.any { !it.str("cmd").isNullOrBlank() }) {
            out.addAll(mapEpisodes(firstItems, series.externalId))
            return out.sortedWith(compareBy({ it.seasonNumber }, { it.episodeNumber }))
        }
        // Otherwise the list holds seasons: fetch each season's episodes.
        val seasonIds = firstItems.mapNotNull { it.str("id") ?: it.str("season_id") }
        for (seasonId in seasonIds) {
            val page = runCatching {
                orderedPage(s, "type=series&action=get_ordered_list&movie_id=${series.externalId}&season_id=$seasonId&episode_id=0&episode_number=0")
            }.getOrNull() ?: continue
            val eps = page.items.mapNotNull { it as? JsonObject }
            out.addAll(mapEpisodes(eps, series.externalId, defaultSeason = seasonId.toIntOrNull()))
        }
        return out.sortedWith(compareBy({ it.seasonNumber }, { it.episodeNumber }))
    }

    private fun mapEpisodes(items: List<JsonObject>, seriesId: String, defaultSeason: Int? = null): List<EpisodeInfo> =
        items.mapNotNull { item ->
            val cmd = cleanCmd(item.str("cmd").orEmpty())
            val name = item.str("name") ?: item.str("title") ?: return@mapNotNull null
            if (cmd.isBlank()) return@mapNotNull null
            EpisodeInfo(
                externalId = item.str("id") ?: "$seriesId-${item.str("series_number") ?: name}",
                seasonNumber = item.str("season_number")?.toIntOrNull()
                    ?: item.str("season_id")?.toIntOrNull()
                    ?: item.str("series_number")?.toIntOrNull()
                    ?: defaultSeason ?: 1,
                episodeNumber = item.str("episode_number")?.toIntOrNull()
                    ?: item.str("series_number")?.toIntOrNull() ?: 1,
                title = name,
                streamUrl = cmd,
                durationSec = item.str("time")?.toLongOrNull(),
                description = item.str("description") ?: item.str("descr"),
                logoUrl = item.str("screenshot_uri"),
                extraAttrs = mapOf("cmd" to cmd)
            )
        }

    override suspend fun resolveStream(config: SourceConfig, channel: Channel): String {
        val c = require(config)
        val cleaned = cleanCmd(channel.streamUrl)
        if (cleaned.isBlank()) return cleaned
        if (cleaned.startsWith("http", ignoreCase = true) && !cleaned.contains("localhost", ignoreCase = true)) {
            return cleaned
        }
        val s = session(c)
        val contentType = channel.extraAttrs["contentType"] ?: "LIVE"
        val section = when (contentType) {
            "VOD" -> Section.VOD
            "SERIES" -> Section.SERIES
            else -> Section.LIVE
        }
        return resolveLink(s, section, cleaned)
            ?: throw ProviderException("Portal did not return a playable link — the stream may be unavailable")
    }

    override suspend fun resolveEpisodeUri(config: SourceConfig, rawUri: String): String {
        val c = require(config)
        val cleaned = cleanCmd(rawUri)
        if (cleaned.startsWith("http", ignoreCase = true) && !cleaned.contains("localhost", ignoreCase = true)) {
            return cleaned
        }
        val s = session(c)
        return resolveLink(s, Section.SERIES, cleaned)
            ?: throw ProviderException("Portal did not return a playable link — the episode may be unavailable")
    }

    // ---- protocol internals ------------------------------------------------

    private suspend fun genres(session: Session): List<Pair<String, String>> =
        runCatching {
            val json = parseJson(api(session, "type=itv&action=get_genres")) ?: return@runCatching emptyList()
            val arr = arrayOf(json)
            (0 until arr.length).mapNotNull { i ->
                val g = arr[i] as? JsonObject ?: return@mapNotNull null
                val id = g.str("id") ?: g.str("category_id") ?: return@mapNotNull null
                val title = g.str("title") ?: g.str("name") ?: "Uncategorized"
                id to title
            }
        }.getOrDefault(emptyList())

    private suspend fun categories(section: Section, session: Session): List<Pair<String, String>> =
        runCatching {
            val json = parseJson(api(session, "type=${section.type}&action=get_categories")) ?: return@runCatching emptyList()
            val arr = arrayOf(json)
            (0 until arr.length).mapNotNull { i ->
                val g = arr[i] as? JsonObject ?: return@mapNotNull null
                val id = g.str("id") ?: g.str("category_id") ?: return@mapNotNull null
                val title = g.str("title") ?: g.str("name") ?: g.str("category_name") ?: "Uncategorized"
                id to title
            }
        }.getOrDefault(emptyList())

    private fun arrayOf(json: JsonElement): JsonArray = when (json) {
        is JsonArray -> json
        is JsonObject -> {
            val js = json["js"]
            when (js) {
                is JsonArray -> js
                is JsonObject -> js["data"] as? JsonArray ?: js["js"] as? JsonArray ?: JsonArray(emptyList())
                else -> json["data"] as? JsonArray ?: JsonArray(emptyList())
            }
        }
        else -> JsonArray(emptyList())
    }

    private fun preferNamed(categories: List<Pair<String, String>>): List<Pair<String, String>> {
        val named = categories.filter { it.first != "*" }
        return named.ifEmpty { categories.ifEmpty { listOf("*" to "All") } }
    }

    private suspend fun collectItems(
        session: Session,
        section: Section,
        categories: List<Pair<String, String>>,
        maxItems: Int,
        onProgress: ((Int) -> Unit)?
    ): List<Pair<String, JsonObject>> = coroutineScope {
        val semaphore = Semaphore(PAGE_CONCURRENCY)
        val groups = categories.map { (categoryId, categoryTitle) ->
            async {
                val rows = ArrayList<JsonObject>()
                for (items in orderedPages(session, section, categoryId, semaphore)) {
                    for (el in items) {
                        val obj = el as? JsonObject ?: continue
                        rows.add(obj)
                    }
                    onProgress?.invoke(rows.size)
                }
                rows
            }
        }.awaitAll()
        val totalProgress = intArrayOf(0)
        val out = ArrayList<Pair<String, JsonObject>>()
        val seen = HashSet<String>()
        outer@ for ((index, rows) in groups.withIndex()) {
            val title = categories[index].second
            for (row in rows) {
                if (out.size >= maxItems) break@outer
                val key = row.str("cmd")?.let { cleanCmd(it) }?.ifBlank { null }
                    ?: row.str("id")?.let { "id:$it" }
                    ?: row.str("name") ?: continue
                if (seen.add(key)) out.add(title to row)
            }
            totalProgress[0] += rows.size
        }
        onProgress?.invoke(totalProgress[0])
        out
    }

    private suspend fun orderedPages(
        session: Session,
        section: Section,
        categoryId: String,
        semaphore: Semaphore
    ): List<JsonArray> = coroutineScope {
        val categoryParam = if (section == Section.LIVE) "genre" else "category"
        val base = "type=${section.type}&action=get_ordered_list&$categoryParam=$categoryId"
        val sort = if (section == Section.LIVE) "number" else "added"
        val first = semaphore.withPermit {
            orderedPageWithRetry(session, "$base&p=1&sortby=$sort&fav=0&hd=0&not_ended=0")
        } ?: return@coroutineScope emptyList()
        val pages = ArrayList<JsonArray>().apply { add(first.items) }
        if (first.totalItems > 0 && first.maxPageItems > 0) {
            val lastPage = ((first.totalItems + first.maxPageItems - 1) / first.maxPageItems).coerceIn(1, MAX_PAGES)
            var start = 2
            while (start <= lastPage) {
                val end = minOf(lastPage, start + PAGE_FETCH_CHUNK - 1)
                val batch = (start..end).map { page ->
                    async {
                        semaphore.withPermit {
                            orderedPageWithRetry(session, "$base&p=$page&sortby=$sort&fav=0&hd=0&not_ended=0")?.items
                        }
                    }
                }.awaitAll()
                batch.filterNotNull().forEach { pages.add(it) }
                start = end + 1
            }
        } else {
            var page = 2
            while (page <= MAX_PAGES) {
                val items = semaphore.withPermit {
                    orderedPageWithRetry(session, "$base&p=$page&sortby=$sort&fav=0&hd=0&not_ended=0")
                }?.items
                if (items == null || items.isEmpty()) break
                pages.add(items)
                page++
            }
        }
        pages
    }

    private suspend fun orderedPageWithRetry(session: Session, query: String): PageResult? =
        orderedPage(session, query) ?: orderedPage(session, query)

    private suspend fun orderedPage(session: Session, query: String): PageResult? = runCatching {
        val json = parseJson(api(session, query)) ?: return@runCatching null
        val js = (json as? JsonObject)?.get("js") as? JsonObject
        val arr = js?.get("data") as? JsonArray
            ?: (json as? JsonObject)?.get("data") as? JsonArray
            ?: (json as? JsonArray)
            ?: return@runCatching null
        PageResult(
            items = arr,
            totalItems = js.str("total_items")?.toIntOrNull() ?: 0,
            maxPageItems = js.str("max_page_items")?.toIntOrNull() ?: arr.size.coerceAtLeast(1)
        )
    }.getOrNull()

    private suspend fun resolveLink(session: Session, section: Section, cmd: String): String? {
        val endpoints = linkedSetOf(session.endpoint).apply { addAll(siblingEndpoints(session.endpoint)) }
        for (endpoint in endpoints) {
            val result = runCatching {
                val url = "$endpoint?type=${section.type}&action=create_link&cmd=${UrlUtils.encodeComponent(cmd)}" +
                    "&series=&forced_storage=0&disable_ad=0&download=0&token=${session.token}&JsHttpRequest=1-xml"
                val json = parseJson(http.getText(url, authHeaders(session))) ?: return@runCatching null
                val js = (json as? JsonObject)?.get("js") as? JsonObject
                val raw = js.str("cmd").orEmpty()
                    .ifBlank { js.str("StreamingURL").orEmpty() }
                    .ifBlank { js.str("url").orEmpty() }
                    .ifBlank { json.str("cmd").orEmpty() }
                val resolved = cleanCmd(raw)
                resolved.takeIf { it.startsWith("http", ignoreCase = true) }
            }.getOrNull()
            if (result != null) return result
        }
        return null
    }

    // ---- helpers -----------------------------------------------------------

    private fun JsonElement?.str(key: String): String? {
        val obj = this as? JsonObject ?: return null
        return when (val el = obj[key]) {
            is JsonPrimitive -> el.contentOrNull?.takeIf { it.isNotBlank() && it != "null" }
            else -> null
        }
    }

    private fun parseJson(body: String): JsonElement? {
        val trimmed = body.trim().removePrefix("\uFEFF")
        val start = trimmed.indexOf('{')
        val arrStart = trimmed.indexOf('[')
        val from = when {
            start < 0 -> arrStart
            arrStart < 0 -> start
            else -> minOf(start, arrStart)
        }
        if (from < 0) return null
        val endObj = trimmed.lastIndexOf('}')
        val endArr = trimmed.lastIndexOf(']')
        val end = maxOf(endObj, endArr)
        val slice = if (end > from) trimmed.substring(from, end + 1) else trimmed.substring(from)
        return runCatching { Json.parseToJsonElement(slice) }.getOrNull()
    }

    private fun cleanCmd(cmd: String): String {
        var value = cmd.trim()
        for (prefix in listOf("ffmpeg ", "ffrt3 ", "ffrt2 ", "ffrt ", "auto ", "mpv ")) {
            if (value.startsWith(prefix, ignoreCase = true)) {
                value = value.substring(prefix.length).trim()
                break
            }
        }
        return value
    }

    private fun parseEpoch(raw: String): Long? {
        val v = raw.trim()
        if (v.isEmpty()) return null
        v.toLongOrNull()?.let { return if (it > 0) it else null }
        // "yyyy-MM-dd HH:mm:ss" — convert manually (no date APIs in common code).
        if (v.length >= 10 && v[4] == '-' && v[7] == '-') {
            val y = v.substring(0, 4).toIntOrNull() ?: return null
            val m = v.substring(5, 7).toIntOrNull() ?: return null
            val d = v.substring(8, 10).toIntOrNull() ?: return null
            val h = v.substring(11, 13).toIntOrNull() ?: 0
            val min = v.substring(14, 16).toIntOrNull() ?: 0
            val s = v.substring(17, 19).toIntOrNull() ?: 0
            val days = daysFromCivil(y, m, d)
            return days * 86_400L + h * 3600L + min * 60L + s
        }
        return null
    }

    private fun daysFromCivil(year: Int, month: Int, day: Int): Long {
        val y = if (month <= 2) year - 1 else year
        val era = (if (y >= 0) y else y - 399) / 400
        val yoe = y - era * 400
        val mp = (month + 9) % 12
        val doy = (153 * mp + 2) / 5 + day - 1
        val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
        return era * 146097L + doe - 719468L
    }

    private fun baseHeaders(mac: String, endpoint: String): Map<String, String> = mapOf(
        "User-Agent" to MAG_UA,
        "X-User-Agent" to "Model: MAG250; Link: Ethernet",
        "Cookie" to "mac=$mac; stb_lang=en; timezone=GMT",
        "Referer" to refererOf(endpoint),
        "Accept" to "*/*"
    )

    private fun authHeaders(session: Session): Map<String, String> = mapOf(
        "User-Agent" to MAG_UA,
        "X-User-Agent" to "Model: MAG250; Link: Ethernet",
        "Cookie" to "mac=${session.mac}; stb_lang=en; timezone=GMT; token=${session.token}",
        "Referer" to refererOf(session.endpoint),
        "Authorization" to "Bearer ${session.token}",
        "Accept" to "*/*"
    )

    private fun refererOf(endpoint: String): String {
        val noQuery = endpoint.substringBefore('?')
        val schemeEnd = noQuery.indexOf("://")
        if (schemeEnd < 0) return endpoint
        val pathStart = noQuery.indexOf('/', schemeEnd + 3)
        if (pathStart < 0) return "$noQuery/"
        val dir = noQuery.substring(0, pathStart + 1)
        return dir
    }

    private fun siblingEndpoints(endpoint: String): List<String> {
        val path = endpoint.substringBefore('?')
        return when {
            path.endsWith("/load.php") -> listOf(path.removeSuffix("/load.php") + "/portal.php")
            path.endsWith("/portal.php") -> listOf(path.removeSuffix("/portal.php") + "/load.php")
            else -> emptyList()
        }
    }

    /** Ordered list of candidate handshake endpoints for a user-supplied portal URL. */
    fun candidateLoadUrls(input: String): List<String> {
        val raw = input.trim().substringBefore('?').substringBefore('#')
        if (raw.isEmpty()) return emptyList()
        val withScheme = UrlUtils.normalizeBase(raw)
        val schemeEnd = withScheme.indexOf("://")
        if (schemeEnd < 0) return emptyList()
        val scheme = withScheme.substring(0, schemeEnd)
        val afterScheme = withScheme.substring(schemeEnd + 3)
        val slashIdx = afterScheme.indexOf('/')
        val authority = if (slashIdx < 0) afterScheme else afterScheme.substring(0, slashIdx)
        if (authority.isBlank()) return emptyList()
        val origin = "$scheme://$authority"
        val basePath = (if (slashIdx < 0) "" else afterScheme.substring(slashIdx + 1)).trim('/')
        val files = listOf("load.php", "portal.php")

        val paths = LinkedHashSet<String>()
        if (basePath.endsWith("load.php") || basePath.endsWith("portal.php")) {
            paths.add("/$basePath")
            val dir = basePath.substringBeforeLast('/', "")
            val sibling = if (basePath.endsWith("load.php")) "portal.php" else "load.php"
            paths.add(if (dir.isEmpty()) "/$sibling" else "/$dir/$sibling")
        } else {
            val dirs = LinkedHashSet<String>()
            if (basePath.isNotEmpty()) dirs.add(basePath)
            dirs.add("")
            dirs.add("c")
            if (basePath.isNotEmpty()) dirs.add("$basePath/server")
            dirs.add("server")
            dirs.add("stalker_portal/server")
            for (d in dirs) {
                for (f in files) {
                    paths.add(if (d.isEmpty()) "/$f" else "/$d/$f")
                }
            }
        }
        return paths.map { origin + it }
    }

    private companion object {
        const val MAG_UA =
            "Mozilla/5.0 (QtEmbedded; U; Linux; C) AppleWebKit/533.3 (KHTML, like Gecko) MAG200 stbapp ver: 2 rev: 250 Safari/533.3"
        const val PAGE_CONCURRENCY = 12
        const val PAGE_FETCH_CHUNK = 64
        const val MAX_PAGES = 500
        const val MAX_ITEMS = 10000
    }
}
