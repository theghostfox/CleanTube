package de.cleantube.app.util

import de.cleantube.app.model.Chapter

object Chapters {
    private val timestampLine = Regex("""^[\s\-–—•*▶►\[(]*((?:\d{1,2}:)?\d{1,2}:\d{2})[\])]?[\s\-–—:|.]*(.*)$""")
    private val trailingTimestamp = Regex("""^(.+?)[\s\-–—:|(\[]+((?:\d{1,2}:)?\d{1,2}:\d{2})[\])]?\s*$""")

    /**
     * Kapitel aus der Beschreibung lesen, falls YouTube selbst keine liefert.
     * Es gelten YouTubes eigene Regeln: mindestens drei Marken, die erste bei 0:00, aufsteigend.
     */
    fun fromDescription(description: String, durationSec: Long): List<Chapter> {
        val found = description.lineSequence().mapNotNull { raw ->
            val line = raw.trim()
            timestampLine.find(line)?.let { m ->
                chapter(m.groupValues[2], m.groupValues[1])
            } ?: trailingTimestamp.find(line)?.let { m ->
                chapter(m.groupValues[1], m.groupValues[2])
            }
        }.toList()

        val start = found.indexOfFirst { it.startSec == 0L }
        if (start < 0) return emptyList()
        val result = mutableListOf(found[start])
        for (ch in found.drop(start + 1)) {
            if (ch.startSec <= result.last().startSec) break
            if (durationSec > 0 && ch.startSec >= durationSec) break
            result.add(ch)
        }
        return if (result.size >= 3) result else emptyList()
    }

    fun indexAt(chapters: List<Chapter>, positionMs: Long): Int =
        chapters.indexOfLast { it.startSec * 1000L <= positionMs }.coerceAtLeast(0)

    private fun chapter(title: String, time: String): Chapter? {
        val clean = title.trim().trim('-', '–', '—', ':', '|').trim()
        if (clean.isEmpty()) return null
        val parts = time.split(":").map { it.toLong() }
        if (parts.drop(1).any { it > 59 }) return null
        return Chapter(clean, parts.fold(0L) { acc, p -> acc * 60 + p })
    }
}
