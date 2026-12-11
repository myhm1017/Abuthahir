package com.cooldown.app.ui

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val timeFmt get() = DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault())
private val dayFmt get() = DateTimeFormatter.ofPattern("EEE, d MMM", Locale.getDefault())

/** "Today 9:00 PM", "Tomorrow 9:00 AM" or "Sat, 13 Dec · 9:00 AM". */
fun formatEndTime(epochMs: Long): String {
    val zone = ZoneId.systemDefault()
    val dt = Instant.ofEpochMilli(epochMs).atZone(zone)
    val today = LocalDate.now(zone)
    val day = when (dt.toLocalDate()) {
        today -> "Today"
        today.plusDays(1) -> "Tomorrow"
        else -> dt.format(dayFmt) + " ·"
    }
    return "$day ${dt.format(timeFmt)}"
}

/** "2d 4h", "17h 40m", "12m 05s", "42s". */
fun formatRemaining(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    val d = s / 86_400
    val h = (s % 86_400) / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    return when {
        d > 0 -> "${d}d ${h}h"
        h > 0 -> "${h}h ${m}m"
        m > 0 -> "${m}m ${"%02d".format(sec)}s"
        else -> "${sec}s"
    }
}

/** Countdown with seconds for the big displays: "17:40:12" or "2d 04:10:05". */
fun formatClock(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    val d = s / 86_400
    val h = (s % 86_400) / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    val hms = "%02d:%02d:%02d".format(h, m, sec)
    return if (d > 0) "${d}d $hms" else hms
}
