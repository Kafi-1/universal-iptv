package com.universal.iptv.core

import com.universal.iptv.core.database.AppDatabase
import com.universal.iptv.core.network.ConnectionTester
import com.universal.iptv.core.network.HttpEngine
import com.universal.iptv.core.provider.ProviderRegistry
import com.universal.iptv.core.repository.ContentRepository
import com.universal.iptv.core.repository.EpgRepository
import com.universal.iptv.core.repository.PlaylistRepository
import com.universal.iptv.core.settings.SettingsStore
import com.universal.iptv.core.vault.CredentialVault

/** Manual dependency container shared by the app and feature modules. */
class AppGraph(
    val database: AppDatabase,
    val http: HttpEngine,
    val vault: CredentialVault,
    val settings: SettingsStore,
    val registry: ProviderRegistry,
    val playlists: PlaylistRepository,
    val content: ContentRepository,
    val epg: EpgRepository,
    val connections: ConnectionTester
) {
    companion object {
        fun assemble(
            database: AppDatabase,
            http: HttpEngine,
            vault: CredentialVault,
            settings: SettingsStore,
            registry: ProviderRegistry
        ): AppGraph {
            val playlists = PlaylistRepository(database, registry, vault, http)
            val content = ContentRepository(database, playlists)
            val epg = EpgRepository(database, playlists)
            val connections = ConnectionTester(http)
            return AppGraph(database, http, vault, settings, registry, playlists, content, epg, connections)
        }
    }
}
