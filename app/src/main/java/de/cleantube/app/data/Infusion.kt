package de.cleantube.app.data

import de.cleantube.app.model.AppSettings
import de.cleantube.app.model.VideoCardItem

/** Auswahl für „Aus deinen Wunsch-Kanälen“: nur Ungesehenes, begrenzt pro Kanal und insgesamt. */
object Infusion {
    class Selection(val videos: List<VideoCardItem>, val totalUnwatched: Int)

    fun select(
        pool: List<VideoCardItem>,
        watched: Set<String>,
        isBlocked: (VideoCardItem) -> Boolean,
        settings: AppSettings
    ): Selection {
        val seen = HashSet<String>()
        val unwatched = pool.filter { v ->
            v.videoId !in watched && v.percentWatched < settings.infusionWatchedPercent &&
                !isBlocked(v) && seen.add(v.videoId)
        }
        val max = settings.infusionMaxVideos.coerceAtLeast(1)
        val perChannel = settings.infusionMaxPerChannel.coerceAtLeast(1)

        val picked = if (settings.infusionSortMode == "roundrobin") {
            val queues = unwatched.groupBy { it.channelKey }.values
            (0 until perChannel).flatMap { round -> queues.mapNotNull { it.getOrNull(round) } }.take(max)
        } else {
            val counts = HashMap<String, Int>()
            unwatched.sortedWith(compareBy<VideoCardItem> { it.ageMinutes }.thenBy { it.orderInChannel })
                .filter { v ->
                    val n = counts[v.channelKey] ?: 0
                    if (n < perChannel) counts[v.channelKey] = n + 1
                    n < perChannel
                }
                .take(max)
        }
        return Selection(picked, unwatched.size)
    }
}
