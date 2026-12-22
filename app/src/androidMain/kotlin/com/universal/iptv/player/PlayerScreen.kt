package com.universal.iptv.player

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.universal.iptv.core.AppGraph
import com.universal.iptv.core.model.ContentKind
import com.universal.iptv.core.player.AspectRatioMode
import com.universal.iptv.core.player.PlaybackRequest
import com.universal.iptv.core.ui.ErrorView
import com.universal.iptv.core.ui.formatDuration
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private val SPEEDS = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)

@Composable
fun PlayerScreen(
    engine: ExoPlayerEngine,
    request: PlaybackRequest,
    graph: AppGraph,
    onBack: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var currentRequest by remember(request) { mutableStateOf(request) }
    var resolveError by remember { mutableStateOf<String?>(null) }
    var resolveKey by remember { mutableStateOf(0) }
    var prepared by remember { mutableStateOf(false) }
    var controlsVisible by remember { mutableStateOf(true) }
    var showAudio by remember { mutableStateOf(false) }
    var showSubtitle by remember { mutableStateOf(false) }
    var scrub by remember { mutableStateOf<Float?>(null) }
    var autoNextFor by remember { mutableStateOf<Long?>(null) }

    val playerState by engine.state.collectAsState()

    LaunchedEffect(currentRequest, resolveKey) {
        prepared = false
        resolveError = null
        runCatching {
            val spec = graph.content.resolvePlayback(currentRequest)
            graph.content.startPlayback(currentRequest)
            engine.prepare(spec)
            engine.play()
        }.onSuccess {
            prepared = true
        }.onFailure { t ->
            resolveError = t.message ?: "Could not open this stream"
        }
    }

    LaunchedEffect(currentRequest.itemId, currentRequest.kind) {
        while (isActive) {
            delay(5_000L)
            val st = engine.state.value
            if (currentRequest.kind != ContentKind.LIVE && st.positionMs > 0) {
                runCatching {
                    graph.content.updateProgress(currentRequest.kind, currentRequest.itemId, st.positionMs, st.durationMs)
                }
            }
        }
    }

    LaunchedEffect(playerState.isEnded, currentRequest.itemId) {
        val seriesId = currentRequest.seriesId
        if (playerState.isEnded && currentRequest.kind == ContentKind.SERIES && seriesId != null &&
            autoNextFor != currentRequest.itemId
        ) {
            autoNextFor = currentRequest.itemId
            runCatching {
                graph.content.updateProgress(currentRequest.kind, currentRequest.itemId, 0, 0)
                val eps = graph.content.episodesFor(seriesId)
                    .sortedWith(compareBy({ it.seasonNumber }, { it.episodeNumber }))
                val index = eps.indexOfFirst { it.id == currentRequest.itemId }
                val next = eps.getOrNull(index + 1)
                next?.let { graph.content.buildEpisodeRequest(it.id) }
            }.onSuccess { nextRequest ->
                if (nextRequest != null) currentRequest = nextRequest
            }
        }
    }

    fun saveAndLeave() {
        val st = engine.state.value
        scope.launch {
            if (currentRequest.kind != ContentKind.LIVE && st.positionMs > 0) {
                runCatching {
                    graph.content.updateProgress(currentRequest.kind, currentRequest.itemId, st.positionMs, st.durationMs)
                }
            }
            engine.pause()
            onBack()
        }
    }

    BackHandler { saveAndLeave() }

    DisposableEffect(Unit) {
        onDispose { engine.pause() }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    useController = false
                    keepScreenOn = true
                    setShutterBackgroundColor(android.graphics.Color.BLACK)
                    player = engine.exoPlayer
                }
            },
            update = { view ->
                view.player = engine.exoPlayer
                view.resizeMode = when (playerState.aspectRatio) {
                    AspectRatioMode.FIT -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                    AspectRatioMode.FILL -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                    AspectRatioMode.ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                    AspectRatioMode.STRETCH -> AspectRatioFrameLayout.RESIZE_MODE_STRETCH
                }
            },
            modifier = Modifier.fillMaxSize()
        )

        Box(
            modifier = Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) { controlsVisible = !controlsVisible }
        )

        val errorMessage = resolveError ?: playerState.error?.message
        if (errorMessage != null) {
            ErrorView(
                message = errorMessage,
                onRetry = {
                    if (resolveError != null) {
                        resolveKey++
                    } else {
                        engine.retry()
                    }
                }
            )
        } else if (!prepared || (playerState.isBuffering && sourceReady(playerState))) {
            CircularProgressIndicator(
                modifier = Modifier.align(Alignment.Center),
                color = MaterialTheme.colorScheme.primary
            )
        }

        if (controlsVisible) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopStart)
                    .background(Color.Black.copy(alpha = 0.55f))
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = { saveAndLeave() }) {
                    Text("← Back", color = Color.White)
                }
                Spacer(Modifier.width(6.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        currentRequest.title,
                        color = Color.White,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    currentRequest.subtitle?.takeIf { it.isNotBlank() }?.let {
                        Text(
                            it,
                            color = Color.White.copy(alpha = 0.75f),
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomCenter)
                    .background(Color.Black.copy(alpha = 0.55f))
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                val isVod = currentRequest.kind != ContentKind.LIVE && playerState.durationMs > 0
                if (isVod) {
                    val duration = playerState.durationMs.toFloat()
                    val sliderValue = (scrub ?: playerState.positionMs.toFloat()).coerceIn(0f, duration)
                    Slider(
                        value = sliderValue,
                        onValueChange = { scrub = it },
                        onValueChangeFinished = {
                            scrub?.let { engine.seekTo(it.toLong()) }
                            scrub = null
                        },
                        valueRange = 0f..duration,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        "${formatDuration(sliderValue.toLong())} / ${formatDuration(playerState.durationMs)}",
                        color = Color.White,
                        style = MaterialTheme.typography.labelSmall
                    )
                } else if (currentRequest.kind == ContentKind.LIVE) {
                    Text("LIVE", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium)
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    PlayerButton(if (playerState.isPlaying) "⏸ Pause" else "▶ Play") {
                        if (playerState.isPlaying) engine.pause() else engine.play()
                    }
                    if (currentRequest.kind != ContentKind.LIVE) {
                        PlayerButton("−10s") { engine.seekTo((playerState.positionMs - 10_000).coerceAtLeast(0)) }
                        PlayerButton("+10s") { engine.seekTo(playerState.positionMs + 10_000) }
                    } else {
                        PlayerButton("Reload") { engine.retry() }
                    }
                    PlayerButton("${trimSpeed(playerState.speed)}×") {
                        val current = SPEEDS.indexOfFirst { kotlin.math.abs(it - playerState.speed) < 0.01f }
                            .takeIf { it >= 0 } ?: 2
                        engine.setSpeed(SPEEDS[(current + 1) % SPEEDS.size])
                    }
                    PlayerButton(playerState.aspectRatio.name) {
                        engine.setAspectRatio(playerState.aspectRatio.next())
                    }
                    if (playerState.audioTracks.isNotEmpty()) {
                        PlayerButton("Audio") { showAudio = true }
                    }
                    if (playerState.subtitleTracks.isNotEmpty()) {
                        PlayerButton("Subs") { showSubtitle = true }
                    }
                }
            }
        }
    }

    if (showAudio) {
        TrackDialog(
            title = "Audio track",
            tracks = playerState.audioTracks,
            allowOff = false,
            onSelect = { id ->
                if (id != null) engine.selectAudioTrack(id)
                showAudio = false
            },
            onDismiss = { showAudio = false }
        )
    }

    if (showSubtitle) {
        TrackDialog(
            title = "Subtitles",
            tracks = playerState.subtitleTracks,
            allowOff = true,
            onSelect = { id ->
                engine.selectSubtitleTrack(id)
                showSubtitle = false
            },
            onDismiss = { showSubtitle = false }
        )
    }
}

private fun sourceReady(state: com.universal.iptv.core.player.PlayerState): Boolean =
    state.positionMs > 0 || state.isPlaying || state.hasVideo

private fun trimSpeed(speed: Float): String {
    val rounded = (kotlin.math.round(speed * 100f) / 100f)
    return if (rounded == rounded.toInt().toFloat()) rounded.toInt().toString() else rounded.toString()
}

@Composable
private fun PlayerButton(label: String, onClick: () -> Unit) {
    TextButton(onClick = onClick) {
        Text(label, color = Color.White)
    }
}

@Composable
private fun TrackDialog(
    title: String,
    tracks: List<com.universal.iptv.core.player.TrackInfo>,
    allowOff: Boolean,
    onSelect: (String?) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                if (allowOff) {
                    TextButton(onClick = { onSelect(null) }) { Text("Off") }
                }
                tracks.forEach { track ->
                    TextButton(onClick = { onSelect(track.id) }) {
                        Text((if (track.selected) "• " else "") + track.label)
                    }
                }
                if (tracks.isEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    Text("No tracks available", style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}
