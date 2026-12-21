package de.cleantube.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.ClosedCaptionOff
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import de.cleantube.app.model.Chapter
import de.cleantube.app.model.SponsorSegment
import de.cleantube.app.util.Chapters
import de.cleantube.app.util.Formatters
import kotlinx.coroutines.delay
import kotlin.math.abs

@Composable
fun PlayerArea(
    state: CleanTubeUiState,
    watchState: WatchState,
    watch: WatchController,
    isLandscape: Boolean,
    modifier: Modifier,
    onMinimize: () -> Unit,
    onEnterPip: () -> Unit,
    onOpenSettings: (PlayerSheetTab) -> Unit
) {
    val playback by watch.playback.collectAsState()
    var controlsVisible by remember { mutableStateOf(true) }
    var seekFeedback by remember { mutableStateOf<String?>(null) }
    var dragFraction by remember(watchState.videoId) { mutableStateOf<Float?>(null) }
    var widthPx by remember { mutableIntStateOf(1) }
    val fullscreen = watchState.fullscreen

    LaunchedEffect(controlsVisible, playback.isPlaying, dragFraction, watchState.audioOnly) {
        if (controlsVisible && playback.isPlaying && dragFraction == null && !watchState.audioOnly) {
            delay(3500)
            controlsVisible = false
        }
    }
    LaunchedEffect(seekFeedback) {
        if (seekFeedback != null) {
            delay(750)
            seekFeedback = null
        }
    }

    Box(
        modifier = modifier
            .background(Color.Black)
            .onSizeChanged { widthPx = it.width.coerceAtLeast(1) }
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { controlsVisible = !controlsVisible },
                    onDoubleTap = { offset ->
                        when {
                            offset.x < widthPx * 0.4f -> {
                                watch.seekBy(-10_000L)
                                seekFeedback = "−10 s"
                            }
                            offset.x > widthPx * 0.6f -> {
                                watch.seekBy(10_000L)
                                seekFeedback = "+10 s"
                            }
                            else -> watch.togglePlayPause()
                        }
                    }
                )
            }
    ) {
        if (watchState.audioOnly || watchState.detail == null) {
            // Ohne Bildspur (oder solange noch geladen wird) steht das Vorschaubild im Player
            AsyncImage(
                model = watchState.detail?.thumbnailUrl ?: watchState.card?.thumbnailUrl,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                alpha = 0.45f,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            VideoSurface(watch.player, Modifier.fillMaxSize(), keepScreenOn = playback.isPlaying)
        }

        seekFeedback?.let {
            Text(
                text = it,
                color = Color.White,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier
                    .align(Alignment.Center)
                    .background(Color(0xB3000000), CircleShape)
                    .padding(horizontal = 18.dp, vertical = 9.dp)
            )
        }

        val busy = watchState.loading || (playback.isBuffering && watchState.error == null)
        if (busy) {
            CircularProgressIndicator(color = Color.White, modifier = Modifier.align(Alignment.Center).size(40.dp))
        }

        AnimatedVisibility(visible = controlsVisible, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.fillMaxSize()) {
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(
                        0.0f to Color(0xAA000000),
                        0.3f to Color(0x33000000),
                        0.65f to Color(0x33000000),
                        1.0f to Color(0xCC000000)
                    )
                )
            ) {
                TopControls(
                    watchState, watch, onMinimize, onEnterPip, onOpenSettings,
                    Modifier.align(Alignment.TopCenter)
                )
                if (!busy && watchState.error == null && watchState.detail != null) {
                    CenterControls(playback.isPlaying, watchState, watch, Modifier.align(Alignment.Center))
                }
                BottomControls(
                    state = state,
                    watchState = watchState,
                    playback = playback,
                    watch = watch,
                    isLandscape = isLandscape,
                    dragFraction = dragFraction,
                    onDrag = { dragFraction = it },
                    onOpenSettings = onOpenSettings,
                    modifier = Modifier.align(Alignment.BottomCenter)
                )
            }
        }

        // Im Querformat gibt es keine Seite darunter, die den Fehler zeigen könnte
        if (watchState.error != null && (fullscreen || isLandscape)) {
            ErrorBox(watchState.error, watch::retry, Modifier.align(Alignment.Center).width(420.dp))
        }
    }
}

@Composable
private fun TopControls(
    watchState: WatchState,
    watch: WatchController,
    onMinimize: () -> Unit,
    onEnterPip: () -> Unit,
    onOpenSettings: (PlayerSheetTab) -> Unit,
    modifier: Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        OverlayButton(
            Icons.Filled.KeyboardArrowDown,
            if (watchState.fullscreen) "Vollbild beenden" else "Verkleinern",
            onMinimize
        )
        Text(
            text = if (watchState.fullscreen) watchState.detail?.title.orEmpty() else "",
            color = Color.White,
            style = MaterialTheme.typography.titleSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(end = 8.dp)
        )
        if (watchState.audioOnly) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(Palette.Accent)
                    .clickable(onClickLabel = "Bild wieder einschalten", onClick = watch::toggleAudioOnly)
                    .padding(horizontal = 11.dp, vertical = 6.dp)
            ) {
                Icon(Icons.Filled.Headphones, null, tint = Palette.OnAccent, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Nur Audio", color = Palette.OnAccent, style = MaterialTheme.typography.labelSmall)
            }
        }
        OverlayButton(
            if (watchState.selectedSubtitle != null) Icons.Filled.ClosedCaption else Icons.Filled.ClosedCaptionOff,
            "Untertitel",
            watch::toggleSubtitles,
            active = watchState.selectedSubtitle != null
        )
        if (!watchState.audioOnly) OverlayButton(Icons.Filled.PictureInPictureAlt, "Bild-in-Bild", onEnterPip)
        OverlayButton(Icons.Filled.Settings, "Video-Einstellungen", { onOpenSettings(PlayerSheetTab.QUALITY) })
    }
}

@Composable
private fun CenterControls(isPlaying: Boolean, watchState: WatchState, watch: WatchController, modifier: Modifier) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(20.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Hält die Abspieltaste mittig, obwohl rechts eine Taste mehr steht
        Spacer(Modifier.size(48.dp))
        OverlayButton(Icons.Filled.Replay10, "10 Sekunden zurück", { watch.seekBy(-10_000L) }, 34.dp)
        IconButton(
            onClick = watch::togglePlayPause,
            modifier = Modifier.size(60.dp).background(Color(0x73000000), CircleShape)
        ) {
            Icon(
                if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                contentDescription = if (isPlaying) "Pause" else "Abspielen",
                tint = Color.White,
                modifier = Modifier.size(38.dp)
            )
        }
        OverlayButton(Icons.Filled.Forward10, "10 Sekunden vor", { watch.seekBy(10_000L) }, 34.dp)
        if (watchState.queue.isNotEmpty() || watchState.detail?.relatedVideos?.isNotEmpty() == true) {
            OverlayButton(Icons.Filled.SkipNext, "Nächstes Video", watch::skipToNext, 32.dp)
        } else {
            Spacer(Modifier.size(48.dp))
        }
    }
}

@Composable
private fun BottomControls(
    state: CleanTubeUiState,
    watchState: WatchState,
    playback: PlaybackState,
    watch: WatchController,
    isLandscape: Boolean,
    dragFraction: Float?,
    onDrag: (Float?) -> Unit,
    onOpenSettings: (PlayerSheetTab) -> Unit,
    modifier: Modifier
) {
    val duration = playback.durationMs
    val shownMs = dragFraction?.let { (it * duration).toLong() } ?: playback.positionMs
    val live = watchState.detail?.stream?.isLive == true
    val chapters = watchState.detail?.chapters.orEmpty()

    Column(modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 5.dp)) {
        // Beim Ziehen zeigen, in welchem Kapitel man landet
        if (dragFraction != null && chapters.isNotEmpty()) {
            Text(
                chapters[Chapters.indexAt(chapters, shownMs)].title,
                color = Color.White,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = when {
                    live -> "● LIVE"
                    duration <= 0L -> ""
                    else -> buildString {
                        append(Formatters.formatDurationHMS(shownMs / 1000), " / ")
                        append(Formatters.formatDurationHMS(duration / 1000))
                        if (state.settings.enableRemainingTime) {
                            val left = (duration - shownMs).coerceAtLeast(0L)
                            append(" · ")
                            if (isLandscape) append(Formatters.formatRemainingWithEndClock(left, playback.speed))
                            else append(Formatters.endClock(left, playback.speed))
                        }
                    }
                },
                color = if (live) Color(0xFFFF6B60) else Color.White,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            val faster = abs(playback.speed - 1f) > 0.01f
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(onClickLabel = "Tempo ändern") { onOpenSettings(PlayerSheetTab.SPEED) }
                    .size(width = 46.dp, height = 38.dp)
            ) {
                Text(
                    Formatters.formatSpeed(playback.speed),
                    color = if (faster) Palette.Accent else Color.White,
                    style = MaterialTheme.typography.labelLarge
                )
            }
            if (isLandscape && !watchState.fullscreen && state.settings.enableSidebarComments) {
                OverlayButton(
                    Icons.Filled.Forum, "Kommentare ein- oder ausblenden", watch::toggleLandscapeComments,
                    size = 20.dp, active = watchState.showLandscapeComments, touch = 38.dp
                )
            }
            if (!watchState.audioOnly) {
                OverlayButton(
                    if (watchState.fullscreen) Icons.Filled.FullscreenExit else Icons.Filled.Fullscreen,
                    if (watchState.fullscreen) "Vollbild beenden" else "Vollbild",
                    { watch.setFullscreen(!watchState.fullscreen) },
                    touch = 38.dp
                )
            }
        }
        if (duration > 0L && !live) {
            SeekBar(
                progress = dragFraction ?: (playback.positionMs.toFloat() / duration).coerceIn(0f, 1f),
                durationSec = duration / 1000.0,
                segments = if (state.settings.enableSponsorBlock) watchState.sponsorSegments else emptyList(),
                chapters = chapters,
                onScrub = onDrag,
                onScrubFinished = { fraction ->
                    onDrag(null)
                    watch.seekTo((fraction * duration).toLong())
                }
            )
        }
    }
}

@Composable
private fun OverlayButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    size: Dp = 24.dp,
    active: Boolean = false,
    touch: Dp = 48.dp
) {
    IconButton(onClick = onClick, modifier = Modifier.size(touch)) {
        Icon(
            icon,
            contentDescription = label,
            tint = if (active) Palette.Accent else Color.White,
            modifier = Modifier.size(size)
        )
    }
}

/** Schlanke Leiste mit Kapitel-Trennern und SponsorBlock-Abschnitten. */
@Composable
private fun SeekBar(
    progress: Float,
    durationSec: Double,
    segments: List<SponsorSegment>,
    chapters: List<Chapter>,
    onScrub: (Float) -> Unit,
    onScrubFinished: (Float) -> Unit
) {
    var widthPx by remember { mutableFloatStateOf(1f) }
    var current by remember { mutableFloatStateOf(progress) }
    val scrub by rememberUpdatedState(onScrub)
    val finish by rememberUpdatedState(onScrubFinished)

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxWidth()
            .height(28.dp)
            .semantics {
                contentDescription = "Wiedergabeposition"
                stateDescription = Formatters.formatDurationHMS((progress * durationSec).toLong())
                progressBarRangeInfo = ProgressBarRangeInfo(progress, 0f..1f)
                setProgress { target ->
                    finish(target.coerceIn(0f, 1f))
                    true
                }
            }
            .onSizeChanged { widthPx = it.width.coerceAtLeast(1).toFloat() }
            .pointerInput(Unit) {
                detectTapGestures { finish((it.x / widthPx).coerceIn(0f, 1f)) }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = {
                        current = (it.x / widthPx).coerceIn(0f, 1f)
                        scrub(current)
                    },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        current = (change.position.x / widthPx).coerceIn(0f, 1f)
                        scrub(current)
                    },
                    onDragEnd = { finish(current) },
                    onDragCancel = { finish(current) }
                )
            }
    ) {
        Canvas(Modifier.fillMaxWidth().height(16.dp)) {
            val track = 4.dp.toPx()
            val y = (size.height - track) / 2f
            val corner = CornerRadius(track / 2f)
            val played = size.width * progress.coerceIn(0f, 1f)
            drawRoundRect(Color(0x55FFFFFF), Offset(0f, y), Size(size.width, track), corner)
            drawRoundRect(Palette.Accent, Offset(0f, y), Size(played, track), corner)
            if (durationSec > 0.0) {
                segments.forEach { seg ->
                    val from = (seg.startSec / durationSec).coerceIn(0.0, 1.0).toFloat()
                    val to = (seg.endSec / durationSec).coerceIn(from.toDouble(), 1.0).toFloat()
                    drawRect(
                        color = Color(Formatters.sbCategoryColorHex(seg.category)),
                        topLeft = Offset(size.width * from, y),
                        size = Size((size.width * (to - from)).coerceAtLeast(3.dp.toPx()), track)
                    )
                }
                chapters.drop(1).forEach { ch ->
                    val x = size.width * (ch.startSec / durationSec).coerceIn(0.0, 1.0).toFloat()
                    drawRect(Color.Black, Offset(x - 1.dp.toPx(), y), Size(2.dp.toPx(), track))
                }
            }
            val r = 6.5.dp.toPx()
            drawCircle(Color.White, r, Offset(played.coerceIn(r, (size.width - r).coerceAtLeast(r)), size.height / 2f))
        }
    }
}
