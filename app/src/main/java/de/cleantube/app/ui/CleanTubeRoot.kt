package de.cleantube.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.ui.PlayerView

@Composable
fun CleanTubeRoot(
    viewModel: CleanTubeViewModel,
    isInPipMode: Boolean,
    onEnterPip: () -> Unit
) {
    val state by viewModel.uiState.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }

    // Im echten System-PiP-Modus ausschließlich das Video randlos rendern
    if (isInPipMode) {
        Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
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
        }
        return
    }

    LaunchedEffect(state.snackbar) {
        val notice = state.snackbar ?: return@LaunchedEffect
        val res = snackbarHostState.showSnackbar(
            message = notice.message,
            actionLabel = notice.actionLabel,
            duration = SnackbarDuration.Short
        )
        if (res == SnackbarResult.ActionPerformed) {
            notice.onAction?.invoke()
        }
        viewModel.consumeNotice()
    }

    if (state.showLoginDialog) {
        LoginWebViewDialog(
            onDismiss = { viewModel.openLoginDialog(false) },
            onCookiesCaptured = { viewModel.onLoginSuccess(it) }
        )
    }

    val showingFullWatch = state.activeVideoId != null && state.isWatchExpanded
    val showingMiniPlayer = state.activeVideoId != null && !state.isWatchExpanded

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            if (!showingFullWatch) {
                Column {
                    if (showingMiniPlayer) {
                        MiniPlayerBar(state = state, viewModel = viewModel)
                    }
                    NavigationBar {
                        NavigationBarItem(
                            selected = state.selectedTab == MainTab.HOME,
                            onClick = { viewModel.selectTab(MainTab.HOME) },
                            icon = { Icon(Icons.Default.Home, contentDescription = "Startseite") },
                            label = { Text("Startseite") }
                        )
                        NavigationBarItem(
                            selected = state.selectedTab == MainTab.SEARCH,
                            onClick = { viewModel.selectTab(MainTab.SEARCH) },
                            icon = { Icon(Icons.Default.Search, contentDescription = "Suche") },
                            label = { Text("Suche") }
                        )
                        NavigationBarItem(
                            selected = state.selectedTab == MainTab.SETTINGS,
                            onClick = { viewModel.selectTab(MainTab.SETTINGS) },
                            icon = { Icon(Icons.Default.Settings, contentDescription = "Einstellungen") },
                            label = { Text("Einstellungen") }
                        )
                    }
                }
            }
        }
    ) { padding ->
        Box(
            modifier = if (showingFullWatch && state.isFullscreen) {
                Modifier.fillMaxSize()
            } else {
                Modifier.fillMaxSize().padding(padding)
            }
        ) {
            if (showingFullWatch) {
                WatchScreen(
                    state = state,
                    viewModel = viewModel,
                    onMinimize = { viewModel.minimizeWatchScreen() },
                    onEnterPip = onEnterPip
                )
            } else {
                when (state.selectedTab) {
                    MainTab.HOME -> HomeScreen(state = state, viewModel = viewModel)
                    MainTab.SEARCH -> SearchScreen(state = state, viewModel = viewModel)
                    MainTab.SETTINGS -> SettingsScreen(state = state, viewModel = viewModel)
                }
            }
        }
    }
}

@Composable
private fun MiniPlayerBar(
    state: CleanTubeUiState,
    viewModel: CleanTubeViewModel
) {
    val detail = state.videoDetail
    val progress = if (state.durationMs > 0L) {
        (state.positionMs.toFloat() / state.durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f

    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        tonalElevation = 6.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clickable { viewModel.expandWatchScreen() }
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(62.dp)
                    .padding(end = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Live-Video-Vorschau links (16:9)
                Box(
                    modifier = Modifier
                        .height(62.dp)
                        .aspectRatio(16f / 9f)
                        .background(Color.Black)
                ) {
                    AndroidView(
                        factory = { ctx ->
                            PlayerView(ctx).apply {
                                player = viewModel.player
                                useController = false
                            }
                        },
                        update = { pv -> pv.player = viewModel.player },
                        modifier = Modifier.fillMaxSize()
                    )
                }

                Spacer(Modifier.width(10.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = detail?.title ?: "Lädt Video…",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = detail?.channelName.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                IconButton(onClick = { viewModel.togglePlayPause() }) {
                    Icon(
                        imageVector = if (state.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = if (state.isPlaying) "Pause" else "Abspielen"
                    )
                }
                IconButton(onClick = { viewModel.stopAndClosePlayer() }) {
                    Icon(Icons.Default.Close, contentDescription = "Schließen")
                }
            }

            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier.fillMaxWidth().height(2.dp),
                color = MaterialTheme.colorScheme.primary,
                trackColor = Color.Transparent
            )
        }
    }
}
