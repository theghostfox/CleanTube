package de.cleantube.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ViewList
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.Player
import androidx.media3.ui.PlayerView

private class NavEntry(val tab: MainTab, val label: String, val icon: ImageVector)

private val navEntries = listOf(
    NavEntry(MainTab.HOME, "Start", Icons.Outlined.Home),
    NavEntry(MainTab.SUBS, "Abos", Icons.AutoMirrored.Outlined.ViewList),
    NavEntry(MainTab.LIBRARY, "Bibliothek", Icons.Outlined.BookmarkBorder),
    NavEntry(MainTab.SETTINGS, "Optionen", Icons.Outlined.Tune)
)

@Composable
fun CleanTubeRoot(viewModel: CleanTubeViewModel, isInPipMode: Boolean, onEnterPip: () -> Unit) {
    val state by viewModel.uiState.collectAsState()
    val watchState by viewModel.watch.state.collectAsState()
    val library by viewModel.library.collectAsState()

    // Im System-Bild-in-Bild ausschließlich das Video randlos zeigen
    if (isInPipMode) {
        VideoSurface(viewModel.watch.player, Modifier.fillMaxSize().background(Color.Black))
        return
    }

    val snackbarHost = remember { SnackbarHostState() }
    val notice = state.snackbar
    LaunchedEffect(notice) {
        if (notice == null) return@LaunchedEffect
        val result = snackbarHost.showSnackbar(
            message = notice.message,
            actionLabel = notice.actionLabel,
            duration = if (notice.onAction != null) SnackbarDuration.Long else SnackbarDuration.Short
        )
        viewModel.consumeNotice(notice)
        if (result == SnackbarResult.ActionPerformed) notice.onAction?.invoke()
    }

    val watching = watchState.videoId != null && watchState.expanded
    val fullscreen = watching && watchState.fullscreen
    BackHandler(enabled = !watching && state.canGoBack) { viewModel.goBack() }

    Scaffold(
        containerColor = Palette.Background,
        snackbarHost = { SnackbarHost(snackbarHost) },
        bottomBar = {
            if (!watching) {
                Column(Modifier.background(Palette.Background)) {
                    if (watchState.videoId != null) MiniPlayer(watchState, viewModel.watch)
                    BottomNav(state.selectedTab, viewModel::selectTab)
                }
            }
        }
    ) { padding ->
        // Scrollpositionen überleben so den Abstecher ins Video, in die Suche oder auf eine Kanalseite
        val holder = rememberSaveableStateHolder()
        Box(if (fullscreen) Modifier.fillMaxSize() else Modifier.fillMaxSize().padding(padding)) {
            val channel = state.channelPage
            when {
                watching -> WatchScreen(state, watchState, library, viewModel, onEnterPip)
                channel != null -> ChannelScreen(channel, state, library, viewModel)
                state.searchOpen -> holder.SaveableStateProvider("search") { SearchScreen(state, library, viewModel) }
                else -> holder.SaveableStateProvider(state.selectedTab.name) {
                    when (state.selectedTab) {
                        MainTab.HOME -> HomeScreen(state, library, viewModel)
                        MainTab.SUBS -> SubscriptionsScreen(state, library, viewModel)
                        MainTab.LIBRARY -> LibraryScreen(state, library, viewModel)
                        MainTab.SETTINGS -> SettingsScreen(state, library, viewModel)
                    }
                }
            }
        }
    }

    state.menu?.let { VideoMenuSheet(it, state, library, viewModel) }
    state.playlistPickerFor?.let { PlaylistPickerSheet(it, library, viewModel) }
    if (state.showLoginDialog) {
        LoginWebViewDialog(
            onDismiss = { viewModel.openLoginDialog(false) },
            onCookiesCaptured = viewModel::onLoginSuccess
        )
    }
}

@Composable
private fun BottomNav(selected: MainTab, onSelect: (MainTab) -> Unit) {
    NavigationBar(containerColor = Palette.Nav, tonalElevation = 0.dp) {
        navEntries.forEach { entry ->
            NavigationBarItem(
                selected = selected == entry.tab,
                onClick = { onSelect(entry.tab) },
                icon = { Icon(entry.icon, contentDescription = null) },
                label = { Text(entry.label) },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = Palette.Accent,
                    selectedTextColor = Palette.Accent,
                    indicatorColor = Color.Transparent,
                    unselectedIconColor = Palette.Muted,
                    unselectedTextColor = Palette.Muted
                )
            )
        }
    }
}

@Composable
fun VideoSurface(player: Player, modifier: Modifier = Modifier, keepScreenOn: Boolean = true) {
    AndroidView(
        factory = { ctx ->
            PlayerView(ctx).apply {
                useController = false
                this.player = player
            }
        },
        update = { view ->
            view.player = player
            view.keepScreenOn = keepScreenOn
        },
        // Beim Verlassen abkoppeln, sonst nimmt die alte Fläche der neuen das Bild wieder weg
        onRelease = { view -> view.player = null },
        modifier = modifier
    )
}

@Composable
private fun MiniPlayer(state: WatchState, watch: WatchController) {
    val playback by watch.playback.collectAsState()
    val title = state.detail?.title ?: state.card?.title ?: "Video wird geladen"
    val subtitle = when {
        state.error != null -> "Fehler – zum Anzeigen antippen"
        state.loading -> "Wird geladen …"
        else -> state.detail?.channelName.orEmpty()
    }
    Box(
        modifier = Modifier
            .padding(horizontal = 10.dp, vertical = 8.dp)
            .fillMaxWidth()
            .height(60.dp)
            .clip(RoundedCornerShape(15.dp))
            .background(Palette.Raised)
            .clickable(onClickLabel = "Player öffnen", onClick = watch::expand)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.fillMaxHeight().aspectRatio(16f / 9f).background(Color.Black)) {
                if (state.audioOnly || state.detail == null) {
                    Thumbnail(state.detail?.thumbnailUrl ?: state.card?.thumbnailUrl.orEmpty(), Modifier.fillMaxSize())
                } else {
                    VideoSurface(watch.player, Modifier.fillMaxSize().clearAndSetSemantics { }, keepScreenOn = false)
                }
            }
            Spacer(Modifier.width(11.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                MetaText(subtitle, maxLines = 1)
            }
            IconButton(onClick = watch::togglePlayPause) {
                Icon(
                    if (playback.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    contentDescription = if (playback.isPlaying) "Pause" else "Abspielen"
                )
            }
            IconButton(onClick = watch::close) {
                Icon(Icons.Filled.Close, contentDescription = "Player schließen", tint = Palette.Muted)
            }
        }
        if (playback.durationMs > 0L) {
            val progress = (playback.positionMs.toFloat() / playback.durationMs).coerceIn(0f, 1f)
            Box(
                Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth(progress)
                    .height(3.dp)
                    .background(Palette.Accent)
            )
        }
    }
}
