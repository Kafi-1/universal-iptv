package com.universal.iptv

import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.network.ktor3.KtorNetworkFetcherFactory
import coil3.request.crossfade
import com.universal.iptv.core.AppGraph
import com.universal.iptv.core.createAppGraph
import com.universal.iptv.core.player.PlaybackRequest
import com.universal.iptv.core.ui.UniversalIptvTheme
import com.universal.iptv.feature.epg.EpgScreen
import com.universal.iptv.feature.home.HomeScreen
import com.universal.iptv.feature.livetv.LiveTvScreen
import com.universal.iptv.feature.movies.MovieDetailScreen
import com.universal.iptv.feature.movies.MoviesScreen
import com.universal.iptv.feature.playlists.AddPlaylistScreen
import com.universal.iptv.feature.playlists.PlaylistManagerScreen
import com.universal.iptv.feature.series.SeriesDetailScreen
import com.universal.iptv.feature.series.SeriesScreen
import com.universal.iptv.feature.settings.SettingsScreen
import com.universal.iptv.player.ExoPlayerEngine
import com.universal.iptv.player.PlayerScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {

    private val graph by lazy { createAppGraph(applicationContext) }
    private val engine by lazy { ExoPlayerEngine(applicationContext) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        SingletonImageLoader.setSafe { ctx ->
            ImageLoader.Builder(ctx)
                .components { add(KtorNetworkFetcherFactory()) }
                .crossfade(true)
                .build()
        }
        val initialUri = intent?.data
        setContent {
            AppRoot(graph, engine, initialUri)
        }
    }

    override fun onDestroy() {
        engine.release()
        super.onDestroy()
    }
}

private sealed interface Screen {
    data object Home : Screen
    data object Live : Screen
    data object Movies : Screen
    data class MovieDetail(val id: Long) : Screen
    data object SeriesList : Screen
    data class SeriesDetail(val id: Long) : Screen
    data object Epg : Screen
    data object Settings : Screen
    data object Playlists : Screen
    data object AddPlaylist : Screen
    data class Player(val request: PlaybackRequest) : Screen
}

@Composable
private fun AppRoot(graph: AppGraph, engine: ExoPlayerEngine, initialUri: Uri?) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val settings by graph.settings.settings.collectAsState()
    val backStack = remember { mutableStateListOf<Screen>(Screen.Home) }
    var localFileContent by remember { mutableStateOf<String?>(null) }
    var localFileName by remember { mutableStateOf<String?>(null) }

    fun navigate(screen: Screen) {
        backStack.add(screen)
    }

    fun goBack() {
        if (backStack.size > 1) backStack.removeAt(backStack.lastIndex)
    }

    fun loadLocalFile(uri: Uri) {
        scope.launch {
            val text = runCatching {
                withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        input.readBytes().toString(Charsets.UTF_8)
                    }
                }
            }.getOrNull()
            if (text != null) {
                localFileContent = text
                localFileName = uri.lastPathSegment?.substringAfterLast('/') ?: "local.m3u"
                navigate(Screen.AddPlaylist)
            }
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) loadLocalFile(uri)
    }

    LaunchedEffect(Unit) {
        if (initialUri != null) loadLocalFile(initialUri)
        withContext(Dispatchers.IO) {
            runCatching { graph.playlists.refreshAll() }
        }
    }

    val current = backStack.last()
    BackHandler(enabled = backStack.size > 1 && current !is Screen.Player) { goBack() }

    UniversalIptvTheme(themeMode = settings.themeMode) {
        Surface(modifier = Modifier.fillMaxSize()) {
            when (current) {
                Screen.Home -> HomeScreen(
                    graph = graph,
                    onOpenLive = { navigate(Screen.Live) },
                    onOpenMovies = { navigate(Screen.Movies) },
                    onOpenSeries = { navigate(Screen.SeriesList) },
                    onOpenEpg = { navigate(Screen.Epg) },
                    onOpenPlaylists = { navigate(Screen.Playlists) },
                    onOpenSettings = { navigate(Screen.Settings) },
                    onPlay = { navigate(Screen.Player(it)) }
                )

                Screen.Live -> LiveTvScreen(
                    graph = graph,
                    onPlay = { navigate(Screen.Player(it)) },
                    onOpenPlaylists = { navigate(Screen.Playlists) },
                    onBack = { goBack() }
                )

                Screen.Movies -> MoviesScreen(
                    graph = graph,
                    onOpenMovie = { navigate(Screen.MovieDetail(it)) },
                    onBack = { goBack() }
                )

                is Screen.MovieDetail -> MovieDetailScreen(
                    graph = graph,
                    movieId = current.id,
                    onPlay = { navigate(Screen.Player(it)) },
                    onBack = { goBack() }
                )

                Screen.SeriesList -> SeriesScreen(
                    graph = graph,
                    onOpenSeries = { navigate(Screen.SeriesDetail(it)) },
                    onBack = { goBack() }
                )

                is Screen.SeriesDetail -> SeriesDetailScreen(
                    graph = graph,
                    seriesId = current.id,
                    onPlay = { navigate(Screen.Player(it)) },
                    onBack = { goBack() }
                )

                Screen.Epg -> EpgScreen(
                    graph = graph,
                    onOpenPlaylists = { navigate(Screen.Playlists) },
                    onBack = { goBack() }
                )

                Screen.Settings -> SettingsScreen(
                    graph = graph,
                    onOpenPlaylists = { navigate(Screen.Playlists) },
                    onOpenEpg = { navigate(Screen.Epg) },
                    onBack = { goBack() }
                )

                Screen.Playlists -> PlaylistManagerScreen(
                    graph = graph,
                    onAdd = { navigate(Screen.AddPlaylist) },
                    onBack = { goBack() }
                )

                Screen.AddPlaylist -> AddPlaylistScreen(
                    graph = graph,
                    localFileContent = localFileContent,
                    localFileName = localFileName,
                    onPickLocalFile = { picker.launch(arrayOf("*/*")) },
                    onDone = {
                        while (backStack.size > 1 && backStack.last() !is Screen.Playlists) {
                            backStack.removeAt(backStack.lastIndex)
                        }
                        if (backStack.last() !is Screen.Playlists) navigate(Screen.Playlists)
                    },
                    onBack = { goBack() }
                )

                is Screen.Player -> PlayerScreen(
                    engine = engine,
                    request = current.request,
                    graph = graph,
                    onBack = { goBack() }
                )
            }
        }
    }
}
