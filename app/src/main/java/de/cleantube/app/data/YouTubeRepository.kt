package de.cleantube.app.data

import de.cleantube.app.model.AppSettings
import de.cleantube.app.model.AudioStreamOption
import de.cleantube.app.model.CachedChannelEntry
import de.cleantube.app.model.ChannelCardItem
import de.cleantube.app.model.ChannelHeader
import de.cleantube.app.model.Chapter
import de.cleantube.app.model.CommentItem
import de.cleantube.app.model.ResolvedStreamSelection
import de.cleantube.app.model.SubtitleOption
import de.cleantube.app.model.VideoCardItem
import de.cleantube.app.model.VideoDetail
import de.cleantube.app.model.VideoStreamOption
import de.cleantube.app.util.Chapters
import de.cleantube.app.util.Formatters
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.InfoItem
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.channel.ChannelInfo
import org.schabi.newpipe.extractor.channel.ChannelInfoItem
import org.schabi.newpipe.extractor.channel.tabs.ChannelTabInfo
import org.schabi.newpipe.extractor.channel.tabs.ChannelTabs
import org.schabi.newpipe.extractor.comments.CommentsInfo
import org.schabi.newpipe.extractor.comments.CommentsInfoItem
import org.schabi.newpipe.extractor.linkhandler.ListLinkHandler
import org.schabi.newpipe.extractor.linkhandler.SearchQueryHandler
import org.schabi.newpipe.extractor.localization.DateWrapper
import org.schabi.newpipe.extractor.search.SearchInfo
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.AudioTrackType
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType
import org.schabi.newpipe.extractor.stream.VideoStream
import java.io.IOException
import java.net.UnknownHostException
import java.time.ZoneId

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
            // YouTube hat die allgemeine Trends-Seite 2025 abgeschafft; die einzelnen Kategorien gibt es weiter
            .filterNot { it.equals("Trending", ignoreCase = true) }
        val preferredOrder = listOf(
            "trending_music",
            "trending_podcasts_episodes",
            "live",
            "trending_gaming",
            "trending_movies_and_shows"
        )
        val sorted = rawIds.sortedWith(compareBy { id ->
            val idx = preferredOrder.indexOfFirst { it.equals(id, ignoreCase = true) }
            if (idx == -1) 999 else idx
        })
        return sorted.map { id -> id to kioskLabel(id) }
    }

    private fun kioskLabel(id: String): String = when (id.lowercase()) {
        "trending_music" -> "Musik"
        "trending_gaming" -> "Gaming"
        "trending_podcasts_episodes" -> "Podcasts"
        "trending_movies_and_shows" -> "Filme & Serien"
        "live" -> "Live"
        else -> id.replace("_", " ").replaceFirstChar { it.uppercase() }
    }

    /** Genau diese Kategorie laden. Fehler werden durchgereicht, statt still etwas anderes zu zeigen. */
    suspend fun fetchKiosk(kioskId: String): List<VideoCardItem> = withContext(Dispatchers.IO) {
        val extractor = ServiceList.YouTube.kioskList.getExtractorById(kioskId, null)
        extractor.fetchPage()
        extractor.initialPage.items.toCards()
    }

    /** Gemischter Entdecken-Feed: nimmt die erste Quelle, die etwas liefert. */
    suspend fun fetchDiscover(): List<VideoCardItem> = withContext(Dispatchers.IO) {
        var lastError: Throwable? = null
        val sources: List<suspend () -> List<VideoCardItem>> =
            listOf<suspend () -> List<VideoCardItem>>({ innerTube.fetchBrowseFeed("FEwhat_to_watch") }) +
                getAvailableKiosks().map { (id, _) -> suspend { fetchKiosk(id) } } +
                listOf<suspend () -> List<VideoCardItem>>({ search("Deutschland aktuell").videos })
        for (source in sources) {
            try {
                val items = source()
                if (items.any { !it.isShort }) return@withContext items
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastError = e
                // Ohne Netz scheitern auch alle weiteren Quellen
                if (e is UnknownHostException) break
            }
        }
        throw lastError ?: IOException("Keine Quelle lieferte Videos")
    }

    data class ChannelsResult(
        val videos: List<VideoCardItem>,
        val failed: List<String>,
        val error: Throwable?
    )

    /** Sofort verfügbarer Stand aus dem Cache, egal wie alt. */
    fun cachedVideos(channels: List<String>): List<VideoCardItem> =
        channels.flatMap { storage.cachedChannel(it)?.videos.orEmpty().withKey(it) }

    /**
     * Mehrere Kanäle gleichzeitig laden. Ein kaputter Kanal hält die anderen nicht auf;
     * für ihn wird, falls vorhanden, der letzte Stand weiterverwendet.
     */
    suspend fun fetchChannels(
        channels: List<String>,
        forceRefresh: Boolean,
        cacheMinutes: Int
    ): ChannelsResult = withContext(Dispatchers.IO) {
        val gate = Semaphore(PARALLEL_CHANNELS)
        val results = channels.map { key ->
            async {
                gate.withPermit {
                    try {
                        Result.success(fetchChannelVideos(key, forceRefresh, cacheMinutes))
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Result.failure(e)
                    }
                }
            }
        }.awaitAll()
        storage.persistChannelCache()

        val failed = channels.filterIndexed { i, _ -> results[i].isFailure }
        ChannelsResult(
            videos = channels.flatMapIndexed { i, key ->
                results[i].getOrElse { storage.cachedChannel(key)?.videos.orEmpty().withKey(key) }
            },
            failed = failed,
            error = results.firstNotNullOfOrNull { it.exceptionOrNull() }
        )
    }

    private fun fetchChannelVideos(
        channelKey: String,
        forceRefresh: Boolean,
        cacheMinutes: Int
    ): List<VideoCardItem> {
        val cached = storage.cachedChannel(channelKey)
        val ttlMs = cacheMinutes.coerceAtLeast(5) * 60_000L
        if (!forceRefresh && cached != null && cached.videos.isNotEmpty() &&
            System.currentTimeMillis() - cached.ts < ttlMs
        ) {
            return cached.videos.withKey(channelKey)
        }

        val url = Formatters.channelKeyToUrl(channelKey)
            ?: throw IllegalArgumentException("Unbekannter Kanal: $channelKey")
        val info = ChannelInfo.getInfo(ServiceList.YouTube, url)
        val header = info.toHeader(channelKey)
        val tab = info.tabFor(ChannelTabs.VIDEOS)
        val items = if (tab == null) emptyList() else {
            ChannelTabInfo.getInfo(ServiceList.YouTube, tab).relatedItems
                .toCards(header)
                .filterNot { it.isShort }
                .withKey(channelKey)
        }
        storage.putCachedChannel(
            channelKey,
            CachedChannelEntry(
                ts = System.currentTimeMillis(),
                channelName = header.name,
                videos = items,
                channelId = header.channelId,
                avatarUrl = header.avatarUrl
            )
        )
        return items
    }

    /** Gespeicherte Kanäle können als @Handle oder UC-ID vorliegen; Karten tragen immer den gespeicherten Schlüssel. */
    private fun List<VideoCardItem>.withKey(key: String) =
        map { if (it.channelKey == key) it else it.copy(channelKey = key) }

    // --- Kanalseite ---
    class ChannelPage(
        val header: ChannelHeader,
        val videos: List<VideoCardItem>,
        val cursor: ChannelCursor?,
        val tabs: Map<String, ListLinkHandler>
    )

    class ChannelCursor(val tab: ListLinkHandler, val page: Page)

    suspend fun openChannel(channelKey: String): ChannelPage = withContext(Dispatchers.IO) {
        val url = Formatters.channelKeyToUrl(channelKey)
            ?: throw IllegalArgumentException("Unbekannter Kanal: $channelKey")
        val info = ChannelInfo.getInfo(ServiceList.YouTube, url)
        val header = info.toHeader(channelKey)
        val tabs = listOf(ChannelTabs.VIDEOS, ChannelTabs.LIVESTREAMS)
            .mapNotNull { name -> info.tabFor(name)?.let { name to it } }
            .toMap()
        val first = tabs[ChannelTabs.VIDEOS]
        val (videos, cursor) = if (first != null) loadTab(first, header) else emptyList<VideoCardItem>() to null
        ChannelPage(header, videos, cursor, tabs)
    }

    suspend fun openChannelTab(
        tab: ListLinkHandler,
        header: ChannelHeader
    ): Pair<List<VideoCardItem>, ChannelCursor?> = withContext(Dispatchers.IO) { loadTab(tab, header) }

    private fun loadTab(tab: ListLinkHandler, header: ChannelHeader): Pair<List<VideoCardItem>, ChannelCursor?> {
        val info = ChannelTabInfo.getInfo(ServiceList.YouTube, tab)
        return info.relatedItems.toCards(header) to
            info.nextPage?.takeIf { Page.isValid(it) }?.let { ChannelCursor(tab, it) }
    }

    suspend fun moreChannelVideos(
        cursor: ChannelCursor,
        header: ChannelHeader
    ): Pair<List<VideoCardItem>, ChannelCursor?> = withContext(Dispatchers.IO) {
        val more = ChannelTabInfo.getMoreItems(ServiceList.YouTube, cursor.tab, cursor.page)
        more.items.toCards(header) to
            more.nextPage?.takeIf { Page.isValid(it) }?.let { ChannelCursor(cursor.tab, it) }
    }

    private fun ChannelInfo.tabFor(name: String): ListLinkHandler? =
        tabs.firstOrNull { tab -> tab.contentFilters.any { it.equals(name, ignoreCase = true) } }

    private fun ChannelInfo.toHeader(key: String) = ChannelHeader(
        key = key,
        channelId = Formatters.normalizeChannelInput(url).orEmpty(),
        name = name.ifBlank { key },
        avatarUrl = avatars.lastOrNull()?.url.orEmpty(),
        bannerUrl = banners.lastOrNull()?.url.orEmpty(),
        subscriberCount = subscriberCount,
        description = description.orEmpty().trim(),
        url = url,
        hasLiveTab = tabFor(ChannelTabs.LIVESTREAMS) != null
    )

    // --- Suche ---
    class SearchCursor(val handler: SearchQueryHandler, val page: Page)

    class SearchPage(
        val channels: List<ChannelCardItem>,
        val videos: List<VideoCardItem>,
        val cursor: SearchCursor?
    )

    suspend fun search(query: String): SearchPage = withContext(Dispatchers.IO) {
        val handler = ServiceList.YouTube.searchQHFactory.fromQuery(query)
        val info = SearchInfo.getInfo(ServiceList.YouTube, handler)
        searchPage(info.relatedItems, handler, info.nextPage)
    }

    suspend fun searchMore(cursor: SearchCursor): SearchPage = withContext(Dispatchers.IO) {
        val more = SearchInfo.getMoreItems(ServiceList.YouTube, cursor.handler, cursor.page)
        searchPage(more.items, cursor.handler, more.nextPage)
    }

    private fun searchPage(items: List<InfoItem>, handler: SearchQueryHandler, next: Page?) = SearchPage(
        channels = items.filterIsInstance<ChannelInfoItem>().mapNotNull { ch ->
            val key = Formatters.normalizeChannelInput(ch.url) ?: return@mapNotNull null
            ChannelCardItem(key, ch.name.orEmpty(), ch.thumbnails.lastOrNull()?.url.orEmpty(), ch.subscriberCount)
        },
        videos = items.toCards(),
        cursor = next?.takeIf { Page.isValid(it) }?.let { SearchCursor(handler, it) }
    )

    suspend fun searchSuggestions(query: String): List<String> = withContext(Dispatchers.IO) {
        ServiceList.YouTube.suggestionExtractor.suggestionList(query)
    }

    private fun List<InfoItem>.toCards(channel: ChannelHeader? = null): List<VideoCardItem> =
        filterIsInstance<StreamInfoItem>()
            .mapIndexedNotNull { idx, item ->
                mapStreamItem(
                    item = item,
                    fallbackChannelKey = channel?.key.orEmpty(),
                    fallbackChannelName = channel?.name.orEmpty(),
                    fallbackAvatar = channel?.avatarUrl.orEmpty(),
                    fallbackChannelUrl = channel?.url.orEmpty(),
                    order = idx
                )
            }
            .distinctBy { it.videoId }

    suspend fun loadVideoDetail(videoId: String, settings: AppSettings): VideoDetail =
        withContext(Dispatchers.IO) {
            val info = StreamInfo.getInfo(ServiceList.YouTube, watchUrl(videoId))

            val exactIso = info.uploadDate?.takeIf { !it.isApproximation }?.localIsoDay()
            if (exactIso != null) storage.putCachedDate(videoId, exactIso)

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

            val related = info.relatedItems.toCards()
                .filter { it.videoId != videoId && (!settings.enableRemoveShorts || !it.isShort) }
            val description = readDescriptionText(info.description)
            val chapters = info.streamSegments.orEmpty()
                .map { Chapter(it.title.orEmpty(), it.startTimeSeconds.toLong()) }
                .ifEmpty { Chapters.fromDescription(description, info.duration) }

            val chKey = Formatters.normalizeChannelInput(info.uploaderUrl) ?: info.uploaderName.orEmpty()

            VideoDetail(
                videoId = videoId,
                title = info.name.orEmpty(),
                description = description,
                channelName = info.uploaderName.orEmpty(),
                channelKey = chKey,
                channelUrl = info.uploaderUrl.orEmpty(),
                channelAvatarUrl = info.uploaderAvatars.lastOrNull()?.url.orEmpty(),
                viewCount = info.viewCount,
                likeCount = info.likeCount,
                durationSec = info.duration,
                exactDateIso = exactIso,
                relativeUploadDate = Formatters.relativeAgeGerman(info.textualUploadDate.orEmpty()),
                thumbnailUrl = info.thumbnails.lastOrNull()?.url
                    ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg",
                stream = selection,
                availableVideoStreams = videoOptions,
                availableAudioStreams = audioOptions,
                selectedVideoStream = chosenVideo,
                selectedAudioStream = chosenAudio,
                subtitles = subtitles,
                relatedVideos = related,
                chapters = chapters
            )
        }

    class CommentsPage(val comments: List<CommentItem>, val totalCount: Int, val next: Page?)

    suspend fun loadComments(videoId: String): CommentsPage = withContext(Dispatchers.IO) {
        val info = CommentsInfo.getInfo(ServiceList.YouTube, watchUrl(videoId))
            ?: return@withContext CommentsPage(emptyList(), 0, null)
        CommentsPage(info.relatedItems.map(::mapComment), info.commentsCount, info.nextPage?.takeIf { Page.isValid(it) })
    }

    suspend fun moreComments(videoId: String, page: Page): CommentsPage = withContext(Dispatchers.IO) {
        val more = CommentsInfo.getMoreItems(ServiceList.YouTube, watchUrl(videoId), page)
        CommentsPage(more.items.map(::mapComment), -1, more.nextPage?.takeIf { Page.isValid(it) })
    }

    private fun mapComment(c: CommentsInfoItem): CommentItem {
        // Bei Kommentaren nennt YouTube nur das ungefähre Alter, kein Datum
        val date = Formatters.relativeAgeGerman(c.textualUploadDate.orEmpty())
        return CommentItem(
            author = c.uploaderName.orEmpty(),
            avatarUrl = c.uploaderAvatars.lastOrNull()?.url.orEmpty(),
            text = readDescriptionText(c.commentText),
            likeCount = c.likeCount,
            dateText = date
        )
    }

    suspend fun resolveExactDateForCard(videoId: String): String? {
        storage.cachedDate(videoId)?.let { return it }
        val fetched = innerTube.fetchExactUploadDateIso(videoId) ?: return null
        storage.putCachedDate(videoId, fetched)
        return fetched
    }

    private fun DateWrapper.localIsoDay(): String =
        offsetDateTime().atZoneSameInstant(ZoneId.systemDefault()).toLocalDate().toString()

    private fun watchUrl(videoId: String) = "https://www.youtube.com/watch?v=$videoId"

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
        val relDate = Formatters.relativeAgeGerman(item.textualUploadDate.orEmpty())
        val ageMinutes = Formatters.parseRelativeAgeMinutes(relDate)
        // „vor 3 Wochen“ rechnet NewPipe in ein geschätztes Datum um. Das wäre kein exaktes Datum,
        // deshalb zählt es nur bei wenigen Stunden; sonst holt ExactDates den echten Tag nach.
        val exactIso = storage.cachedDate(videoId)
            ?: item.uploadDate?.takeIf { !it.isApproximation || ageMinutes < 24 * 60 }?.localIsoDay()
        val chUrl = item.uploaderUrl.orEmpty().ifBlank { fallbackChannelUrl }
        val chName = item.uploaderName.orEmpty().ifBlank { fallbackChannelName }
        val chKey = Formatters.normalizeChannelInput(chUrl)
            ?: fallbackChannelKey.ifBlank { chName }
        val isLive = item.streamType == StreamType.LIVE_STREAM || item.streamType == StreamType.AUDIO_LIVE_STREAM
        val durationText = when {
            isLive -> "LIVE"
            item.duration > 0 -> Formatters.formatDurationHMS(item.duration)
            else -> ""
        }
        val viewsText = if (item.viewCount >= 0) {
            Formatters.formatCompactCount(item.viewCount) + if (isLive) " Zuschauer" else " Aufrufe"
        } else {
            ""
        }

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
            ageMinutes = ageMinutes,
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

    private companion object {
        const val PARALLEL_CHANNELS = 6
    }
}
