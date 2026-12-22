package com.universal.iptv.feature.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.universal.iptv.core.AppGraph
import com.universal.iptv.core.database.ChannelEntity
import com.universal.iptv.core.database.HistoryEntity
import com.universal.iptv.core.model.ContentKind
import com.universal.iptv.core.player.PlaybackRequest
import com.universal.iptv.core.ui.ChannelLogo
import com.universal.iptv.core.ui.EmptyView
import com.universal.iptv.core.ui.PosterImage
import com.universal.iptv.core.ui.ScreenTopBar
import com.universal.iptv.core.ui.SectionHeader
import kotlinx.coroutines.launch

@Composable
fun HomeScreen(
    graph: AppGraph,
    onOpenLive: () -> Unit,
    onOpenMovies: () -> Unit,
    onOpenSeries: () -> Unit,
    onOpenEpg: () -> Unit,
    onOpenPlaylists: () -> Unit,
    onOpenSettings: () -> Unit,
    onPlay: (PlaybackRequest) -> Unit
) {
    val scope = rememberCoroutineScope()
    val playlists by graph.playlists.playlists.collectAsState(initial = emptyList())
    val liveCount by graph.content.liveCount().collectAsState(initial = 0)
    val movieCount by graph.content.movieCount().collectAsState(initial = 0)
    val seriesCount by graph.content.seriesCount().collectAsState(initial = 0)
    val continueWatching by graph.content.continueWatching(10).collectAsState(initial = emptyList())
    val recentLive by graph.content.recentlyAddedLive(12).collectAsState(initial = emptyList())
    val favoriteLive by graph.content.favoriteChannels(ContentKind.LIVE).collectAsState(initial = emptyList())
    val favoriteMovies by graph.content.favoriteChannels(ContentKind.MOVIE).collectAsState(initial = emptyList())

    fun playHistory(h: HistoryEntity) {
        scope.launch {
            val req = if (h.kind == ContentKind.SERIES.name) {
                graph.content.buildEpisodeRequest(h.itemId)
            } else {
                graph.content.buildChannelRequest(h.itemId)
            }
            if (req != null) onPlay(req)
        }
    }

    fun playChannel(ch: ChannelEntity) {
        scope.launch { graph.content.buildChannelRequest(ch.id)?.let(onPlay) }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        ScreenTopBar(
            title = "Universal IPTV",
            subtitle = "Xtream · M3U · MAC Portal · JSON · Local",
            actions = {
                TextButton(onClick = onOpenPlaylists) { Text("Playlists") }
                TextButton(onClick = onOpenSettings) { Text("Settings") }
            }
        )
        if (playlists.isEmpty()) {
            EmptyView(
                title = "Welcome to Universal IPTV",
                message = "Add your first playlist to import live channels, movies and series.",
                actionLabel = "Add playlist",
                onAction = onOpenPlaylists,
                modifier = Modifier.fillMaxWidth().height(360.dp)
            )
        } else {
            LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        StatCard("Live TV", liveCount.toString(), Modifier.weight(1f), onOpenLive)
                        StatCard("Movies", movieCount.toString(), Modifier.weight(1f), onOpenMovies)
                        StatCard("Series", seriesCount.toString(), Modifier.weight(1f), onOpenSeries)
                    }
                }
                if (continueWatching.isNotEmpty()) {
                    item { SectionHeader("Continue watching") }
                    item { HorizontalHistoryRow(continueWatching) { playHistory(it) } }
                }
                val favorites = favoriteLive + favoriteMovies
                if (favorites.isNotEmpty()) {
                    item { SectionHeader("Favorites") }
                    item { HorizontalChannelRow(favorites) { playChannel(it) } }
                }
                if (recentLive.isNotEmpty()) {
                    item { SectionHeader("Recently added channels", actionLabel = "See all", onAction = onOpenLive) }
                    item { HorizontalChannelRow(recentLive) { playChannel(it) } }
                }
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(onClick = onOpenLive, modifier = Modifier.weight(1f)) { Text("Live TV") }
                        Button(onClick = onOpenEpg, modifier = Modifier.weight(1f)) { Text("EPG Guide") }
                    }
                }
                item {
                    val active = playlists.count { it.enabled }
                    Text(
                        "${playlists.size} playlist(s) · $active enabled",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun StatCard(label: String, value: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp
    ) {
        Column(
            modifier = Modifier.padding(vertical = 12.dp, horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(value, style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary)
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun HorizontalHistoryRow(items: List<HistoryEntity>, onClick: (HistoryEntity) -> Unit) {
    LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        items(items, key = { "${it.kind}-${it.itemId}" }) { h ->
            Surface(
                onClick = { onClick(h) },
                modifier = Modifier.width(190.dp),
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 2.dp
            ) {
                Column {
                    PosterImage(url = h.logoUrl, name = h.title, modifier = Modifier.fillMaxWidth().height(104.dp), shape = RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp, bottomStart = 0.dp, bottomEnd = 0.dp))
                    Column(Modifier.padding(8.dp)) {
                        Text(h.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val historySubtitle = h.subtitle
                        if (!historySubtitle.isNullOrBlank()) {
                            Text(
                                historySubtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (h.durationMs > 0) {
                            Spacer(Modifier.height(6.dp))
                            LinearProgressIndicator(
                                progress = { (h.positionMs.toFloat() / h.durationMs.toFloat()).coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth().height(4.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HorizontalChannelRow(items: List<ChannelEntity>, onClick: (ChannelEntity) -> Unit) {
    LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        items(items, key = { it.id }) { ch ->
            Surface(
                onClick = { onClick(ch) },
                modifier = Modifier.width(132.dp),
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 2.dp
            ) {
                Column(
                    modifier = Modifier.padding(10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    ChannelLogo(url = ch.logoUrl, name = ch.name, size = 56.dp)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        ch.name,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center
                    )
                    val channelCategory = ch.categoryName
                    if (!channelCategory.isNullOrBlank()) {
                        Text(
                            channelCategory,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }
    }
}
