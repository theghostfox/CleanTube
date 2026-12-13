package de.cleantube.app.ui

import android.content.res.Configuration
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.ClosedCaptionOff
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.ThumbDown
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.ui.PlayerView
import de.cleantube.app.util.Formatters
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WatchScreen(
    state: CleanTubeUiState,
    viewModel: CleanTubeViewModel,
    onMinimize: () -> Unit,
    onEnterPip: () -> Unit
) {
    BackHandler {
        if (state.isFullscreen) {
            viewModel.setFullscreen(false)
        } else {
            onMinimize()
        }
    }

    var showSettingsSheet by remember { mutableStateOf(false) }
    var settingsSheetInitialTab by remember { mutableStateOf("quality") }

    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val showSidebarComments = !state.isFullscreen &&
        isLandscape &&
        state.settings.enableSidebarComments &&
        state.showLandscapeComments

    if (state.isFullscreen) {
        SeamlessVideoPlayer(
            state = state,
            viewModel = viewModel,
            isLandscape = true,
            isFullscreen = true,
            modifier = Modifier.fillMaxSize(),
            onMinimize = { viewModel.setFullscreen(false) },
            onEnterPip = onEnterPip,
            onOpenSettings = { tab ->
                settingsSheetInitialTab = tab
                showSettingsSheet = true
            }
        )
    } else if (showSidebarComments) {
        Row(modifier = Modifier.fillMaxSize()) {
            SeamlessVideoPlayer(
                state = state,
                viewModel = viewModel,
                isLandscape = true,
                isFullscreen = false,
                modifier = Modifier.weight(1.65f).fillMaxHeight(),
                onMinimize = onMinimize,
                onEnterPip = onEnterPip,
                onOpenSettings = { tab ->
                    settingsSheetInitialTab = tab
                    showSettingsSheet = true
                }
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Kommentare (${state.comments.size})",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    IconButton(onClick = { viewModel.toggleLandscapeComments() }) {
                        Icon(Icons.Default.Close, contentDescription = "Kommentare ausblenden")
                    }
                }
                HorizontalDivider(Modifier.padding(bottom = 6.dp))
                CommentsList(state = state)
            }
        }
    } else {
        Column(modifier = Modifier.fillMaxSize()) {
            SeamlessVideoPlayer(
                state = state,
                viewModel = viewModel,
                isLandscape = isLandscape,
                isFullscreen = false,
                modifier = if (isLandscape) {
                    Modifier.fillMaxWidth().weight(1f)
                } else {
                    Modifier.fillMaxWidth().aspectRatio(16f / 9f)
                },
                onMinimize = onMinimize,
                onEnterPip = onEnterPip,
                onOpenSettings = { tab ->
                    settingsSheetInitialTab = tab
                    showSettingsSheet = true
                }
            )
            if (!isLandscape) {
                VideoMetaSection(state, viewModel, includeComments = true)
            }
        }
    }

    if (showSettingsSheet) {
        ModalBottomSheet(
            onDismissRequest = { showSettingsSheet = false },
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            PlayerSettingsSheetContent(
                state = state,
                viewModel = viewModel,
                initialTab = settingsSheetInitialTab,
                onClose = { showSettingsSheet = false }
            )
        }
    }
}

@Composable
private fun SeamlessVideoPlayer(
    state: CleanTubeUiState,
    viewModel: CleanTubeViewModel,
    isLandscape: Boolean,
    isFullscreen: Boolean,
    modifier: Modifier,
    onMinimize: () -> Unit,
    onEnterPip: () -> Unit,
    onOpenSettings: (String) -> Unit
) {
    var controlsVisible by remember { mutableStateOf(true) }
    var seekFeedback by remember { mutableStateOf<String?>(null) }
    var dragFraction by remember(state.activeVideoId) { mutableStateOf<Float?>(null) }
    var playerWidthPx by remember { mutableStateOf(1) }

    LaunchedEffect(controlsVisible, state.isPlaying, dragFraction) {
        if (controlsVisible && state.isPlaying && dragFraction == null) {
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
            .onSizeChanged { playerWidthPx = it.width.coerceAtLeast(1) }
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { controlsVisible = !controlsVisible },
                    onDoubleTap = { offset ->
                        val isLeft = offset.x < playerWidthPx * 0.4f
                        val isRight = offset.x > playerWidthPx * 0.6f
                        when {
                            isLeft -> {
                                viewModel.seekByMs(-10_000L)
                                seekFeedback = "-10s"
                            }
                            isRight -> {
                                viewModel.seekByMs(10_000L)
                                seekFeedback = "+10s"
                            }
                            else -> viewModel.togglePlayPause()
                        }
                    }
                )
            }
    ) {
        // Reines Video + natives ExoPlayer-SubtitleView (ohne klobige Doppel-Steuerung)
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    player = viewModel.player
                    useController = false
                    keepScreenOn = true
                }
            },
            update = { pv -> pv.player = viewModel.player },
            modifier = Modifier.fillMaxSize()
        )

        // Kurz-Feedback für Double-Tap-Seek
        if (seekFeedback != null) {
            Surface(
                color = Color(0xAA000000),
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier.align(Alignment.Center)
            ) {
                Text(
                    text = seekFeedback.orEmpty(),
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                )
            }
        }

        if (state.videoLoading || state.isBuffering) {
            CircularProgressIndicator(
                color = Color.White,
                modifier = Modifier.align(Alignment.Center).size(40.dp)
            )
        }

        // Seamless Player-Overlay (oben, Mitte, unten)
        AnimatedVisibility(
            visible = controlsVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0.0f to Color(0xAA000000),
                            0.28f to Color(0x33000000),
                            0.72f to Color(0x33000000),
                            1.0f to Color(0xCC000000)
                        )
                    )
            ) {
                // Obere Leiste: Minimieren, Titel (Vollbild), CC, PiP, Einstellungen
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onMinimize) {
                        Icon(
                            imageVector = Icons.Default.KeyboardArrowDown,
                            contentDescription = if (isFullscreen) "Vollbild beenden" else "Minimieren",
                            tint = Color.White
                        )
                    }
                    if (isFullscreen) {
                        Text(
                            text = state.videoDetail?.title.orEmpty(),
                            color = Color.White,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f).padding(end = 8.dp)
                        )
                    } else {
                        Spacer(Modifier.weight(1f))
                    }

                    // Untertitel-Schnelltaste (CC)
                    IconButton(onClick = { viewModel.toggleSubtitlesQuick() }) {
                        Icon(
                            imageVector = if (state.selectedSubtitle != null) {
                                Icons.Default.ClosedCaption
                            } else {
                                Icons.Default.ClosedCaptionOff
                            },
                            contentDescription = "Untertitel",
                            tint = if (state.selectedSubtitle != null) Color(0xFF3EA6FF) else Color.White
                        )
                    }

                    // Bild-in-Bild (PiP)
                    IconButton(onClick = onEnterPip) {
                        Icon(
                            imageVector = Icons.Default.PictureInPictureAlt,
                            contentDescription = "Bild-in-Bild",
                            tint = Color.White
                        )
                    }

                    // Video-Einstellungen (Qualität, Audio, Untertitel, Geschwindigkeit)
                    IconButton(onClick = { onOpenSettings("quality") }) {
                        Icon(
                            imageVector = Icons.Default.Settings,
                            contentDescription = "Video-Einstellungen",
                            tint = Color.White
                        )
                    }
                }

                // Zentrale Play / Pause / ±10s Steuerung
                if (!state.videoLoading && !state.isBuffering) {
                    Row(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalArrangement = Arrangement.spacedBy(28.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = { viewModel.seekByMs(-10_000L) }) {
                            Icon(
                                imageVector = Icons.Default.Replay10,
                                contentDescription = "10s zurück",
                                tint = Color.White,
                                modifier = Modifier.size(34.dp)
                            )
                        }
                        IconButton(
                            onClick = { viewModel.togglePlayPause() },
                            modifier = Modifier
                                .size(58.dp)
                                .background(Color(0x66000000), CircleShape)
                        ) {
                            Icon(
                                imageVector = if (state.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = if (state.isPlaying) "Pause" else "Abspielen",
                                tint = Color.White,
                                modifier = Modifier.size(38.dp)
                            )
                        }
                        IconButton(onClick = { viewModel.seekByMs(10_000L) }) {
                            Icon(
                                imageVector = Icons.Default.Forward10,
                                contentDescription = "10s vor",
                                tint = Color.White,
                                modifier = Modifier.size(34.dp)
                            )
                        }
                    }
                }

                // Untere Leiste: Zeiten + reale Restzeit/Enduhrzeit + Speed-Pill + Kommentare-Toggle + Vollbild + Seekbar mit SponsorBlock
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    val durMs = state.durationMs.coerceAtLeast(0L)
                    val shownPosMs = if (dragFraction != null && durMs > 0L) {
                        (dragFraction!! * durMs).toLong()
                    } else {
                        state.positionMs
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier.weight(1f).padding(end = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (durMs > 0L) {
                                val elapsed = Formatters.formatDurationHMS(shownPosMs / 1000L)
                                val total = Formatters.formatDurationHMS(durMs / 1000L)
                                Text(
                                    text = "$elapsed / $total",
                                    color = Color.White,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1
                                )
                                if (state.settings.enableRemainingTime) {
                                    val remText = Formatters.formatRemainingWithEndClock(
                                        remainingMs = (durMs - shownPosMs).coerceAtLeast(0L),
                                        playbackSpeed = state.playbackSpeed
                                    )
                                    Text(
                                        text = "  ·  $remText",
                                        color = Color(0xCCFFFFFF),
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            } else {
                                Text(
                                    text = if (state.videoDetail?.stream?.isLive == true) "● LIVE" else "",
                                    color = Color(0xFFFF4E45),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }

                        // Nahtlose, kompakte Geschwindigkeits-Pill (tippen öffnet Speed-Auswahl)
                        val speedLabel = if (kotlin.math.abs(state.playbackSpeed - 1f) < 0.01f) {
                            "1x"
                        } else {
                            "${String.format(java.util.Locale.GERMANY, "%.2f", state.playbackSpeed).trimEnd('0').trimEnd(',')}x"
                        }
                        Surface(
                            color = if (kotlin.math.abs(state.playbackSpeed - 1f) > 0.01f) {
                                Color(0x443EA6FF)
                            } else {
                                Color(0x44FFFFFF)
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .clickable { onOpenSettings("speed") }
                                .padding(end = 4.dp)
                        ) {
                            Text(
                                text = speedLabel,
                                color = Color.White,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }

                        // Im Querformat (außerhalb Vollbild): Kommentare-Seitenleiste ein-/ausblenden
                        if (isLandscape && !isFullscreen && state.settings.enableSidebarComments) {
                            IconButton(
                                onClick = { viewModel.toggleLandscapeComments() },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Forum,
                                    contentDescription = "Kommentare umschalten",
                                    tint = if (state.showLandscapeComments) Color(0xFF3EA6FF) else Color.White,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }

                        // Vollbild-Toggle
                        IconButton(
                            onClick = { viewModel.toggleFullscreen() },
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                imageVector = if (isFullscreen) Icons.Default.FullscreenExit else Icons.Default.Fullscreen,
                                contentDescription = if (isFullscreen) "Vollbild beenden" else "Vollbild",
                                tint = Color.White,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    }

                    // Integrierte schlanke Seekbar mit SponsorBlock-Segmenten direkt in der Leiste
                    if (durMs > 0L) {
                        Spacer(Modifier.height(2.dp))
                        IntegratedSponsorSeekBar(
                            progress = dragFraction ?: (state.positionMs.toFloat() / durMs.toFloat()).coerceIn(0f, 1f),
                            durationSec = durMs / 1000.0,
                            segments = if (state.settings.enableSponsorBlock) state.sponsorSegments else emptyList(),
                            onScrub = { frac -> dragFraction = frac },
                            onScrubFinished = { frac ->
                                dragFraction = null
                                viewModel.player.seekTo((frac * durMs).toLong())
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun IntegratedSponsorSeekBar(
    progress: Float,
    durationSec: Double,
    segments: List<de.cleantube.app.model.SponsorSegment>,
    onScrub: (Float) -> Unit,
    onScrubFinished: (Float) -> Unit
) {
    var widthPx by remember { mutableStateOf(1f) }
    var currentFrac by remember { mutableStateOf(progress) }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(26.dp)
            .onSizeChanged { widthPx = it.width.coerceAtLeast(1).toFloat() }
            .pointerInput(durationSec) {
                detectTapGestures { offset ->
                    val frac = (offset.x / widthPx).coerceIn(0f, 1f)
                    onScrubFinished(frac)
                }
            }
            .pointerInput(durationSec) {
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        currentFrac = (offset.x / widthPx).coerceIn(0f, 1f)
                        onScrub(currentFrac)
                    },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        currentFrac = (change.position.x / widthPx).coerceIn(0f, 1f)
                        onScrub(currentFrac)
                    },
                    onDragEnd = { onScrubFinished(currentFrac) },
                    onDragCancel = { onScrubFinished(currentFrac) }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxWidth().height(16.dp)) {
            val trackH = 4.dp.toPx()
            val y = (size.height - trackH) / 2f
            val corner = CornerRadius(trackH / 2f, trackH / 2f)

            // Hintergrund-Track
            drawRoundRect(
                color = Color(0x55FFFFFF),
                topLeft = Offset(0f, y),
                size = Size(size.width, trackH),
                cornerRadius = corner
            )

            // Fortschritt
            val progW = (size.width * progress.coerceIn(0f, 1f))
            drawRoundRect(
                color = Color(0xFFFF3333),
                topLeft = Offset(0f, y),
                size = Size(progW, trackH),
                cornerRadius = corner
            )

            // SponsorBlock-Segmente direkt im Track
            if (durationSec > 0.0) {
                for (seg in segments) {
                    val startFrac = (seg.startSec / durationSec).coerceIn(0.0, 1.0).toFloat()
                    val endFrac = (seg.endSec / durationSec).coerceIn(startFrac.toDouble(), 1.0).toFloat()
                    val segW = (size.width * (endFrac - startFrac)).coerceAtLeast(3.dp.toPx())
                    drawRect(
                        color = Color(Formatters.sbCategoryColorHex(seg.category)),
                        topLeft = Offset(size.width * startFrac, y),
                        size = Size(segW, trackH)
                    )
                }
            }

            // Thumb-Punkt
            drawCircle(
                color = Color.White,
                radius = 6.dp.toPx(),
                center = Offset(progW.coerceIn(6.dp.toPx(), size.width - 6.dp.toPx()), size.height / 2f)
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlayerSettingsSheetContent(
    state: CleanTubeUiState,
    viewModel: CleanTubeViewModel,
    initialTab: String,
    onClose: () -> Unit
) {
    var activeTab by remember(initialTab) { mutableStateOf(initialTab) }
    val detail = state.videoDetail
    val speeds = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f, 2.5f)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .verticalScroll(rememberScrollState())
    ) {
        Text(
            text = "Video-Einstellungen",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(bottom = 10.dp)
        )

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(bottom = 12.dp)
        ) {
            FilterChip(
                selected = activeTab == "quality",
                onClick = { activeTab = "quality" },
                label = { Text("Qualität (${state.selectedVideoStream?.label ?: "Auto"})") }
            )
            FilterChip(
                selected = activeTab == "subtitles",
                onClick = { activeTab = "subtitles" },
                label = { Text("Untertitel (${state.selectedSubtitle?.languageTag?.uppercase() ?: "Aus"})") }
            )
            FilterChip(
                selected = activeTab == "audio",
                onClick = { activeTab = "audio" },
                label = { Text("Audio") }
            )
            FilterChip(
                selected = activeTab == "speed",
                onClick = { activeTab = "speed" },
                label = { Text("Tempo (${state.playbackSpeed}x)") }
            )
        }

        HorizontalDivider(Modifier.padding(bottom = 10.dp))

        when (activeTab) {
            "quality" -> {
                val streams = detail?.availableVideoStreams.orEmpty()
                if (streams.isEmpty()) {
                    Text("Keine manuellen Qualitätsstufen verfügbar (z. B. Livestream).", style = MaterialTheme.typography.bodySmall)
                } else {
                    streams.forEach { opt ->
                        val selected = state.selectedVideoStream?.id == opt.id
                        SettingChoiceRow(
                            label = opt.label,
                            selected = selected,
                            onClick = {
                                viewModel.selectVideoStream(opt)
                                onClose()
                            }
                        )
                    }
                }
            }

            "subtitles" -> {
                SettingChoiceRow(
                    label = "Aus",
                    selected = state.selectedSubtitle == null,
                    onClick = {
                        viewModel.selectSubtitle(null)
                        onClose()
                    }
                )
                val subs = detail?.subtitles.orEmpty()
                if (subs.isEmpty()) {
                    Text(
                        text = "Dieses Video bietet keine Untertitel.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                } else {
                    subs.forEach { sub ->
                        val selected = state.selectedSubtitle?.id == sub.id
                        SettingChoiceRow(
                            label = sub.displayName,
                            selected = selected,
                            onClick = {
                                viewModel.selectSubtitle(sub)
                                onClose()
                            }
                        )
                    }
                }
            }

            "audio" -> {
                val audios = detail?.availableAudioStreams.orEmpty()
                if (audios.isEmpty()) {
                    Text("Nur Standard-Audiospur verfügbar.", style = MaterialTheme.typography.bodySmall)
                } else {
                    audios.forEach { aud ->
                        val selected = state.selectedAudioStream?.id == aud.id
                        SettingChoiceRow(
                            label = "${aud.label}${if (aud.bitrate > 0) " · ${aud.bitrate} kbps" else ""}",
                            selected = selected,
                            onClick = {
                                viewModel.selectAudioStream(aud)
                                onClose()
                            }
                        )
                    }
                }
            }

            "speed" -> {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    speeds.forEach { sp ->
                        val label = "${String.format(java.util.Locale.GERMANY, "%.2f", sp).trimEnd('0').trimEnd(',')}x"
                        FilterChip(
                            selected = kotlin.math.abs(state.playbackSpeed - sp) < 0.02f,
                            onClick = {
                                viewModel.setPlaybackSpeed(sp)
                                onClose()
                            },
                            label = { Text(label) }
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun SettingChoiceRow(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp, horizontal = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
        )
        if (selected) {
            Icon(Icons.Default.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
private fun VideoMetaSection(
    state: CleanTubeUiState,
    viewModel: CleanTubeViewModel,
    includeComments: Boolean
) {
    val detail = state.videoDetail
    if (state.videoError != null) {
        Text(
            text = "Fehler: ${state.videoError}",
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.padding(16.dp)
        )
        return
    }
    if (detail == null) return

    val isSavedInfusion = state.savedChannels.any { it.equals(detail.channelKey, ignoreCase = true) }
    val isLocalSub = state.localSubscriptions.any { it.equals(detail.channelKey, ignoreCase = true) }
    val dateStr = if (state.settings.enableExactUploadDate) {
        Formatters.formatIsoShort(detail.exactDateIso) ?: detail.relativeUploadDate
    } else {
        detail.relativeUploadDate
    }
    val activeQuality = state.selectedVideoStream?.label ?: detail.stream.qualityLabel
    val activeAudio = state.selectedAudioStream?.label ?: detail.stream.audioTrackLabel

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Text(
                text = detail.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = listOf(
                    "${Formatters.formatCompactCount(detail.viewCount)} Aufrufe",
                    dateStr,
                    "$activeQuality · $activeAudio"
                ).filter { it.isNotBlank() }.joinToString(" • "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // Kanal + Lokales Abo (NewPipe-Style) + Wunsch-Kanal "+ Startseite"
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = detail.channelName,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Button(onClick = { viewModel.toggleLocalSubscription(detail.channelKey) }) {
                    Text(if (isLocalSub) "✓ Abo" else "Abonnieren")
                }
                if (state.settings.enableChannelInfusion && state.settings.enableWatchPageChannelBtn) {
                    OutlinedButton(onClick = { viewModel.toggleWatchChannelInfusion(detail.channelKey) }) {
                        Text(if (isSavedInfusion) "✓ Pin" else "+ Pin")
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.ThumbUp, contentDescription = "Likes")
                    Spacer(Modifier.width(4.dp))
                    Text(Formatters.formatCompactCount(detail.likeCount), style = MaterialTheme.typography.labelLarge)
                }
                if (state.settings.enableRYD) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.ThumbDown, contentDescription = "Dislikes")
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = state.rydDislikes?.let { Formatters.formatCompactCount(it) } ?: "…",
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                if (state.settings.enableTranscriptCopy) {
                    OutlinedButton(
                        enabled = !state.transcriptBusy,
                        onClick = { viewModel.copyTranscriptToClipboard() }
                    ) {
                        Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (state.transcriptBusy) "Lädt…" else "Transkript")
                    }
                }
            }
        }

        if (detail.description.isNotBlank()) {
            item {
                HorizontalDivider()
                Spacer(Modifier.height(6.dp))
                Text(
                    text = detail.description.take(800),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        if (includeComments) {
            item {
                HorizontalDivider()
                Spacer(Modifier.height(6.dp))
                Text(
                    text = if (state.commentsLoading) "Lade Kommentare…" else "Kommentare (${state.comments.size})",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
            }
            items(state.comments.take(30)) { c ->
                Column(modifier = Modifier.padding(vertical = 4.dp)) {
                    Text(
                        text = "${c.author} • ${c.dateText}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(text = c.text, style = MaterialTheme.typography.bodySmall)
                }
            }
        }

        if (detail.relatedVideos.isNotEmpty()) {
            item {
                HorizontalDivider()
                Spacer(Modifier.height(6.dp))
                Text("Ähnliche Videos", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            }
            items(detail.relatedVideos, key = { "rel_${it.videoId}" }) { rel ->
                VideoCard(
                    video = rel,
                    exactDateEnabled = state.settings.enableExactUploadDate,
                    showQuickBlockButton = state.settings.enableBlacklist && state.settings.enableBlacklistQuickBtn,
                    onClick = { viewModel.openVideo(rel.videoId) },
                    onQuickBlockChannel = {
                        viewModel.addBlacklistChannel(rel.channelKey.ifBlank { rel.channelName })
                    }
                )
            }
        }
    }
}

@Composable
private fun CommentsList(state: CleanTubeUiState) {
    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(state.comments) { c ->
            Column {
                Text(
                    text = "${c.author} • ${c.dateText}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(text = c.text, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
