package de.cleantube.app.data

import de.cleantube.app.model.AppSettings
import de.cleantube.app.model.AudioStreamOption
import de.cleantube.app.model.CachedChannelEntry
import de.cleantube.app.model.CommentItem
import de.cleantube.app.model.ResolvedStreamSelection
import de.cleantube.app.model.SubtitleOption
import de.cleantube.app.model.VideoCardItem
import de.cleantube.app.model.VideoDetail
import de.cleantube.app.model.VideoStreamOption
import de.cleantube.app.util.Formatters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.channel.ChannelInfo
import org.schabi.newpipe.extractor.channel.tabs.ChannelTabInfo
import org.schabi.newpipe.extractor.comments.CommentsInfo
import org.schabi.newpipe.extractor.comments.CommentsInfoItem
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.AudioTrackType
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType
import org.schabi.newpipe.extractor.stream.VideoStream

class YouTubeRepository(
    private val storage: StorageRepository,
    private val innerTube: InnerTubeClient
) {
    private val qualityMaxHeight = mapOf(
        "highest" to Int.MAX_VALUE,
        "hd2160" to 2160,
        "hd1440" to 1440,
        "hd1080" to 1080,
        "hd720" to 720,
        "large" to 480
    )

    fun getAvailableKiosks(): List<Pair<String, String>> {
        val rawIds = runCatching { ServiceList.YouTube.kioskList.availableKiosks.toList() }
            .getOrDefault(emptyList())
        // YouTube hat die alte generische "Trending"-Seite 2025 entfernt; Kategorie-Kiosks & Live bleiben aktiv
        val preferredOrder = listOf(
            "trending_gaming",
            "trending_music",
            "trending_podcasts_episodes",
            "trending_movies_and_shows",
            "live",
            "Trending"
        )
        val sorted = rawIds.sortedWith(compareBy { id ->
            val idx = preferredOrder.indexOfFirst { it.equals(id, ignoreCase = true) }
            if (idx == -1) 999 else idx
        })
        return sorted.map { id -> id to kioskLabel(id) }
    }

    private fun kioskLabel(id: String): String = when (id.lowercase()) {
        "trending" -> "Trends"
        "trending_music" -> "Musik"
        "trending_gaming" -> "Gaming"
        "trending_podcasts_episodes" -> "Podcasts"
        "trending_movies_and_shows" -> "Filme & Serien"
        "live" -> "Live"
        else -> id.replace("_", " ").replaceFirstChar { it.uppercase() }
    }

    suspend fun fetchKioskVideos(
        requestedKioskId: String?,
        removeShorts: Boolean
    ): Pair<String, List<VideoCardItem>> = withContext(Dispatchers.IO) {
        val kl = ServiceList.YouTube.kioskList
        val candidates = buildList {
            if (!requestedKioskId.isNullOrBlank()) add(requestedKioskId)
            for ((id, _) in getAvailableKiosks()) {
                if (!contains(id)) add(id)
            }
            val defId = runCatching { kl.defaultKioskId }.getOrNull()
            if (!defId.isNullOrBlank() && !contains(defId)) add(defId)
        }

        for (kioskId in candidates) {
            val items = runCatching {
                val extractor = kl.getExtractorById(kioskId, null)
                extractor.fetchPage()
                extractor.initialPage.items
                    .filterIsInstance<StreamInfoItem>()
                    .mapIndexedNotNull { idx, item -> mapStreamItem(item, order = idx) }
                    .filter { !removeShorts || !it.isShort }
            }.getOrDefault(emptyList())

            if (items.isNotEmpty()) {
                return@withContext kioskId to items
            }
        }

        // Fallback 1: Anonymer InnerTube Home-Browse
        val browseFallback = runCatching {
            innerTube.fetchBrowseFeed("FEwhat_to_watch")
                .filter { !removeShorts || !it.isShort }
        }.getOrDefault(emptyList())
        if (browseFallback.isNotEmpty()) {
            return@withContext (requestedKioskId ?: "discover") to browseFallback
        }

        // Fallback 2: Aktuelle Videos per Suche
        val searchFallback = runCatching {
            searchVideos("Deutschland aktuell", removeShorts)
        }.getOrDefault(emptyList())
        (requestedKioskId ?: "discover") to searchFallback
    }

    suspend fun fetchLocalSubscriptionsFeed(
        channels: List<String>,
        forceRefresh: Boolean,
        cacheMinutes: Int
    ): List<VideoCardItem> = withContext(Dispatchers.IO) {
        if (channels.isEmpty()) return@withContext emptyList()
        val seen = HashSet<String>()
        val all = mutableListOf<VideoCardItem>()
        for (ch in channels) {
            runCatching { fetchChannelVideos(ch, forceRefresh, cacheMinutes) }
                .onSuccess { (_, vids) ->
                    for (v in vids) {
                        if (seen.add(v.videoId)) all.add(v)
                    }
                }
        }
        all.sortedWith(
            compareByDescending<VideoCardItem> { it.exactDateIso.orEmpty() }
                .thenBy { it.ageMinutes }
                .thenBy { it.orderInChannel }
        )
    }

    suspend fun fetchChannelVideos(
        channelKey: String,
        forceRefresh: Boolean,
        cacheMinutes: Int
    ): Pair<String, List<VideoCardItem>> = withContext(Dispatchers.IO) {
        val url = Formatters.channelKeyToUrl(channelKey)
            ?: return@withContext channelKey to emptyList()

        val cache = storage.loadChannelCache()
        val cached = cache[channelKey]
        val ttlMs = cacheMinutes.coerceAtLeast(5) * 60_000L
        if (!forceRefresh && cached != null &&
            System.currentTimeMillis() - cached.ts < ttlMs &&
            cached.videos.isNotEmpty()
        ) {
            return@withContext cached.channelName to cached.videos
        }

        val info = ChannelInfo.getInfo(ServiceList.YouTube, url)
        val channelName = info.name.ifBlank { channelKey }
        val channelAvatar = info.avatars.lastOrNull()?.url.orEmpty()
        val videoTab = info.tabs.firstOrNull { tab ->
            tab.contentFilters.any { it.equals("videos", ignoreCase = true) } ||
                tab.url.contains("/videos", ignoreCase = true)
        } ?: info.tabs.firstOrNull()

        val items = mutableListOf<VideoCardItem>()
        if (videoTab != null) {
            val tabInfo = ChannelTabInfo.getInfo(ServiceList.YouTube, videoTab)
            tabInfo.relatedItems
                .filterIsInstance<StreamInfoItem>()
                .forEachIndexed { idx, s ->
                    val card = mapStreamItem(
                        item = s,
                        fallbackChannelKey = channelKey,
                        fallbackChannelName = channelName,
                        fallbackAvatar = channelAvatar,
                        fallbackChannelUrl = info.url,
                        order = idx
                    )
                    if (card != null && !card.isShort) items.add(card)
                }
        }

        if (items.isNotEmpty()) {
            cache[channelKey] = CachedChannelEntry(
                ts = System.currentTimeMillis(),
                channelName = channelName,
                videos = items
            )
            storage.saveChannelCache(cache)
        }
        channelName to items
    }

    suspend fun searchVideos(query: String, removeShorts: Boolean): List<VideoCardItem> =
        withContext(Dispatchers.IO) {
            val qh = ServiceList.YouTube.searchQHFactory.fromQuery(query)
            val result = org.schabi.newpipe.extractor.search.SearchInfo.getInfo(ServiceList.YouTube, qh)
            result.relatedItems
                .filterIsInstance<StreamInfoItem>()
                .mapIndexedNotNull { idx, item ->
                    mapStreamItem(item, order = idx)
                }
                .filter { !removeShorts || !it.isShort }
        }

    suspend fun loadVideoDetail(videoId: String, settings: AppSettings): VideoDetail =
        withContext(Dispatchers.IO) {
            val watchUrl = "https://www.youtube.com/watch?v=$videoId"
            val info = StreamInfo.getInfo(ServiceList.YouTube, watchUrl)

            val exactIso = info.uploadDate?.offsetDateTime()?.toLocalDate()?.toString()
            if (exactIso != null) {
                val dc = storage.loadDateCache()
                dc[videoId] = exactIso
                storage.saveDateCache(dc)
            }

            val videoOptions = buildVideoOptions(info)
            val audioOptions = buildAudioOptions(info)
            val (selection, chosenVideo, chosenAudio) = selectBestStreams(
                info = info,
                videoOptions = videoOptions,
                audioOptions = audioOptions,
                settings = settings
            )

            val subtitles = info.subtitles
                .filter { it.isUrl && it.content.isNotBlank() }
                .distinctBy { "${it.languageTag.orEmpty()}_${it.isAutoGenerated}" }
                .mapIndexed { idx, sub ->
                    val tag = sub.languageTag.orEmpty()
                    val baseName = sub.displayLanguageName.orEmpty().ifBlank { tag.ifBlank { "Untertitel ${idx + 1}" } }
                    val label = if (sub.isAutoGenerated) "$baseName (Auto)" else baseName
                    SubtitleOption(
                        id = "${tag}_${if (sub.isAutoGenerated) "auto" else "manual"}_$idx",
                        languageTag = tag,
                        displayName = label,
                        isAutoGenerated = sub.isAutoGenerated,
                        url = sub.content
                    )
                }
                .sortedWith(
                    compareBy<SubtitleOption> { it.isAutoGenerated }
                        .thenByDescending {
                            val l = it.languageTag.lowercase()
                            when {
                                l.startsWith("de") -> 2
                                l.startsWith("en") -> 1
                                else -> 0
                            }
                        }
                        .thenBy { it.displayName }
                )

            val related = info.relatedItems
                .filterIsInstance<StreamInfoItem>()
                .mapIndexedNotNull { idx, item -> mapStreamItem(item, order = idx) }
                .filter { !settings.enableRemoveShorts || !it.isShort }

            val chKey = Formatters.normalizeChannelInput(info.uploaderUrl) ?: info.uploaderName.orEmpty()

            VideoDetail(
                videoId = videoId,
                title = info.name.orEmpty(),
                description = readDescriptionText(info.description),
                channelName = info.uploaderName.orEmpty(),
                channelKey = chKey,
                channelUrl = info.uploaderUrl.orEmpty(),
                channelAvatarUrl = info.uploaderAvatars.lastOrNull()?.url.orEmpty(),
                viewCount = info.viewCount,
                likeCount = info.likeCount,
                durationSec = info.duration,
                exactDateIso = exactIso,
                relativeUploadDate = info.textualUploadDate.orEmpty(),
                thumbnailUrl = info.thumbnails.lastOrNull()?.url
                    ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg",
                stream = selection,
                availableVideoStreams = videoOptions,
                availableAudioStreams = audioOptions,
                selectedVideoStream = chosenVideo,
                selectedAudioStream = chosenAudio,
                subtitles = subtitles,
                relatedVideos = related
            )
        }

    suspend fun loadComments(videoId: String): List<CommentItem> = withContext(Dispatchers.IO) {
        val url = "https://www.youtube.com/watch?v=$videoId"
        val info = CommentsInfo.getInfo(ServiceList.YouTube, url) ?: return@withContext emptyList()
        info.relatedItems.filterIsInstance<CommentsInfoItem>().map { c ->
            val date = c.uploadDate?.offsetDateTime()?.toLocalDate()?.toString()?.let {
                Formatters.formatIsoShort(it)
            } ?: c.textualUploadDate.orEmpty()
            CommentItem(
                author = c.uploaderName.orEmpty(),
                avatarUrl = c.uploaderAvatars.lastOrNull()?.url.orEmpty(),
                text = readDescriptionText(c.commentText),
                likeCount = c.likeCount,
                dateText = date
            )
        }
    }

    suspend fun resolveExactDateForCard(videoId: String): String? {
        val cached = storage.loadDateCache()[videoId]
        if (!cached.isNullOrBlank()) return cached
        val fetched = innerTube.fetchExactUploadDateIso(videoId) ?: return null
        val map = storage.loadDateCache()
        map[videoId] = fetched
        storage.saveDateCache(map)
        return fetched
    }

    private fun buildVideoOptions(info: StreamInfo): List<VideoStreamOption> {
        val result = mutableListOf<VideoStreamOption>()
        val seenKeys = HashSet<String>()

        fun addStreams(streams: List<VideoStream>, isVideoOnly: Boolean) {
            val sorted = streams
                .filter { it.isUrl && it.content.isNotBlank() }
                .sortedWith(
                    compareByDescending<VideoStream> { parseHeight(it.resolution) }
                        .thenByDescending { it.fps }
                        .thenByDescending {
                            val mime = it.format?.mimeType.orEmpty().lowercase()
                            when {
                                mime.contains("mp4") -> 2
                                mime.contains("webm") -> 1
                                else -> 0
                            }
                        }
                )
            for (s in sorted) {
                val h = parseHeight(s.resolution)
                val fps = s.fps.coerceAtLeast(0)
                val key = "${h}_${if (fps >= 50) "60" else "30"}"
                if (h > 0 && seenKeys.add(key)) {
                    val fpsSuffix = if (fps >= 50) " ${fps}fps" else ""
                    result.add(
                        VideoStreamOption(
                            id = "${key}_${if (isVideoOnly) "vo" else "mx"}",
                            label = "${h}p$fpsSuffix",
                            height = h,
                            fps = fps,
                            url = s.content,
                            isVideoOnly = isVideoOnly
                        )
                    )
                }
            }
        }

        addStreams(info.videoOnlyStreams, isVideoOnly = true)
        addStreams(info.videoStreams, isVideoOnly = false)
        return result.sortedWith(compareByDescending<VideoStreamOption> { it.height }.thenByDescending { it.fps })
    }

    private fun buildAudioOptions(info: StreamInfo): List<AudioStreamOption> {
        val valid = info.audioStreams.filter { it.isUrl && it.content.isNotBlank() }
        if (valid.isEmpty()) return emptyList()

        val grouped = valid.groupBy { s ->
            val trackName = s.audioTrackName.orEmpty().trim()
            val trackId = s.audioTrackId.orEmpty().trim()
            when {
                trackName.isNotEmpty() -> trackName
                trackId.isNotEmpty() -> trackId
                else -> "default"
            }
        }

        return grouped.entries.mapIndexed { idx, (groupKey, streams) ->
            val best = streams.maxByOrNull { it.averageBitrate }!!
            val orig = isOriginalAudioTrack(best)
            val baseLabel = best.audioTrackName.orEmpty().ifBlank {
                if (orig) "Original" else if (groupKey == "default") "Standard" else groupKey
            }
            val label = if (orig && !baseLabel.contains("original", ignoreCase = true)) {
                "$baseLabel (Original)"
            } else {
                baseLabel
            }
            AudioStreamOption(
                id = "${groupKey}_$idx",
                label = label,
                bitrate = best.averageBitrate,
                isOriginal = orig,
                url = best.content
            )
        }.sortedWith(
            compareByDescending<AudioStreamOption> { it.isOriginal }
                .thenByDescending { it.bitrate }
        )
    }

    private fun selectBestStreams(
        info: StreamInfo,
        videoOptions: List<VideoStreamOption>,
        audioOptions: List<AudioStreamOption>,
        settings: AppSettings
    ): Triple<ResolvedStreamSelection, VideoStreamOption?, AudioStreamOption?> {
        val isLive = info.streamType == StreamType.LIVE_STREAM || info.streamType == StreamType.AUDIO_LIVE_STREAM
        if (isLive && !info.hlsUrl.isNullOrBlank()) {
            return Triple(
                ResolvedStreamSelection(
                    videoUrl = null,
                    audioUrl = null,
                    hlsUrl = info.hlsUrl,
                    qualityLabel = "Live",
                    audioTrackLabel = "Live-Audio",
                    isOriginalAudio = true,
                    isLive = true
                ),
                null,
                null
            )
        }

        val targetHeight = if (settings.enableDefaultQuality) {
            qualityMaxHeight[settings.defaultQuality] ?: 1080
        } else {
            1080
        }

        val chosenAudio = if (settings.enableForceOriginalAudio) {
            audioOptions.firstOrNull { it.isOriginal } ?: audioOptions.firstOrNull()
        } else {
            audioOptions.maxByOrNull { it.bitrate }
        }

        val chosenVideo = videoOptions.firstOrNull { it.height <= targetHeight } ?: videoOptions.lastOrNull()

        if (chosenVideo != null) {
            val useAudio = if (chosenVideo.isVideoOnly) chosenAudio else null
            return Triple(
                ResolvedStreamSelection(
                    videoUrl = chosenVideo.url,
                    audioUrl = useAudio?.url,
                    hlsUrl = null,
                    qualityLabel = chosenVideo.label,
                    audioTrackLabel = useAudio?.label ?: "Standard",
                    isOriginalAudio = useAudio?.isOriginal ?: true,
                    isLive = false
                ),
                chosenVideo,
                useAudio
            )
        }

        return Triple(
            ResolvedStreamSelection(
                videoUrl = null,
                audioUrl = chosenAudio?.url,
                hlsUrl = info.hlsUrl?.takeIf { it.isNotBlank() },
                qualityLabel = "Auto",
                audioTrackLabel = chosenAudio?.label ?: "Standard",
                isOriginalAudio = chosenAudio?.isOriginal ?: true,
                isLive = isLive
            ),
            null,
            chosenAudio
        )
    }

    private fun isOriginalAudioTrack(stream: AudioStream): Boolean {
        if (stream.audioTrackType == AudioTrackType.ORIGINAL) return true
        val name = stream.audioTrackName.orEmpty()
        if (Regex("\\boriginal\\b", RegexOption.IGNORE_CASE).containsMatchIn(name)) return true
        val id = stream.audioTrackId.orEmpty()
        if (Regex("\\.4(\\b|$)").containsMatchIn(id)) return true
        return false
    }

    private fun parseHeight(resolution: String?): Int {
        if (resolution.isNullOrBlank()) return 0
        return Regex("(\\d{3,4})p").find(resolution)?.groupValues?.get(1)?.toIntOrNull() ?: 0
    }

    private fun mapStreamItem(
        item: StreamInfoItem,
        fallbackChannelKey: String = "",
        fallbackChannelName: String = "",
        fallbackAvatar: String = "",
        fallbackChannelUrl: String = "",
        order: Int = 0
    ): VideoCardItem? {
        val videoId = Formatters.extractVideoIdFromUrl(item.url) ?: return null
        val isShort = item.isShortFormContent || item.url.contains("/shorts/", ignoreCase = true)
        val exactIso = item.uploadDate?.offsetDateTime()?.toLocalDate()?.toString()
            ?: storage.loadDateCache()[videoId]
        val chUrl = item.uploaderUrl.orEmpty().ifBlank { fallbackChannelUrl }
        val chName = item.uploaderName.orEmpty().ifBlank { fallbackChannelName }
        val chKey = Formatters.normalizeChannelInput(chUrl)
            ?: fallbackChannelKey.ifBlank { chName }
        val durationText = if (item.duration > 0) Formatters.formatDurationHMS(item.duration) else ""
        val viewsText = if (item.viewCount >= 0) "${Formatters.formatCompactCount(item.viewCount)} Aufrufe" else ""
        val relDate = item.textualUploadDate.orEmpty()

        return VideoCardItem(
            videoId = videoId,
            title = item.name.orEmpty(),
            thumbnailUrl = item.thumbnails.lastOrNull()?.url
                ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg",
            durationSec = item.duration,
            durationText = durationText,
            viewCountText = viewsText,
            relativePublishedText = relDate,
            exactDateIso = exactIso,
            ageMinutes = Formatters.parseRelativeAgeMinutes(relDate),
            channelKey = chKey,
            channelName = chName,
            channelAvatarUrl = item.uploaderAvatars.lastOrNull()?.url ?: fallbackAvatar,
            channelUrl = chUrl,
            orderInChannel = order,
            isShort = isShort
        )
    }

    private fun readDescriptionText(desc: Any?): String {
        if (desc == null) return ""
        val raw = runCatching {
            val method = desc.javaClass.methods.firstOrNull {
                (it.name == "getContent" || it.name == "content") && it.parameterCount == 0
            }
            method?.invoke(desc) as? String
        }.getOrNull() ?: desc.toString()

        return android.text.Html.fromHtml(raw, android.text.Html.FROM_HTML_MODE_COMPACT)
            .toString()
            .trim()
    }
}
