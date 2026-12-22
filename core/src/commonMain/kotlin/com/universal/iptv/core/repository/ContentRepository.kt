package com.universal.iptv.core.repository

import com.universal.iptv.core.database.AppDatabase
import com.universal.iptv.core.database.ChannelEntity
import com.universal.iptv.core.database.EpisodeEntity
import com.universal.iptv.core.database.FavoriteEntity
import com.universal.iptv.core.database.HistoryEntity
import com.universal.iptv.core.database.SeriesEntity
import com.universal.iptv.core.model.Channel
import com.universal.iptv.core.model.ContentKind
import com.universal.iptv.core.model.PlaylistType
import com.universal.iptv.core.model.ProviderException
import com.universal.iptv.core.nowMillis
import com.universal.iptv.core.player.MediaSourceSpec
import com.universal.iptv.core.player.PlaybackRequest
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class ContentRepository(
    private val db: AppDatabase,
    private val playlists: PlaylistRepository
) {
    // ---- browsing ----------------------------------------------------------

    fun categories(kind: ContentKind): Flow<List<com.universal.iptv.core.database.CategoryEntity>> =
        db.categoryDao().observeEnabled(kind.name)

    fun liveCount(): Flow<Int> = db.channelDao().observeEnabledCount(ContentKind.LIVE.name)
    fun movieCount(): Flow<Int> = db.channelDao().observeEnabledCount(ContentKind.MOVIE.name)
    fun seriesCount(): Flow<Int> = db.seriesDao().observeEnabledCount()

    fun channels(kind: ContentKind, category: String?, query: String, sort: String): Flow<List<ChannelEntity>> =
        db.channelDao().observeEnabled(kind.name, category, query.trim(), sort)

    fun recentlyAddedLive(limit: Int = 12): Flow<List<ChannelEntity>> =
        db.channelDao().observeRecentlyAdded(limit)

    fun series(category: String?, query: String): Flow<List<SeriesEntity>> =
        db.seriesDao().observeEnabled(category, query.trim())

    suspend fun channel(id: Long): ChannelEntity? = db.channelDao().getById(id)
    suspend fun series(id: Long): SeriesEntity? = db.seriesDao().getById(id)
    suspend fun episode(id: Long): EpisodeEntity? = db.episodeDao().getById(id)

    suspend fun episodesFor(seriesId: Long): List<EpisodeEntity> = db.episodeDao().getBySeries(seriesId)

    suspend fun loadEpisodes(seriesId: Long): List<EpisodeEntity> {
        val existing = db.episodeDao().getBySeries(seriesId)
        if (existing.isNotEmpty()) return existing
        val series = db.seriesDao().getById(seriesId) ?: return emptyList()
        return playlists.ensureEpisodes(series)
    }

    // ---- favorites ---------------------------------------------------------

    fun favoriteChannelIds(kind: ContentKind): Flow<Set<Long>> =
        db.favoriteDao().observeByKind(kind.name).map { list -> list.map { it.itemId }.toSet() }

    fun favoriteChannels(kind: ContentKind): Flow<List<ChannelEntity>> =
        db.favoriteDao().observeByKind(kind.name).map { favs ->
            if (favs.isEmpty()) emptyList() else {
                val byId = db.channelDao().getByIds(favs.map { it.itemId }).associateBy { it.id }
                favs.mapNotNull { byId[it.itemId] }
            }
        }

    fun favoriteSeries(): Flow<List<SeriesEntity>> =
        db.favoriteDao().observeByKind(ContentKind.SERIES.name).map { favs ->
            favs.mapNotNull { db.seriesDao().getById(it.itemId) }
        }

    suspend fun isFavorite(kind: ContentKind, itemId: Long): Boolean =
        db.favoriteDao().count(kind.name, itemId) > 0

    suspend fun toggleFavorite(kind: ContentKind, itemId: Long, playlistId: Long): Boolean {
        return if (isFavorite(kind, itemId)) {
            db.favoriteDao().delete(kind.name, itemId)
            false
        } else {
            db.favoriteDao().insert(FavoriteEntity(kind.name, itemId, playlistId, nowMillis()))
            true
        }
    }

    // ---- history / resume --------------------------------------------------

    fun recentHistory(limit: Int = 20): Flow<List<HistoryEntity>> = db.historyDao().observeRecent(limit)

    fun continueWatching(limit: Int = 12): Flow<List<HistoryEntity>> = db.historyDao().observeContinueWatching(limit)

    suspend fun historyFor(kind: ContentKind, itemId: Long): HistoryEntity? =
        db.historyDao().find(kind.name, itemId)

    suspend fun startPlayback(request: PlaybackRequest) {
        val existing = db.historyDao().find(request.kind.name, request.itemId)
        val now = nowMillis()
        db.historyDao().upsert(
            HistoryEntity(
                id = existing?.id ?: 0,
                playlistId = request.playlistId,
                kind = request.kind.name,
                itemId = request.itemId,
                title = request.title,
                subtitle = request.subtitle,
                logoUrl = request.logoUrl,
                streamUrl = request.streamUrl,
                tvgId = request.tvgId,
                seriesId = request.seriesId,
                seasonNumber = request.seasonNumber,
                episodeNumber = request.episodeNumber,
                positionMs = existing?.positionMs ?: 0,
                durationMs = existing?.durationMs ?: 0,
                watchedAt = now
            )
        )
    }

    suspend fun updateProgress(kind: ContentKind, itemId: Long, positionMs: Long, durationMs: Long) {
        db.historyDao().updateProgress(kind.name, itemId, positionMs, durationMs, nowMillis())
    }

    suspend fun deleteHistory(kind: ContentKind, itemId: Long) = db.historyDao().delete(kind.name, itemId)

    suspend fun clearHistory() = db.historyDao().clearAll()

    // ---- playback requests -------------------------------------------------

    suspend fun buildChannelRequest(channelId: Long): PlaybackRequest? {
        val channel = db.channelDao().getById(channelId) ?: return null
        val playlist = db.playlistDao().getById(channel.playlistId) ?: return null
        val kind = runCatching { ContentKind.valueOf(channel.kind) }.getOrDefault(ContentKind.LIVE)
        return PlaybackRequest(
            playlistId = playlist.id,
            kind = kind,
            itemId = channel.id,
            title = channel.name,
            subtitle = channel.categoryName,
            logoUrl = channel.logoUrl,
            streamUrl = channel.streamUrl,
            needsResolve = needsResolve(playlist.type, channel.streamUrl),
            tvgId = channel.tvgId
        )
    }

    suspend fun buildEpisodeRequest(episodeId: Long): PlaybackRequest? {
        val episode = db.episodeDao().getById(episodeId) ?: return null
        val series = db.seriesDao().getById(episode.seriesId) ?: return null
        val playlist = db.playlistDao().getById(series.playlistId) ?: return null
        return PlaybackRequest(
            playlistId = playlist.id,
            kind = ContentKind.SERIES,
            itemId = episode.id,
            title = series.name,
            subtitle = "S${episode.seasonNumber} · E${episode.episodeNumber} · ${episode.title}",
            logoUrl = episode.logoUrl ?: series.coverUrl,
            streamUrl = episode.streamUrl,
            needsResolve = needsResolve(playlist.type, episode.streamUrl),
            seriesId = series.id,
            seasonNumber = episode.seasonNumber,
            episodeNumber = episode.episodeNumber
        )
    }

    /** Resolves provider placeholders into a directly playable URL plus headers and resume position. */
    suspend fun resolvePlayback(request: PlaybackRequest): MediaSourceSpec {
        val playlist = db.playlistDao().getById(request.playlistId)
            ?: throw ProviderException("Playlist no longer exists")
        val config = playlists.configFor(playlist)
            ?: throw ProviderException("Playlist credentials are missing — re-add the playlist")
        val provider = playlists.providerFor(playlist.type)

        val channelEntity = if (request.kind != ContentKind.SERIES) db.channelDao().getById(request.itemId) else null
        val extraAttrs = decodeAttrs(channelEntity?.extraAttrsJson)

        val url = if (!request.needsResolve) {
            request.streamUrl
        } else if (request.kind == ContentKind.SERIES) {
            provider.resolveEpisodeUri(config, request.streamUrl)
        } else {
            val channel = channelEntity?.toChannel() ?: Channel(name = request.title, streamUrl = request.streamUrl)
            provider.resolveStream(config, channel)
        }

        val headers = playlists.sourceHeaders(config, extraAttrs)

        val history = db.historyDao().find(request.kind.name, request.itemId)
        val startPositionMs = history?.let { h ->
            val nearEnd = h.durationMs > 0 && h.positionMs >= h.durationMs - 15_000
            if (request.kind != ContentKind.LIVE && h.positionMs > 5_000 && !nearEnd) h.positionMs else 0L
        } ?: 0L

        return MediaSourceSpec(
            uri = url,
            headers = headers,
            startPositionMs = startPositionMs
        )
    }

    private fun needsResolve(playlistType: String, streamUrl: String): Boolean {
        val type = runCatching { PlaylistType.valueOf(playlistType) }.getOrNull()
        return when (type) {
            PlaylistType.XTREAM -> streamUrl.startsWith("xtream://")
            PlaylistType.MAC_PORTAL -> true
            else -> false
        }
    }

    private fun ChannelEntity.toChannel(): Channel = Channel(
        externalId = externalId,
        name = name,
        streamUrl = streamUrl,
        logoUrl = logoUrl,
        categoryId = categoryId,
        categoryName = categoryName,
        channelNumber = channelNumber,
        tvgId = tvgId,
        tvgName = tvgName,
        description = description,
        rating = rating,
        year = year,
        durationSec = durationSec,
        extraAttrs = decodeAttrs(extraAttrsJson)
    )
}
