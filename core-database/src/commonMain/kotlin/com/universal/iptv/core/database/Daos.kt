package com.universal.iptv.core.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface PlaylistDao {
    @Query("SELECT * FROM playlists ORDER BY addedAt ASC")
    fun observeAll(): Flow<List<PlaylistEntity>>

    @Query("SELECT * FROM playlists ORDER BY addedAt ASC")
    suspend fun getAllOnce(): List<PlaylistEntity>

    @Query("SELECT * FROM playlists WHERE id = :id")
    suspend fun getById(id: Long): PlaylistEntity?

    @Insert
    suspend fun insert(entity: PlaylistEntity): Long

    @Update
    suspend fun update(entity: PlaylistEntity)

    @Query("DELETE FROM playlists WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("UPDATE playlists SET enabled = :enabled WHERE id = :id")
    suspend fun setEnabled(id: Long, enabled: Boolean)

    @Query("UPDATE playlists SET name = :name WHERE id = :id")
    suspend fun rename(id: Long, name: String)

    @Query("UPDATE playlists SET epgUrl = :epgUrl WHERE id = :id")
    suspend fun setEpgUrl(id: Long, epgUrl: String?)

    @Query("UPDATE playlists SET autoUpdateMode = :mode WHERE id = :id")
    suspend fun setAutoUpdateMode(id: Long, mode: String)

    @Query(
        "UPDATE playlists SET liveCount = :live, movieCount = :movies, seriesCount = :series, " +
            "updatedAt = :now, status = :status, statusMessage = :statusMessage WHERE id = :id"
    )
    suspend fun updateStats(
        id: Long,
        live: Int,
        movies: Int,
        series: Int,
        now: Long,
        status: String,
        statusMessage: String?
    )
}

@Dao
interface CategoryDao {
    @Insert
    suspend fun insertAll(items: List<CategoryEntity>)

    @Query("DELETE FROM categories WHERE playlistId = :playlistId AND kind = :kind")
    suspend fun deleteFor(playlistId: Long, kind: String)

    @Query("DELETE FROM categories WHERE playlistId = :playlistId")
    suspend fun deleteForPlaylist(playlistId: Long)

    @Query(
        "SELECT * FROM categories WHERE kind = :kind AND playlistId IN " +
            "(SELECT id FROM playlists WHERE enabled = 1) ORDER BY name COLLATE NOCASE"
    )
    fun observeEnabled(kind: String): Flow<List<CategoryEntity>>

    @Query("SELECT * FROM categories WHERE playlistId = :playlistId AND kind = :kind ORDER BY sortOrder")
    suspend fun getFor(playlistId: Long, kind: String): List<CategoryEntity>
}

@Dao
interface ChannelDao {
    @Insert
    suspend fun insertAll(items: List<ChannelEntity>)

    @Query("DELETE FROM channels WHERE playlistId = :playlistId AND kind = :kind")
    suspend fun deleteFor(playlistId: Long, kind: String)

    @Query("DELETE FROM channels WHERE playlistId = :playlistId")
    suspend fun deleteForPlaylist(playlistId: Long)

    @Query("SELECT COUNT(*) FROM channels WHERE playlistId = :playlistId AND kind = :kind")
    suspend fun countFor(playlistId: Long, kind: String): Int

    @Query("SELECT * FROM channels WHERE id = :id")
    suspend fun getById(id: Long): ChannelEntity?

    @Query(
        """
        SELECT * FROM channels
        WHERE kind = :kind
          AND (:category IS NULL OR categoryName = :category)
          AND (:query = '' OR name LIKE '%' || :query || '%'
               OR tvgName LIKE '%' || :query || '%')
          AND playlistId IN (SELECT id FROM playlists WHERE enabled = 1)
        ORDER BY
          CASE WHEN :sort = 'name' THEN lower(name) END ASC,
          CASE WHEN :sort = 'number' THEN channelNumber END ASC,
          sortIndex ASC,
          lower(name) ASC
        """
    )
    fun observeEnabled(kind: String, category: String?, query: String, sort: String): Flow<List<ChannelEntity>>

    @Query(
        "SELECT * FROM channels WHERE id IN (:ids)"
    )
    suspend fun getByIds(ids: List<Long>): List<ChannelEntity>

    @Query(
        "SELECT * FROM channels WHERE kind = 'LIVE' ORDER BY addedAt DESC LIMIT :limit"
    )
    fun observeRecentlyAdded(limit: Int): Flow<List<ChannelEntity>>

    @Query("SELECT COUNT(*) FROM channels WHERE kind = :kind AND playlistId IN (SELECT id FROM playlists WHERE enabled = 1)")
    fun observeEnabledCount(kind: String): Flow<Int>
}

@Dao
interface SeriesDao {
    @Insert
    suspend fun insertAll(items: List<SeriesEntity>)

    @Query("DELETE FROM series WHERE playlistId = :playlistId")
    suspend fun deleteFor(playlistId: Long)

    @Query("DELETE FROM series WHERE playlistId = :playlistId")
    suspend fun deleteForPlaylist(playlistId: Long)

    @Query("SELECT COUNT(*) FROM series WHERE playlistId = :playlistId")
    suspend fun countFor(playlistId: Long): Int

    @Query("SELECT * FROM series WHERE id = :id")
    suspend fun getById(id: Long): SeriesEntity?

    @Query("SELECT * FROM series WHERE externalId = :externalId AND playlistId = :playlistId LIMIT 1")
    suspend fun findByExternal(playlistId: Long, externalId: String): SeriesEntity?

    @Query(
        """
        SELECT * FROM series
        WHERE (:category IS NULL OR categoryName = :category)
          AND (:query = '' OR name LIKE '%' || :query || '%')
          AND playlistId IN (SELECT id FROM playlists WHERE enabled = 1)
        ORDER BY lower(name) ASC
        """
    )
    fun observeEnabled(category: String?, query: String): Flow<List<SeriesEntity>>

    @Query("SELECT COUNT(*) FROM series WHERE playlistId IN (SELECT id FROM playlists WHERE enabled = 1)")
    fun observeEnabledCount(): Flow<Int>
}

@Dao
interface EpisodeDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(items: List<EpisodeEntity>)

    @Query("DELETE FROM episodes WHERE seriesId = :seriesId")
    suspend fun deleteForSeries(seriesId: Long)

    @Query("DELETE FROM episodes WHERE seriesId IN (SELECT id FROM series WHERE playlistId = :playlistId)")
    suspend fun deleteForPlaylist(playlistId: Long)

    @Query("SELECT * FROM episodes WHERE seriesId = :seriesId ORDER BY seasonNumber ASC, episodeNumber ASC")
    suspend fun getBySeries(seriesId: Long): List<EpisodeEntity>

    @Query("SELECT COUNT(*) FROM episodes WHERE seriesId = :seriesId")
    suspend fun countForSeries(seriesId: Long): Int

    @Query("SELECT * FROM episodes WHERE id = :id")
    suspend fun getById(id: Long): EpisodeEntity?
}

@Dao
interface FavoriteDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(entity: FavoriteEntity)

    @Query("DELETE FROM favorites WHERE kind = :kind AND itemId = :itemId")
    suspend fun delete(kind: String, itemId: Long)

    @Query("SELECT * FROM favorites ORDER BY addedAt DESC")
    fun observeAll(): Flow<List<FavoriteEntity>>

    @Query("SELECT * FROM favorites WHERE kind = :kind ORDER BY addedAt DESC")
    fun observeByKind(kind: String): Flow<List<FavoriteEntity>>

    @Query("SELECT COUNT(*) FROM favorites WHERE kind = :kind AND itemId = :itemId")
    suspend fun count(kind: String, itemId: Long): Int
}

@Dao
interface HistoryDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: HistoryEntity)

    @Query("SELECT * FROM history WHERE kind = :kind AND itemId = :itemId LIMIT 1")
    suspend fun find(kind: String, itemId: Long): HistoryEntity?

    @Query(
        "UPDATE history SET positionMs = :positionMs, durationMs = :durationMs, watchedAt = :now " +
            "WHERE kind = :kind AND itemId = :itemId"
    )
    suspend fun updateProgress(kind: String, itemId: Long, positionMs: Long, durationMs: Long, now: Long)

    @Query("SELECT * FROM history ORDER BY watchedAt DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<HistoryEntity>>

    @Query(
        "SELECT * FROM history WHERE kind != 'LIVE' AND positionMs > 0 " +
            "ORDER BY watchedAt DESC LIMIT :limit"
    )
    fun observeContinueWatching(limit: Int): Flow<List<HistoryEntity>>

    @Query("DELETE FROM history WHERE kind = :kind AND itemId = :itemId")
    suspend fun delete(kind: String, itemId: Long)

    @Query("DELETE FROM history")
    suspend fun clearAll()

    @Query("SELECT COUNT(*) FROM history")
    suspend fun count(): Int
}

@Dao
interface EpgDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertChannels(items: List<EpgChannelEntity>)

    @Insert
    suspend fun insertPrograms(items: List<EpgProgramEntity>)

    @Query("DELETE FROM epg_programs")
    suspend fun clearPrograms()

    @Query("DELETE FROM epg_channels")
    suspend fun clearChannels()

    @Query(
        "SELECT * FROM epg_programs WHERE endMs > :fromMs AND startMs < :toMs " +
            "ORDER BY tvgId ASC, startMs ASC"
    )
    fun observeProgramsInRange(fromMs: Long, toMs: Long): Flow<List<EpgProgramEntity>>

    @Query(
        "SELECT * FROM epg_programs WHERE tvgId = :tvgId AND startMs <= :now AND endMs > :now " +
            "ORDER BY startMs ASC LIMIT 1"
    )
    suspend fun currentProgram(tvgId: String, now: Long): EpgProgramEntity?

    @Query(
        "SELECT * FROM epg_programs WHERE tvgId = :tvgId AND startMs > :now " +
            "ORDER BY startMs ASC LIMIT 1"
    )
    suspend fun nextProgram(tvgId: String, now: Long): EpgProgramEntity?

    @Query(
        "SELECT * FROM epg_programs WHERE title LIKE '%' || :query || '%' AND endMs > :now " +
            "ORDER BY startMs ASC LIMIT 200"
    )
    suspend fun search(query: String, now: Long): List<EpgProgramEntity>

    @Query("SELECT COUNT(*) FROM epg_programs")
    suspend fun count(): Int

    @Query("SELECT COUNT(*) FROM epg_channels")
    suspend fun channelCount(): Int

    @Query("SELECT * FROM epg_channels ORDER BY name COLLATE NOCASE")
    suspend fun getChannels(): List<EpgChannelEntity>

    @Query("SELECT * FROM epg_programs WHERE tvgId = :tvgId AND endMs > :fromMs AND startMs < :toMs ORDER BY startMs ASC LIMIT 100")
    suspend fun programsForChannel(tvgId: String, fromMs: Long, toMs: Long): List<EpgProgramEntity>

    @Query("SELECT MAX(endMs) FROM epg_programs")
    suspend fun maxEndMs(): Long?
}
