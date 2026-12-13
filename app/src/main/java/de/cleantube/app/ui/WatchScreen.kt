package de.cleantube.app.ui

import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.ThumbDown
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.ui.PlayerView
import de.cleantube.app.util.Formatters

@Composable
fun WatchScreen(
    state: CleanTubeUiState,
    viewModel: CleanTubeViewModel,
    onBack: () -> Unit,
    onEnterPip: () -> Unit
) {
    BackHandler(onBack = onBack)

    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val showSidebarComments = isLandscape && state.settings.enableSidebarComments

    if (showSidebarComments) {
        Row(modifier = Modifier.fillMaxSize()) {
            Column(modifier = Modifier.weight(1.6f)) {
                PlayerSection(state, viewModel, onBack, onEnterPip)
                VideoMetaSection(state, viewModel, includeComments = false)
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(8.dp)
            ) {
                Text(
                    text = "Kommentare (${state.comments.size})",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
                CommentsList(state = state)
            }
        }
    } else {
        Column(modifier = Modifier.fillMaxSize()) {
            PlayerSection(state, viewModel, onBack, onEnterPip)
            VideoMetaSection(state, viewModel, includeComments = true)
        }
    }
}

@Composable
private fun PlayerSection(
    state: CleanTubeUiState,
    viewModel: CleanTubeViewModel,
    onBack: () -> Unit,
    onEnterPip: () -> Unit
) {
    val speeds = listOf(0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f)
    var sliderDragPos by remember(state.activeVideoId) { mutableStateOf<Float?>(null) }

    Column(modifier = Modifier.fillMaxWidth().background(Color.Black)) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
        ) {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        player = viewModel.player
                        useController = true
                    }
                },
                update = { pv -> pv.player = viewModel.player },
                modifier = Modifier.matchParentSize()
            )
            IconButton(
                onClick = onBack,
                modifier = Modifier.align(Alignment.TopStart)
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Zurück", tint = Color.White)
            }
            IconButton(
                onClick = onEnterPip,
                modifier = Modifier.align(Alignment.TopEnd)
            ) {
                Icon(Icons.Default.PictureInPictureAlt, contentDescription = "PiP", tint = Color.White)
            }
            if (state.videoLoading) {
                CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
            }
        }

        if (state.durationMs > 0L) {
            val shownPos = sliderDragPos?.toLong() ?: state.positionMs
            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    if (state.settings.enableSponsorBlock && state.sponsorSegments.isNotEmpty()) {
                        Canvas(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                        ) {
                            val totalSec = (state.durationMs / 1000.0).coerceAtLeast(1.0)
                            for (seg in state.sponsorSegments) {
                                val startFrac = (seg.startSec / totalSec).coerceIn(0.0, 1.0).toFloat()
                                val endFrac = (seg.endSec / totalSec).coerceIn(startFrac.toDouble(), 1.0).toFloat()
                                drawRect(
                                    color = Color(Formatters.sbCategoryColorHex(seg.category)),
                                    topLeft = Offset(size.width * startFrac, 0f),
                                    size = Size(size.width * (endFrac - startFrac).coerceAtLeast(0.005f), size.height)
                                )
                            }
                        }
                    }
                    Slider(
                        value = shownPos.toFloat().coerceIn(0f, state.durationMs.toFloat().coerceAtLeast(1f)),
                        onValueChange = { sliderDragPos = it },
                        onValueChangeFinished = {
                            sliderDragPos?.let { viewModel.player.seekTo(it.toLong()) }
                            sliderDragPos = null
                        },
                        valueRange = 0f..state.durationMs.toFloat().coerceAtLeast(1f)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val elapsed = Formatters.formatDurationHMS(shownPos / 1000L)
                    val total = Formatters.formatDurationHMS(state.durationMs / 1000L)
                    val extra = if (state.settings.enableRemainingTime) {
                        " • " + Formatters.formatRemainingWithEndClock(
                            remainingMs = (state.durationMs - shownPos).coerceAtLeast(0L),
                            playbackSpeed = state.playbackSpeed
                        )
                    } else ""

                    Text(
                        text = "$elapsed / $total$extra",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.LightGray,
                        modifier = Modifier.weight(1f)
                    )

                    OutlinedButton(onClick = {
                        val idx = speeds.indexOfFirst { kotlin.math.abs(it - state.playbackSpeed) < 0.05f }
                        val next = speeds[(idx + 1) % speeds.size]
                        viewModel.setPlaybackSpeed(next)
                    }) {
                        Text("${state.playbackSpeed}x")
                    }
                }
            }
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

    val isSavedChannel = state.savedChannels.any { it.equals(detail.channelKey, ignoreCase = true) }
    val dateStr = if (state.settings.enableExactUploadDate) {
        Formatters.formatIsoShort(detail.exactDateIso) ?: detail.relativeUploadDate
    } else {
        detail.relativeUploadDate
    }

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
                    "${detail.stream.qualityLabel} · ${detail.stream.audioTrackLabel}"
                ).filter { it.isNotBlank() }.joinToString(" • "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = detail.channelName,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                if (state.settings.enableChannelInfusion && state.settings.enableWatchPageChannelBtn) {
                    OutlinedButton(onClick = { viewModel.toggleWatchChannelInfusion(detail.channelKey) }) {
                        Text(if (isSavedChannel) "✓ Startseite" else "+ Startseite")
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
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
                    Button(
                        enabled = !state.transcriptBusy,
                        onClick = { viewModel.copyTranscriptToClipboard() }
                    ) {
                        Icon(Icons.Default.ContentCopy, contentDescription = null)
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
