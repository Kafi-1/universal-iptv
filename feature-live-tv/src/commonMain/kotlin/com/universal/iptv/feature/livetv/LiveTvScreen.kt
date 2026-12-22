package com.universal.iptv.feature.livetv

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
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
import com.universal.iptv.core.model.ContentKind
import com.universal.iptv.core.player.PlaybackRequest
import com.universal.iptv.core.ui.ChannelLogo
import com.universal.iptv.core.ui.EmptyView
import com.universal.iptv.core.ui.ScreenTopBar
import kotlinx.coroutines.launch

@Composable
fun LiveTvScreen(
    graph: AppGraph,
    onPlay: (PlaybackRequest) -> Unit,
    onOpenPlaylists: (() -> Unit)? = null,
    onBack: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf<String?>(null) }
    var sort by remember { mutableStateOf("number") }

    val categories by graph.content.categories(ContentKind.LIVE).collectAsState(initial = emptyList())
    val channels by graph.content.channels(ContentKind.LIVE, selectedCategory, query, sort).collectAsState(initial = emptyList())
    val favoriteIds by graph.content.favoriteChannelIds(ContentKind.LIVE).collectAsState(initial = emptySet())

    LaunchedEffect(categories.map { it.name }) {
        val current = selectedCategory
        if (current != null && categories.none { it.name == current }) selectedCategory = null
    }

    Column(modifier = Modifier.fillMaxSize()) {
        ScreenTopBar(title = "Live TV", subtitle = "${channels.size} channel(s)", onBack = onBack)
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("Search channels") },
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
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Sort:", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FilterChip(selected = sort == "number", onClick = { sort = "number" }, label = { Text("Number") })
            FilterChip(selected = sort == "name", onClick = { sort = "name" }, label = { Text("A–Z") })
        }
        if (channels.isEmpty()) {
            EmptyView(
                title = "No live channels",
                message = if (query.isNotBlank() || selectedCategory != null) {
                    "No channels match the current filter."
                } else {
                    "Add a playlist or refresh an existing one to import channels."
                },
                actionLabel = if (onOpenPlaylists != null && query.isBlank() && selectedCategory == null) "Manage playlists" else null,
                onAction = onOpenPlaylists
            )
        } else {
            LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                items(channels, key = { it.id }) { ch ->
                    val favored = favoriteIds.contains(ch.id)
                    Surface(
                        onClick = {
                            scope.launch { graph.content.buildChannelRequest(ch.id)?.let(onPlay) }
                        },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 3.dp),
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 1.dp
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ChannelLogo(url = ch.logoUrl, name = ch.name, size = 40.dp)
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(ch.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                val meta = buildString {
                                    append(ch.categoryName ?: "Uncategorized")
                                    ch.channelNumber?.let { append(" · #$it") }
                                }
                                Text(
                                    meta,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            TextButton(onClick = {
                                scope.launch { graph.content.toggleFavorite(ContentKind.LIVE, ch.id, ch.playlistId) }
                            }) {
                                Text(
                                    if (favored) "★" else "☆",
                                    color = if (favored) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
