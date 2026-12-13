package de.cleantube.app.util

import java.text.NumberFormat
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

object Formatters {
    private val deLocale = Locale.GERMANY
    private val exactFmt: NumberFormat = NumberFormat.getIntegerInstance(deLocale)
    private val shortDateFmt = DateTimeFormatter.ofPattern("dd.MM.yyyy", deLocale)
    private val longDateFmt = DateTimeFormatter.ofPattern("EEEE, dd. MMMM yyyy", deLocale)
    private val clockFmt = DateTimeFormatter.ofPattern("HH:mm", deLocale)

    fun formatDurationHMS(totalSeconds: Long): String {
        val s = totalSeconds.coerceAtLeast(0L)
        val h = s / 3600
        val m = (s % 3600) / 60
        val sec = s % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
    }

    fun formatCompactCount(count: Long): String {
        if (count < 0) return ""
        return when {
            count >= 1_000_000_000L -> String.format(deLocale, "%.1f Mrd.", count / 1_000_000_000.0)
            count >= 1_000_000L -> String.format(deLocale, "%.1f Mio.", count / 1_000_000.0)
            count >= 1_000L -> String.format(deLocale, "%.1f Tsd.", count / 1_000.0)
            else -> exactFmt.format(count)
        }
    }

    fun formatExactNumber(count: Long): String = exactFmt.format(count)

    fun formatIsoShort(iso: String?): String? {
        if (iso.isNullOrBlank()) return null
        return runCatching { LocalDate.parse(iso.take(10)).format(shortDateFmt) }.getOrNull()
    }

    fun formatIsoLong(iso: String?): String? {
        if (iso.isNullOrBlank()) return null
        return runCatching { LocalDate.parse(iso.take(10)).format(longDateFmt) }.getOrNull()
    }

    fun formatRemainingWithEndClock(remainingMs: Long, playbackSpeed: Float): String {
        val speed = playbackSpeed.coerceAtLeast(0.25f)
        val realRemainingSec = ((remainingMs.coerceAtLeast(0L) / 1000.0) / speed).toLong()
        val endClock = LocalTime.now().plusSeconds(realRemainingSec).format(clockFmt)
        val speedSuffix = if (kotlin.math.abs(speed - 1f) > 0.01f) {
            " @${String.format(deLocale, "%.2f", speed).trimEnd('0').trimEnd(',')}x"
        } else {
            ""
        }
        return "-${formatDurationHMS(realRemainingSec)}$speedSuffix (Ende $endClock Uhr)"
    }

    fun normalizeChannelInput(raw: String?): String? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        var candidate = trimmed

        if (Regex("^https?://", RegexOption.IGNORE_CASE).containsMatchIn(candidate) ||
            Regex("^(www\\.|m\\.)?youtube\\.com/", RegexOption.IGNORE_CASE).containsMatchIn(candidate)
        ) {
            val withProto = if (candidate.startsWith("http", ignoreCase = true)) candidate else "https://$candidate"
            val uri = runCatching { java.net.URI(withProto) }.getOrNull() ?: return null
            val host = uri.host?.lowercase(Locale.ROOT) ?: return null
            if (!host.endsWith("youtube.com")) return null
            candidate = java.net.URLDecoder.decode(uri.path.orEmpty(), "UTF-8")
        }

        candidate = candidate.trimEnd('/')
        if (Regex("^/(watch|shorts|playlist|feed|results|live)\\b", RegexOption.IGNORE_CASE)
                .containsMatchIn(candidate)
        ) return null

        Regex("^/?(@[^/?#\\s]+)").find(candidate)?.let { return it.groupValues[1] }
        Regex("^/?channel/(UC[\\w-]{20,})", RegexOption.IGNORE_CASE).find(candidate)?.let { return it.groupValues[1] }
        if (Regex("^UC[\\w-]{20,}$").matches(candidate)) return candidate
        Regex("^/((?:c|user)/[^/?#\\s]+)", RegexOption.IGNORE_CASE).find(candidate)?.let { return "/${it.groupValues[1]}" }
        if (Regex("^[A-Za-z0-9._-]{2,}$").matches(candidate)) return "@$candidate"
        return null
    }

    fun channelKeyToUrl(key: String): String? = when {
        key.startsWith("@") -> "https://www.youtube.com/$key"
        Regex("^UC[\\w-]{20,}$").matches(key) -> "https://www.youtube.com/channel/$key"
        key.startsWith("/") -> "https://www.youtube.com$key"
        else -> null
    }

    fun extractVideoIdFromUrl(url: String?): String? {
        if (url.isNullOrBlank()) return null
        Regex("(?:v=|/shorts/|youtu\\.be/|/embed/|/live/)([\\w-]{11})").find(url)?.let {
            return it.groupValues[1]
        }
        return if (Regex("^[\\w-]{11}$").matches(url.trim())) url.trim() else null
    }

    fun parseRelativeAgeMinutes(text: String?): Long {
        if (text.isNullOrBlank()) return Long.MAX_VALUE
        val lower = text.lowercase(Locale.ROOT)
        if (Regex("\\b(gestern|yesterday)\\b").containsMatchIn(lower)) return 60L * 24L
        val m = Regex("(\\d+)\\s*(sek|sec|min|stund|hour|tag|day|woch|week|monat|month|jahr|year)").find(lower)
            ?: return Long.MAX_VALUE
        val n = m.groupValues[1].toLongOrNull() ?: return Long.MAX_VALUE
        val unit = m.groupValues[2]
        return when {
            unit.startsWith("sek") || unit.startsWith("sec") -> (n / 60L).coerceAtLeast(1L)
            unit.startsWith("min") -> n
            unit.startsWith("stund") || unit.startsWith("hour") -> n * 60L
            unit.startsWith("tag") || unit.startsWith("day") -> n * 60L * 24L
            unit.startsWith("woch") || unit.startsWith("week") -> n * 60L * 24L * 7L
            unit.startsWith("monat") || unit.startsWith("month") -> n * 60L * 24L * 30L
            unit.startsWith("jahr") || unit.startsWith("year") -> n * 60L * 24L * 365L
            else -> Long.MAX_VALUE
        }
    }

    fun sbCategoryLabel(category: String): String = when (category) {
        "sponsor" -> "Sponsor"
        "selfpromo" -> "Eigenwerbung / Merch"
        "interaction" -> "Abo- / Like-Erinnerung"
        "intro" -> "Intro / Pause"
        "outro" -> "Outro / Abspann"
        "preview" -> "Vorschau / Rückblick"
        "music_offtopic" -> "Nicht-Musik-Teil"
        else -> category
    }

    fun sbCategoryColorHex(category: String): Long = when (category) {
        "sponsor" -> 0xFF00D400
        "selfpromo" -> 0xFFFFFF00
        "interaction" -> 0xFFCC00FF
        "intro" -> 0xFF00FFFF
        "outro" -> 0xFF3B6CFF
        "preview" -> 0xFF008FD6
        "music_offtopic" -> 0xFFFF9900
        else -> 0xFF00D400
    }
}
