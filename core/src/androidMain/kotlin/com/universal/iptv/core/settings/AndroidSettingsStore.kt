package com.universal.iptv.core.settings

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

class AndroidSettingsStore(context: Context) : SettingsStore {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val state = MutableStateFlow(load())
    private val lock = Any()

    override val settings: StateFlow<AppSettings> = state

    override fun update(transform: (AppSettings) -> AppSettings) {
        synchronized(lock) {
            val next = transform(state.value)
            prefs.edit()
                .putString("themeMode", next.themeMode.name)
                .putBoolean("autoPlay", next.autoPlay)
                .putBoolean("rememberPosition", next.rememberPosition)
                .putInt("bufferMs", next.bufferMs)
                .putBoolean("epgAutoRefresh", next.epgAutoRefresh)
                .putBoolean("showChannelNumbers", next.showChannelNumbers)
                .apply()
            state.value = next
        }
    }

    private fun load(): AppSettings = AppSettings(
        themeMode = runCatching {
            ThemeMode.valueOf(prefs.getString("themeMode", ThemeMode.DARK.name) ?: ThemeMode.DARK.name)
        }.getOrDefault(ThemeMode.DARK),
        autoPlay = prefs.getBoolean("autoPlay", true),
        rememberPosition = prefs.getBoolean("rememberPosition", true),
        bufferMs = prefs.getInt("bufferMs", 15_000),
        epgAutoRefresh = prefs.getBoolean("epgAutoRefresh", true),
        showChannelNumbers = prefs.getBoolean("showChannelNumbers", true)
    )

    private companion object {
        const val PREFS = "universal_iptv_settings"
    }
}
