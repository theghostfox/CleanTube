package de.cleantube.app.data

import de.cleantube.app.model.AppSettings
import de.cleantube.app.model.CachedChannelEntry
import de.cleantube.app.model.CommentItem
import de.cleantube.app.model.ResolvedStreamSelection
import de.cleantube.app.model.SubtitleOption
import de.cleantube.app.model.VideoCardItem
import de.cleantube.app.model.VideoDetail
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

            val selection = selectBestStreams(info, settings)
            val subtitles = info.subtitles
                .filter { it.isUrl && it.content.isNotBlank() }
                .map { sub ->
                    SubtitleOption(
                        languageTag = sub.languageTag.orEmpty(),
                        displayName = sub.displayLanguageName.orEmpty().ifBlank { sub.languageTag.orEmpty() },
                        isAutoGenerated = sub.isAutoGenerated,
                        url = sub.content
                    )
                }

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

    private fun selectBestStreams(info: StreamInfo, settings: AppSettings): ResolvedStreamSelection {
        val isLive = info.streamType == StreamType.LIVE_STREAM || info.streamType == StreamType.AUDIO_LIVE_STREAM
        if (isLive && !info.hlsUrl.isNullOrBlank()) {
            return ResolvedStreamSelection(
                videoUrl = null,
                audioUrl = null,
                hlsUrl = info.hlsUrl,
                qualityLabel = "Live",
                audioTrackLabel = "Live-Audio",
                isOriginalAudio = true,
                isLive = true
            )
        }

        val targetHeight = if (settings.enableDefaultQuality) {
            qualityMaxHeight[settings.defaultQuality] ?: 1080
        } else {
            1080
        }

        val audioStream = pickBestAudio(info.audioStreams, settings.enableForceOriginalAudio)
        val videoOnly = pickBestVideo(info.videoOnlyStreams, targetHeight)

        if (videoOnly != null && audioStream != null && videoOnly.isUrl && audioStream.isUrl) {
            val isOrig = isOriginalAudioTrack(audioStream)
            return ResolvedStreamSelection(
                videoUrl = videoOnly.content,
                audioUrl = audioStream.content,
                hlsUrl = null,
                qualityLabel = videoOnly.resolution.orEmpty().ifBlank { "${parseHeight(videoOnly.resolution)}p" },
                audioTrackLabel = audioStream.audioTrackName.orEmpty()
                    .ifBlank { if (isOrig) "Original" else "Standard" },
                isOriginalAudio = isOrig,
                isLive = false
            )
        }

        val muxed = pickBestVideo(info.videoStreams, targetHeight)
        if (muxed != null && muxed.isUrl) {
            return ResolvedStreamSelection(
                videoUrl = muxed.content,
                audioUrl = null,
                hlsUrl = null,
                qualityLabel = muxed.resolution.orEmpty().ifBlank { "Auto" },
                audioTrackLabel = "Standard",
                isOriginalAudio = true,
                isLive = false
            )
        }

        return ResolvedStreamSelection(
            videoUrl = null,
            audioUrl = audioStream?.takeIf { it.isUrl }?.content,
            hlsUrl = info.hlsUrl?.takeIf { it.isNotBlank() },
            qualityLabel = "Auto",
            audioTrackLabel = audioStream?.audioTrackName.orEmpty().ifBlank { "Standard" },
            isOriginalAudio = audioStream?.let(::isOriginalAudioTrack) ?: true,
            isLive = isLive
        )
    }

    private fun pickBestVideo(streams: List<VideoStream>, maxHeight: Int): VideoStream? {
        val valid = streams.filter { it.isUrl && it.content.isNotBlank() }
        if (valid.isEmpty()) return null
        val sorted = valid.sortedWith(
            compareByDescending<VideoStream> { parseHeight(it.resolution) }
                .thenByDescending { it.fps }
        )
        return sorted.firstOrNull { parseHeight(it.resolution) <= maxHeight } ?: sorted.last()
    }

    private fun pickBestAudio(streams: List<AudioStream>, forceOriginal: Boolean): AudioStream? {
        val valid = streams.filter { it.isUrl && it.content.isNotBlank() }
        if (valid.isEmpty()) return null
        if (!forceOriginal) {
            return valid.maxByOrNull { it.averageBitrate }
        }
        val originals = valid.filter(::isOriginalAudioTrack)
        if (originals.isNotEmpty()) {
            return originals.maxByOrNull { it.averageBitrate }
        }
        val nonDubbed = valid.filter { it.audioTrackType != AudioTrackType.DUBBED }
        return (nonDubbed.ifEmpty { valid }).maxByOrNull { it.averageBitrate }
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
