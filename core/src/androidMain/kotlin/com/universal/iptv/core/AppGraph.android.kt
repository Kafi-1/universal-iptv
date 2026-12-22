package com.universal.iptv.core

import android.content.Context
import com.universal.iptv.core.database.createAppDatabase
import com.universal.iptv.core.network.HttpEngine
import com.universal.iptv.core.network.HttpEngineDefaults
import com.universal.iptv.core.provider.defaultProviderRegistry
import com.universal.iptv.core.settings.AndroidSettingsStore
import com.universal.iptv.core.vault.AndroidCredentialVault

fun createAppGraph(context: Context): AppGraph {
    val appContext = context.applicationContext
    val database = createAppDatabase(appContext)
    val http = HttpEngine(HttpEngineDefaults.client())
    val vault = AndroidCredentialVault(appContext)
    val settings = AndroidSettingsStore(appContext)
    val registry = defaultProviderRegistry(http)
    return AppGraph.assemble(database, http, vault, settings, registry)
}
