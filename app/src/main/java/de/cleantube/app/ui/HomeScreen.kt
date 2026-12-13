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
import androidx.compose.foundation.lazy.LazyRow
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
    var infusionInput by remember { mutableStateOf("") }
    var showInfusionManager by remember { mutableStateOf(false) }

    var localSubInput by remember { mutableStateOf("") }
    var showLocalSubsManager by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Kopfzeile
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
                        viewModel.refreshHomeFeed(forceRefresh = true)
                    }) {
                        Icon(Icons.Default.Refresh, contentDescription = "Aktualisieren")
                    }
                    OutlinedButton(onClick = {
                        if (state.auth.isLoggedIn) viewModel.selectTab(MainTab.SETTINGS)
                        else viewModel.openLoginDialog(true)
                    }) {
                        Icon(Icons.Default.AccountCircle, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text(if (state.auth.isLoggedIn) "Eingeloggt" else "Login")
                    }
                }
            }
        }

        // MODUL 6: Wunsch-Kanal-Sektion (kompakt wenn leer, prominent wenn Kanäle gepinnt)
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
                                    else if (state.savedChannels.isEmpty()) "Noch keine Wunsch-Kanäle angepinnt"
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
                                OutlinedButton(onClick = { showInfusionManager = !showInfusionManager }) {
                                    Text("Kanäle")
                                }
                                if (state.savedChannels.isNotEmpty()) {
                                    IconButton(onClick = { viewModel.toggleInfusionCollapsed() }) {
                                        Icon(
                                            imageVector = if (state.infusionCollapsed) Icons.Default.ExpandMore else Icons.Default.ExpandLess,
                                            contentDescription = "Ein-/Ausklappen"
                                        )
                                    }
                                }
                            }
                        }

                        if (state.infusionLoading) {
                            Spacer(Modifier.height(8.dp))
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }

                        if (showInfusionManager) {
                            Spacer(Modifier.height(10.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedTextField(
                                    value = infusionInput,
                                    onValueChange = { infusionInput = it },
                                    placeholder = { Text("@Handle, URL oder UC-ID") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(Modifier.width(8.dp))
                                Button(onClick = {
                                    viewModel.addInfusionChannel(infusionInput)
                                    infusionInput = ""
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

            if (!state.infusionCollapsed && state.infusionVideos.isNotEmpty()) {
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

        // Haupt-Feed-Auswahl (Immer aktiv: Trends/Entdecken & Lokale Abos, plus YouTube-Feeds wenn eingeloggt)
        item {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (state.auth.isLoggedIn) {
                    item {
                        FilterChip(
                            selected = state.homeFeedMode == "yt_home",
                            onClick = { viewModel.setHomeFeedMode("yt_home") },
                            label = { Text("YouTube-Startseite") }
                        )
                    }
                    item {
                        FilterChip(
                            selected = state.homeFeedMode == "yt_subs",
                            onClick = { viewModel.setHomeFeedMode("yt_subs") },
                            label = { Text("YouTube-Abos") }
                        )
                    }
                }
                item {
                    FilterChip(
                        selected = state.homeFeedMode == "local_subs",
                        onClick = { viewModel.setHomeFeedMode("local_subs") },
                        label = { Text("Lokale Abos (${state.localSubscriptions.size})") }
                    )
                }
                item {
                    FilterChip(
                        selected = state.homeFeedMode == "trending",
                        onClick = { viewModel.setHomeFeedMode("trending") },
                        label = { Text("Trends / Entdecken") }
                    )
                }
            }

            // Kategorie-Sub-Chips für Trends / Kiosks (Musik, Gaming, Podcasts, Live, …)
            if (state.homeFeedMode == "trending" && state.availableKiosks.size > 1) {
                Spacer(Modifier.height(6.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(state.availableKiosks) { (id, label) ->
                        FilterChip(
                            selected = state.selectedKioskId == id,
                            onClick = { viewModel.selectKiosk(id) },
                            label = { Text(label) }
                        )
                    }
                }
            }

            // Verwaltung für Lokale Abos (NewPipe-Style)
            if (state.homeFeedMode == "local_subs") {
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(onClick = { showLocalSubsManager = !showLocalSubsManager }) {
                        Text(if (showLocalSubsManager) "Abos schließen" else "Abos verwalten")
                    }
                    if (state.savedChannels.isNotEmpty()) {
                        OutlinedButton(onClick = { viewModel.copyInfusionToLocalSubs() }) {
                            Text("Wunsch-Kanäle übernehmen")
                        }
                    }
                }
                if (showLocalSubsManager || state.localSubscriptions.isEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = localSubInput,
                            onValueChange = { localSubInput = it },
                            placeholder = { Text("Kanal abonnieren (@Handle, URL, UC-ID)") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(8.dp))
                        Button(onClick = {
                            viewModel.addLocalSubscription(localSubInput)
                            localSubInput = ""
                        }) { Text("+") }
                    }
                    if (state.localSubscriptions.isNotEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            state.localSubscriptions.forEach { sub ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(sub, style = MaterialTheme.typography.bodySmall)
                                    OutlinedButton(onClick = { viewModel.removeLocalSubscription(sub) }) {
                                        Text("Deabonnieren")
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (state.homeFeedLoading) {
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        }

        if (!state.homeFeedLoading && state.homeFeedVideos.isEmpty()) {
            item {
                Text(
                    text = if (state.homeFeedMode == "local_subs") {
                        "Noch keine lokalen Abos vorhanden. Füge oben einen Kanal hinzu oder tippe bei einem Video auf „Abonnieren“ – oder wechsle auf „Trends / Entdecken“."
                    } else {
                        "Aktuell keine Videos gefunden. Tippe oben rechts auf Aktualisieren."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(8.dp)
                )
            }
        } else {
            items(state.homeFeedVideos, key = { "home_${state.homeFeedMode}_${it.videoId}" }) { video ->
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
    }
}
