package de.cleantube.app.ui

import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.PlaylistAdd
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.ThumbDown
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import de.cleantube.app.data.isInWatchLater
import de.cleantube.app.model.LibraryData
import de.cleantube.app.model.VideoDetail
import de.cleantube.app.util.Chapters
import de.cleantube.app.util.Formatters
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

private sealed interface WatchSheet {
    data class Settings(val tab: PlayerSheetTab) : WatchSheet
    data object Comments : WatchSheet
    data object ChapterList : WatchSheet
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WatchScreen(
    state: CleanTubeUiState,
    watchState: WatchState,
    library: LibraryData,
    viewModel: CleanTubeViewModel,
    onEnterPip: () -> Unit
) {
    val watch = viewModel.watch
    val leave = { if (watchState.fullscreen) watch.setFullscreen(false) else watch.minimize() }
    BackHandler(onBack = leave)

    var sheet by remember { mutableStateOf<WatchSheet?>(null) }
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val sidebar = landscape && !watchState.fullscreen && state.settings.enableSidebarComments &&
        watchState.showLandscapeComments

    @Composable
    fun player(modifier: Modifier) = PlayerArea(
        state = state,
        watchState = watchState,
        watch = watch,
        isLandscape = landscape || watchState.fullscreen,
        modifier = modifier,
        onMinimize = leave,
        onEnterPip = onEnterPip,
        onOpenSettings = { sheet = WatchSheet.Settings(it) }
    )

    when {
        watchState.fullscreen || (landscape && !sidebar) -> player(Modifier.fillMaxSize())
        sidebar -> Row(Modifier.fillMaxSize()) {
            player(Modifier.weight(1.65f).fillMaxHeight())
            Column(Modifier.weight(1f).fillMaxHeight().background(Palette.Card)) {
                SectionHeader("Kommentare") {
                    IconButton(onClick = watch::toggleLandscapeComments) {
                        Icon(Icons.Outlined.Close, contentDescription = "Kommentare ausblenden")
                    }
                }
                CommentsList(watchState, watch)
            }
        }
        else -> Column(Modifier.fillMaxSize()) {
            player(Modifier.fillMaxWidth().aspectRatio(16f / 9f))
            VideoPage(state, watchState, library, viewModel) { sheet = it }
        }
    }

    sheet?.let { open ->
        ModalBottomSheet(
            onDismissRequest = { sheet = null },
            containerColor = Palette.Card,
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = open !is WatchSheet.Comments)
        ) {
            when (open) {
                is WatchSheet.Settings -> PlayerSettingsSheet(watchState, watch, open.tab) { sheet = null }
                WatchSheet.Comments -> Column(Modifier.navigationBarsPadding()) {
                    SheetTitle(commentsTitle(watchState))
                    CommentsList(watchState, watch)
                }
                WatchSheet.ChapterList -> {
                    val chapters = watchState.detail?.chapters.orEmpty()
                    ChaptersSheet(chapters, Chapters.indexAt(chapters, watch.playback.value.positionMs)) {
                        watch.seekTo(it.startSec * 1000L)
                        sheet = null
                    }
                }
            }
        }
    }
}

private fun commentsTitle(state: WatchState) =
    if (state.commentCount > 0) "Kommentare · ${Formatters.formatExactNumber(state.commentCount.toLong())}" else "Kommentare"

@Composable
private fun VideoPage(
    state: CleanTubeUiState,
    watchState: WatchState,
    library: LibraryData,
    viewModel: CleanTubeViewModel,
    openSheet: (WatchSheet) -> Unit
) {
    val watch = viewModel.watch
    val detail = watchState.detail
    val list = rememberLazyListState()
    // Beim Wechsel zum nächsten Video wieder oben anfangen
    LaunchedEffect(watchState.videoId) { list.scrollToItem(0) }

    LazyColumn(state = list, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 20.dp)) {
        if (watchState.error != null) {
            item(key = "error") { ErrorBox(watchState.error, watch::retry) }
        }
        if (detail == null) {
            // Titel ist aus der Liste schon bekannt – kein leerer Bildschirm beim Laden
            watchState.card?.let { card ->
                item(key = "preview") {
                    Column(Modifier.padding(horizontal = ScreenPadding, vertical = 14.dp)) {
                        Text(card.title, style = MaterialTheme.typography.titleLarge)
                        MetaText(videoMeta(card, state.settings.enableExactUploadDate), Modifier.padding(top = 5.dp))
                    }
                }
            }
        } else {
            item(key = "title") { TitleBlock(detail, state, watchState) }
            item(key = "channel") { ChannelBlock(detail, state, viewModel) }
            item(key = "actions") { ActionPills(detail, state, watchState, library, viewModel, openSheet) }
            if (detail.chapters.isNotEmpty()) {
                item(key = "chapters") { ChapterCard(detail, watch) { openSheet(WatchSheet.ChapterList) } }
            }
            item(key = "comments") { CommentsCard(watchState) { openSheet(WatchSheet.Comments) } }
            if (detail.description.isNotBlank()) {
                item(key = "description") { DescriptionCard(detail) }
            }
        }

        if (watchState.queue.isNotEmpty() || detail?.relatedVideos?.isNotEmpty() == true) {
            item(key = "nextTitle") {
                SectionHeader("Als Nächstes", Modifier.padding(top = 8.dp)) {
                    AutoplayToggle(state.settings.enableAutoplay) { on ->
                        viewModel.updateSettings { it.copy(enableAutoplay = on) }
                    }
                }
            }
        }
        if (watchState.queue.isNotEmpty()) {
            item(key = "queueTitle") {
                MetaText(
                    "Warteschlange · läuft immer automatisch weiter",
                    Modifier.padding(horizontal = ScreenPadding, vertical = 4.dp)
                )
            }
            items(watchState.queue, key = { "q_${it.videoId}" }) { video ->
                VideoRow(
                    video = video,
                    exactDate = state.settings.enableExactUploadDate,
                    progress = library.progressOf(video.videoId),
                    onClick = { viewModel.openVideo(video) },
                    onMenu = { viewModel.openMenu(video) },
                    trailing = {
                        IconButton(onClick = { watch.removeFromQueue(video.videoId) }, modifier = Modifier.size(44.dp)) {
                            Icon(
                                Icons.Outlined.Close,
                                contentDescription = "Aus der Warteschlange entfernen",
                                tint = Palette.Muted,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                )
            }
            if (detail?.relatedVideos?.isNotEmpty() == true) {
                item(key = "relatedTitle") {
                    MetaText("Vorschläge", Modifier.padding(start = ScreenPadding, top = 12.dp, bottom = 4.dp))
                }
            }
        }
        items(detail?.relatedVideos.orEmpty(), key = { "r_${it.videoId}" }) { video ->
            VideoRow(
                video = video,
                exactDate = state.settings.enableExactUploadDate,
                progress = library.progressOf(video.videoId),
                onClick = { viewModel.openVideo(video) },
                onMenu = { viewModel.openMenu(video) }
            )
        }
    }
}

@Composable
private fun TitleBlock(detail: VideoDetail, state: CleanTubeUiState, watchState: WatchState) {
    val date = (if (state.settings.enableExactUploadDate) Formatters.formatIsoShort(detail.exactDateIso) else null)
        ?: detail.relativeUploadDate
    val quality = if (watchState.audioOnly) "Nur Audio" else watchState.selectedVideoStream?.label ?: detail.stream.qualityLabel
    val track = watchState.selectedAudioStream?.label?.takeIf { detail.availableAudioStreams.size > 1 }
    Column(Modifier.padding(start = ScreenPadding, end = ScreenPadding, top = 14.dp)) {
        Text(detail.title, style = MaterialTheme.typography.titleLarge)
        MetaText(
            listOfNotNull(
                detail.viewCount.takeIf { it >= 0 }?.let { "${Formatters.formatCompactCount(it)} Aufrufe" },
                date.ifBlank { null }, quality, track
            ).joinToString(" · "),
            Modifier.padding(top = 5.dp)
        )
    }
}

@Composable
private fun ChannelBlock(detail: VideoDetail, state: CleanTubeUiState, viewModel: CleanTubeViewModel) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(start = 10.dp, end = ScreenPadding, top = 10.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(14.dp))
                .clickable { viewModel.openChannel(detail.channelKey, detail.channelName, detail.channelAvatarUrl) }
                .padding(6.dp)
        ) {
            Avatar(detail.channelAvatarUrl, detail.channelName, 40.dp)
            Spacer(Modifier.width(11.dp))
            Column {
                Text(
                    detail.channelName,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                MetaText("Kanal ansehen")
            }
        }
        SubscribeButton(state.isSubscribed(detail.channelKey)) { viewModel.toggleSubscription(detail.channelKey) }
    }
}

@Composable
private fun ActionPills(
    detail: VideoDetail,
    state: CleanTubeUiState,
    watchState: WatchState,
    library: LibraryData,
    viewModel: CleanTubeViewModel,
    openSheet: (WatchSheet) -> Unit
) {
    val context = LocalContext.current
    val watch = viewModel.watch
    val timer by watch.sleepTimer.collectAsState()
    val card = remember(detail) { detail.toCard() }
    val later = library.isInWatchLater(detail.videoId)
    val pinned = state.isPinned(detail.channelKey)

    LazyRow(
        contentPadding = PaddingValues(horizontal = ScreenPadding),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.padding(vertical = 14.dp)
    ) {
        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(Palette.Chip)
                    .heightIn(min = 40.dp)
                    .padding(horizontal = 14.dp)
            ) {
                CountLabel(Icons.Outlined.ThumbUp, "Likes", detail.likeCount.takeIf { it >= 0 })
                if (state.settings.enableRYD) {
                    Spacer(Modifier.width(14.dp))
                    CountLabel(Icons.Outlined.ThumbDown, "Dislikes", watchState.dislikes)
                }
            }
        }
        item {
            ActionPill(if (later) Icons.Filled.Schedule else Icons.Outlined.Schedule, "Später", later) {
                viewModel.toggleWatchLater(card)
            }
        }
        item { ActionPill(Icons.Outlined.Share, "Teilen") { shareVideo(context, detail.videoId, detail.title) } }
        item { ActionPill(Icons.Outlined.Headphones, "Audio", watchState.audioOnly, watch::toggleAudioOnly) }
        item {
            ActionPill(Icons.Outlined.Bedtime, "Timer", timer != null) {
                openSheet(WatchSheet.Settings(PlayerSheetTab.TIMER))
            }
        }
        item { ActionPill(Icons.AutoMirrored.Outlined.PlaylistAdd, "Playlist") { viewModel.pickPlaylistFor(card) } }
        if (state.settings.enableChannelInfusion && state.settings.enableWatchPageChannelBtn) {
            item {
                ActionPill(Icons.Outlined.PushPin, if (pinned) "Angepinnt" else "Kanal anpinnen", pinned) {
                    viewModel.toggleWishChannel(detail.channelKey)
                }
            }
        }
        if (state.settings.enableTranscriptCopy) {
            item {
                ActionPill(
                    Icons.Outlined.ContentCopy,
                    if (watchState.transcriptBusy) "Lädt …" else "Transkript",
                    onClick = watch::copyTranscript
                )
            }
        }
    }
}

@Composable
private fun CountLabel(icon: ImageVector, label: String, count: Long?) {
    Icon(icon, contentDescription = label, modifier = Modifier.size(18.dp))
    Spacer(Modifier.width(6.dp))
    Text(count?.let(Formatters::formatCompactCount) ?: "–", style = MaterialTheme.typography.labelLarge)
}

@Composable
private fun ActionPill(icon: ImageVector, label: String, active: Boolean = false, onClick: () -> Unit) {
    val content = if (active) Palette.Accent else Palette.Text
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clip(CircleShape)
            .background(Palette.Chip)
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 40.dp)
            .padding(start = 12.dp, end = 15.dp)
    ) {
        Icon(icon, contentDescription = null, tint = content, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(7.dp))
        Text(label, style = MaterialTheme.typography.labelLarge, color = content)
    }
}

@Composable
private fun InfoCard(title: String, trailing: String, onClick: () -> Unit, content: @Composable () -> Unit) {
    Column(
        Modifier
            .padding(horizontal = ScreenPadding, vertical = 5.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(15.dp))
            .background(Palette.Card)
            .clickable(onClick = onClick)
            .padding(horizontal = 15.dp, vertical = 13.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            MetaText(trailing)
        }
        content()
    }
}

@Composable
private fun ChapterCard(detail: VideoDetail, watch: WatchController, onOpen: () -> Unit) {
    // Nur neu zeichnen, wenn das Kapitel wechselt – nicht bei jeder Positionsmeldung
    val index by remember(detail) {
        watch.playback.map { Chapters.indexAt(detail.chapters, it.positionMs) }.distinctUntilChanged()
    }.collectAsState(Chapters.indexAt(detail.chapters, watch.playback.value.positionMs))
    val current = detail.chapters[index.coerceAtMost(detail.chapters.lastIndex)]
    InfoCard("Kapitel", "${index + 1} von ${detail.chapters.size}", onOpen) {
        Text(
            "${current.title} · ab ${Formatters.formatDurationHMS(current.startSec)}",
            style = MaterialTheme.typography.bodyMedium,
            color = Palette.TextSoft,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 4.dp)
        )
    }
}

@Composable
private fun CommentsCard(watchState: WatchState, onOpen: () -> Unit) {
    val count = watchState.commentCount.takeIf { it > 0 }?.let { Formatters.formatExactNumber(it.toLong()) }.orEmpty()
    InfoCard("Kommentare", count, onOpen) {
        Text(
            text = when {
                watchState.comments.isNotEmpty() -> watchState.comments.first().text
                watchState.commentsLoading -> "Werden geladen …"
                watchState.commentsError -> "Nicht geladen – zum Wiederholen antippen"
                else -> "Keine Kommentare vorhanden"
            },
            style = MaterialTheme.typography.bodyMedium,
            color = Palette.TextSoft,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 4.dp)
        )
    }
}

@Composable
private fun DescriptionCard(detail: VideoDetail) {
    var expanded by rememberSaveable(detail.videoId) { mutableStateOf(false) }
    val text = remember(detail) { withLinks(detail.description) }
    InfoCard("Beschreibung", if (expanded) "Weniger" else "Mehr", { expanded = !expanded }) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = Palette.TextSoft,
            maxLines = if (expanded) Int.MAX_VALUE else 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 4.dp)
        )
    }
}

private fun withLinks(text: String): AnnotatedString = buildAnnotatedString {
    val style = TextLinkStyles(SpanStyle(color = Palette.Accent))
    var last = 0
    Regex("""https?://[^\s<>"]+""").findAll(text).forEach { match ->
        append(text.substring(last, match.range.first))
        val url = match.value.trimEnd('.', ',', ')', ';')
        withLink(LinkAnnotation.Url(url, style)) { append(url) }
        last = match.range.first + url.length
    }
    append(text.substring(last))
}

@Composable
private fun AutoplayToggle(on: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clip(CircleShape)
            .toggleable(value = on, role = Role.Switch, onValueChange = onChange)
            .padding(start = 10.dp)
    ) {
        MetaText(if (on) "Autoplay an" else "Autoplay aus")
        Switch(checked = on, onCheckedChange = null, modifier = Modifier.scale(0.72f))
    }
}
