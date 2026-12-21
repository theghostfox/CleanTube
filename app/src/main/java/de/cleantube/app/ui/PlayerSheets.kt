package de.cleantube.app.ui

import android.os.SystemClock
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import de.cleantube.app.model.Chapter
import de.cleantube.app.model.CommentItem
import de.cleantube.app.player.SleepTimer
import de.cleantube.app.util.Formatters
import kotlin.math.abs

enum class PlayerSheetTab { QUALITY, SPEED, SUBTITLES, AUDIO, TIMER }

private val speeds = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f, 2.5f)
private val timerMinutes = listOf(10, 15, 30, 45, 60, 90)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlayerSettingsSheet(state: WatchState, watch: WatchController, initialTab: PlayerSheetTab, onClose: () -> Unit) {
    var tab by remember(initialTab) { mutableStateOf(initialTab) }
    val playback by watch.playback.collectAsState()
    val timer by watch.sleepTimer.collectAsState()
    val detail = state.detail

    fun choose(action: () -> Unit) {
        action()
        onClose()
    }

    Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 16.dp)) {
        // Der Sleep-Timer ist der letzte Reiter und läge beim direkten Öffnen sonst außerhalb des Bildes
        LazyRow(
            state = rememberLazyListState(initialFirstVisibleItemIndex = tab.ordinal),
            contentPadding = PaddingValues(horizontal = 18.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(bottom = 10.dp)
        ) {
            items(PlayerSheetTab.entries) { t ->
                PillChip(
                    selected = tab == t,
                    label = when (t) {
                        PlayerSheetTab.QUALITY -> "Qualität"
                        PlayerSheetTab.SPEED -> "Tempo"
                        PlayerSheetTab.SUBTITLES -> "Untertitel"
                        PlayerSheetTab.AUDIO -> "Audiospur"
                        PlayerSheetTab.TIMER -> "Sleep-Timer"
                    },
                    onClick = { tab = t }
                )
            }
        }
        Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
            when (tab) {
                PlayerSheetTab.QUALITY -> {
                    ChoiceRow("Nur Audio", state.audioOnly) { choose { if (!state.audioOnly) watch.toggleAudioOnly() } }
                    val streams = detail?.availableVideoStreams.orEmpty()
                    if (streams.isEmpty()) SheetNote("Die Bildqualität wird hier automatisch angepasst.")
                    streams.forEach { opt ->
                        ChoiceRow(opt.label, !state.audioOnly && state.selectedVideoStream?.id == opt.id) {
                            choose { watch.selectVideoStream(opt) }
                        }
                    }
                }
                PlayerSheetTab.SPEED -> FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp)
                ) {
                    speeds.forEach { sp ->
                        PillChip(abs(playback.speed - sp) < 0.02f, Formatters.formatSpeed(sp), { choose { watch.setSpeed(sp) } })
                    }
                }
                PlayerSheetTab.SUBTITLES -> {
                    ChoiceRow("Aus", state.selectedSubtitle == null) { choose { watch.selectSubtitle(null) } }
                    val subs = detail?.subtitles.orEmpty()
                    if (subs.isEmpty()) SheetNote("Dieses Video hat keine Untertitel.")
                    subs.forEach { sub ->
                        ChoiceRow(sub.displayName, state.selectedSubtitle?.id == sub.id) {
                            choose { watch.selectSubtitle(sub) }
                        }
                    }
                }
                PlayerSheetTab.AUDIO -> {
                    val tracks = detail?.availableAudioStreams.orEmpty()
                    if (tracks.isEmpty()) SheetNote("Es gibt nur die Standard-Tonspur.")
                    tracks.forEach { track ->
                        val rate = if (track.bitrate > 0) " · ${track.bitrate} kbit/s" else ""
                        ChoiceRow(track.label + rate, state.selectedAudioStream?.id == track.id) {
                            choose { watch.selectAudioStream(track) }
                        }
                    }
                }
                PlayerSheetTab.TIMER -> {
                    val running = timer
                    if (running is SleepTimer.After) {
                        val left = ((running.endsAtElapsedMs - SystemClock.elapsedRealtime()) / 60_000L + 1).coerceAtLeast(1)
                        SheetNote("Läuft: Pause in etwa $left Min.")
                    }
                    ChoiceRow("Aus", running == null) { choose { watch.setSleepTimer(null) } }
                    ChoiceRow("Am Ende des Videos", running is SleepTimer.EndOfVideo) { choose { watch.setSleepAtEnd() } }
                    timerMinutes.forEach { min ->
                        ChoiceRow("$min Minuten", (running as? SleepTimer.After)?.minutes == min) {
                            choose { watch.setSleepTimer(min) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SheetNote(text: String) = MetaText(text, Modifier.padding(horizontal = 22.dp, vertical = 10.dp))

@Composable
fun ChoiceRow(label: String, selected: Boolean, detail: String = "", onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(horizontal = 22.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            color = if (selected) Palette.Accent else Palette.Text,
            modifier = Modifier.weight(1f)
        )
        if (detail.isNotEmpty()) MetaText(detail, Modifier.padding(horizontal = 10.dp))
        if (selected) Icon(Icons.Filled.Check, contentDescription = "Ausgewählt", tint = Palette.Accent)
    }
}

@Composable
fun ChaptersSheet(chapters: List<Chapter>, currentIndex: Int, onSelect: (Chapter) -> Unit) {
    val list = rememberLazyListState(initialFirstVisibleItemIndex = (currentIndex - 2).coerceAtLeast(0))
    Column(Modifier.navigationBarsPadding()) {
        SheetTitle("Kapitel")
        LazyColumn(state = list, contentPadding = PaddingValues(bottom = 16.dp)) {
            itemsIndexed(chapters) { index, chapter ->
                ChoiceRow(chapter.title, index == currentIndex, Formatters.formatDurationHMS(chapter.startSec)) {
                    onSelect(chapter)
                }
            }
        }
    }
}

@Composable
fun SheetTitle(text: String) = Text(
    text,
    style = MaterialTheme.typography.titleMedium,
    modifier = Modifier.padding(start = 22.dp, end = 22.dp, bottom = 10.dp)
)

@Composable
fun CommentsList(state: WatchState, watch: WatchController, modifier: Modifier = Modifier) {
    LazyColumn(modifier = modifier.fillMaxWidth(), contentPadding = PaddingValues(bottom = 20.dp)) {
        items(state.comments) { CommentRow(it) }
        when {
            state.commentsError -> item {
                ErrorBox("Die Kommentare lassen sich gerade nicht laden.", watch::loadMoreComments)
            }
            state.commentsLoading && state.comments.isEmpty() -> item { LoadingRow() }
            state.hasMoreComments -> item {
                LoadMore(state.comments.size, state.commentsLoading, null, watch::loadMoreComments)
            }
            state.comments.isEmpty() -> item { SheetNote("Keine Kommentare vorhanden.") }
        }
    }
}

@Composable
private fun CommentRow(comment: CommentItem) {
    Row(Modifier.padding(horizontal = 18.dp, vertical = 9.dp)) {
        Avatar(comment.avatarUrl, comment.author, 32.dp)
        Spacer(Modifier.width(11.dp))
        Column(Modifier.weight(1f)) {
            MetaText(listOf(comment.author, comment.dateText).filter { it.isNotBlank() }.joinToString(" · "), maxLines = 1)
            Text(comment.text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 2.dp))
            if (comment.likeCount > 0) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 5.dp)) {
                    Icon(Icons.Outlined.ThumbUp, "Likes", tint = Palette.Muted, modifier = Modifier.width(14.dp))
                    MetaText(Formatters.formatCompactCount(comment.likeCount.toLong()), Modifier.padding(start = 6.dp))
                }
            }
        }
    }
}
