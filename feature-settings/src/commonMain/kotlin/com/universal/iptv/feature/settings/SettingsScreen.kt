package com.universal.iptv.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.universal.iptv.core.AppGraph
import com.universal.iptv.core.settings.ThemeMode
import com.universal.iptv.core.ui.ScreenTopBar
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(
    graph: AppGraph,
    onOpenPlaylists: () -> Unit,
    onOpenEpg: () -> Unit,
    onBack: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val settings by graph.settings.settings.collectAsState()
    val playlists by graph.playlists.playlists.collectAsState(initial = emptyList())
    var status by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    fun refreshPlaylists() {
        if (busy) return
        busy = true
        status = "Refreshing playlists…"
        scope.launch {
            var failed = 0
            for (p in playlists) {
                if (!p.enabled) continue
                graph.playlists.refresh(p.id) { sp ->
                    status = "${p.name}: ${sp.stage}${if (sp.count > 0) " · ${sp.count}" else ""}"
                }.onFailure { failed++ }
            }
            status = if (failed == 0) "All playlists refreshed" else "Finished with $failed failure(s)"
            busy = false
        }
    }

    fun refreshEpg() {
        if (busy) return
        busy = true
        status = "Refreshing EPG…"
        scope.launch {
            var total = 0
            for (p in playlists) {
                if (!p.enabled) continue
                runCatching { graph.epg.refresh(p.id) }.onSuccess { total += it }
            }
            status = if (total > 0) "EPG refreshed: $total programs" else "No EPG data found for the enabled playlists"
            busy = false
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        ScreenTopBar(title = "Settings", onBack = onBack)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
        ) {
            SettingsSection("Appearance")
            Text("Theme", style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ThemeMode.entries.forEach { mode ->
                    FilterChip(
                        selected = settings.themeMode == mode,
                        onClick = { graph.settings.update { it.copy(themeMode = mode) } },
                        label = { Text(mode.label) }
                    )
                }
            }

            HorizontalDivider(Modifier.padding(vertical = 12.dp))
            SettingsSection("Playback")
            ToggleRow("Auto-play after opening", "Start playback immediately in the player", settings.autoPlay) { v ->
                graph.settings.update { it.copy(autoPlay = v) }
            }
            ToggleRow("Remember position", "Resume movies and episodes where you stopped", settings.rememberPosition) { v ->
                graph.settings.update { it.copy(rememberPosition = v) }
            }
            Spacer(Modifier.height(6.dp))
            Text("Buffer size", style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(5_000, 10_000, 15_000, 30_000).forEach { ms ->
                    FilterChip(
                        selected = settings.bufferMs == ms,
                        onClick = { graph.settings.update { it.copy(bufferMs = ms) } },
                        label = { Text("${ms / 1000}s") }
                    )
                }
            }

            HorizontalDivider(Modifier.padding(vertical = 12.dp))
            SettingsSection("EPG")
            ToggleRow("Auto refresh EPG", "Refresh the guide with playlists when supported", settings.epgAutoRefresh) { v ->
                graph.settings.update { it.copy(epgAutoRefresh = v) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = { onOpenEpg() }) { Text("Open EPG guide") }
                OutlinedButton(onClick = { refreshEpg() }, enabled = !busy && playlists.isNotEmpty()) { Text("Refresh EPG") }
            }

            HorizontalDivider(Modifier.padding(vertical = 12.dp))
            SettingsSection("Playlists")
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = onOpenPlaylists) { Text("Manage playlists") }
                OutlinedButton(onClick = { refreshPlaylists() }, enabled = !busy && playlists.isNotEmpty()) { Text("Refresh all") }
            }
            status?.let {
                Spacer(Modifier.height(6.dp))
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            HorizontalDivider(Modifier.padding(vertical = 12.dp))
            SettingsSection("Storage")
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = {
                    scope.launch {
                        graph.content.clearHistory()
                        status = "Watch history cleared"
                    }
                }) { Text("Clear watch history") }
                OutlinedButton(onClick = {
                    scope.launch {
                        graph.epg.clear()
                        status = "EPG cache cleared"
                    }
                }) { Text("Clear EPG cache") }
            }

            HorizontalDivider(Modifier.padding(vertical = 12.dp))
            SettingsSection("About")
            Text("Universal IPTV Player 1.0.0", style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(4.dp))
            Text(
                "Xtream Codes · M3U/M3U8 · MAC Portal · JSON · Local files. " +
                    "Credentials are encrypted with Android Keystore and never stored in the database.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun SettingsSection(title: String) {
    Text(
        title,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(bottom = 4.dp)
    )
}

@Composable
private fun ToggleRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
