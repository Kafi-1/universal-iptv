package com.universal.iptv.player

import android.content.Context
import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackGroup
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.dash.DashMediaSource
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import com.universal.iptv.core.player.AspectRatioMode
import com.universal.iptv.core.player.MediaSourceSpec
import com.universal.iptv.core.player.PlayerEngine
import com.universal.iptv.core.player.PlayerError
import com.universal.iptv.core.player.PlayerState
import com.universal.iptv.core.player.TrackInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/** Media3 ExoPlayer implementation of the shared [PlayerEngine] contract. */
class ExoPlayerEngine(context: Context) : PlayerEngine {

    val exoPlayer: ExoPlayer

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val stateFlow = MutableStateFlow(PlayerState())
    override val state: StateFlow<PlayerState> = stateFlow

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    private data class TrackRef(val group: TrackGroup, val index: Int)

    private var lastSpec: MediaSourceSpec? = null
    private var tickerJob: Job? = null
    private val trackRefs = HashMap<String, TrackRef>()
    private val externalSubtitles = ArrayList<Triple<String, String, Map<String, String>>>()

    init {
        exoPlayer = ExoPlayer.Builder(context.applicationContext).build()
        exoPlayer.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                when (playbackState) {
                    Player.STATE_BUFFERING -> stateFlow.update { it.copy(isBuffering = true) }
                    Player.STATE_READY -> stateFlow.update {
                        it.copy(isBuffering = false, isEnded = false, durationMs = sanitizeDuration(exoPlayer.duration))
                    }

                    Player.STATE_ENDED -> stateFlow.update {
                        it.copy(isEnded = true, isPlaying = false, isBuffering = false)
                    }

                    Player.STATE_IDLE -> stateFlow.update { it.copy(isBuffering = false, isPlaying = false) }
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                stateFlow.update { it.copy(isPlaying = isPlaying) }
            }

            override fun onTracksChanged(tracks: Tracks) {
                trackRefs.clear()
                val audio = extractTracks(tracks, C.TRACK_TYPE_AUDIO)
                val subs = extractTracks(tracks, C.TRACK_TYPE_TEXT)
                stateFlow.update { it.copy(audioTracks = audio, subtitleTracks = subs) }
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                stateFlow.update { it.copy(hasVideo = videoSize.width > 0 || videoSize.height > 0) }
            }

            override fun onPlayerError(error: PlaybackException) {
                stateFlow.update {
                    it.copy(
                        isBuffering = false,
                        error = PlayerError(
                            code = error.errorCode,
                            message = error.localizedMessage ?: "Playback failed",
                            recoverable = true
                        )
                    )
                }
            }
        })
    }

    private fun sanitizeDuration(ms: Long): Long = if (ms == C.TIME_UNSET || ms < 0) 0L else ms

    private fun extractTracks(tracks: Tracks, type: Int): List<TrackInfo> {
        val out = ArrayList<TrackInfo>()
        tracks.groups.forEachIndexed { groupIndex, group ->
            if (group.type != type) return@forEachIndexed
            for (trackIndex in 0 until group.length) {
                if (!group.isTrackSupported(trackIndex)) continue
                val format = group.getTrackFormat(trackIndex)
                val id = "$groupIndex:$trackIndex"
                trackRefs[id] = TrackRef(group.mediaTrackGroup, trackIndex)
                val label = format.label?.takeIf { it.isNotBlank() }
                    ?: format.language?.takeIf { it.isNotBlank() }
                    ?: "Track ${out.size + 1}"
                out.add(
                    TrackInfo(
                        id = id,
                        label = label,
                        language = format.language,
                        selected = group.isTrackSelected(trackIndex)
                    )
                )
            }
        }
        return out
    }

    override fun prepare(spec: MediaSourceSpec) {
        lastSpec = spec
        val dataSourceFactory = OkHttpDataSource.Factory(httpClient)
            .setDefaultRequestProperties(spec.headers)
        val itemBuilder = MediaItem.Builder().setUri(Uri.parse(spec.uri))
        if (externalSubtitles.isNotEmpty()) {
            itemBuilder.setSubtitleConfigurations(
                externalSubtitles.map { (uri, label, _) ->
                    MediaItem.SubtitleConfiguration.Builder(Uri.parse(uri))
                        .setMimeType(subtitleMime(uri))
                        .setLanguage(label)
                        .setLabel(label)
                        .build()
                }
            )
        }
        val mediaItem = itemBuilder.build()
        val hint = spec.mimeTypeHint.orEmpty()
        val source: MediaSource = when {
            hint.contains("mpegurl", ignoreCase = true) ||
                spec.uri.contains(".m3u8", ignoreCase = true) ||
                spec.uri.contains("m3u_plus", ignoreCase = true) ->
                HlsMediaSource.Factory(dataSourceFactory).createMediaSource(mediaItem)

            spec.uri.contains(".mpd", ignoreCase = true) ->
                DashMediaSource.Factory(dataSourceFactory).createMediaSource(mediaItem)

            else -> ProgressiveMediaSource.Factory(dataSourceFactory).createMediaSource(mediaItem)
        }
        stateFlow.update {
            it.copy(
                isBuffering = true,
                isEnded = false,
                error = null,
                positionMs = 0,
                durationMs = 0,
                bufferedMs = 0
            )
        }
        exoPlayer.setMediaSource(source)
        exoPlayer.prepare()
        if (spec.startPositionMs > 0) exoPlayer.seekTo(spec.startPositionMs)
        startTicker()
    }

    private fun subtitleMime(uri: String): String = when {
        uri.contains(".vtt", ignoreCase = true) -> "text/vtt"
        uri.contains(".srt", ignoreCase = true) -> "application/x-subrip"
        else -> "application/x-subrip"
    }

    private fun startTicker() {
        tickerJob?.cancel()
        tickerJob = scope.launch {
            while (isActive) {
                val position = exoPlayer.currentPosition.coerceAtLeast(0)
                val duration = sanitizeDuration(exoPlayer.duration)
                val bufferedEnd = exoPlayer.bufferedPosition.coerceAtLeast(position)
                stateFlow.update { s ->
                    s.copy(
                        positionMs = position,
                        durationMs = if (duration > 0) duration else s.durationMs,
                        bufferedMs = bufferedEnd - position
                    )
                }
                delay(500)
            }
        }
    }

    override fun play() {
        exoPlayer.play()
    }

    override fun pause() {
        exoPlayer.pause()
    }

    override fun seekTo(positionMs: Long) {
        exoPlayer.seekTo(positionMs.coerceAtLeast(0))
        stateFlow.update { it.copy(positionMs = positionMs.coerceAtLeast(0)) }
    }

    override fun selectAudioTrack(id: String) {
        val ref = trackRefs[id] ?: return
        val params = exoPlayer.trackSelectionParameters.buildUpon()
            .setOverrideForType(TrackSelectionOverride(ref.group, ref.index))
            .build()
        exoPlayer.trackSelectionParameters = params
    }

    override fun selectSubtitleTrack(id: String?) {
        val builder = exoPlayer.trackSelectionParameters.buildUpon()
        if (id == null) {
            builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
        } else {
            val ref = trackRefs[id] ?: return
            builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                .setOverrideForType(TrackSelectionOverride(ref.group, ref.index))
        }
        exoPlayer.trackSelectionParameters = builder.build()
    }

    override fun addExternalSubtitle(uri: String, label: String, headers: Map<String, String>) {
        externalSubtitles.add(Triple(uri, label, headers))
        val spec = lastSpec ?: return
        val position = exoPlayer.currentPosition
        val wasPlaying = exoPlayer.isPlaying
        prepare(spec)
        exoPlayer.seekTo(position)
        if (wasPlaying) exoPlayer.play()
    }

    override fun setSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.25f, 4f)
        exoPlayer.setPlaybackSpeed(clamped)
        stateFlow.update { it.copy(speed = clamped) }
    }

    override fun setAspectRatio(mode: AspectRatioMode) {
        stateFlow.update { it.copy(aspectRatio = mode) }
    }

    override fun setAudioDelay(delayMs: Long) {
        stateFlow.update { it.copy(audioDelayMs = delayMs) }
    }

    override fun setSubtitleDelay(delayMs: Long) {
        stateFlow.update { it.copy(subtitleDelayMs = delayMs) }
    }

    override fun setVolume(volume: Float) {
        exoPlayer.volume = volume.coerceIn(0f, 1f)
    }

    override fun retry() {
        val spec = lastSpec ?: return
        val position = exoPlayer.currentPosition
        val next = spec.copy(startPositionMs = if (position > 0) position else spec.startPositionMs)
        stateFlow.update { it.copy(retryCount = it.retryCount + 1, error = null) }
        prepare(next)
        exoPlayer.play()
    }

    override fun release() {
        tickerJob?.cancel()
        scope.cancel()
        exoPlayer.release()
    }
}
