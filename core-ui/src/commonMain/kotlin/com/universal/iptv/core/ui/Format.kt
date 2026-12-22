package com.universal.iptv.core.ui

private fun pad2(value: Long): String = if (value < 10) "0$value" else value.toString()

fun formatDuration(ms: Long): String {
    val totalSec = (ms / 1000).coerceAtLeast(0)
    val h = totalSec / 3600
    val m = (totalSec % 3600) / 60
    val s = totalSec % 60
    return if (h > 0) "$h:${pad2(m)}:${pad2(s)}" else "$m:${pad2(s)}"
}

fun formatAgo(nowMs: Long, thenMs: Long): String {
    val diff = (nowMs - thenMs).coerceAtLeast(0).toDouble()
    val minutes = diff / 60_000.0
    return when {
        minutes < 1 -> "just now"
        minutes < 60 -> "${minutes.toInt()}m ago"
        minutes < 24 * 60 -> "${(diff / 3_600_000.0).toInt()}h ago"
        minutes < 7 * 24 * 60 -> "${(diff / 86_400_000.0).toInt()}d ago"
        else -> "${(diff / 86_400_000.0).toInt()}d ago"
    }
}

fun formatEpochDate(epochSec: Long): String {
    if (epochSec <= 0) return "—"
    val days = epochSec / 86_400L
    val z = days + 719468
    val era = (if (z >= 0) z else z - 146096) / 146097
    val doe = z - era * 146097
    val yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365
    val y = yoe + era * 400
    val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
    val mp = (5 * doy + 2) / 153
    val d = doy - (153 * mp + 2) / 5 + 1
    val m = if (mp < 10) mp + 3 else mp - 9
    val year = if (m <= 2) y + 1 else y
    return "$year-${pad2(m)}-${pad2(d)}"
}

expect fun formatTimeOfDay(epochMs: Long): String
