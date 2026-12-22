package com.universal.iptv.core.repository

import androidx.room.withTransaction
import com.universal.iptv.core.model.AccountSummary
import com.universal.iptv.core.model.Category
import com.universal.iptv.core.model.Channel
import com.universal.iptv.core.model.ContentKind
import com.universal.iptv.core.model.EpgDocument
import com.universal.iptv.core.model.JsonConfig
import com.universal.iptv.core.model.JsonSchema
import com.universal.iptv.core.model.M3uConfig
import com.universal.iptv.core.model.PlaylistType
import com.universal.iptv.core.model.ProviderException
import com.universal.iptv.core.model.SeriesInfo
import com.universal.iptv.core.model.SourceConfig
import com.universal.iptv.core.model.SourceProvider
import com.universal.iptv.core.model.StalkerConfig
import com.universal.iptv.core.model.UrlUtils
import com.universal.iptv.core.model.XmltvParser
import com.universal.iptv.core.model.XtreamConfig
import com.universal.iptv.core.provider.ProviderRegistry
import com.universal.iptv.core.vault.CredentialVault
import com.universal.iptv.core.database.AppDatabase
import com.universal.iptv.core.database.CategoryEntity
import com.universal.iptv.core.database.ChannelEntity
import com.universal.iptv.core.database.PlaylistEntity
import com.universal.iptv.core.database.SeriesEntity
import com.universal.iptv.core.database.EpisodeEntity
import com.universal.iptv.core.network.HttpEngine
import com.universal.iptv.core.nowMillis
import com.universal.iptv.provider.stalker.StalkerProvider
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

data class SyncProgress(
    val stage: String,
    val count: Int = 0
)

private data class JsonOptions(
    val headers: Map<String, String> = emptyMap(),
    val apiKey: String? = null,
    val bearerToken: String? = null,
    val schema: JsonSchema = JsonSchema.DEFAULT
)

class PlaylistRepository(
    private val db: AppDatabase,
    private val registry: ProviderRegistry,
    private val vault: CredentialVault,
    private val http: HttpEngine
) {
    private val refreshMutex = Mutex()

    val playlists: Flow<List<PlaylistEntity>> = db.playlistDao().observeAll()

    fun providerFor(type: String): SourceProvider =
        registry.forType(runCatching { PlaylistType.valueOf(type) }.getOrDefault(PlaylistType.CUSTOM))

    // ---- adding playlists --------------------------------------------------

    suspend fun addXtream(name: String, server: String, username: String, password: String): Long {
        val base = UrlUtils.normalizeBase(server.trim())
        if (!UrlUtils.isValidHttpUrl(base)) throw ProviderException("Enter a valid server URL, e.g. http://host:port")
        if (username.isBlank() || password.isBlank()) throw ProviderException("Enter the Xtream username and password")
        val now = nowMillis()
        val id = db.playlistDao().insert(
            PlaylistEntity(
                name = name.ifBlank { username.trim() },
                type = PlaylistType.XTREAM.name,
                source = base,
                username = username.trim(),
                addedAt = now,
                updatedAt = now,
                status = "NEW"
            )
        )
        vault.put(secretKey("xtream_password", id), password)
        return id
    }

    suspend fun addM3u(
        name: String,
        url: String?,
        userAgent: String? = null,
        referer: String? = null,
        localContent: String? = null
    ): Long {
        val normalizedUrl = url?.trim()?.takeIf { it.isNotBlank() }
        if (normalizedUrl == null && localContent.isNullOrBlank()) {
            throw ProviderException("Enter the playlist URL or choose a local file")
        }
        if (normalizedUrl != null && !UrlUtils.isValidHttpUrl(normalizedUrl)) {
            throw ProviderException("Enter a valid playlist URL starting with http:// or https://")
        }
        val now = nowMillis()
        val type = if (normalizedUrl == null) PlaylistType.LOCAL_FILE else PlaylistType.M3U
        val id = db.playlistDao().insert(
            PlaylistEntity(
                name = name.ifBlank { if (type == PlaylistType.LOCAL_FILE) "Local playlist" else "M3U playlist" },
                type = type.name,
                source = normalizedUrl ?: "local",
                addedAt = now,
                updatedAt = now,
                status = "NEW"
            )
        )
        localContent?.let { vault.put(secretKey("local_content", id), it) }
        userAgent?.takeIf { it.isNotBlank() }?.let { vault.put(secretKey("m3u_ua", id), it.trim()) }
        referer?.takeIf { it.isNotBlank() }?.let { vault.put(secretKey("m3u_ref", id), it.trim()) }
        return id
    }

    suspend fun addStalker(name: String, portalUrl: String, mac: String): Long {
        val normalized = portalUrl.trim()
        if (normalized.isBlank()) throw ProviderException("Enter the portal URL")
        val macNorm = (registry.forType(PlaylistType.MAC_PORTAL) as? StalkerProvider)?.normalizeMac(mac)
            ?: mac.trim().uppercase()
        if (macNorm.length != 17) throw ProviderException("Enter a valid MAC address, e.g. 00:1A:79:AA:BB:CC")
        val now = nowMillis()
        val id = db.playlistDao().insert(
            PlaylistEntity(
                name = name.ifBlank { "MAC Portal" },
                type = PlaylistType.MAC_PORTAL.name,
                source = normalized,
                addedAt = now,
                updatedAt = now,
                status = "NEW"
            )
        )
        vault.put(secretKey("stalker_mac", id), macNorm)
        return id
    }

    suspend fun addJson(
        name: String,
        url: String,
        content: String? = null,
        headers: Map<String, String> = emptyMap(),
        apiKey: String? = null,
        bearerToken: String? = null,
        schema: JsonSchema = JsonSchema.DEFAULT
    ): Long {
        val normalized = url.trim()
        if (normalized.isNotBlank() && !UrlUtils.isValidHttpUrl(normalized)) {
            throw ProviderException("Enter a valid JSON endpoint URL starting with http:// or https://")
        }
        if (normalized.isBlank() && content.isNullOrBlank()) throw ProviderException("Enter the JSON endpoint URL")
        val now = nowMillis()
        val id = db.playlistDao().insert(
            PlaylistEntity(
                name = name.ifBlank { "JSON playlist" },
                type = PlaylistType.JSON.name,
                source = normalized.ifBlank { "local" },
                addedAt = now,
                updatedAt = now,
                status = "NEW"
            )
        )
        val options = JsonOptions(headers = headers, apiKey = apiKey?.takeIf { it.isNotBlank() }, bearerToken = bearerToken?.takeIf { it.isNotBlank() }, schema = schema)
        vault.put(secretKey("json_options", id), encodeJsonOptions(options))
        content?.takeIf { it.isNotBlank() }?.let { vault.put(secretKey("json_content", id), it) }
        return id
    }

    // ---- config resolution -------------------------------------------------

    suspend fun configFor(entity: PlaylistEntity): SourceConfig? {
        val id = entity.id
        return when (runCatching { PlaylistType.valueOf(entity.type) }.getOrNull()) {
            PlaylistType.XTREAM -> {
                val password = vault.get(secretKey("xtream_password", id)) ?: return null
                XtreamConfig(
                    server = entity.source.orEmpty(),
                    username = entity.username.orEmpty(),
                    password = password,
                    epgUrl = entity.epgUrl
                )
            }

            PlaylistType.M3U -> M3uConfig(
                url = entity.source,
                epgUrl = entity.epgUrl,
                userAgent = vault.get(secretKey("m3u_ua", id)),
                referer = vault.get(secretKey("m3u_ref", id))
            )

            PlaylistType.LOCAL_FILE -> M3uConfig(
                url = null,
                content = vault.get(secretKey("local_content", id)) ?: return null,
                epgUrl = entity.epgUrl,
                userAgent = vault.get(secretKey("m3u_ua", id)),
                referer = vault.get(secretKey("m3u_ref", id))
            )

            PlaylistType.MAC_PORTAL -> {
                val mac = vault.get(secretKey("stalker_mac", id)) ?: return null
                StalkerConfig(portalUrl = entity.source.orEmpty(), mac = mac, epgUrl = entity.epgUrl)
            }

            PlaylistType.JSON -> {
                val options = decodeJsonOptions(vault.get(secretKey("json_options", id)))
                JsonConfig(
                    url = entity.source.orEmpty(),
                    content = vault.get(secretKey("json_content", id)),
                    epgUrl = entity.epgUrl,
                    headers = options.headers,
                    apiKey = options.apiKey,
                    bearerToken = options.bearerToken,
                    schema = options.schema
                )
            }

            PlaylistType.CUSTOM, null -> M3uConfig(url = entity.source, epgUrl = entity.epgUrl)
        }
    }

    /** HTTP headers required to fetch media/EPG for a config (UA, Referer, API keys). */
    fun sourceHeaders(config: SourceConfig, extraAttrs: Map<String, String> = emptyMap()): Map<String, String> = buildMap {
        when (config) {
            is M3uConfig -> {
                (config.userAgent ?: extraAttrs["userAgent"])?.takeIf { it.isNotBlank() }?.let { put("User-Agent", it) }
                (config.referer ?: extraAttrs["referer"])?.takeIf { it.isNotBlank() }?.let { put("Referer", it) }
            }

            is JsonConfig -> putAll(config.headers)
            else -> Unit
        }
        extraAttrs["userAgent"]?.takeIf { it.isNotBlank() && !containsKey("User-Agent") }?.let { put("User-Agent", it) }
        extraAttrs["referer"]?.takeIf { it.isNotBlank() && !containsKey("Referer") }?.let { put("Referer", it) }
    }

    // ---- validation --------------------------------------------------------

    suspend fun validate(type: PlaylistType, config: SourceConfig): AccountSummary {
        if (type == PlaylistType.MAC_PORTAL) {
            val macNorm = (registry.forType(type) as? StalkerProvider)?.normalizeMac((config as StalkerConfig).mac) ?: ""
            if (macNorm.length != 17) throw ProviderException("Enter a valid MAC address, e.g. 00:1A:79:AA:BB:CC")
            return registry.forType(type).validate((config as StalkerConfig).copy(mac = macNorm))
        }
        return registry.forType(type).validate(config)
    }

    // ---- playlist management ----------------------------------------------

    suspend fun refresh(id: Long, onProgress: (SyncProgress) -> Unit = {}): Result<Unit> =
        runCatching {
            refreshMutex.withLock { refreshInternal(id, onProgress) }
        }

    suspend fun refreshAll(onProgress: (SyncProgress) -> Unit = {}) {
        val list = db.playlistDao().getAllOnce()
        for (item in list) {
            if (!item.enabled) continue
            if (item.autoUpdateMode == "MANUAL") continue
            val age = nowMillis() - item.updatedAt
            val due = when (item.autoUpdateMode) {
                "EVERY_5_MIN" -> age >= 5 * 60_000L
                "EVERY_30_MIN" -> age >= 30 * 60_000L
                "DAILY" -> age >= 24 * 60 * 60_000L
                else -> false
            }
            if (due) refresh(item.id, onProgress)
        }
    }

    private suspend fun refreshInternal(id: Long, onProgress: (SyncProgress) -> Unit) {
        val dao = db.playlistDao()
        val entity = dao.getById(id) ?: throw ProviderException("Playlist not found")
        val type = runCatching { PlaylistType.valueOf(entity.type) }.getOrDefault(PlaylistType.CUSTOM)
        val provider = registry.forType(type)
        val config = configFor(entity)
            ?: throw ProviderException("Saved credentials are missing — remove and add the playlist again")
        dao.update(entity.copy(status = "IMPORTING", statusMessage = null, updatedAt = nowMillis()))
        try {
            onProgress(SyncProgress("Checking source"))
            val live = provider.fetchLive(config) { n -> onProgress(SyncProgress("Importing live channels", n)) }
            val liveCats = provider.fetchCategories(config, ContentKind.LIVE)
                .ifEmpty { deriveCategories(live, ContentKind.LIVE) }
            replaceLive(entity, live, liveCats)

            onProgress(SyncProgress("Importing movies", 0))
            val movies = runCatching {
                provider.fetchMovies(config) { n -> onProgress(SyncProgress("Importing movies", n)) }
            }.getOrDefault(emptyList())
            val movieCats = if (movies.isEmpty()) emptyList() else {
                provider.fetchCategories(config, ContentKind.MOVIE).ifEmpty { deriveCategories(movies, ContentKind.MOVIE) }
            }
            replaceMovies(entity, movies, movieCats)

            onProgress(SyncProgress("Importing series", 0))
            val series = runCatching {
                provider.fetchSeries(config) { n -> onProgress(SyncProgress("Importing series", n)) }
            }.getOrDefault(emptyList())
            val seriesCats = if (series.isEmpty()) emptyList() else {
                provider.fetchCategories(config, ContentKind.SERIES).ifEmpty { deriveSeriesCategories(series) }
            }
            replaceSeries(entity, series, seriesCats)

            dao.updateStats(id, live.size, movies.size, series.size, nowMillis(), "READY", null)
            onProgress(SyncProgress("Import complete", live.size + movies.size + series.size))
        } catch (t: Throwable) {
            dao.updateStats(
                id,
                entity.liveCount,
                entity.movieCount,
                entity.seriesCount,
                nowMillis(),
                "ERROR",
                t.message ?: "Import failed"
            )
            throw t
        }
    }

    private suspend fun replaceLive(entity: PlaylistEntity, channels: List<Channel>, categories: List<Category>) {
        val playlistId = entity.id
        db.withTransaction {
            db.categoryDao().deleteFor(playlistId, ContentKind.LIVE.name)
            db.channelDao().deleteFor(playlistId, ContentKind.LIVE.name)
            if (categories.isNotEmpty()) {
                db.categoryDao().insertAll(
                    categories.mapIndexed { index, c ->
                        CategoryEntity(
                            playlistId = playlistId,
                            kind = ContentKind.LIVE.name,
                            externalId = c.id,
                            name = c.name,
                            sortOrder = index
                        )
                    }
                )
            }
            insertChannels(playlistId, ContentKind.LIVE, channels)
        }
    }

    private suspend fun replaceMovies(entity: PlaylistEntity, movies: List<Channel>, categories: List<Category>) {
        val playlistId = entity.id
        db.withTransaction {
            db.categoryDao().deleteFor(playlistId, ContentKind.MOVIE.name)
            db.channelDao().deleteFor(playlistId, ContentKind.MOVIE.name)
            if (categories.isNotEmpty()) {
                db.categoryDao().insertAll(
                    categories.mapIndexed { index, c ->
                        CategoryEntity(
                            playlistId = playlistId,
                            kind = ContentKind.MOVIE.name,
                            externalId = c.id,
                            name = c.name,
                            sortOrder = index
                        )
                    }
                )
            }
            insertChannels(playlistId, ContentKind.MOVIE, movies)
        }
    }

    private suspend fun replaceSeries(entity: PlaylistEntity, series: List<SeriesInfo>, categories: List<Category>) {
        val playlistId = entity.id
        val now = nowMillis()
        db.withTransaction {
            db.categoryDao().deleteFor(playlistId, ContentKind.SERIES.name)
            db.episodeDao().deleteForPlaylist(playlistId)
            db.seriesDao().deleteFor(playlistId)
            if (categories.isNotEmpty()) {
                db.categoryDao().insertAll(
                    categories.mapIndexed { index, c ->
                        CategoryEntity(
                            playlistId = playlistId,
                            kind = ContentKind.SERIES.name,
                            externalId = c.id,
                            name = c.name,
                            sortOrder = index
                        )
                    }
                )
            }
            val entities = series.mapIndexed { index, s ->
                SeriesEntity(
                    playlistId = playlistId,
                    externalId = s.externalId,
                    name = s.name,
                    coverUrl = s.coverUrl,
                    categoryId = s.categoryId,
                    categoryName = s.categoryName,
                    description = s.description,
                    rating = s.rating,
                    year = s.year,
                    extraAttrsJson = encodeAttrs(s.extraAttrs),
                    sortIndex = index,
                    addedAt = now
                )
            }
            entities.chunked(500).forEach { db.seriesDao().insertAll(it) }
        }
    }

    private suspend fun insertChannels(playlistId: Long, kind: ContentKind, channels: List<Channel>) {
        if (channels.isEmpty()) return
        val now = nowMillis()
        val entities = channels.mapIndexed { index, c ->
            ChannelEntity(
                playlistId = playlistId,
                kind = kind.name,
                externalId = c.externalId,
                name = c.name,
                streamUrl = c.streamUrl,
                logoUrl = c.logoUrl,
                categoryId = c.categoryId,
                categoryName = c.categoryName,
                channelNumber = c.channelNumber,
                tvgId = c.tvgId,
                tvgName = c.tvgName,
                description = c.description,
                rating = c.rating,
                year = c.year,
                durationSec = c.durationSec,
                extraAttrsJson = encodeAttrs(c.extraAttrs),
                sortIndex = index,
                addedAt = now
            )
        }
        entities.chunked(500).forEach { db.channelDao().insertAll(it) }
    }

    private fun deriveCategories(channels: List<Channel>, kind: ContentKind): List<Category> =
        channels.mapNotNull { it.categoryName?.takeIf { n -> n.isNotBlank() } }
            .distinct()
            .map { Category(id = it, name = it, kind = kind) }

    private fun deriveSeriesCategories(series: List<SeriesInfo>): List<Category> =
        series.mapNotNull { it.categoryName?.takeIf { n -> n.isNotBlank() } }
            .distinct()
            .map { Category(id = it, name = it, kind = ContentKind.SERIES) }

    // ---- episodes (lazy) ---------------------------------------------------

    suspend fun ensureEpisodes(seriesEntity: SeriesEntity): List<EpisodeEntity> {
        val existing = db.episodeDao().getBySeries(seriesEntity.id)
        if (existing.isNotEmpty()) return existing
        val playlist = db.playlistDao().getById(seriesEntity.playlistId) ?: return emptyList()
        val config = configFor(playlist) ?: return emptyList()
        val provider = providerFor(playlist.type)
        val episodes = provider.fetchEpisodes(
            config,
            SeriesInfo(
                externalId = seriesEntity.externalId,
                name = seriesEntity.name,
                coverUrl = seriesEntity.coverUrl,
                categoryId = seriesEntity.categoryId,
                categoryName = seriesEntity.categoryName,
                description = seriesEntity.description,
                rating = seriesEntity.rating,
                year = seriesEntity.year
            )
        )
        val entities = episodes.map { ep ->
            EpisodeEntity(
                seriesId = seriesEntity.id,
                externalId = ep.externalId,
                seasonNumber = ep.seasonNumber,
                episodeNumber = ep.episodeNumber,
                title = ep.title,
                streamUrl = ep.streamUrl,
                durationSec = ep.durationSec,
                description = ep.description,
                logoUrl = ep.logoUrl,
                extraAttrsJson = encodeAttrs(ep.extraAttrs)
            )
        }
        db.episodeDao().deleteForSeries(seriesEntity.id)
        entities.chunked(500).forEach { db.episodeDao().insertAll(it) }
        return db.episodeDao().getBySeries(seriesEntity.id)
    }

    // ---- EPG fetch ---------------------------------------------------------

    suspend fun fetchEpgDocument(playlistId: Long, onProgress: (Int) -> Unit = {}): EpgDocument? {
        val entity = db.playlistDao().getById(playlistId) ?: return null
        val config = configFor(entity) ?: return null
        val explicit = entity.epgUrl?.takeIf { it.isNotBlank() }
        if (explicit != null) {
            val xml = http.getText(explicit, sourceHeaders(config), maxBytes = 64L * 1024 * 1024)
            if (!xml.contains("<tv", ignoreCase = true)) return null
            return XmltvParser.parse(xml)
        }
        return providerFor(entity.type).fetchEpg(config)
    }

    // ---- mutations ---------------------------------------------------------

    suspend fun delete(id: Long) {
        db.withTransaction {
            db.categoryDao().deleteForPlaylist(id)
            db.channelDao().deleteForPlaylist(id)
            db.episodeDao().deleteForPlaylist(id)
            db.seriesDao().deleteForPlaylist(id)
            db.playlistDao().deleteById(id)
        }
        removeSecrets(id)
    }

    suspend fun setEnabled(id: Long, enabled: Boolean) = db.playlistDao().setEnabled(id, enabled)

    suspend fun rename(id: Long, name: String) {
        val trimmed = name.trim()
        if (trimmed.isNotEmpty()) db.playlistDao().rename(id, trimmed)
    }

    suspend fun setEpgUrl(id: Long, epgUrl: String?) {
        val clean = epgUrl?.trim()?.takeIf { it.isNotBlank() }
        if (clean != null && !UrlUtils.isValidHttpUrl(clean)) throw ProviderException("Enter a valid EPG URL")
        db.playlistDao().setEpgUrl(id, clean)
    }

    suspend fun setAutoUpdateMode(id: Long, mode: com.universal.iptv.core.model.AutoUpdateMode) =
        db.playlistDao().setAutoUpdateMode(id, mode.name)

    // ---- helpers -----------------------------------------------------------

    private fun secretKey(prefix: String, id: Long): String = "${prefix}_$id"

    private fun removeSecrets(id: Long) {
        for (prefix in listOf("xtream_password", "stalker_mac", "local_content", "m3u_ua", "m3u_ref", "json_options", "json_content")) {
            vault.remove(secretKey(prefix, id))
        }
    }

    private fun encodeJsonOptions(o: JsonOptions): String = buildJsonObject {
        put("headers", JsonObject(o.headers.mapValues { JsonPrimitive(it.value) }))
        o.apiKey?.let { put("apiKey", JsonPrimitive(it)) }
        o.bearerToken?.let { put("bearerToken", JsonPrimitive(it)) }
        put(
            "schema",
            buildJsonObject {
                put("items", JsonPrimitive(o.schema.items))
                put("name", JsonPrimitive(o.schema.name))
                put("url", JsonPrimitive(o.schema.url))
                put("logo", JsonPrimitive(o.schema.logo))
                put("category", JsonPrimitive(o.schema.category))
                put("group", JsonPrimitive(o.schema.group))
                put("description", JsonPrimitive(o.schema.description))
            }
        )
    }.toString()

    private fun decodeJsonOptions(text: String?): JsonOptions {
        if (text.isNullOrBlank()) return JsonOptions()
        return runCatching {
            val obj = Json.parseToJsonElement(text) as JsonObject
            val def = JsonSchema.DEFAULT
            val headers = (obj["headers"] as? JsonObject)
                ?.mapNotNull { (k, v) -> (v as? JsonPrimitive)?.contentOrNull?.let { k to it } }
                ?.toMap()
                .orEmpty()
            val schemaObj = obj["schema"] as? JsonObject
            fun s(key: String, fallback: String): String =
                (schemaObj?.get(key) as? JsonPrimitive)?.contentOrNull ?: fallback
            JsonOptions(
                headers = headers,
                apiKey = (obj["apiKey"] as? JsonPrimitive)?.contentOrNull,
                bearerToken = (obj["bearerToken"] as? JsonPrimitive)?.contentOrNull,
                schema = JsonSchema(
                    items = s("items", def.items),
                    name = s("name", def.name),
                    url = s("url", def.url),
                    logo = s("logo", def.logo),
                    category = s("category", def.category),
                    group = s("group", def.group),
                    description = s("description", def.description)
                )
            )
        }.getOrDefault(JsonOptions())
    }
}
