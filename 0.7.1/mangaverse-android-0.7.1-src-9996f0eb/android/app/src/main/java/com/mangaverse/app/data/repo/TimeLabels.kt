package com.mangaverse.app.data.repo

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Turns stored epoch-millis timestamps into the short labels the screens show. */
object TimeLabels {
    private val clock = DateTimeFormatter.ofPattern("HH:mm")

    fun relative(now: Long, ts: Long): String {
        val mins = ((now - ts) / 60_000).coerceAtLeast(0)
        val hours = mins / 60
        val days = hours / 24
        return when {
            mins < 2 -> "Just now"
            mins < 60 -> "$mins minutes ago"
            hours < 24 -> if (hours == 1L) "1 hour ago" else "$hours hours ago"
            days == 1L -> "Yesterday"
            days < 7 -> "$days days ago"
            days < 14 -> "1 week ago"
            days < 30 -> "${days / 7} weeks ago"
            days < 60 -> "1 month ago"
            else -> "${days / 30} months ago"
        }
    }

    /** History style: "Today, 11:42", "Yesterday, 22:05", then relative. */
    fun historyLabel(now: Long, ts: Long, zone: ZoneId = ZoneId.systemDefault()): String {
        val day = Instant.ofEpochMilli(ts).atZone(zone).toLocalDate()
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val time = Instant.ofEpochMilli(ts).atZone(zone).toLocalTime().format(clock)
        return when (today.toEpochDay() - day.toEpochDay()) {
            0L -> "Today, $time"
            1L -> "Yesterday, $time"
            else -> relative(now, ts)
        }
    }

    /** Parses the phase 1 sample labels ("2 hours ago", "Yesterday, 22:05") into an offset in ms. Seeding only. */
    fun sampleOffsetMs(label: String): Long {
        val l = label.substringBefore(',').trim().lowercase()
        val h = 3_600_000L; val d = 24 * h
        Regex("""(\d+) hours? ago""").matchEntire(l)?.let { return it.groupValues[1].toLong() * h }
        Regex("""(\d+) days? ago""").matchEntire(l)?.let { return it.groupValues[1].toLong() * d }
        Regex("""(\d+) weeks? ago""").matchEntire(l)?.let { return it.groupValues[1].toLong() * 7 * d }
        Regex("""(\d+) months? ago""").matchEntire(l)?.let { return it.groupValues[1].toLong() * 30 * d }
        return when (l) { "yesterday" -> d + 2 * h; "today" -> 2 * h; else -> 0L }
    }
}
