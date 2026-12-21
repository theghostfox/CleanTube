package de.cleantube.app.data

import de.cleantube.app.model.HistoryEntry
import de.cleantube.app.model.LibraryData
import de.cleantube.app.model.Playlist
import de.cleantube.app.model.VideoCardItem

/*
 * Reine Funktionen für Verlauf, „Später ansehen“, Playlists und Suchverlauf.
 * Kein Android, keine Seiteneffekte – dadurch vollständig per Unit-Test abgedeckt.
 */

const val MAX_HISTORY = 500
const val MAX_WATCH_LATER = 500
const val MAX_SEARCH_HISTORY = 30

private const val MIN_RESUME_MS = 10_000L
private const val END_ZONE_MS = 15_000L

val HistoryEntry.fraction: Float
    get() = if (durationMs > 0L) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f

/** Zu Ende gesehen: mindestens 95 % oder in den letzten 15 Sekunden (bei nicht ganz kurzen Videos). */
val HistoryEntry.isFinished: Boolean
    get() = durationMs > 0L && (
        fraction >= 0.95f || (durationMs > 4 * END_ZONE_MS && durationMs - positionMs <= END_ZONE_MS)
        )

/** Startposition zum Fortsetzen oder 0, wenn von vorn begonnen werden soll. */
val HistoryEntry.resumePositionMs: Long
    get() = if (durationMs > 0L && positionMs >= MIN_RESUME_MS && !isFinished) positionMs else 0L

fun LibraryData.entryFor(videoId: String): HistoryEntry? = history.firstOrNull { it.video.videoId == videoId }

fun LibraryData.continueWatching(limit: Int = 12): List<HistoryEntry> =
    history.filter { it.resumePositionMs > 0L }.take(limit)

fun LibraryData.recordProgress(
    video: VideoCardItem,
    positionMs: Long,
    durationMs: Long,
    now: Long
): LibraryData {
    val entry = HistoryEntry(
        video = video,
        positionMs = positionMs.coerceAtLeast(0L),
        durationMs = durationMs.coerceAtLeast(0L),
        watchedAt = now
    )
    val rest = history.filterNot { it.video.videoId == video.videoId }
    return copy(history = (listOf(entry) + rest).take(MAX_HISTORY))
}

fun LibraryData.removeFromHistory(videoId: String): LibraryData =
    copy(history = history.filterNot { it.video.videoId == videoId })

fun LibraryData.isInWatchLater(videoId: String): Boolean = watchLater.any { it.videoId == videoId }

fun LibraryData.addToWatchLater(video: VideoCardItem): LibraryData =
    if (isInWatchLater(video.videoId)) this
    else copy(watchLater = (listOf(video) + watchLater).take(MAX_WATCH_LATER))

fun LibraryData.removeFromWatchLater(videoId: String): LibraryData =
    copy(watchLater = watchLater.filterNot { it.videoId == videoId })

fun LibraryData.createPlaylist(id: String, name: String, now: Long, first: VideoCardItem? = null): LibraryData {
    val clean = name.trim()
    if (clean.isEmpty()) return this
    return copy(playlists = playlists + Playlist(id, clean, listOfNotNull(first), now))
}

fun LibraryData.renamePlaylist(id: String, name: String): LibraryData {
    val clean = name.trim()
    if (clean.isEmpty()) return this
    return mapPlaylist(id) { it.copy(name = clean) }
}

fun LibraryData.deletePlaylist(id: String): LibraryData =
    copy(playlists = playlists.filterNot { it.id == id })

fun LibraryData.addToPlaylist(id: String, video: VideoCardItem): LibraryData = mapPlaylist(id) { pl ->
    if (pl.videos.any { it.videoId == video.videoId }) pl else pl.copy(videos = pl.videos + video)
}

fun LibraryData.removeFromPlaylist(id: String, videoId: String): LibraryData = mapPlaylist(id) { pl ->
    pl.copy(videos = pl.videos.filterNot { it.videoId == videoId })
}

private fun LibraryData.mapPlaylist(id: String, transform: (Playlist) -> Playlist): LibraryData =
    copy(playlists = playlists.map { if (it.id == id) transform(it) else it })

fun LibraryData.rememberSearch(query: String): LibraryData {
    val clean = query.trim()
    if (clean.isEmpty()) return this
    val rest = searchHistory.filterNot { it.equals(clean, ignoreCase = true) }
    return copy(searchHistory = (listOf(clean) + rest).take(MAX_SEARCH_HISTORY))
}

fun LibraryData.forgetSearch(query: String): LibraryData =
    copy(searchHistory = searchHistory.filterNot { it.equals(query, ignoreCase = true) })
