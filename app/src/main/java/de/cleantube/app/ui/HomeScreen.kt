package de.cleantube.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Subscriptions
import androidx.compose.material.icons.outlined.VideocamOff
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.cleantube.app.data.continueWatching
import de.cleantube.app.data.entryFor
import de.cleantube.app.data.fraction
import de.cleantube.app.model.HistoryEntry
import de.cleantube.app.model.LibraryData
import de.cleantube.app.model.VideoCardItem
import kotlin.math.ceil

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(state: CleanTubeUiState, library: LibraryData, viewModel: CleanTubeViewModel) {
    var managing by rememberSaveable { mutableStateOf(false) }
    val forYou = state.homeFeed == null
    val feedKey = state.activeHomeFeed
    val feed = state.feed(feedKey)
    val exact = state.settings.enableExactUploadDate
    val unfinished = remember(library.history) { library.continueWatching() }
    // Nur anzeigen, wenn der Nutzer selbst aktualisiert; beim Start reichen die Ladezeilen
    var pulled by remember { mutableStateOf(false) }
    val busy = feed.loading || (forYou && state.infusion.loading)
    if (!busy && pulled) pulled = false

    PullToRefreshBox(
        isRefreshing = pulled && busy,
        onRefresh = {
            pulled = true
            viewModel.refreshHome()
        },
        modifier = Modifier.fillMaxSize()
    ) {
        LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 20.dp)) {
            item(key = "title") {
                ScreenTitle("CleanTube") {
                    RoundAction(Icons.Outlined.Search, "Suchen", viewModel::openSearch)
                    RoundAction(
                        Icons.Outlined.AccountCircle,
                        if (state.auth.isLoggedIn) "YouTube-Konto" else "Bei YouTube anmelden",
                        viewModel::openAccount
                    )
                }
            }
            item(key = "chips") { HomeChips(state, viewModel) }

            if (forYou) {
                if (unfinished.isNotEmpty() && state.settings.enableResume) {
                    item(key = "continue") {
                        SectionHeader("Weiterschauen") {
                            TextButton(onClick = { viewModel.openLibrary(LibrarySection.HISTORY) }) {
                                Text("Alle", color = Palette.Muted)
                            }
                        }
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = ScreenPadding),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.padding(bottom = 14.dp)
                        ) {
                            items(unfinished, key = { it.video.videoId }) { entry ->
                                ContinueCard(entry) { viewModel.openVideo(entry.video) }
                            }
                        }
                    }
                }
                if (state.settings.enableChannelInfusion) wishChannels(state, library, viewModel) { managing = true }
                if (feed.loading || feed.error != null || feed.videos.isNotEmpty()) {
                    item(key = "feedTitle") {
                        SectionHeader(
                            when (feedKey) {
                                Feeds.YT_HOME -> "Empfehlungen"
                                Feeds.LOCAL_SUBS -> "Neu aus deinen Abos"
                                else -> "Entdecken"
                            }
                        )
                    }
                }
            }
            // Was schon unter den Wunsch-Kanälen steht, nicht direkt darunter noch einmal zeigen
            val shownAbove = if (forYou && state.settings.enableChannelInfusion && !state.infusionCollapsed) {
                state.infusion.videos.mapTo(HashSet()) { it.videoId }
            } else {
                emptySet()
            }
            feedItems(feedKey, feed, state, library, viewModel, shownAbove) {
                if (feedKey == Feeds.LOCAL_SUBS) {
                    EmptyHint(
                        icon = Icons.Outlined.Subscriptions,
                        title = "Noch keine Abos",
                        text = "Tippe unter einem Video auf „Abonnieren“ oder füge Kanäle im Reiter „Abos“ hinzu.",
                        actionLabel = "Zu den Abos",
                        onAction = { viewModel.selectTab(MainTab.SUBS) }
                    )
                } else {
                    EmptyHint(Icons.Outlined.VideocamOff, "Gerade nichts dabei", "Ziehe zum Aktualisieren nach unten.")
                }
            }
        }
    }

    if (managing) {
        ChannelManagerSheet(
            title = "Wunsch-Kanäle",
            text = "Ungesehene Videos dieser Kanäle stehen auf der Startseite ganz oben.",
            keys = state.savedChannels,
            state = state,
            onAdd = viewModel::addWishChannel,
            onRemove = viewModel::removeWishChannel,
            onOpen = {
                managing = false
                viewModel.openChannel(it)
            },
            onDismiss = { managing = false }
        )
    }
}

private fun LazyListScope.wishChannels(
    state: CleanTubeUiState,
    library: LibraryData,
    viewModel: CleanTubeViewModel,
    onManage: () -> Unit
) {
    val infusion = state.infusion
    val exact = state.settings.enableExactUploadDate
    if (state.savedChannels.isEmpty()) {
        item(key = "wishEmpty") {
            EmptyHint(
                icon = Icons.Outlined.PushPin,
                title = "Lieblingskanäle anpinnen",
                text = "Neue, ungesehene Videos dieser Kanäle erscheinen dann immer hier oben.",
                actionLabel = "Kanal hinzufügen",
                onAction = onManage
            )
        }
        return
    }
    item(key = "wishTitle") {
        SectionHeader(state.settings.infusionSectionTitle) {
            MetaText(
                when {
                    infusion.loading && infusion.videos.isEmpty() -> "lädt …"
                    state.infusionTotalUnwatched == 0 -> "alles gesehen"
                    else -> "${state.infusionTotalUnwatched} neu"
                },
                maxLines = 1
            )
            IconButton(onClick = onManage) {
                Icon(Icons.Outlined.PushPin, contentDescription = "Wunsch-Kanäle verwalten", tint = Palette.Muted)
            }
            IconButton(onClick = viewModel::toggleWishCollapsed) {
                Icon(
                    if (state.infusionCollapsed) Icons.Outlined.ExpandMore else Icons.Outlined.ExpandLess,
                    contentDescription = if (state.infusionCollapsed) "Ausklappen" else "Einklappen",
                    tint = Palette.Muted
                )
            }
        }
    }
    if (state.infusionCollapsed) return
    if (infusion.error != null && infusion.videos.isEmpty()) {
        item(key = "wishError") { ErrorBox(infusion.error, { viewModel.refreshWishChannels(force = true) }) }
        return
    }
    if (infusion.loading && infusion.videos.isEmpty()) {
        item(key = "wishLoading") { LoadingRow() }
        return
    }
    itemsIndexed(infusion.videos, key = { _, v -> "wish_${v.videoId}" }) { index, video ->
        val menu = { viewModel.openMenu(video, MenuSource.WishChannels) }
        val progress = library.progressOf(video.videoId)
        if (index == 0 || !state.settings.compactFeed) {
            BigVideoCard(
                video, exact, progress,
                onClick = { viewModel.openVideo(video) },
                onMenu = menu,
                onChannel = { viewModel.openChannel(video.channelKey, video.channelName, video.channelAvatarUrl) }
            )
        } else {
            VideoRow(video, exact, progress, onClick = { viewModel.openVideo(video) }, onMenu = menu)
        }
    }
    failedChannelsNote("wishFailed", infusion.failedChannels, state)
}

fun LazyListScope.failedChannelsNote(key: String, failed: List<String>, state: CleanTubeUiState) {
    if (failed.isEmpty()) return
    item(key = key) {
        val names = failed.joinToString { state.channelLabels[it.lowercase()]?.name ?: it }
        MetaText(
            "Nicht erreichbar: $names",
            Modifier.padding(horizontal = ScreenPadding, vertical = 8.dp)
        )
    }
}

/** Gemeinsame Darstellung eines Feeds samt Lade-, Fehler- und Leerzustand. */
fun LazyListScope.feedItems(
    key: String,
    feed: FeedState,
    state: CleanTubeUiState,
    library: LibraryData,
    viewModel: CleanTubeViewModel,
    shownAbove: Set<String> = emptySet(),
    empty: @Composable () -> Unit
) {
    val exact = state.settings.enableExactUploadDate
    if (feed.error != null) {
        item(key = "error_$key") { ErrorBox(feed.error, { viewModel.loadFeed(key, force = true) }) }
    }
    if (feed.videos.isEmpty()) {
        when {
            feed.loading || !feed.loaded -> item(key = "loading_$key") { LoadingRow() }
            feed.error == null -> item(key = "empty_$key") { empty() }
        }
        return
    }
    val videos = feed.videos.filterNot { it.videoId in shownAbove }.ifEmpty { feed.videos }
    items(videos, key = { "${key}_${it.videoId}" }) { video: VideoCardItem ->
        val progress = library.progressOf(video.videoId)
        if (state.settings.compactFeed) {
            VideoRow(
                video, exact, progress,
                onClick = { viewModel.openVideo(video) },
                onMenu = { viewModel.openMenu(video) }
            )
        } else {
            BigVideoCard(
                video, exact, progress,
                onClick = { viewModel.openVideo(video) },
                onMenu = { viewModel.openMenu(video) },
                onChannel = { viewModel.openChannel(video.channelKey, video.channelName, video.channelAvatarUrl) }
            )
        }
    }
    failedChannelsNote("failed_$key", feed.failedChannels, state)
    if (feed.limitReached) {
        item(key = "limit_$key") {
            MetaText(
                "Limit von ${state.settings.homeVideoLimit} Videos erreicht",
                Modifier.padding(horizontal = ScreenPadding, vertical = 14.dp)
            )
        }
    }
}

fun LibraryData.progressOf(videoId: String): Float = entryFor(videoId)?.fraction ?: 0f

@Composable
private fun HomeChips(state: CleanTubeUiState, viewModel: CleanTubeViewModel) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = ScreenPadding),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.padding(top = 2.dp, bottom = 10.dp)
    ) {
        item { PillChip(state.homeFeed == null, "Für dich", { viewModel.selectHomeFeed(null) }) }
        item {
            val key = if (state.localSubscriptions.isEmpty() && state.auth.isLoggedIn) Feeds.YT_SUBS else Feeds.LOCAL_SUBS
            PillChip(state.homeFeed == key, "Abos", { viewModel.selectHomeFeed(key) })
        }
        items(state.kiosks, key = { it.first }) { (id, label) ->
            val key = Feeds.kiosk(id)
            PillChip(state.homeFeed == key, label, { viewModel.selectHomeFeed(key) })
        }
    }
}

@Composable
private fun RoundAction(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    FilledIconButton(
        onClick = onClick,
        colors = IconButtonDefaults.filledIconButtonColors(containerColor = Palette.Chip, contentColor = Palette.Text)
    ) { Icon(icon, contentDescription = label) }
}

@Composable
private fun ContinueCard(entry: HistoryEntry, onClick: () -> Unit) {
    Column(
        Modifier
            .width(206.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
    ) {
        Thumbnail(
            url = entry.video.thumbnailUrl,
            badge = remainingLabel(entry, short = true),
            progress = entry.fraction,
            modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f)
        )
        Row(Modifier.padding(top = 7.dp, bottom = 4.dp)) {
            Text(
                entry.video.title,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

fun remainingLabel(entry: HistoryEntry, short: Boolean): String {
    val minutes = ceil((entry.durationMs - entry.positionMs) / 60_000.0).toInt().coerceAtLeast(1)
    return when {
        short -> "noch $minutes Min."
        minutes == 1 -> "Noch 1 Minute"
        else -> "Noch $minutes Minuten"
    }
}
