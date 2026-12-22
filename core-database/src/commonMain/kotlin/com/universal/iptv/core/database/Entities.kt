package com.universal.iptv.core.database

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "playlists")
data class PlaylistEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val type: String,
    val source: String? = null,
    val username: String? = null,
    val epgUrl: String? = null,
    val enabled: Boolean = true,
    val autoUpdateMode: String = "MANUAL",
    val addedAt: Long,
    val updatedAt: Long = addedAt,
    val liveCount: Int = 0,
    val movieCount: Int = 0,
    val seriesCount: Int = 0,
    val status: String = "NEW",
    val statusMessage: String? = null
)

@Entity(
    tableName = "categories",
    indices = [Index("playlistId"), Index("kind", "name")]
)
data class CategoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val playlistId: Long,
    val kind: String,
    val externalId: String,
    val name: String,
    val sortOrder: Int = 0
)

@Entity(
    tableName = "channels",
    indices = [
        Index("playlistId", "kind"),
        Index("kind", "categoryName"),
        Index("kind", "name"),
        Index("tvgId")
    ]
)
data class ChannelEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val playlistId: Long,
    val kind: String,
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
    val extraAttrsJson: String = "{}",
    val sortIndex: Int = 0,
    val addedAt: Long
)

@Entity(
    tableName = "series",
    indices = [Index("playlistId"), Index("categoryName"), Index("name")]
)
data class SeriesEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val playlistId: Long,
    val externalId: String,
    val name: String,
    val coverUrl: String? = null,
    val categoryId: String? = null,
    val categoryName: String? = null,
    val description: String? = null,
    val rating: Double? = null,
    val year: Int? = null,
    val extraAttrsJson: String = "{}",
    val sortIndex: Int = 0,
    val addedAt: Long
)

@Entity(
    tableName = "episodes",
    indices = [Index("seriesId"), Index("seriesId", "seasonNumber", "episodeNumber")]
)
data class EpisodeEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val seriesId: Long,
    val externalId: String,
    val seasonNumber: Int,
    val episodeNumber: Int,
    val title: String,
    val streamUrl: String,
    val durationSec: Long? = null,
    val description: String? = null,
    val logoUrl: String? = null,
    val extraAttrsJson: String = "{}"
)

@Entity(tableName = "favorites", primaryKeys = ["kind", "itemId"])
data class FavoriteEntity(
    val kind: String,
    val itemId: Long,
    val playlistId: Long,
    val addedAt: Long
)

@Entity(
    tableName = "history",
    indices = [Index(value = ["kind", "itemId"], unique = true), Index("watchedAt")]
)
data class HistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val playlistId: Long,
    val kind: String,
    val itemId: Long,
    val title: String,
    val subtitle: String? = null,
    val logoUrl: String? = null,
    val streamUrl: String,
    val tvgId: String? = null,
    val seriesId: Long? = null,
    val seasonNumber: Int? = null,
    val episodeNumber: Int? = null,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val watchedAt: Long
)

@Entity(tableName = "epg_channels")
data class EpgChannelEntity(
    @PrimaryKey val tvgId: String,
    val name: String,
    val iconUrl: String? = null
)

@Entity(
    tableName = "epg_programs",
    indices = [Index("tvgId", "startMs"), Index("startMs", "endMs")]
)
data class EpgProgramEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val tvgId: String,
    val startMs: Long,
    val endMs: Long,
    val title: String,
    val description: String? = null,
    val category: String? = null
)
