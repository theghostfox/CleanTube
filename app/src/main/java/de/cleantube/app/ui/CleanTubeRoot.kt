package de.cleantube.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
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
import androidx.compose.ui.Modifier

@Composable
fun CleanTubeRoot(
    viewModel: CleanTubeViewModel,
    onEnterPip: () -> Unit
) {
    val state by viewModel.uiState.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }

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

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            if (state.activeVideoId == null) {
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
    ) { padding ->
        Box(modifier = Modifier.padding(padding)) {
            if (state.activeVideoId != null) {
                WatchScreen(
                    state = state,
                    viewModel = viewModel,
                    onBack = { viewModel.closeWatchScreen() },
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
