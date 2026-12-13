package de.cleantube.app.ui

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import de.cleantube.app.CleanTubeApp
import de.cleantube.app.model.AppSettings
import de.cleantube.app.model.AudioStreamOption
import de.cleantube.app.model.AuthState
import de.cleantube.app.model.CommentItem
import de.cleantube.app.model.SponsorSegment
import de.cleantube.app.model.SubtitleOption
import de.cleantube.app.model.VideoCardItem
import de.cleantube.app.model.VideoDetail
import de.cleantube.app.model.VideoStreamOption
import de.cleantube.app.util.Formatters
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class MainTab { HOME, SEARCH, SETTINGS }

data class SnackbarNotice(
    val message: String,
    val actionLabel: String? = null,
    val onAction: (() -> Unit)? = null
)

data class CleanTubeUiState(
    val selectedTab: MainTab = MainTab.HOME,
    val settings: AppSettings = AppSettings(),
    val auth: AuthState = AuthState(),
    val showLoginDialog: Boolean = false,

    // Wunsch-Kanäle (Infusion)
    val savedChannels: List<String> = emptyList(),
    val infusionCollapsed: Boolean = false,
    val infusionLoading: Boolean = false,
    val infusionVideos: List<VideoCardItem> = emptyList(),
    val infusionTotalUnwatched: Int = 0,
    val lastDismissedVideo: Pair<String, String>? = null,

    // Lokale Abos (NewPipe-Style) & Trends/Kiosks
    val localSubscriptions: List<String> = emptyList(),
    val availableKiosks: List<Pair<String, String>> = emptyList(),
    val selectedKioskId: String? = null,

    // Haupt-Feed auf Startseite ("trending" | "local_subs" | "yt_home" | "yt_subs")
    val homeFeedLoading: Boolean = false,
    val homeFeedMode: String = "trending",
    val homeFeedVideos: List<VideoCardItem> = emptyList(),
    val homeLimitReached: Boolean = false,

    // Suche
    val searchQuery: String = "",
    val searchLoading: Boolean = false,
    val searchResults: List<VideoCardItem> = emptyList(),

    // Blacklist
    val blacklistChannels: List<String> = emptyList(),
    val blacklistKeywords: List<String> = emptyList(),

    // Watch-Seite & Mini-Player
    val activeVideoId: String? = null,
    val isWatchExpanded: Boolean = false,
    val isFullscreen: Boolean = false,
    val showLandscapeComments: Boolean = true,
    val videoLoading: Boolean = false,
    val videoError: String? = null,
    val videoDetail: VideoDetail? = null,
    val selectedVideoStream: VideoStreamOption? = null,
    val selectedAudioStream: AudioStreamOption? = null,
    val selectedSubtitle: SubtitleOption? = null,
    val rydDislikes: Long? = null,
    val comments: List<CommentItem> = emptyList(),
    val commentsLoading: Boolean = false,
    val sponsorSegments: List<SponsorSegment> = emptyList(),
    val transcriptBusy: Boolean = false,

    // Live-Player-Status
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val playbackSpeed: Float = 1f,

    val snackbar: SnackbarNotice? = null
)

class CleanTubeViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as CleanTubeApp
    private val storage = app.storage
    private val ytRepo = app.youTubeRepo
    private val innerTube = app.innerTube
    private val externalApis = app.externalApis
    private val transcriptFormatter = app.transcriptFormatter

    val player: ExoPlayer get() = app.playerController.exoPlayer

    private val _uiState = MutableStateFlow(CleanTubeUiState())
    val uiState: StateFlow<CleanTubeUiState> = _uiState.asStateFlow()

    private var infusionPool: List<VideoCardItem> = emptyList()
    private var rawHomeFeed: List<VideoCardItem> = emptyList()
    private var skippedSponsorUuids = HashSet<String>()
    private var autoMarkJob: Job? = null
    private var dateEnrichJob: Job? = null
    private var homeFeedJob: Job? = null

    init {
        reloadLocalState()
        val kiosks = ytRepo.getAvailableKiosks()
        val initialMode = resolveInitialHomeMode(_uiState.value)
        _uiState.update {
            it.copy(
                availableKiosks = kiosks,
                selectedKioskId = kiosks.firstOrNull()?.first,
                homeFeedMode = initialMode
            )
        }
        refreshInfusionChannels(forceRefresh = false)
        refreshHomeFeed(forceRefresh = false)
        startPlayerTicker()
    }

    private fun resolveInitialHomeMode(st: CleanTubeUiState): String {
        if (st.auth.isLoggedIn) return "yt_home"
        return when (st.settings.defaultHomeTab) {
            "local_subs" -> "local_subs"
            "trending" -> "trending"
            else -> if (st.localSubscriptions.isNotEmpty()) "local_subs" else "trending"
        }
    }

    private fun reloadLocalState() {
        _uiState.update {
            it.copy(
                settings = storage.loadSettings(),
                auth = storage.loadAuth(),
                savedChannels = storage.loadChannels(),
                localSubscriptions = storage.loadLocalSubscriptions(),
                infusionCollapsed = storage.isInfusionCollapsed(),
                blacklistChannels = storage.loadBlacklistChannels(),
                blacklistKeywords = storage.loadBlacklistKeywords()
            )
        }
        recomputeInfusionView()
        recomputeHomeFeedView()
    }

    private fun startPlayerTicker() {
        viewModelScope.launch {
            while (isActive) {
                val pos = player.currentPosition.coerceAtLeast(0L)
                val dur = player.duration.coerceAtLeast(0L)
                val playing = player.isPlaying
                val buffering = player.playbackState == Player.STATE_BUFFERING
                val speed = player.playbackParameters.speed

                _uiState.update {
                    it.copy(
                        isPlaying = playing,
                        isBuffering = buffering,
                        positionMs = pos,
                        durationMs = dur,
                        playbackSpeed = speed
                    )
                }

                if (playing) {
                    checkSponsorBlockAutoSkip(pos / 1000.0)
                }
                delay(350)
            }
        }
    }

    private fun checkSponsorBlockAutoSkip(nowSec: Double) {
        val st = _uiState.value
        if (!st.settings.enableSponsorBlock || !st.settings.sbAutoSkip) return
        if (st.sponsorSegments.isEmpty()) return

        for (seg in st.sponsorSegments) {
            if (seg.actionType != "skip") continue
            if (skippedSponsorUuids.contains(seg.uuid)) continue
            if (nowSec >= seg.startSec && nowSec < seg.endSec - 0.6) {
                skippedSponsorUuids.add(seg.uuid)
                player.seekTo((seg.endSec * 1000.0).toLong())
                val secs = (seg.endSec - seg.startSec).toInt().coerceAtLeast(1)
                val label = Formatters.sbCategoryLabel(seg.category)
                showNotice(
                    message = "$label übersprungen (${secs}s)",
                    actionLabel = "Zurück",
                    onAction = { player.seekTo((seg.startSec * 1000.0).toLong().coerceAtLeast(0L)) }
                )
                break
            }
        }
    }

    fun selectTab(tab: MainTab) {
        _uiState.update { it.copy(selectedTab = tab, isWatchExpanded = false, isFullscreen = false) }
    }

    fun openLoginDialog(open: Boolean) {
        _uiState.update { it.copy(showLoginDialog = open) }
    }

    fun onLoginSuccess(cookieHeader: String) {
        storage.saveAuth(cookieHeader, "YouTube-Account verbunden")
        _uiState.update {
            it.copy(
                auth = storage.loadAuth(),
                showLoginDialog = false,
                homeFeedMode = "yt_home"
            )
        }
        showNotice("YouTube-Login aktiv. Personalisierter Feed wird geladen…")
        refreshHomeFeed(forceRefresh = true)
    }

    fun logout() {
        storage.clearAuth()
        val nextMode = if (_uiState.value.localSubscriptions.isNotEmpty()) "local_subs" else "trending"
        _uiState.update {
            it.copy(
                auth = AuthState(),
                homeFeedMode = nextMode
            )
        }
        showNotice("Ausgeloggt – App läuft wieder komplett anonym.")
        refreshHomeFeed(forceRefresh = false)
    }

    fun setHomeFeedMode(mode: String) {
        if (_uiState.value.homeFeedMode == mode && rawHomeFeed.isNotEmpty()) return
        _uiState.update { it.copy(homeFeedMode = mode) }
        refreshHomeFeed(forceRefresh = false)
    }

    fun selectKiosk(kioskId: String) {
        _uiState.update { it.copy(selectedKioskId = kioskId, homeFeedMode = "trending") }
        refreshHomeFeed(forceRefresh = true)
    }

    fun refreshHomeFeed(forceRefresh: Boolean = false) {
        homeFeedJob?.cancel()
        homeFeedJob = viewModelScope.launch {
            val st = _uiState.value
            _uiState.update { it.copy(homeFeedLoading = true) }
            val fetched = when (st.homeFeedMode) {
                "yt_home" -> if (st.auth.isLoggedIn) innerTube.fetchBrowseFeed("FEwhat_to_watch") else emptyList()
                "yt_subs" -> if (st.auth.isLoggedIn) innerTube.fetchBrowseFeed("FEsubscriptions") else emptyList()
                "local_subs" -> ytRepo.fetchLocalSubscriptionsFeed(
                    channels = st.localSubscriptions,
                    forceRefresh = forceRefresh,
                    cacheMinutes = st.settings.infusionCacheMinutes
                )
                else -> {
                    val (usedKiosk, items) = ytRepo.fetchKioskVideos(
                        requestedKioskId = st.selectedKioskId,
                        removeShorts = st.settings.enableRemoveShorts
                    )
                    if (usedKiosk != st.selectedKioskId && st.availableKiosks.any { it.first == usedKiosk }) {
                        _uiState.update { it.copy(selectedKioskId = usedKiosk) }
                    }
                    items
                }
            }
            rawHomeFeed = fetched
            _uiState.update { it.copy(homeFeedLoading = false) }
            recomputeHomeFeedView()
            if (st.homeFeedMode == "yt_home" || st.homeFeedMode == "yt_subs") {
                enrichCardExactDates(_uiState.value.homeFeedVideos)
            }
        }
    }

    private fun recomputeHomeFeedView() {
        val st = _uiState.value
        val filtered = rawHomeFeed.filter { card ->
            if (st.settings.enableRemoveShorts && card.isShort) return@filter false
            !isCardBlacklisted(card, st.settings, st.blacklistChannels, st.blacklistKeywords)
        }
        val limit = st.settings.homeVideoLimit.coerceAtLeast(1)
        val limited = if (st.settings.enableHomeVideoLimit && filtered.size > limit) {
            filtered.take(limit)
        } else {
            filtered
        }
        _uiState.update {
            it.copy(
                homeFeedVideos = limited,
                homeLimitReached = st.settings.enableHomeVideoLimit && filtered.size >= limit
            )
        }
    }

    private fun enrichCardExactDates(cards: List<VideoCardItem>) {
        if (!_uiState.value.settings.enableExactUploadDate) return
        dateEnrichJob?.cancel()
        dateEnrichJob = viewModelScope.launch {
            val dateCache = storage.loadDateCache()
            var updated = false
            val enriched = rawHomeFeed.map { card ->
                if (!card.exactDateIso.isNullOrBlank()) return@map card
                val cached = dateCache[card.videoId]
                if (!cached.isNullOrBlank()) {
                    updated = true
                    return@map card.copy(exactDateIso = cached)
                }
                if (cards.any { it.videoId == card.videoId }) {
                    val fetched = ytRepo.resolveExactDateForCard(card.videoId)
                    if (!fetched.isNullOrBlank()) {
                        updated = true
                        return@map card.copy(exactDateIso = fetched)
                    }
                }
                card
            }
            if (updated) {
                rawHomeFeed = enriched
                recomputeHomeFeedView()
            }
        }
    }

    // --- Lokale Abos (NewPipe-Style) ---
    fun addLocalSubscription(rawInput: String) {
        val key = Formatters.normalizeChannelInput(rawInput)
        if (key == null) {
            showNotice("Ungültige Eingabe. Bitte @Handle, Kanal-URL oder UC-ID eingeben.")
            return
        }
        val current = storage.loadLocalSubscriptions()
        if (current.any { it.equals(key, ignoreCase = true) }) {
            showNotice("\"$key\" ist bereits abonniert.")
            return
        }
        val next = current + key
        storage.saveLocalSubscriptions(next)
        _uiState.update { it.copy(localSubscriptions = next) }
        showNotice("$key lokal abonniert.")
        if (_uiState.value.homeFeedMode == "local_subs") {
            refreshHomeFeed(forceRefresh = false)
        }
    }

    fun removeLocalSubscription(key: String) {
        val next = storage.loadLocalSubscriptions().filterNot { it.equals(key, ignoreCase = true) }
        storage.saveLocalSubscriptions(next)
        _uiState.update { it.copy(localSubscriptions = next) }
        showNotice("$key aus lokalen Abos entfernt.")
        if (_uiState.value.homeFeedMode == "local_subs") {
            refreshHomeFeed(forceRefresh = false)
        }
    }

    fun toggleLocalSubscription(channelKey: String) {
        if (channelKey.isBlank()) return
        val exists = _uiState.value.localSubscriptions.any { it.equals(channelKey, ignoreCase = true) }
        if (exists) removeLocalSubscription(channelKey) else addLocalSubscription(channelKey)
    }

    fun copyInfusionToLocalSubs() {
        val infusion = storage.loadChannels()
        if (infusion.isEmpty()) return
        val current = storage.loadLocalSubscriptions()
        val merged = (current + infusion).distinctBy { it.lowercase() }
        storage.saveLocalSubscriptions(merged)
        _uiState.update { it.copy(localSubscriptions = merged) }
        showNotice("${merged.size} Kanäle in lokalen Abos.")
        if (_uiState.value.homeFeedMode == "local_subs") {
            refreshHomeFeed(forceRefresh = false)
        }
    }

    // --- Wunsch-Kanäle (Infusion) ---
    fun refreshInfusionChannels(forceRefresh: Boolean) {
        val channels = storage.loadChannels()
        if (channels.isEmpty()) {
            infusionPool = emptyList()
            recomputeInfusionView()
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(infusionLoading = true) }
            val allVideos = mutableListOf<VideoCardItem>()
            val cacheMins = _uiState.value.settings.infusionCacheMinutes
            for (ch in channels) {
                runCatching { ytRepo.fetchChannelVideos(ch, forceRefresh, cacheMins) }
                    .onSuccess { (_, vids) -> allVideos.addAll(vids) }
            }
            infusionPool = allVideos
            _uiState.update { it.copy(infusionLoading = false) }
            recomputeInfusionView()
        }
    }

    fun toggleInfusionCollapsed() {
        val next = !_uiState.value.infusionCollapsed
        storage.setInfusionCollapsed(next)
        _uiState.update { it.copy(infusionCollapsed = next) }
    }

    fun addInfusionChannel(rawInput: String) {
        val key = Formatters.normalizeChannelInput(rawInput)
        if (key == null) {
            showNotice("Ungültige Eingabe. Bitte @Handle, Kanal-URL oder UC-ID eingeben.")
            return
        }
        val current = storage.loadChannels()
        if (current.any { it.equals(key, ignoreCase = true) }) {
            showNotice("\"$key\" ist bereits in deinen Wunsch-Kanälen.")
            return
        }
        val next = current + key
        storage.saveChannels(next)
        _uiState.update { it.copy(savedChannels = next) }
        showNotice("$key hinzugefügt – lade Videos…")
        refreshInfusionChannels(forceRefresh = true)
    }

    fun removeInfusionChannel(key: String) {
        val next = storage.loadChannels().filterNot { it.equals(key, ignoreCase = true) }
        storage.saveChannels(next)
        infusionPool = infusionPool.filterNot { it.channelKey.equals(key, ignoreCase = true) }
        _uiState.update { it.copy(savedChannels = next) }
        recomputeInfusionView()
        showNotice("$key aus Wunsch-Kanälen entfernt.")
    }

    fun toggleWatchChannelInfusion(channelKey: String) {
        if (channelKey.isBlank()) return
        val exists = _uiState.value.savedChannels.any { it.equals(channelKey, ignoreCase = true) }
        if (exists) removeInfusionChannel(channelKey) else addInfusionChannel(channelKey)
    }

    fun markVideoWatchedFromCard(video: VideoCardItem) {
        storage.markWatched(video.videoId)
        _uiState.update { it.copy(lastDismissedVideo = video.videoId to video.title) }
        recomputeInfusionView()
    }

    fun undoLastDismissed() {
        val last = _uiState.value.lastDismissedVideo ?: return
        storage.unmarkWatched(last.first)
        _uiState.update { it.copy(lastDismissedVideo = null) }
        recomputeInfusionView()
    }

    fun resetWatchedList() {
        storage.saveWatchedIds(emptyList())
        _uiState.update { it.copy(lastDismissedVideo = null) }
        recomputeInfusionView()
        showNotice("Lokale Gesehen-Liste zurückgesetzt.")
    }

    private fun recomputeInfusionView() {
        val st = _uiState.value
        val watchedSet = storage.loadWatchedIds().toSet()
        val activeKeys = st.savedChannels.map { it.lowercase() }.toSet()
        val seenIds = HashSet<String>()

        val unwatched = infusionPool.filter { v ->
            activeKeys.contains(v.channelKey.lowercase()) &&
                seenIds.add(v.videoId) &&
                !watchedSet.contains(v.videoId) &&
                v.percentWatched < st.settings.infusionWatchedPercent
        }

        val maxVideos = st.settings.infusionMaxVideos.coerceAtLeast(1)
        val maxPerCh = st.settings.infusionMaxPerChannel.coerceAtLeast(1)
        val selected = mutableListOf<VideoCardItem>()

        if (st.settings.infusionSortMode == "roundrobin") {
            val queues = unwatched.groupBy { it.channelKey }.values.toList()
            var round = 0
            while (selected.size < maxVideos && round < maxPerCh) {
                var added = false
                for (q in queues) {
                    if (selected.size >= maxVideos) break
                    if (round < q.size) {
                        selected.add(q[round])
                        added = true
                    }
                }
                if (!added) break
                round++
            }
        } else {
            val sorted = unwatched.sortedWith(
                compareBy<VideoCardItem> { it.ageMinutes }.thenBy { it.orderInChannel }
            )
            val counts = HashMap<String, Int>()
            for (v in sorted) {
                if (selected.size >= maxVideos) break
                val cnt = counts[v.channelKey] ?: 0
                if (cnt >= maxPerCh) continue
                counts[v.channelKey] = cnt + 1
                selected.add(v)
            }
        }

        _uiState.update {
            it.copy(
                infusionVideos = selected,
                infusionTotalUnwatched = unwatched.size
            )
        }
    }

    fun updateSearchQuery(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun executeSearch() {
        val q = _uiState.value.searchQuery.trim()
        if (q.isEmpty()) return
        viewModelScope.launch {
            _uiState.update { it.copy(searchLoading = true) }
            val st = _uiState.value
            val results = runCatching {
                ytRepo.searchVideos(q, st.settings.enableRemoveShorts)
            }.getOrDefault(emptyList())
                .filterNot { isCardBlacklisted(it, st.settings, st.blacklistChannels, st.blacklistKeywords) }
            _uiState.update { it.copy(searchLoading = false, searchResults = results) }
        }
    }

    fun openVideo(videoId: String) {
        // Falls exakt dieses Video schon im Mini-Player läuft -> einfach wieder aufklappen
        if (_uiState.value.activeVideoId == videoId && _uiState.value.videoDetail != null) {
            _uiState.update { it.copy(isWatchExpanded = true) }
            return
        }

        skippedSponsorUuids.clear()
        autoMarkJob?.cancel()
        _uiState.update {
            it.copy(
                activeVideoId = videoId,
                isWatchExpanded = true,
                isFullscreen = false,
                videoLoading = true,
                videoError = null,
                videoDetail = null,
                selectedVideoStream = null,
                selectedAudioStream = null,
                selectedSubtitle = null,
                rydDislikes = null,
                comments = emptyList(),
                sponsorSegments = emptyList()
            )
        }

        viewModelScope.launch {
            val settings = _uiState.value.settings
            runCatching { ytRepo.loadVideoDetail(videoId, settings) }
                .onSuccess { detail ->
                    val filteredRelated = detail.relatedVideos.filterNot {
                        isCardBlacklisted(
                            it,
                            settings,
                            _uiState.value.blacklistChannels,
                            _uiState.value.blacklistKeywords
                        )
                    }
                    val cleanDetail = detail.copy(relatedVideos = filteredRelated)
                    _uiState.update {
                        it.copy(
                            videoLoading = false,
                            videoDetail = cleanDetail,
                            selectedVideoStream = cleanDetail.selectedVideoStream,
                            selectedAudioStream = cleanDetail.selectedAudioStream,
                            selectedSubtitle = null
                        )
                    }
                    app.playerController.loadAndPlay(
                        detail = cleanDetail,
                        videoOption = cleanDetail.selectedVideoStream,
                        audioOption = cleanDetail.selectedAudioStream,
                        subtitleOption = null
                    )

                    if (settings.enableChannelInfusion && settings.infusionAutoMarkSeconds > 0) {
                        autoMarkJob = viewModelScope.launch {
                            delay(settings.infusionAutoMarkSeconds * 1000L)
                            if (_uiState.value.activeVideoId == videoId) {
                                storage.markWatched(videoId)
                                recomputeInfusionView()
                            }
                        }
                    }

                    if (settings.enableRYD) {
                        launch {
                            val dislikes = externalApis.fetchDislikes(videoId)
                            if (_uiState.value.activeVideoId == videoId) {
                                _uiState.update { it.copy(rydDislikes = dislikes) }
                            }
                        }
                    }
                    if (settings.enableSponsorBlock) {
                        launch {
                            val segs = externalApis.fetchSponsorSegments(
                                videoId,
                                settings.sbCategories.activeList()
                            )
                            if (_uiState.value.activeVideoId == videoId) {
                                _uiState.update { it.copy(sponsorSegments = segs) }
                            }
                        }
                    }
                    launch {
                        _uiState.update { it.copy(commentsLoading = true) }
                        val list = runCatching { ytRepo.loadComments(videoId) }.getOrDefault(emptyList())
                        if (_uiState.value.activeVideoId == videoId) {
                            _uiState.update { it.copy(commentsLoading = false, comments = list) }
                        }
                    }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            videoLoading = false,
                            videoError = err.message ?: "Video konnte nicht geladen werden."
                        )
                    }
                }
        }
    }

    // --- Video-Einstellungen live umschalten (Position bleibt erhalten!) ---
    fun selectVideoStream(option: VideoStreamOption) {
        val st = _uiState.value
        val detail = st.videoDetail ?: return
        val pos = player.currentPosition.coerceAtLeast(0L)
        val wasPlaying = player.playWhenReady
        _uiState.update { it.copy(selectedVideoStream = option) }
        app.playerController.loadAndPlay(
            detail = detail,
            videoOption = option,
            audioOption = st.selectedAudioStream,
            subtitleOption = st.selectedSubtitle,
            startPositionMs = pos,
            autoPlay = wasPlaying
        )
        showNotice("Qualität: ${option.label}")
    }

    fun selectAudioStream(option: AudioStreamOption) {
        val st = _uiState.value
        val detail = st.videoDetail ?: return
        val pos = player.currentPosition.coerceAtLeast(0L)
        val wasPlaying = player.playWhenReady
        _uiState.update { it.copy(selectedAudioStream = option) }
        app.playerController.loadAndPlay(
            detail = detail,
            videoOption = st.selectedVideoStream,
            audioOption = option,
            subtitleOption = st.selectedSubtitle,
            startPositionMs = pos,
            autoPlay = wasPlaying
        )
        showNotice("Audiospur: ${option.label}")
    }

    fun selectSubtitle(option: SubtitleOption?) {
        val st = _uiState.value
        val detail = st.videoDetail ?: return
        val pos = player.currentPosition.coerceAtLeast(0L)
        val wasPlaying = player.playWhenReady
        _uiState.update { it.copy(selectedSubtitle = option) }
        app.playerController.loadAndPlay(
            detail = detail,
            videoOption = st.selectedVideoStream,
            audioOption = st.selectedAudioStream,
            subtitleOption = option,
            startPositionMs = pos,
            autoPlay = wasPlaying
        )
        showNotice(option?.let { "Untertitel: ${it.displayName}" } ?: "Untertitel aus")
    }

    fun toggleSubtitlesQuick() {
        val st = _uiState.value
        val detail = st.videoDetail ?: return
        if (detail.subtitles.isEmpty()) {
            showNotice("Keine Untertitel für dieses Video verfügbar.")
            return
        }
        if (st.selectedSubtitle != null) {
            selectSubtitle(null)
        } else {
            val best = transcriptFormatter.pickBestSubtitle(detail.subtitles) ?: detail.subtitles.first()
            selectSubtitle(best)
        }
    }

    fun toggleFullscreen() {
        _uiState.update { it.copy(isFullscreen = !it.isFullscreen) }
    }

    fun setFullscreen(fullscreen: Boolean) {
        _uiState.update { it.copy(isFullscreen = fullscreen) }
    }

    fun toggleLandscapeComments() {
        _uiState.update { it.copy(showLandscapeComments = !it.showLandscapeComments) }
    }

    fun minimizeWatchScreen() {
        _uiState.update { it.copy(isWatchExpanded = false, isFullscreen = false) }
    }

    fun expandWatchScreen() {
        if (_uiState.value.activeVideoId != null) {
            _uiState.update { it.copy(isWatchExpanded = true) }
        }
    }

    fun stopAndClosePlayer() {
        autoMarkJob?.cancel()
        app.playerController.stopPlayback()
        _uiState.update {
            it.copy(
                activeVideoId = null,
                isWatchExpanded = false,
                isFullscreen = false,
                videoDetail = null,
                isPlaying = false
            )
        }
    }

    fun togglePlayPause() {
        if (player.isPlaying) player.pause() else player.play()
    }

    fun seekByMs(deltaMs: Long) {
        val dur = player.duration.coerceAtLeast(0L)
        val target = (player.currentPosition + deltaMs).coerceIn(0L, if (dur > 0L) dur else Long.MAX_VALUE)
        player.seekTo(target)
    }

    fun handleExternalYouTubeUrl(url: String) {
        val settings = _uiState.value.settings
        val isShortLink = url.contains("/shorts/", ignoreCase = true)
        val vid = Formatters.extractVideoIdFromUrl(url) ?: return

        if (isShortLink && settings.enableRemoveShorts) {
            if (settings.shortsRedirectMode == "home") {
                _uiState.update { it.copy(selectedTab = MainTab.HOME, isWatchExpanded = false) }
                showNotice("Shorts-Link blockiert → Startseite geöffnet.")
                return
            }
        }
        openVideo(vid)
    }

    fun copyTranscriptToClipboard() {
        val detail = _uiState.value.videoDetail ?: return
        if (_uiState.value.transcriptBusy) return
        viewModelScope.launch {
            _uiState.update { it.copy(transcriptBusy = true) }
            val result = transcriptFormatter.fetchAndFormatForAI(
                detail = detail,
                includeTimestamps = _uiState.value.settings.transcriptIncludeTimestamps
            )
            _uiState.update { it.copy(transcriptBusy = false) }
            if (result == null) {
                showNotice("Für dieses Video ist kein Transkript / Untertitel verfügbar.")
            } else {
                val (markdown, words) = result
                val cm = app.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("YouTube Transkript", markdown))
                showNotice("Transkript kopiert (${Formatters.formatExactNumber(words.toLong())} Wörter)")
            }
        }
    }

    fun setPlaybackSpeed(speed: Float) {
        app.playerController.setSpeed(speed)
        _uiState.update { it.copy(playbackSpeed = speed) }
    }

    fun addBlacklistChannel(raw: String) {
        val target = raw.trim()
        if (target.isEmpty()) return
        val cur = storage.loadBlacklistChannels()
        if (cur.any { it.equals(target, ignoreCase = true) }) return
        val next = cur + target
        storage.saveBlacklistChannels(next)
        _uiState.update { it.copy(blacklistChannels = next) }
        recomputeHomeFeedView()
        showNotice(
            message = "Kanal \"$target\" blockiert",
            actionLabel = "Rückgängig",
            onAction = { removeBlacklistChannel(target) }
        )
    }

    fun removeBlacklistChannel(value: String) {
        val next = storage.loadBlacklistChannels().filterNot { it.equals(value, ignoreCase = true) }
        storage.saveBlacklistChannels(next)
        _uiState.update { it.copy(blacklistChannels = next) }
        recomputeHomeFeedView()
    }

    fun addBlacklistKeyword(raw: String) {
        val target = raw.trim()
        if (target.isEmpty()) return
        val cur = storage.loadBlacklistKeywords()
        if (cur.any { it.equals(target, ignoreCase = true) }) return
        val next = cur + target
        storage.saveBlacklistKeywords(next)
        _uiState.update { it.copy(blacklistKeywords = next) }
        recomputeHomeFeedView()
    }

    fun removeBlacklistKeyword(value: String) {
        val next = storage.loadBlacklistKeywords().filterNot { it.equals(value, ignoreCase = true) }
        storage.saveBlacklistKeywords(next)
        _uiState.update { it.copy(blacklistKeywords = next) }
        recomputeHomeFeedView()
    }

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        val updated = transform(_uiState.value.settings)
        storage.saveSettings(updated)
        _uiState.update { it.copy(settings = updated) }
        recomputeInfusionView()
        recomputeHomeFeedView()
    }

    fun exportBackupJson(): String = storage.exportBackupJson()

    fun importBackupJson(raw: String) {
        runCatching { storage.importBackupJson(raw) }
            .onSuccess {
                reloadLocalState()
                refreshInfusionChannels(forceRefresh = true)
                refreshHomeFeed(forceRefresh = true)
                showNotice("Backup erfolgreich importiert!")
            }
            .onFailure {
                showNotice("Fehler beim Import: Ungültige JSON-Datei.")
            }
    }

    fun resetSettingsOnly() {
        storage.saveSettings(AppSettings())
        reloadLocalState()
        showNotice("Einstellungen auf Standard zurückgesetzt.")
    }

    fun consumeNotice() {
        _uiState.update { it.copy(snackbar = null) }
    }

    private fun showNotice(message: String, actionLabel: String? = null, onAction: (() -> Unit)? = null) {
        _uiState.update { it.copy(snackbar = SnackbarNotice(message, actionLabel, onAction)) }
    }

    private fun isCardBlacklisted(
        card: VideoCardItem,
        settings: AppSettings,
        blChannels: List<String>,
        blKeywords: List<String>
    ): Boolean {
        if (!settings.enableBlacklist) return false
        val chName = card.channelName.lowercase()
        val chKey = card.channelKey.lowercase()
        if (blChannels.any { it.equals(chName, true) || it.equals(chKey, true) }) return true
        val titleLower = card.title.lowercase()
        if (blKeywords.any { it.isNotBlank() && titleLower.contains(it.lowercase()) }) return true
        return false
    }
}
