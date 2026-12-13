package de.cleantube.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Undo
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
fun HomeScreen(
    state: CleanTubeUiState,
    viewModel: CleanTubeViewModel
) {
    var channelInput by remember { mutableStateOf("") }
    var showChannelManager by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "CleanTube",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = {
                        viewModel.refreshInfusionChannels(forceRefresh = true)
                        if (state.auth.isLoggedIn) viewModel.refreshLoggedInFeed()
                    }) {
                        Icon(Icons.Default.Refresh, contentDescription = "Aktualisieren")
                    }
                    OutlinedButton(onClick = {
                        if (state.auth.isLoggedIn) viewModel.selectTab(MainTab.SETTINGS)
                        else viewModel.openLoginDialog(true)
                    }) {
                        Icon(Icons.Default.AccountCircle, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text(if (state.auth.isLoggedIn) "Eingeloggt" else "Login (optional)")
                    }
                }
            }
        }

        if (state.settings.enableChannelInfusion) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = state.settings.infusionSectionTitle,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = if (state.infusionLoading) "Lade Kanäle…"
                                    else "${state.infusionTotalUnwatched} ungeschaut aus ${state.savedChannels.size} Kanälen",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Row {
                                if (state.lastDismissedVideo != null) {
                                    IconButton(onClick = { viewModel.undoLastDismissed() }) {
                                        Icon(Icons.Default.Undo, contentDescription = "Rückgängig")
                                    }
                                }
                                OutlinedButton(onClick = { showChannelManager = !showChannelManager }) {
                                    Text("Kanäle")
                                }
                                IconButton(onClick = { viewModel.toggleInfusionCollapsed() }) {
                                    Icon(
                                        imageVector = if (state.infusionCollapsed) Icons.Default.ExpandMore else Icons.Default.ExpandLess,
                                        contentDescription = "Ein-/Ausklappen"
                                    )
                                }
                            }
                        }

                        if (state.infusionLoading) {
                            Spacer(Modifier.height(8.dp))
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }

                        if (!state.infusionCollapsed && (showChannelManager || state.savedChannels.isEmpty())) {
                            Spacer(Modifier.height(10.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedTextField(
                                    value = channelInput,
                                    onValueChange = { channelInput = it },
                                    placeholder = { Text("@Handle, URL oder UC-ID") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(Modifier.width(8.dp))
                                Button(onClick = {
                                    viewModel.addInfusionChannel(channelInput)
                                    channelInput = ""
                                }) {
                                    Text("+")
                                }
                            }
                            if (state.savedChannels.isNotEmpty()) {
                                Spacer(Modifier.height(8.dp))
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    state.savedChannels.forEach { ch ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(ch, style = MaterialTheme.typography.bodySmall)
                                            OutlinedButton(onClick = { viewModel.removeInfusionChannel(ch) }) {
                                                Text("Entfernen")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (!state.infusionCollapsed) {
                items(state.infusionVideos, key = { "inf_${it.videoId}" }) { video ->
                    VideoCard(
                        video = video,
                        exactDateEnabled = state.settings.enableExactUploadDate,
                        showWatchedButton = true,
                        onClick = { viewModel.openVideo(video.videoId) },
                        onMarkWatched = { viewModel.markVideoWatchedFromCard(video) }
                    )
                }
            }
        }

        if (state.auth.isLoggedIn) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilterChip(
                        selected = state.homeFeedMode == "home",
                        onClick = { viewModel.setHomeFeedMode("home") },
                        label = { Text("YouTube-Startseite") }
                    )
                    FilterChip(
                        selected = state.homeFeedMode == "subs",
                        onClick = { viewModel.setHomeFeedMode("subs") },
                        label = { Text("Abo-Box") }
                    )
                }
                if (state.homeFeedLoading) {
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }

            items(state.homeFeedVideos, key = { "home_${it.videoId}" }) { video ->
                VideoCard(
                    video = video,
                    exactDateEnabled = state.settings.enableExactUploadDate,
                    showQuickBlockButton = state.settings.enableBlacklist && state.settings.enableBlacklistQuickBtn,
                    onClick = { viewModel.openVideo(video.videoId) },
                    onQuickBlockChannel = {
                        viewModel.addBlacklistChannel(video.channelKey.ifBlank { video.channelName })
                    }
                )
            }

            if (state.homeLimitReached) {
                item {
                    Text(
                        text = "— Startseiten-Limit erreicht (${state.settings.homeVideoLimit} Videos) —",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 16.dp)
                    )
                }
            }
        } else if (state.savedChannels.isEmpty()) {
            item {
                Text(
                    text = "Tipp: Füge oben deine Wunsch-Kanäle hinzu, nutze die Suche oder verbinde optional deinen YouTube-Account für Startseite & Abo-Box.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(8.dp)
                )
            }
        }
    }
}
