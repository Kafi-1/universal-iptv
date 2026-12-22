package com.universal.iptv.core.ui

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

actual fun formatTimeOfDay(epochMs: Long): String =
    SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(epochMs))
