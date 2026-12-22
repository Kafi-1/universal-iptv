package com.universal.iptv.core.player

import com.universal.iptv.core.model.ContentKind
import kotlinx.coroutines.flow.StateFlow

enum class AspectRatioMode(val label: String) {
    FIT("Fit to screen"),
    FILL("Fill screen"),
    ZOOM("Zoom / crop"),
    STRETCH("Stretch");

    fun next(): AspectRatioMode = entries[(ordinal + 1) % entries.size]
}

data class TrackInfo(
    val id: String,
    val label: String,
    val language: String? = null,
    val selected: Boolean = false
)

data class PlayerError(
    val code: Int,
    val message: String,
    val recoverable: Boolean = true
)

data class PlayerState(
    val mediaId: Long? = null,
    val title: String? = null,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val isEnded: Boolean = false,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val bufferedMs: Long = 0,
    val audioTracks: List<TrackInfo> = emptyList(),
    val subtitleTracks: List<TrackInfo> = emptyList(),
    val hasVideo: Boolean = true,
    val speed: Float = 1f,
    val aspectRatio: AspectRatioMode = AspectRatioMode.FIT,
    val audioDelayMs: Long = 0,
    val subtitleDelayMs: Long = 0,
    val retryCount: Int = 0,
    val error: PlayerError? = null
)

data class MediaSourceSpec(
    val uri: String,
    val headers: Map<String, String> = emptyMap(),
    val startPositionMs: Long = 0,
    val mimeTypeHint: String? = null
)

/** Everything the player screen needs to know about what to play. */
data class PlaybackRequest(
    val playlistId: Long,
    val kind: ContentKind,
    val itemId: Long,
    val title: String,
    val subtitle: String? = null,
    val logoUrl: String? = null,
    val streamUrl: String,
    val needsResolve: Boolean = false,
    val tvgId: String? = null,
    val headers: Map<String, String> = emptyMap(),
    val seriesId: Long? = null,
    val seasonNumber: Int? = null,
    val episodeNumber: Int? = null
)

/**
 * Platform-independent playback contract. Android is backed by Media3
 * ExoPlayer, desktop by libmpv through its own adapter.
 */
interface PlayerEngine {
    val state: StateFlow<PlayerState>

    fun prepare(spec: MediaSourceSpec)
    fun play()
    fun pause()
    fun seekTo(positionMs: Long)

    fun selectAudioTrack(id: String)
    fun selectSubtitleTrack(id: String?)
    fun addExternalSubtitle(uri: String, label: String, headers: Map<String, String> = emptyMap())
    fun setSpeed(speed: Float)
    fun setAspectRatio(mode: AspectRatioMode)
    fun setAudioDelay(delayMs: Long)
    fun setSubtitleDelay(delayMs: Long)
    fun setVolume(volume: Float)

    /** Reconnects using the last prepared source; increments retry counter. */
    fun retry()
    fun release()
}
