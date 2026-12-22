package com.universal.iptv.feature.playlists

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.universal.iptv.core.AppGraph
import com.universal.iptv.core.database.PlaylistEntity
import com.universal.iptv.core.model.AccountSummary
import com.universal.iptv.core.model.AutoUpdateMode
import com.universal.iptv.core.model.JsonConfig
import com.universal.iptv.core.model.M3uConfig
import com.universal.iptv.core.model.PlaylistType
import com.universal.iptv.core.model.ProviderException
import com.universal.iptv.core.model.SourceConfig
import com.universal.iptv.core.model.StalkerConfig
import com.universal.iptv.core.model.XtreamConfig
import com.universal.iptv.core.nowMillis
import com.universal.iptv.core.ui.EmptyView
import com.universal.iptv.core.ui.InfoRow
import com.universal.iptv.core.ui.ScreenTopBar
import com.universal.iptv.core.ui.StatusChip
import com.universal.iptv.core.ui.formatAgo
import com.universal.iptv.core.ui.formatEpochDate
import kotlinx.coroutines.launch

@Composable
fun PlaylistManagerScreen(
    graph: AppGraph,
    onAdd: () -> Unit,
    onBack: () -> Unit
) {
    val playlists by graph.playlists.playlists.collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope()
    val progress = remember { mutableStateMapOf<Long, String>() }
    var pendingDelete by remember { mutableStateOf<PlaylistEntity?>(null) }
    var pendingRename by remember { mutableStateOf<PlaylistEntity?>(null) }
    var message by remember { mutableStateOf<String?>(null) }

    fun startRefresh(id: Long) {
        if (progress.containsKey(id)) return
        progress[id] = "Starting import…"
        scope.launch {
            graph.playlists.refresh(id) { sp ->
                progress[id] = if (sp.count > 0) "${sp.stage} · ${sp.count}" else sp.stage
            }.onFailure { t ->
                message = t.message ?: "Import failed"
            }
            progress.remove(id)
        }
    }

    LaunchedEffect(playlists.map { it.id to it.status }) {
        for (p in playlists) {
            if (p.status == "NEW" && !progress.containsKey(p.id)) startRefresh(p.id)
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        ScreenTopBar(title = "Playlists", onBack = onBack, actions = {
            TextButton(onClick = onAdd) { Text("+ Add") }
        })
        if (playlists.isEmpty()) {
            EmptyView(
                title = "No playlists yet",
                message = "Add an Xtream, M3U, MAC portal, JSON or local playlist to start watching.",
                actionLabel = "Add playlist",
                onAction = onAdd
            )
        } else {
            message?.let { msg ->
                Surface(
                    color = MaterialTheme.colorScheme.error.copy(alpha = 0.15f),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            msg,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f).padding(10.dp)
                        )
                        TextButton(onClick = { message = null }) { Text("Dismiss") }
                    }
                }
            }
            LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                items(playlists, key = { it.id }) { p ->
                    PlaylistRow(
                        playlist = p,
                        progressText = progress[p.id],
                        onRefresh = { startRefresh(p.id) },
                        onToggle = { enabled -> scope.launch { graph.playlists.setEnabled(p.id, enabled) } },
                        onRename = { pendingRename = p },
                        onDelete = { pendingDelete = p },
                        onCycleAutoUpdate = {
                            val modes = AutoUpdateMode.entries
                            val index = modes.indexOfFirst { it.name == p.autoUpdateMode }
                            val next = modes[(index + 1).mod(modes.size)]
                            scope.launch { graph.playlists.setAutoUpdateMode(p.id, next) }
                        }
                    )
                }
            }
        }
    }

    pendingRename?.let { playlist ->
        var text by remember(playlist.id) { mutableStateOf(playlist.name) }
        AlertDialog(
            onDismissRequest = { pendingRename = null },
            title = { Text("Rename playlist") },
            text = {
                OutlinedTextField(value = text, onValueChange = { text = it }, label = { Text("Name") }, singleLine = true)
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch { graph.playlists.rename(playlist.id, text) }
                    pendingRename = null
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { pendingRename = null }) { Text("Cancel") } }
        )
    }

    pendingDelete?.let { playlist ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("Delete playlist?") },
            text = { Text("${playlist.name} and all imported channels, movies, series and episodes will be removed.") },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch { graph.playlists.delete(playlist.id) }
                    pendingDelete = null
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun PlaylistRow(
    playlist: PlaylistEntity,
    progressText: String?,
    onRefresh: () -> Unit,
    onToggle: (Boolean) -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onCycleAutoUpdate: () -> Unit
) {
    val statusColor = when (playlist.status) {
        "READY" -> Color(0xFF3BC17A)
        "ERROR" -> MaterialTheme.colorScheme.error
        "IMPORTING", "NEW" -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(playlist.name, style = MaterialTheme.typography.titleMedium)
                    val typeLabel = runCatching { PlaylistType.valueOf(playlist.type).label }.getOrDefault(playlist.type)
                    Text(
                        "$typeLabel · ${playlist.source.orEmpty()}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
                StatusChip(playlist.status, statusColor)
                Spacer(Modifier.width(8.dp))
                Switch(checked = playlist.enabled, onCheckedChange = onToggle)
            }
            if (playlist.status != "NEW") {
                Spacer(Modifier.height(6.dp))
                Text(
                    "${playlist.liveCount} live · ${playlist.movieCount} movies · ${playlist.seriesCount} series",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (progressText != null) {
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    Text(progressText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                }
            }
            val statusMessage = playlist.statusMessage
            if (playlist.status == "ERROR" && !statusMessage.isNullOrBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(statusMessage, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onRefresh, enabled = progressText == null) { Text("Refresh") }
                TextButton(onClick = onRename) { Text("Rename") }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onDelete) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                val autoLabel = runCatching { AutoUpdateMode.valueOf(playlist.autoUpdateMode).label }.getOrDefault("Manual only")
                TextButton(onClick = onCycleAutoUpdate) { Text("Auto: $autoLabel") }
                Spacer(Modifier.weight(1f))
                Text(
                    "Updated ${formatAgo(nowMillis(), playlist.updatedAt)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
fun AddPlaylistScreen(
    graph: AppGraph,
    localFileContent: String? = null,
    localFileName: String? = null,
    onPickLocalFile: (() -> Unit)? = null,
    onDone: (Long) -> Unit,
    onBack: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var type by remember { mutableStateOf(PlaylistType.XTREAM) }
    var name by remember { mutableStateOf("") }
    var epgUrl by remember { mutableStateOf("") }

    var server by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }

    var m3uUrl by remember { mutableStateOf("") }
    var userAgent by remember { mutableStateOf("") }
    var referer by remember { mutableStateOf("") }

    var portalUrl by remember { mutableStateOf("") }
    var mac by remember { mutableStateOf("") }

    var jsonUrl by remember { mutableStateOf("") }
    var apiKey by remember { mutableStateOf("") }
    var bearer by remember { mutableStateOf("") }

    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var summary by remember { mutableStateOf<AccountSummary?>(null) }

    fun buildConfig(): SourceConfig = when (type) {
        PlaylistType.XTREAM -> XtreamConfig(server = server.trim(), username = username.trim(), password = password)
        PlaylistType.M3U -> M3uConfig(
            url = m3uUrl.trim(),
            userAgent = userAgent.takeIf { it.isNotBlank() },
            referer = referer.takeIf { it.isNotBlank() }
        )

        PlaylistType.MAC_PORTAL -> StalkerConfig(portalUrl = portalUrl.trim(), mac = mac.trim())
        PlaylistType.JSON -> JsonConfig(
            url = jsonUrl.trim(),
            apiKey = apiKey.takeIf { it.isNotBlank() },
            bearerToken = bearer.takeIf { it.isNotBlank() }
        )

        PlaylistType.LOCAL_FILE -> M3uConfig(url = null, content = localFileContent)
        PlaylistType.CUSTOM -> M3uConfig(url = m3uUrl.trim())
    }

    fun test() {
        if (busy) return
        busy = true
        error = null
        summary = null
        scope.launch {
            runCatching { graph.playlists.validate(type, buildConfig()) }
                .onSuccess { summary = it }
                .onFailure { error = it.message ?: "Connection test failed" }
            busy = false
        }
    }

    fun add() {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            runCatching {
                val id = when (type) {
                    PlaylistType.XTREAM -> graph.playlists.addXtream(name, server, username, password)
                    PlaylistType.M3U -> graph.playlists.addM3u(name, m3uUrl, userAgent.ifBlank { null }, referer.ifBlank { null })
                    PlaylistType.MAC_PORTAL -> graph.playlists.addStalker(name, portalUrl, mac)
                    PlaylistType.JSON -> graph.playlists.addJson(
                        name = name,
                        url = jsonUrl,
                        apiKey = apiKey.ifBlank { null },
                        bearerToken = bearer.ifBlank { null }
                    )

                    PlaylistType.LOCAL_FILE -> {
                        if (localFileContent.isNullOrBlank()) throw ProviderException("Choose an M3U/M3U8 file first")
                        graph.playlists.addM3u(
                            name.ifBlank { localFileName?.substringBeforeLast('.') ?: "Local playlist" },
                            url = null,
                            localContent = localFileContent
                        )
                    }

                    PlaylistType.CUSTOM -> graph.playlists.addM3u(name, m3uUrl)
                }
                if (epgUrl.isNotBlank()) graph.playlists.setEpgUrl(id, epgUrl)
                id
            }.onSuccess { id ->
                busy = false
                onDone(id)
            }.onFailure {
                error = it.message ?: "Could not add playlist"
                busy = false
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        ScreenTopBar(title = "Add playlist", onBack = onBack)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
        ) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(listOf(PlaylistType.XTREAM, PlaylistType.M3U, PlaylistType.MAC_PORTAL, PlaylistType.JSON, PlaylistType.LOCAL_FILE)) { t ->
                    FilterChip(
                        selected = type == t,
                        onClick = {
                            type = t
                            error = null
                            summary = null
                        },
                        label = { Text(t.label) }
                    )
                }
            }
            Spacer(Modifier.height(8.dp))

            when (type) {
                PlaylistType.XTREAM -> {
                    Field("Server URL", server, { server = it }, hint = "e.g. http://host:port")
                    Field("Username", username, { username = it })
                    Field("Password", password, { password = it }, password = true)
                }

                PlaylistType.M3U -> {
                    Field("Playlist URL", m3uUrl, { m3uUrl = it }, hint = "http://…/playlist.m3u or .m3u8")
                    Field("User-Agent (optional)", userAgent, { userAgent = it })
                    Field("Referer (optional)", referer, { referer = it })
                }

                PlaylistType.MAC_PORTAL -> {
                    Field("Portal URL", portalUrl, { portalUrl = it }, hint = "e.g. http://host:port/c/ or http://host:port")
                    Field("MAC address", mac, { mac = it }, hint = "e.g. 00:1A:79:AA:BB:CC")
                }

                PlaylistType.JSON -> {
                    Field("JSON endpoint URL", jsonUrl, { jsonUrl = it }, hint = "Returns an array or object of stream entries")
                    Field("API key (optional)", apiKey, { apiKey = it })
                    Field("Bearer token (optional)", bearer, { bearer = it })
                }

                PlaylistType.LOCAL_FILE -> {
                    Spacer(Modifier.height(4.dp))
                    Button(onClick = { onPickLocalFile?.invoke() }, enabled = onPickLocalFile != null && !busy) {
                        Text("Choose M3U / M3U8 file")
                    }
                    Spacer(Modifier.height(6.dp))
                    if (localFileContent != null) {
                        Text(
                            "Selected: ${localFileName ?: "playlist"} (${localFileContent.length / 1024} KB)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    } else {
                        Text(
                            "Pick a playlist file stored on this device.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                PlaylistType.CUSTOM -> Field("URL", m3uUrl, { m3uUrl = it })
            }

            Spacer(Modifier.height(4.dp))
            Field("Playlist name (optional)", name, { name = it })
            Field("EPG URL (optional)", epgUrl, { epgUrl = it }, hint = "XMLTV guide URL overrides the source default")

            if (busy) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 6.dp)) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    Text("Working…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                }
            }

            error?.let {
                Surface(
                    color = MaterialTheme.colorScheme.error.copy(alpha = 0.15f),
                    modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)
                ) {
                    Text(
                        it,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            summary?.let { s ->
                Card(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                    Column(Modifier.padding(12.dp)) {
                        Text("Connection successful", style = MaterialTheme.typography.titleSmall, color = Color(0xFF3BC17A))
                        Spacer(Modifier.height(4.dp))
                        InfoRow("Provider", s.provider)
                        InfoRow("Status", s.status)
                        s.accountId?.let { InfoRow("Account", it) }
                        s.expiresAtEpochSec?.let { InfoRow("Expires", formatEpochDate(it)) }
                        s.maxConnections?.let { InfoRow("Max connections", it.toString()) }
                        s.activeConnections?.let { InfoRow("Active", it.toString()) }
                        for ((k, v) in s.extra) InfoRow(k, v)
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = { test() }, enabled = !busy) { Text("Test connection") }
                Button(onClick = { add() }, enabled = !busy) { Text("Add & import") }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun Field(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    password: Boolean = false,
    hint: String? = null
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
        supportingText = hint?.let { { Text(it) } },
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)
    )
}
