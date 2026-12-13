package de.cleantube.app.ui

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.exoplayer.ExoPlayer
import de.cleantube.app.CleanTubeApp
import de.cleantube.app.model.AppSettings
import de.cleantube.app.model.AuthState
import de.cleantube.app.model.CommentItem
import de.cleantube.app.model.SponsorSegment
import de.cleantube.app.model.VideoCardItem
import de.cleantube.app.model.VideoDetail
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

    val savedChannels: List<String> = emptyList(),
    val infusionCollapsed: Boolean = false,
    val infusionLoading: Boolean = false,
    val infusionVideos: List<VideoCardItem> = emptyList(),
    val infusionTotalUnwatched: Int = 0,
    val lastDismissedVideo: Pair<String, String>? = null,

    val homeFeedLoading: Boolean = false,
    val homeFeedMode: String = "home", // "home" | "subs"
    val homeFeedVideos: List<VideoCardItem> = emptyList(),
    val homeLimitReached: Boolean = false,

    val searchQuery: String = "",
    val searchLoading: Boolean = false,
    val searchResults: List<VideoCardItem> = emptyList(),

    val blacklistChannels: List<String> = emptyList(),
    val blacklistKeywords: List<String> = emptyList(),

    val activeVideoId: String? = null,
    val videoLoading: Boolean = false,
    val videoError: String? = null,
    val videoDetail: VideoDetail? = null,
    val rydDislikes: Long? = null,
    val comments: List<CommentItem> = emptyList(),
    val commentsLoading: Boolean = false,
    val sponsorSegments: List<SponsorSegment> = emptyList(),
    val transcriptBusy: Boolean = false,

    val isPlaying: Boolean = false,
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

    init {
        reloadLocalState()
        refreshInfusionChannels(forceRefresh = false)
        if (_uiState.value.auth.isLoggedIn) {
            refreshLoggedInFeed()
        }
        startPlayerTicker()
    }

    private fun reloadLocalState() {
        _uiState.update {
            it.copy(
                settings = storage.loadSettings(),
                auth = storage.loadAuth(),
                savedChannels = storage.loadChannels(),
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
                val speed = player.playbackParameters.speed

                _uiState.update {
                    it.copy(
                        isPlaying = playing,
                        positionMs = pos,
                        durationMs = dur,
                        playbackSpeed = speed
                    )
                }

                if (playing) {
                    checkSponsorBlockAutoSkip(pos / 1000.0)
                }
                delay(400)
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
        _uiState.update { it.copy(selectedTab = tab, activeVideoId = null) }
    }

    fun openLoginDialog(open: Boolean) {
        _uiState.update { it.copy(showLoginDialog = open) }
    }

    fun onLoginSuccess(cookieHeader: String) {
        storage.saveAuth(cookieHeader, "YouTube-Account verbunden")
        _uiState.update {
            it.copy(
                auth = storage.loadAuth(),
                showLoginDialog = false
            )
        }
        showNotice("YouTube-Login aktiv. Personalisierter Feed wird geladen…")
        refreshLoggedInFeed()
    }

    fun logout() {
        storage.clearAuth()
        rawHomeFeed = emptyList()
        _uiState.update {
            it.copy(
                auth = AuthState(),
                homeFeedVideos = emptyList(),
                homeLimitReached = false
            )
        }
        showNotice("Ausgeloggt – App läuft wieder komplett anonym.")
    }

    fun setHomeFeedMode(mode: String) {
        _uiState.update { it.copy(homeFeedMode = mode) }
        if (_uiState.value.auth.isLoggedIn) refreshLoggedInFeed()
    }

    fun refreshLoggedInFeed() {
        val auth = _uiState.value.auth
        if (!auth.isLoggedIn) return
        viewModelScope.launch {
            _uiState.update { it.copy(homeFeedLoading = true) }
            val browseId = if (_uiState.value.homeFeedMode == "subs") "FEsubscriptions" else "FEwhat_to_watch"
            val fetched = innerTube.fetchBrowseFeed(browseId)
            rawHomeFeed = fetched
            _uiState.update { it.copy(homeFeedLoading = false) }
            recomputeHomeFeedView()
            enrichCardExactDates(_uiState.value.homeFeedVideos)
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
        skippedSponsorUuids.clear()
        autoMarkJob?.cancel()
        _uiState.update {
            it.copy(
                activeVideoId = videoId,
                videoLoading = true,
                videoError = null,
                videoDetail = null,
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
                    _uiState.update { it.copy(videoLoading = false, videoDetail = cleanDetail) }
                    app.playerController.loadAndPlay(cleanDetail)

                    if (settings.enableForceOriginalAudio && cleanDetail.stream.isOriginalAudio) {
                        showNotice("Original-Audio aktiv: ${cleanDetail.stream.audioTrackLabel} (${cleanDetail.stream.qualityLabel})")
                    }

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

    fun closeWatchScreen() {
        autoMarkJob?.cancel()
        _uiState.update { it.copy(activeVideoId = null) }
    }

    fun handleExternalYouTubeUrl(url: String) {
        val settings = _uiState.value.settings
        val isShortLink = url.contains("/shorts/", ignoreCase = true)
        val vid = Formatters.extractVideoIdFromUrl(url) ?: return

        if (isShortLink && settings.enableRemoveShorts) {
            if (settings.shortsRedirectMode == "home") {
                _uiState.update { it.copy(selectedTab = MainTab.HOME, activeVideoId = null) }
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
