package com.universal.iptv.core.settings

import kotlinx.coroutines.flow.StateFlow

enum class ThemeMode(val label: String) {
    SYSTEM("Follow system"),
    DARK("Dark"),
    LIGHT("Light")
}

data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.DARK,
    val autoPlay: Boolean = true,
    val rememberPosition: Boolean = true,
    val bufferMs: Int = 15_000,
    val epgAutoRefresh: Boolean = true,
    val showChannelNumbers: Boolean = true
)

interface SettingsStore {
    val settings: StateFlow<AppSettings>
    fun update(transform: (AppSettings) -> AppSettings)
}
