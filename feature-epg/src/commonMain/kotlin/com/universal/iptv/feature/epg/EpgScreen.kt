package com.universal.iptv.feature.epg

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.universal.iptv.core.AppGraph
import com.universal.iptv.core.database.EpgProgramEntity
import com.universal.iptv.core.nowMillis
import com.universal.iptv.core.ui.EmptyView
import com.universal.iptv.core.ui.ScreenTopBar
import com.universal.iptv.core.ui.formatTimeOfDay
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun EpgScreen(
    graph: AppGraph,
    onOpenPlaylists: (() -> Unit)? = null,
    onBack: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val playlists by graph.playlists.playlists.collectAsState(initial = emptyList())

    var now by remember { mutableStateOf(nowMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000L)
            now = nowMillis()
        }
    }

    var url by remember { mutableStateOf("") }
    var query by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var messageIsError by remember { mutableStateOf(false) }

    val rangeStart = remember(now) { now - 30 * 60_000L }
    val rangeEnd = remember(now) { now + 4 * 3600_000L }
    val programs by remember(rangeStart, rangeEnd) { graph.epg.observePrograms(rangeStart, rangeEnd) }
        .collectAsState(initial = emptyList())

    val channelNames by produceState<Map<String, String>>(initialValue = emptyMap(), programs.size) {
        value = graph.epg.channelNames()
    }

    val searchResults by produceState<List<EpgProgramEntity>>(initialValue = emptyList(), query) {
        value = if (query.isBlank()) emptyList() else runCatching { graph.epg.search(query, nowMillis()) }.getOrDefault(emptyList())
    }

    fun importFromUrl() {
        if (busy || url.isBlank()) return
        busy = true
        message = null
        scope.launch {
            runCatching {
                val xml = graph.http.getText(url.trim(), maxBytes = 64 * 1024 * 1024)
                graph.epg.importXml(xml)
            }.onSuccess { n ->
                message = "Imported $n programs"
                messageIsError = false
            }.onFailure { t ->
                message = "EPG import failed: ${t.message ?: "unknown error"}"
                messageIsError = true
            }
            busy = false
        }
    }

    fun refreshFromPlaylists() {
        if (busy) return
        busy = true
        message = "Refreshing EPG from playlists…"
        messageIsError = false
        scope.launch {
            var total = 0
            var failures = 0
            for (p in playlists) {
                if (!p.enabled) continue
                runCatching { graph.epg.refresh(p.id) }
                    .onSuccess { total += it }
                    .onFailure { failures++ }
            }
            message = when {
                total > 0 -> "EPG refreshed: $total programs"
                failures > 0 -> "EPG refresh failed for the enabled playlists"
                else -> "No EPG found — set an EPG URL on a playlist or import an XMLTV URL above"
            }
            messageIsError = total == 0 && failures > 0
            busy = false
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        ScreenTopBar(title = "EPG Guide", subtitle = "Now to +4 hours", onBack = onBack)

        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = url,
                onValueChange = { url = it },
                placeholder = { Text("XMLTV URL (http://…/epg.xml)") },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            Button(onClick = { importFromUrl() }, enabled = !busy && url.isNotBlank()) { Text("Import") }
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            TextButton(onClick = { refreshFromPlaylists() }, enabled = !busy && playlists.isNotEmpty()) {
                Text("Refresh from playlists")
            }
            if (onOpenPlaylists != null) {
                TextButton(onClick = onOpenPlaylists) { Text("Playlists") }
            }
            if (busy) {
                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
            }
        }
        message?.let { msg ->
            Text(
                msg,
                style = MaterialTheme.typography.bodySmall,
                color = if (messageIsError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 2.dp)
            )
        }
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("Search programs") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)
        )

        if (query.isNotBlank()) {
            if (searchResults.isEmpty()) {
                EmptyView(
                    title = "No matching programs",
                    message = "No EPG programs contain “$query”.",
                    modifier = Modifier.weight(1f)
                )
            } else {
                LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                    items(searchResults, key = { it.id }) { p ->
                        ProgramRow(p, now)
                    }
                }
            }
        } else if (programs.isEmpty()) {
            EmptyView(
                title = "No EPG data",
                message = "Import an XMLTV guide or refresh from a playlist that provides EPG.",
                actionLabel = if (onOpenPlaylists != null) "Manage playlists" else null,
                onAction = onOpenPlaylists,
                modifier = Modifier.weight(1f)
            )
        } else {
            val grouped = remember(programs, channelNames) {
                programs.groupBy { it.tvgId }.toSortedMap(
                    compareBy<String> { channelNames[it] ?: it }
                )
            }
            LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                grouped.forEach { (tvgId, list) ->
                    item(key = "header-$tvgId") {
                        Text(
                            channelNames[tvgId] ?: tvgId,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                        )
                    }
                    items(list, key = { "program-${it.id}" }) { p ->
                        ProgramRow(p, now)
                    }
                }
            }
        }
    }
}

@Composable
private fun ProgramRow(program: EpgProgramEntity, now: Long) {
    val isCurrent = now >= program.startMs && now < program.endMs
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 2.dp),
        shape = RoundedCornerShape(8.dp),
        color = if (isCurrent) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.width(52.dp)) {
                Text(
                    formatTimeOfDay(program.startMs),
                    style = MaterialTheme.typography.titleSmall,
                    color = if (isCurrent) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
                )
                Text(
                    formatTimeOfDay(program.endMs),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    program.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = if (isCurrent) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val programDescription = program.description
                if (!programDescription.isNullOrBlank()) {
                    Text(
                        programDescription,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (isCurrent) {
                Spacer(Modifier.width(6.dp))
                Text(
                    "LIVE",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}
