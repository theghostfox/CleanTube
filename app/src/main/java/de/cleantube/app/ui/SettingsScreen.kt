package de.cleantube.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.time.LocalDate

@Composable
fun SettingsScreen(
    state: CleanTubeUiState,
    viewModel: CleanTubeViewModel
) {
    val context = LocalContext.current
    var blChannelInput by remember { mutableStateOf("") }
    var blKeywordInput by remember { mutableStateOf("") }
    val s = state.settings

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(viewModel.exportBackupJson().toByteArray(Charsets.UTF_8))
                }
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val raw = runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            }.getOrNull()
            if (raw != null) viewModel.importBackupJson(raw)
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Text("Einstellungen", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        }

        item {
            SectionTitle("YouTube-Login (Optional)")
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (state.auth.isLoggedIn) "Verbunden (Cookie / InnerTube aktiv)" else "Anonym (kein Login)",
                    style = MaterialTheme.typography.bodyMedium
                )
                if (state.auth.isLoggedIn) {
                    OutlinedButton(onClick = { viewModel.logout() }) { Text("Ausloggen") }
                } else {
                    Button(onClick = { viewModel.openLoginDialog(true) }) { Text("Einloggen") }
                }
            }
            HorizontalDivider(Modifier.padding(top = 8.dp))
        }

        item {
            SectionTitle("Player & Videoseite")
            ToggleSetting("Original-Audiospur erzwingen", "Anti KI-Synchro", s.enableForceOriginalAudio) {
                viewModel.updateSettings { cur -> cur.copy(enableForceOriginalAudio = it) }
            }
            ToggleSetting("Standard-Auflösung erzwingen", "Ziel: ${s.defaultQuality}", s.enableDefaultQuality) {
                viewModel.updateSettings { cur -> cur.copy(enableDefaultQuality = it) }
            }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(
                    listOf("highest" to "Max", "hd2160" to "4K", "hd1440" to "1440p", "hd1080" to "1080p", "hd720" to "720p")
                ) { (id, lbl) ->
                    FilterChip(
                        selected = s.defaultQuality == id,
                        onClick = { viewModel.updateSettings { cur -> cur.copy(defaultQuality = id) } },
                        label = { Text(lbl) }
                    )
                }
            }
            ToggleSetting("Exaktes Upload-Datum", "TT.MM.JJJJ statt 'vor 2 Monaten'", s.enableExactUploadDate) {
                viewModel.updateSettings { cur -> cur.copy(enableExactUploadDate = it) }
            }
            ToggleSetting("1-Klick-Transkript Button", "Markdown-Export für KI", s.enableTranscriptCopy) {
                viewModel.updateSettings { cur -> cur.copy(enableTranscriptCopy = it) }
            }
            ToggleSetting("Zeitstempel im Transkript", "[MM:SS] vor Absätzen", s.transcriptIncludeTimestamps) {
                viewModel.updateSettings { cur -> cur.copy(transcriptIncludeTimestamps = it) }
            }
            ToggleSetting("Echte Restzeit & End-Uhrzeit", "Inkl. Wiedergabegeschwindigkeit", s.enableRemainingTime) {
                viewModel.updateSettings { cur -> cur.copy(enableRemainingTime = it) }
            }
            ToggleSetting("Return YouTube Dislike", "Extrapolierte Dislike-Zahl", s.enableRYD) {
                viewModel.updateSettings { cur -> cur.copy(enableRYD = it) }
            }
            ToggleSetting("Kommentare rechts (Querformat)", "Seitenleiste neben dem Player", s.enableSidebarComments) {
                viewModel.updateSettings { cur -> cur.copy(enableSidebarComments = it) }
            }
            HorizontalDivider(Modifier.padding(top = 8.dp))
        }

        item {
            SectionTitle("Startseite, Shorts & Wunsch-Kanäle")
            ToggleSetting("Shorts komplett entfernen", "Aus Feeds, Suche & Links", s.enableRemoveShorts) {
                viewModel.updateSettings { cur -> cur.copy(enableRemoveShorts = it) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = s.shortsRedirectMode == "home",
                    onClick = { viewModel.updateSettings { cur -> cur.copy(shortsRedirectMode = "home") } },
                    label = { Text("Shorts-Link → Startseite") }
                )
                FilterChip(
                    selected = s.shortsRedirectMode == "watch",
                    onClick = { viewModel.updateSettings { cur -> cur.copy(shortsRedirectMode = "watch") } },
                    label = { Text("Shorts-Link → Player") }
                )
            }
            ToggleSetting("Startseiten-Limit aktiv", "Stoppt Endlos-Scrollen", s.enableHomeVideoLimit) {
                viewModel.updateSettings { cur -> cur.copy(enableHomeVideoLimit = it) }
            }
            NumberStepRow("Startseiten-Video-Limit", s.homeVideoLimit, min = 5, max = 200, step = 5) { v ->
                viewModel.updateSettings { cur -> cur.copy(homeVideoLimit = v) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = s.defaultHomeTab == "auto",
                    onClick = { viewModel.updateSettings { cur -> cur.copy(defaultHomeTab = "auto") } },
                    label = { Text("Start: Auto") }
                )
                FilterChip(
                    selected = s.defaultHomeTab == "local_subs",
                    onClick = { viewModel.updateSettings { cur -> cur.copy(defaultHomeTab = "local_subs") } },
                    label = { Text("Start: Abos") }
                )
                FilterChip(
                    selected = s.defaultHomeTab == "trending",
                    onClick = { viewModel.updateSettings { cur -> cur.copy(defaultHomeTab = "trending") } },
                    label = { Text("Start: Trends") }
                )
            }
            ToggleSetting("Wunsch-Kanäle anzeigen", "Nur ungeschaute Videos ganz oben", s.enableChannelInfusion) {
                viewModel.updateSettings { cur -> cur.copy(enableChannelInfusion = it) }
            }
            NumberStepRow("Wunsch-Kanäle: Max. Videos", s.infusionMaxVideos, min = 1, max = 30, step = 1) { v ->
                viewModel.updateSettings { cur -> cur.copy(infusionMaxVideos = v) }
            }
            NumberStepRow("Max. Videos pro Kanal", s.infusionMaxPerChannel, min = 1, max = 15, step = 1) { v ->
                viewModel.updateSettings { cur -> cur.copy(infusionMaxPerChannel = v) }
            }
            NumberStepRow("Auto-Markieren (Sek., 0=aus)", s.infusionAutoMarkSeconds, min = 0, max = 300, step = 5) { v ->
                viewModel.updateSettings { cur -> cur.copy(infusionAutoMarkSeconds = v) }
            }
            NumberStepRow("Kanal-Cache (Minuten)", s.infusionCacheMinutes, min = 5, max = 360, step = 5) { v ->
                viewModel.updateSettings { cur -> cur.copy(infusionCacheMinutes = v) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = s.infusionSortMode == "newest",
                    onClick = { viewModel.updateSettings { cur -> cur.copy(infusionSortMode = "newest") } },
                    label = { Text("Neueste zuerst") }
                )
                FilterChip(
                    selected = s.infusionSortMode == "roundrobin",
                    onClick = { viewModel.updateSettings { cur -> cur.copy(infusionSortMode = "roundrobin") } },
                    label = { Text("Round-Robin") }
                )
            }
            OutlinedButton(onClick = { viewModel.resetWatchedList() }) {
                Text("Lokale Gesehen-Liste leeren")
            }
            HorizontalDivider(Modifier.padding(top = 8.dp))
        }

        item {
            SectionTitle("SponsorBlock-Lite")
            ToggleSetting("SponsorBlock aktivieren", "Farbige Segmente von sponsor.ajay.app", s.enableSponsorBlock) {
                viewModel.updateSettings { cur -> cur.copy(enableSponsorBlock = it) }
            }
            ToggleSetting("Automatisch überspringen", "Mit Zurück-Snackbar", s.sbAutoSkip) {
                viewModel.updateSettings { cur -> cur.copy(sbAutoSkip = it) }
            }
            ToggleSetting("Sponsor", "", s.sbCategories.sponsor) { v ->
                viewModel.updateSettings { cur -> cur.copy(sbCategories = cur.sbCategories.copy(sponsor = v)) }
            }
            ToggleSetting("Eigenwerbung / Merch", "", s.sbCategories.selfpromo) { v ->
                viewModel.updateSettings { cur -> cur.copy(sbCategories = cur.sbCategories.copy(selfpromo = v)) }
            }
            ToggleSetting("Abo- / Like-Erinnerung", "", s.sbCategories.interaction) { v ->
                viewModel.updateSettings { cur -> cur.copy(sbCategories = cur.sbCategories.copy(interaction = v)) }
            }
            ToggleSetting("Intro / Pause", "", s.sbCategories.intro) { v ->
                viewModel.updateSettings { cur -> cur.copy(sbCategories = cur.sbCategories.copy(intro = v)) }
            }
            ToggleSetting("Outro / Abspann", "", s.sbCategories.outro) { v ->
                viewModel.updateSettings { cur -> cur.copy(sbCategories = cur.sbCategories.copy(outro = v)) }
            }
            ToggleSetting("Vorschau / Rückblick", "", s.sbCategories.preview) { v ->
                viewModel.updateSettings { cur -> cur.copy(sbCategories = cur.sbCategories.copy(preview = v)) }
            }
            ToggleSetting("Nicht-Musik-Teil", "", s.sbCategories.music_offtopic) { v ->
                viewModel.updateSettings { cur -> cur.copy(sbCategories = cur.sbCategories.copy(music_offtopic = v)) }
            }
            HorizontalDivider(Modifier.padding(top = 8.dp))
        }

        item {
            SectionTitle("Lokale Blacklist")
            ToggleSetting("Blacklist aktivieren", "Kanäle & Titel-Schlagwörter ausblenden", s.enableBlacklist) {
                viewModel.updateSettings { cur -> cur.copy(enableBlacklist = it) }
            }
            ToggleSetting("Schnell-Block-Button auf Karten", "", s.enableBlacklistQuickBtn) {
                viewModel.updateSettings { cur -> cur.copy(enableBlacklistQuickBtn = it) }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = blChannelInput,
                    onValueChange = { blChannelInput = it },
                    placeholder = { Text("Kanal blockieren (@Handle/Name)") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                Button(onClick = {
                    viewModel.addBlacklistChannel(blChannelInput)
                    blChannelInput = ""
                }) { Text("+") }
            }
            state.blacklistChannels.forEach { ch ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(ch, style = MaterialTheme.typography.bodySmall)
                    OutlinedButton(onClick = { viewModel.removeBlacklistChannel(ch) }) { Text("×") }
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = blKeywordInput,
                    onValueChange = { blKeywordInput = it },
                    placeholder = { Text("Titel-Wort blockieren") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                Button(onClick = {
                    viewModel.addBlacklistKeyword(blKeywordInput)
                    blKeywordInput = ""
                }) { Text("+") }
            }
            state.blacklistKeywords.forEach { kw ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(kw, style = MaterialTheme.typography.bodySmall)
                    OutlinedButton(onClick = { viewModel.removeBlacklistKeyword(kw) }) { Text("×") }
                }
            }
            HorizontalDivider(Modifier.padding(top = 8.dp))
        }

        item {
            SectionTitle("Backup (Kompatibel mit PC-Userscript)")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    exportLauncher.launch("yt-aio-backup-${LocalDate.now()}.json")
                }) { Text("Export (.json)") }
                OutlinedButton(onClick = {
                    importLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                }) { Text("Import (.json)") }
            }
            Spacer(Modifier.height(6.dp))
            OutlinedButton(onClick = { viewModel.resetSettingsOnly() }) {
                Text("Einstellungen zurücksetzen")
            }
        }
    }
}

@Composable
private fun SectionTitle(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(bottom = 6.dp)
    )
}

@Composable
private fun ToggleSetting(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            if (subtitle.isNotBlank()) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun NumberStepRow(
    label: String,
    value: Int,
    min: Int,
    max: Int,
    step: Int,
    onChange: (Int) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedButton(onClick = { onChange((value - step).coerceAtLeast(min)) }) { Text("-") }
            Text(value.toString(), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
            OutlinedButton(onClick = { onChange((value + step).coerceAtMost(max)) }) { Text("+") }
        }
    }
}
