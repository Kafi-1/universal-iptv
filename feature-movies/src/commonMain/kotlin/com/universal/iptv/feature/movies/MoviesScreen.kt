package com.universal.iptv.feature.movies

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.universal.iptv.core.AppGraph
import com.universal.iptv.core.database.ChannelEntity
import com.universal.iptv.core.database.HistoryEntity
import com.universal.iptv.core.model.ContentKind
import com.universal.iptv.core.player.PlaybackRequest
import com.universal.iptv.core.ui.EmptyView
import com.universal.iptv.core.ui.PosterImage
import com.universal.iptv.core.ui.ScreenTopBar
import com.universal.iptv.core.ui.formatDuration
import kotlinx.coroutines.launch

@Composable
fun MoviesScreen(
    graph: AppGraph,
    onOpenMovie: (Long) -> Unit,
    onBack: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf<String?>(null) }
    val categories by graph.content.categories(ContentKind.MOVIE).collectAsState(initial = emptyList())
    val movies by graph.content.channels(ContentKind.MOVIE, selectedCategory, query, "name").collectAsState(initial = emptyList())

    Column(modifier = Modifier.fillMaxSize()) {
        ScreenTopBar(title = "Movies", subtitle = "${movies.size} title(s)", onBack = onBack)
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("Search movies") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp)
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                FilterChip(
                    selected = selectedCategory == null,
                    onClick = { selectedCategory = null },
                    label = { Text("All") }
                )
            }
            items(categories, key = { it.id }) { cat ->
                FilterChip(
                    selected = selectedCategory == cat.name,
                    onClick = { selectedCategory = if (selectedCategory == cat.name) null else cat.name },
                    label = { Text(cat.name) }
                )
            }
        }
        if (movies.isEmpty()) {
            EmptyView(
                title = "No movies",
                message = "Movies appear here when your playlist provides a VOD library."
            )
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 118.dp),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(movies, key = { it.id }) { movie ->
                    Surface(
                        onClick = { onOpenMovie(movie.id) },
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 1.dp
                    ) {
                        Column {
                            PosterImage(
                                url = movie.logoUrl,
                                name = movie.name,
                                modifier = Modifier.fillMaxWidth().aspectRatio(0.68f),
                                shape = RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp, bottomStart = 0.dp, bottomEnd = 0.dp)
                            )
                            Column(Modifier.padding(8.dp)) {
                                Text(
                                    movie.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val meta = buildString {
                                    movie.year?.let { append(it) }
                                    movie.rating?.let {
                                        if (isNotEmpty()) append(" · ")
                                        append("★ ${(it * 10).toInt() / 10.0}")
                                    }
                                }
                                if (meta.isNotBlank()) {
                                    Text(
                                        meta,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun MovieDetailScreen(
    graph: AppGraph,
    movieId: Long,
    onPlay: (PlaybackRequest) -> Unit,
    onBack: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val movie by produceState<ChannelEntity?>(initialValue = null, movieId) {
        value = graph.content.channel(movieId)
    }
    var favorite by remember(movieId) { mutableStateOf(false) }
    var history by remember(movieId) { mutableStateOf<HistoryEntity?>(null) }

    LaunchedEffect(movieId) {
        favorite = graph.content.isFavorite(ContentKind.MOVIE, movieId)
        history = graph.content.historyFor(ContentKind.MOVIE, movieId)
    }

    Column(modifier = Modifier.fillMaxSize()) {
        ScreenTopBar(title = movie?.name ?: "Movie", onBack = onBack)
        val current = movie
        if (current == null) {
            EmptyView(title = "Movie not found", message = "It may have been removed by a playlist refresh.")
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
            ) {
                Row(modifier = Modifier.fillMaxWidth()) {
                    PosterImage(
                        url = current.logoUrl,
                        name = current.name,
                        modifier = Modifier.height(220.dp).aspectRatio(0.68f)
                    )
                }
                Spacer(Modifier.height(12.dp))
                val meta = buildString {
                    current.categoryName?.let { append(it) }
                    current.year?.let {
                        if (isNotEmpty()) append(" · ")
                        append(it)
                    }
                    current.rating?.let {
                        if (isNotEmpty()) append(" · ")
                        append("★ ${(it * 10).toInt() / 10.0}")
                    }
                    current.durationSec?.takeIf { it > 0 }?.let {
                        if (isNotEmpty()) append(" · ")
                        append(formatDuration(it * 1000))
                    }
                }
                if (meta.isNotBlank()) {
                    Text(meta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    val resumePos = history?.positionMs ?: 0
                    Button(onClick = {
                        scope.launch { graph.content.buildChannelRequest(movieId)?.let(onPlay) }
                    }) {
                        Text(
                            if (resumePos > 5_000 && (history?.durationMs ?: 0) == 0L || (resumePos > 5_000 && (history?.durationMs ?: 0) > resumePos + 15_000)) {
                                "Resume ${formatDuration(resumePos)}"
                            } else {
                                "Play"
                            }
                        )
                    }
                    OutlinedButton(onClick = {
                        scope.launch {
                            favorite = graph.content.toggleFavorite(ContentKind.MOVIE, movieId, current.playlistId)
                        }
                    }) {
                        Text(if (favorite) "★ In favorites" else "☆ Favorite")
                    }
                }
                Spacer(Modifier.height(14.dp))
                val movieDescription = current.description
                if (!movieDescription.isNullOrBlank()) {
                    Text(current.name, style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(4.dp))
                    Text(movieDescription, style = MaterialTheme.typography.bodyMedium)
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}
