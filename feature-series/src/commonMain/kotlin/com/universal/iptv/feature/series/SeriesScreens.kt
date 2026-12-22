package com.universal.iptv.feature.series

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.universal.iptv.core.AppGraph
import com.universal.iptv.core.database.EpisodeEntity
import com.universal.iptv.core.database.SeriesEntity
import com.universal.iptv.core.model.ContentKind
import com.universal.iptv.core.player.PlaybackRequest
import com.universal.iptv.core.ui.EmptyView
import com.universal.iptv.core.ui.LoadingView
import com.universal.iptv.core.ui.PosterImage
import com.universal.iptv.core.ui.ScreenTopBar
import com.universal.iptv.core.ui.formatDuration
import kotlinx.coroutines.launch

@Composable
fun SeriesScreen(
    graph: AppGraph,
    onOpenSeries: (Long) -> Unit,
    onBack: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf<String?>(null) }
    val categories by graph.content.categories(ContentKind.SERIES).collectAsState(initial = emptyList())
    val seriesList by graph.content.series(selectedCategory, query).collectAsState(initial = emptyList())

    Column(modifier = Modifier.fillMaxSize()) {
        ScreenTopBar(title = "Series", subtitle = "${seriesList.size} title(s)", onBack = onBack)
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("Search series") },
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
        if (seriesList.isEmpty()) {
            EmptyView(
                title = "No series",
                message = "Series appear here when your playlist provides a series library."
            )
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 118.dp),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(seriesList, key = { it.id }) { s ->
                    Surface(
                        onClick = { onOpenSeries(s.id) },
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 1.dp
                    ) {
                        Column {
                            PosterImage(
                                url = s.coverUrl,
                                name = s.name,
                                modifier = Modifier.fillMaxWidth().aspectRatio(0.68f),
                                shape = RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp, bottomStart = 0.dp, bottomEnd = 0.dp)
                            )
                            Column(Modifier.padding(8.dp)) {
                                Text(s.name, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                if (s.year != null) {
                                    Text(
                                        s.year.toString(),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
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
fun SeriesDetailScreen(
    graph: AppGraph,
    seriesId: Long,
    onPlay: (PlaybackRequest) -> Unit,
    onBack: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var series by remember(seriesId) { mutableStateOf<SeriesEntity?>(null) }
    var episodes by remember(seriesId) { mutableStateOf<List<EpisodeEntity>?>(null) }
    var loadError by remember(seriesId) { mutableStateOf<String?>(null) }
    var favorite by remember(seriesId) { mutableStateOf(false) }
    var selectedSeason by remember(seriesId) { mutableStateOf<Int?>(null) }
    var reloadKey by remember(seriesId) { mutableStateOf(0) }

    LaunchedEffect(seriesId, reloadKey) {
        val entity = graph.content.series(seriesId)
        series = entity
        favorite = graph.content.isFavorite(ContentKind.SERIES, seriesId)
        loadError = null
        episodes = null
        try {
            val loaded = graph.content.loadEpisodes(seriesId)
            episodes = loaded
            if (selectedSeason == null) selectedSeason = loaded.firstOrNull()?.seasonNumber
        } catch (t: Throwable) {
            loadError = t.message ?: "Could not load episodes"
            episodes = emptyList()
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        ScreenTopBar(title = series?.name ?: "Series", onBack = onBack)
        val current = series
        if (current != null) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp)
            ) {
                PosterImage(
                    url = current.coverUrl,
                    name = current.name,
                    modifier = Modifier.width(96.dp).height(140.dp)
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(current.name, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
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
                    }
                    if (meta.isNotBlank()) {
                        Text(meta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    val seriesDescription = current.description
                    if (!seriesDescription.isNullOrBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            seriesDescription,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    OutlinedButton(onClick = {
                        scope.launch {
                            favorite = graph.content.toggleFavorite(ContentKind.SERIES, seriesId, current.playlistId)
                        }
                    }) {
                        Text(if (favorite) "★ In favorites" else "☆ Favorite")
                    }
                }
            }
        }

        val eps = episodes
        val err = loadError
        when {
            eps == null && err == null -> LoadingView(message = "Loading episodes…", modifier = Modifier.weight(1f))
            err != null -> Column(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(8.dp))
                Button(onClick = { reloadKey++ }) { Text("Retry") }
            }

            eps.isNullOrEmpty() -> EmptyView(
                title = "No episodes",
                message = "This series has no episode list on the source."
            )

            else -> {
                val seasons = eps.groupBy { it.seasonNumber }.toSortedMap()
                val season = selectedSeason?.takeIf { seasons.containsKey(it) } ?: seasons.keys.first()
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(seasons.keys.toList()) { s ->
                        FilterChip(
                            selected = s == season,
                            onClick = { selectedSeason = s },
                            label = { Text("Season $s") }
                        )
                    }
                }
                LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                    items(seasons[season].orEmpty(), key = { it.id }) { ep ->
                        Surface(
                            onClick = {
                                scope.launch { graph.content.buildEpisodeRequest(ep.id)?.let(onPlay) }
                            },
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 3.dp),
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surface,
                            tonalElevation = 1.dp
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "E${ep.episodeNumber}",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.width(44.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(ep.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    val episodeDescription = ep.description
                                    if (!episodeDescription.isNullOrBlank()) {
                                        Text(
                                            episodeDescription,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                ep.durationSec?.takeIf { it > 0 }?.let {
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        formatDuration(it * 1000),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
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
