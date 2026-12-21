package de.cleantube.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.SystemClock
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import de.cleantube.app.CleanTubeApp
import de.cleantube.app.data.entryFor
import de.cleantube.app.data.isFinished
import de.cleantube.app.data.recordProgress
import de.cleantube.app.data.resumePositionMs
import de.cleantube.app.model.AppSettings
import de.cleantube.app.model.AudioStreamOption
import de.cleantube.app.model.CommentItem
import de.cleantube.app.model.SponsorSegment
import de.cleantube.app.model.SubtitleOption
import de.cleantube.app.model.VideoCardItem
import de.cleantube.app.model.VideoDetail
import de.cleantube.app.model.VideoStreamOption
import de.cleantube.app.player.SleepTimer
import de.cleantube.app.util.ErrorMessages
import de.cleantube.app.util.Formatters
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.schabi.newpipe.extractor.Page

/** Alles rund um das geöffnete Video, was sich selten ändert. */
data class WatchState(
    val videoId: String? = null,
    val card: VideoCardItem? = null,
    val expanded: Boolean = false,
    val fullscreen: Boolean = false,
    val showLandscapeComments: Boolean = true,
    val loading: Boolean = false,
    val error: String? = null,
    val detail: VideoDetail? = null,
    val selectedVideoStream: VideoStreamOption? = null,
    val selectedAudioStream: AudioStreamOption? = null,
    val selectedSubtitle: SubtitleOption? = null,
    val audioOnly: Boolean = false,
    val dislikes: Long? = null,
    val comments: List<CommentItem> = emptyList(),
    val commentCount: Int = 0,
    val commentsLoading: Boolean = false,
    val commentsError: Boolean = false,
    val hasMoreComments: Boolean = false,
    val sponsorSegments: List<SponsorSegment> = emptyList(),
    val transcriptBusy: Boolean = false,
    val queue: List<VideoCardItem> = emptyList()
)

/** Laufende Werte. Getrennt gehalten, damit die Uhr nicht mehrmals pro Sekunde die ganze App neu zeichnet. */
data class PlaybackState(
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val speed: Float = 1f
)

/**
 * Lebt so lange wie die App, nicht wie der Bildschirm: Warteschlange, SponsorBlock und Verlauf
 * laufen dadurch weiter, wenn die Oberfläche geschlossen ist und nur der Ton spielt.
 */
class WatchController(
    private val app: CleanTubeApp,
    private val scope: CoroutineScope
) {
    val notices = MutableSharedFlow<SnackbarNotice>(extraBufferCapacity = 8)
    val watchedChanged = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    private fun settings(): AppSettings = app.storage.loadSettings()

    private fun notify(message: String, action: String? = null, onAction: (() -> Unit)? = null) {
        notices.tryEmit(SnackbarNotice(message, action, onAction))
    }

    private val controller = app.playerController
    val player: ExoPlayer get() = controller.exoPlayer
    val sleepTimer: StateFlow<SleepTimer?> get() = controller.sleepTimer

    // internal, damit Oberflächentests einen fertigen Zustand setzen können
    internal val mutableState = MutableStateFlow(WatchState())
    val state: StateFlow<WatchState> = mutableState.asStateFlow()

    internal val mutablePlayback = MutableStateFlow(PlaybackState())
    val playback: StateFlow<PlaybackState> = mutablePlayback.asStateFlow()

    private var loadJob: Job? = null
    private var sideJobs: Job? = null
    private var commentsPage: Page? = null

    /** Video, das wirklich im Player steckt – beim Wechsel kurzzeitig ein anderes als [WatchState.videoId]. */
    private var loadedDetail: VideoDetail? = null
    private var playedMs = 0L
    private var markedWatched = false
    private var recoveryUsed = false
    private val skippedSegments = HashSet<String>()
    private val playedIds = LinkedHashSet<String>()

    private var prefetchJob: Job? = null
    private var prefetchId: String? = null
    private var prefetched: VideoDetail? = null

    private val playerListener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) = publishPlayback()

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (!isPlaying) saveProgress()
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_ENDED) onVideoEnded()
        }

        override fun onPlayerError(error: PlaybackException) = onPlaybackFailed(error)
    }

    init {
        player.addListener(playerListener)
        scope.launch { tick() }
    }

    // --- Takt: Position, SponsorBlock, Verlauf, Vorladen ---
    private suspend fun tick() {
        var last = SystemClock.elapsedRealtime()
        var lastSave = last
        while (scope.isActive) {
            val now = SystemClock.elapsedRealtime()
            if (player.isPlaying) {
                publishPlayback()
                playedMs += now - last
                skipSponsorIfNeeded(player.currentPosition / 1000.0)
                markWatchedIfDue()
                prefetchNextIfDue()
                if (now - lastSave >= SAVE_INTERVAL_MS) {
                    lastSave = now
                    saveProgress()
                }
            }
            last = now
            if (player.isPlaying) {
                delay(350)
            } else {
                playback.first { it.isPlaying }
                last = SystemClock.elapsedRealtime()
            }
        }
    }

    private fun publishPlayback() {
        mutablePlayback.value = PlaybackState(
            isPlaying = player.isPlaying,
            isBuffering = player.playbackState == Player.STATE_BUFFERING,
            positionMs = player.currentPosition.coerceAtLeast(0L),
            durationMs = player.duration.coerceAtLeast(0L),
            speed = player.playbackParameters.speed
        )
    }

    private fun skipSponsorIfNeeded(nowSec: Double) {
        val cfg = settings()
        if (!cfg.enableSponsorBlock || !cfg.sbAutoSkip) return
        val seg = mutableState.value.sponsorSegments.firstOrNull {
            it.actionType == "skip" && it.uuid !in skippedSegments &&
                nowSec >= it.startSec && nowSec < it.endSec - 0.6
        } ?: return
        skippedSegments.add(seg.uuid)
        player.seekTo((seg.endSec * 1000.0).toLong())
        val secs = (seg.endSec - seg.startSec).toInt().coerceAtLeast(1)
        notify("${Formatters.sbCategoryLabel(seg.category)} übersprungen ($secs s)", "Zurück") {
            player.seekTo((seg.startSec * 1000.0).toLong().coerceAtLeast(0L))
        }
    }

    private fun markWatchedIfDue() {
        val cfg = settings()
        val id = loadedDetail?.videoId ?: return
        if (markedWatched || !cfg.enableChannelInfusion || cfg.infusionAutoMarkSeconds <= 0) return
        if (playedMs >= cfg.infusionAutoMarkSeconds * 1000L) {
            markedWatched = true
            app.storage.markWatched(id)
            watchedChanged.tryEmit(Unit)
        }
    }

    fun saveProgress() {
        val detail = loadedDetail ?: return
        if (!settings().enableHistory) return
        val live = detail.stream.isLive
        val duration = if (live) 0L else player.duration.coerceAtLeast(0L)
        val position = if (live) 0L else player.currentPosition.coerceAtLeast(0L)
        val known = app.library.data.value.entryFor(detail.videoId) != null
        if (!live && (duration == 0L || (position < 3_000L && !known))) return
        app.library.update { it.recordProgress(detail.toCard(), position, duration, System.currentTimeMillis()) }
    }

    // --- Öffnen, Laden, Weiterschalten ---
    fun open(video: VideoCardItem, startAtMs: Long? = null) = open(video.videoId, video, startAtMs)

    fun open(videoId: String, card: VideoCardItem? = null, startAtMs: Long? = null) {
        val st = mutableState.value
        // Läuft genau dieses Video schon im Mini-Player: nur aufklappen
        if (st.videoId == videoId && st.error == null) {
            mutableState.update { it.copy(expanded = true) }
            if (startAtMs != null && loadedDetail?.videoId == videoId) player.seekTo(startAtMs)
            return
        }
        saveProgress()
        loadedDetail = null
        controller.stopPlayback()
        load(videoId, card, startAtMs, expanded = true, fullscreen = false)
    }

    fun retry() {
        val st = mutableState.value
        val id = st.videoId ?: return
        val resumeAt = player.currentPosition.takeIf { it > 0L && loadedDetail?.videoId == id }
        recoveryUsed = false
        load(id, st.card ?: st.detail?.toCard(), resumeAt, st.expanded, st.fullscreen)
    }

    private fun load(
        videoId: String,
        card: VideoCardItem?,
        startAtMs: Long?,
        expanded: Boolean,
        fullscreen: Boolean,
        ready: VideoDetail? = null,
        isRecovery: Boolean = false
    ) {
        loadJob?.cancel()
        sideJobs?.cancel()
        prefetchJob?.cancel()
        prefetchId = null
        prefetched = null
        commentsPage = null
        skippedSegments.clear()
        playedMs = 0L
        markedWatched = false
        recoveryUsed = isRecovery
        playedIds.add(videoId)

        mutableState.update {
            WatchState(
                videoId = videoId,
                card = card,
                expanded = expanded,
                fullscreen = fullscreen,
                showLandscapeComments = it.showLandscapeComments,
                audioOnly = it.audioOnly,
                queue = it.queue.filterNot { q -> q.videoId == videoId },
                loading = true
            )
        }

        if (ready != null) {
            start(ready, startAtMs)
            return
        }
        loadJob = scope.launch {
            try {
                start(app.youTubeRepo.loadVideoDetail(videoId, settings()), startAtMs)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                mutableState.update { it.copy(loading = false, error = ErrorMessages.describe(e)) }
            }
        }
    }

    private fun start(raw: VideoDetail, startAtMs: Long?) {
        val detail = raw.copy(relatedVideos = raw.relatedVideos.filterNot(app.storage.blockFilter()))
        val resumeMs = startAtMs ?: if (settings().enableResume && !detail.stream.isLive) {
            app.library.data.value.entryFor(detail.videoId)?.resumePositionMs ?: 0L
        } else {
            0L
        }
        mutableState.update {
            it.copy(
                loading = false,
                error = null,
                detail = detail,
                selectedVideoStream = detail.selectedVideoStream,
                selectedAudioStream = detail.selectedAudioStream,
                selectedSubtitle = null
            )
        }
        loadedDetail = detail
        applyStreams(resumeMs, autoPlay = true)
        if (startAtMs == null && resumeMs > 0L) {
            notify("Weiter bei ${Formatters.formatDurationHMS(resumeMs / 1000)}", "Von vorn") { player.seekTo(0L) }
        }
        loadExtras(detail.videoId)
    }

    private fun loadExtras(videoId: String) {
        val cfg = settings()
        sideJobs = scope.launch {
            if (cfg.enableRYD) launch {
                val dislikes = app.externalApis.fetchDislikes(videoId)
                mutableState.update { it.copy(dislikes = dislikes) }
            }
            if (cfg.enableSponsorBlock) launch {
                val segments = app.externalApis.fetchSponsorSegments(videoId, cfg.sbCategories.activeList())
                mutableState.update { it.copy(sponsorSegments = segments) }
            }
            launch { loadComments(videoId) }
        }
    }

    private suspend fun loadComments(videoId: String) {
        mutableState.update { it.copy(commentsLoading = true, commentsError = false) }
        try {
            val page = app.youTubeRepo.loadComments(videoId)
            commentsPage = page.next
            mutableState.update {
                it.copy(
                    commentsLoading = false,
                    comments = page.comments,
                    commentCount = page.totalCount.coerceAtLeast(page.comments.size),
                    hasMoreComments = page.next != null
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            mutableState.update { it.copy(commentsLoading = false, commentsError = true) }
        }
    }

    fun loadMoreComments() {
        val st = mutableState.value
        val id = st.videoId ?: return
        if (st.commentsLoading) return
        if (st.comments.isEmpty()) {
            sideJobs = scope.launch { loadComments(id) }
            return
        }
        val page = commentsPage ?: return
        mutableState.update { it.copy(commentsLoading = true, commentsError = false) }
        sideJobs = scope.launch {
            try {
                val more = app.youTubeRepo.moreComments(id, page)
                commentsPage = more.next
                mutableState.update {
                    it.copy(
                        commentsLoading = false,
                        comments = it.comments + more.comments,
                        hasMoreComments = more.next != null
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                mutableState.update { it.copy(commentsLoading = false, commentsError = true) }
            }
        }
    }

    private fun onPlaybackFailed(error: PlaybackException) {
        val st = mutableState.value
        val detail = loadedDetail ?: return
        saveProgress()
        val resumeAt = player.currentPosition.coerceAtLeast(0L)
        if (!recoveryUsed) {
            // Stream-Adressen laufen nach einigen Stunden ab: einmal still neu laden und an derselben Stelle weiter
            load(detail.videoId, st.card, resumeAt, st.expanded, st.fullscreen, isRecovery = true)
        } else {
            mutableState.update { it.copy(error = ErrorMessages.describe(error)) }
        }
    }

    private fun onVideoEnded() {
        saveProgress()
        if (controller.sleepTimer.value is SleepTimer.EndOfVideo) {
            controller.setSleepTimer(null)
            return
        }
        playNext()
    }

    /** Als Nächstes: erst die Warteschlange, danach – nur mit Autoplay – die Vorschläge. */
    private fun nextVideo(includeSuggestions: Boolean): VideoCardItem? {
        val st = mutableState.value
        st.queue.firstOrNull()?.let { return it }
        if (!includeSuggestions) return null
        val library = app.library.data.value
        val related = st.detail?.relatedVideos.orEmpty()
        return related.firstOrNull { it.videoId !in playedIds && library.entryFor(it.videoId)?.isFinished != true }
            ?: related.firstOrNull { it.videoId !in playedIds }
    }

    private fun playNext() {
        val next = nextVideo(includeSuggestions = settings().enableAutoplay) ?: return
        advanceTo(next)
    }

    /** „Nächstes Video“ von Hand – hier sind Vorschläge auch ohne Autoplay gewollt. */
    fun skipToNext() {
        val next = nextVideo(includeSuggestions = true) ?: return
        saveProgress()
        advanceTo(next)
    }

    private fun advanceTo(next: VideoCardItem) {
        val st = mutableState.value
        val ready = prefetched?.takeIf { it.videoId == next.videoId }
        loadedDetail = null
        if (ready == null) player.pause()
        load(next.videoId, next, null, st.expanded, st.fullscreen, ready)
    }

    /** Kurz vor Schluss vorladen: Im Hintergrund darf zwischen zwei Videos keine Lücke entstehen. */
    private fun prefetchNextIfDue() {
        val duration = player.duration
        if (duration <= 0L || duration - player.currentPosition > PREFETCH_WINDOW_MS) return
        if (controller.sleepTimer.value is SleepTimer.EndOfVideo) return
        val next = nextVideo(includeSuggestions = settings().enableAutoplay) ?: return
        if (next.videoId == prefetchId) return
        prefetchId = next.videoId
        prefetched = null
        prefetchJob?.cancel()
        prefetchJob = scope.launch {
            try {
                prefetched = app.youTubeRepo.loadVideoDetail(next.videoId, settings())
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Kein Drama: Am Ende des Videos wird regulär geladen und ein Fehler dann angezeigt
            }
        }
    }

    // --- Warteschlange ---
    fun enqueue(video: VideoCardItem, first: Boolean) {
        val st = mutableState.value
        if (st.videoId == null) {
            open(video)
            return
        }
        if (st.videoId == video.videoId) {
            notify("Dieses Video läuft gerade.")
            return
        }
        mutableState.update {
            val rest = it.queue.filterNot { q -> q.videoId == video.videoId }
            it.copy(queue = if (first) listOf(video) + rest else rest + video)
        }
        notify(if (first) "Wird als Nächstes abgespielt" else "Zur Warteschlange hinzugefügt")
    }

    fun removeFromQueue(videoId: String) {
        mutableState.update { it.copy(queue = it.queue.filterNot { q -> q.videoId == videoId }) }
    }

    fun playAll(videos: List<VideoCardItem>) {
        val first = videos.firstOrNull() ?: return
        mutableState.update { it.copy(queue = videos.drop(1)) }
        open(first)
    }

    // --- Spuren umschalten (Position bleibt erhalten) ---
    private fun applyStreams(positionMs: Long, autoPlay: Boolean) {
        val st = mutableState.value
        val detail = st.detail ?: return
        controller.loadAndPlay(
            detail = detail,
            videoOption = st.selectedVideoStream,
            audioOption = st.selectedAudioStream,
            subtitleOption = st.selectedSubtitle,
            startPositionMs = positionMs,
            autoPlay = autoPlay,
            audioOnly = st.audioOnly
        )
    }

    private fun switchStreams(message: String, change: (WatchState) -> WatchState) {
        if (mutableState.value.detail == null) return
        val pos = player.currentPosition.coerceAtLeast(0L)
        val playing = player.playWhenReady
        mutableState.update(change)
        applyStreams(pos, playing)
        notify(message)
    }

    fun selectVideoStream(option: VideoStreamOption) =
        switchStreams("Qualität: ${option.label}") { it.copy(selectedVideoStream = option, audioOnly = false) }

    fun selectAudioStream(option: AudioStreamOption) =
        switchStreams("Audiospur: ${option.label}") { it.copy(selectedAudioStream = option) }

    fun selectSubtitle(option: SubtitleOption?) =
        switchStreams(option?.let { "Untertitel: ${it.displayName}" } ?: "Untertitel aus") {
            it.copy(selectedSubtitle = option)
        }

    fun toggleSubtitles() {
        val st = mutableState.value
        val detail = st.detail ?: return
        when {
            st.selectedSubtitle != null -> selectSubtitle(null)
            detail.subtitles.isEmpty() -> notify("Dieses Video hat keine Untertitel.")
            else -> selectSubtitle(
                app.transcriptFormatter.pickBestSubtitle(detail.subtitles) ?: detail.subtitles.first()
            )
        }
    }

    fun toggleAudioOnly() {
        val on = !mutableState.value.audioOnly
        switchStreams(if (on) "Nur Audio – spart Datenvolumen" else "Bild wieder an") {
            it.copy(audioOnly = on, fullscreen = it.fullscreen && !on)
        }
    }

    fun setSpeed(speed: Float) = controller.setSpeed(speed)

    fun setSleepTimer(minutes: Int?) {
        controller.setSleepTimer(minutes?.let { SleepTimer.After(it, SystemClock.elapsedRealtime() + it * 60_000L) })
        notify(minutes?.let { "Wiedergabe stoppt in $it Minuten" } ?: "Sleep-Timer aus")
    }

    fun setSleepAtEnd() {
        controller.setSleepTimer(SleepTimer.EndOfVideo)
        notify("Wiedergabe stoppt am Ende dieses Videos")
    }

    // --- Bedienung ---
    fun togglePlayPause() {
        when {
            player.isPlaying -> player.pause()
            player.playbackState == Player.STATE_ENDED -> {
                player.seekTo(0L)
                player.play()
            }
            else -> player.play()
        }
    }

    fun seekTo(positionMs: Long) = player.seekTo(positionMs.coerceAtLeast(0L))

    fun seekBy(deltaMs: Long) {
        val dur = player.duration.takeIf { it > 0L } ?: Long.MAX_VALUE
        player.seekTo((player.currentPosition + deltaMs).coerceIn(0L, dur))
    }

    fun setFullscreen(on: Boolean) = mutableState.update { it.copy(fullscreen = on) }

    fun toggleLandscapeComments() =
        mutableState.update { it.copy(showLandscapeComments = !it.showLandscapeComments) }

    fun minimize() = mutableState.update { it.copy(expanded = false, fullscreen = false) }

    fun expand() = mutableState.update { if (it.videoId != null) it.copy(expanded = true) else it }

    fun close() {
        saveProgress()
        loadJob?.cancel()
        sideJobs?.cancel()
        prefetchJob?.cancel()
        loadedDetail = null
        controller.stopPlayback()
        controller.setSleepTimer(null)
        mutableState.update { WatchState(showLandscapeComments = it.showLandscapeComments) }
    }

    fun copyTranscript() {
        val detail = mutableState.value.detail ?: return
        if (mutableState.value.transcriptBusy) return
        scope.launch {
            mutableState.update { it.copy(transcriptBusy = true) }
            val result = runCatching {
                app.transcriptFormatter.fetchAndFormatForAI(detail, settings().transcriptIncludeTimestamps)
            }.getOrNull()
            mutableState.update { it.copy(transcriptBusy = false) }
            if (result == null) {
                notify("Für dieses Video gibt es kein Transkript.")
            } else {
                val (markdown, words) = result
                val clipboard = app.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("YouTube-Transkript", markdown))
                notify("Transkript kopiert (${Formatters.formatExactNumber(words.toLong())} Wörter)")
            }
        }
    }

    private companion object {
        const val SAVE_INTERVAL_MS = 5_000L
        const val PREFETCH_WINDOW_MS = 40_000L
    }
}
