package de.cleantube.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.FastForward
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.OndemandVideo
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.SaveAlt
import androidx.compose.material.icons.outlined.SmartDisplay
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import de.cleantube.app.BuildConfig
import de.cleantube.app.model.AppSettings
import de.cleantube.app.model.LibraryData
import de.cleantube.app.model.SponsorBlockCategories
import java.time.LocalDate

@Composable
fun SettingsScreen(state: CleanTubeUiState, library: LibraryData, viewModel: CleanTubeViewModel) {
    val page = state.settingsPage
    val set: ((AppSettings) -> AppSettings) -> Unit = viewModel::updateSettings
    // Eigener Scrollzustand je Unterseite
    androidx.compose.runtime.key(page) {
        Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            if (page == null) {
                Overview(state, viewModel::openSettingsPage)
                return@Column
            }
            ScreenTitle(page.title, onBack = { viewModel.openSettingsPage(null) })
            when (page) {
                SettingsPage.PLAYBACK -> Playback(state.settings, set)
                SettingsPage.HOME -> Home(state.settings, set)
                SettingsPage.WATCH_PAGE -> WatchPage(state.settings, set)
                SettingsPage.SPONSORBLOCK -> SponsorBlock(state.settings, set)
                SettingsPage.FILTER -> Filter(state, set, viewModel)
                SettingsPage.HISTORY -> HistorySettings(state.settings, library, set, viewModel)
                SettingsPage.BACKUP -> Backup(viewModel)
                SettingsPage.ACCOUNT -> Account(state, viewModel)
            }
        }
    }
}

@Composable
private fun Overview(state: CleanTubeUiState, open: (SettingsPage) -> Unit) {
    val s = state.settings
    ScreenTitle("Optionen")
    Group {
        NavRow(Icons.Outlined.OndemandVideo, SettingsPage.PLAYBACK, "Bis ${qualityLabel(s.defaultQuality)}, ${if (s.enableForceOriginalAudio) "Originalton" else "beste Tonspur"}", open)
        NavRow(Icons.Outlined.SmartDisplay, SettingsPage.WATCH_PAGE, "Datum, Dislikes, Transkript, Kommentare", open)
        NavRow(Icons.Outlined.FastForward, SettingsPage.SPONSORBLOCK, if (s.enableSponsorBlock) "An" else "Aus", open)
    }
    Group {
        NavRow(Icons.Outlined.Home, SettingsPage.HOME, "${state.savedChannels.size} angepinnt, ${if (s.enableHomeVideoLimit) "höchstens ${s.homeVideoLimit} Videos" else "ohne Limit"}", open)
        NavRow(Icons.Outlined.Block, SettingsPage.FILTER, "Shorts ${if (s.enableRemoveShorts) "aus" else "an"}, ${state.blacklistChannels.size} Kanäle und ${state.blacklistKeywords.size} Wörter geblockt", open)
    }
    Group {
        NavRow(Icons.Outlined.History, SettingsPage.HISTORY, if (s.enableHistory) "Wird auf diesem Gerät gespeichert" else "Ausgeschaltet", open)
        NavRow(Icons.Outlined.SaveAlt, SettingsPage.BACKUP, "Sichern und wiederherstellen", open)
        NavRow(Icons.Outlined.AccountCircle, SettingsPage.ACCOUNT, if (state.auth.isLoggedIn) "Angemeldet" else "Anonym unterwegs", open)
    }
    Text(
        "CleanTube ${BuildConfig.VERSION_NAME}",
        style = MaterialTheme.typography.bodySmall,
        color = Palette.Muted,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(top = 16.dp)
    )
}

private val qualities = listOf(
    "highest" to "Maximum", "hd2160" to "4K", "hd1440" to "1440p", "hd1080" to "1080p", "hd720" to "720p", "large" to "480p"
)

private fun qualityLabel(id: String) = qualities.firstOrNull { it.first == id }?.second ?: "1080p"

@Composable
private fun Playback(s: AppSettings, set: ((AppSettings) -> AppSettings) -> Unit) {
    Group("Bild") {
        ToggleRow("Feste Auflösung", "Sonst wählt die App höchstens 1080p", s.enableDefaultQuality) { v -> set { it.copy(enableDefaultQuality = v) } }
        if (s.enableDefaultQuality) {
            Options("Höchstens", qualities, s.defaultQuality) { v -> set { it.copy(defaultQuality = v) } }
        }
    }
    Group("Ton") {
        ToggleRow("Immer Originalton", "Keine automatisch übersetzten Stimmen", s.enableForceOriginalAudio) { v -> set { it.copy(enableForceOriginalAudio = v) } }
    }
    Group("Ablauf") {
        ToggleRow("An letzter Stelle fortsetzen", "Braucht den Verlauf", s.enableResume) { v -> set { it.copy(enableResume = v) } }
        ToggleRow("Autoplay", "Nach dem Video folgt ein Vorschlag. Die Warteschlange läuft unabhängig davon.", s.enableAutoplay) { v -> set { it.copy(enableAutoplay = v) } }
        ToggleRow("Restzeit und Uhrzeit am Ende", "Rechnet das Tempo mit ein", s.enableRemainingTime) { v -> set { it.copy(enableRemainingTime = v) } }
    }
}

@Composable
private fun WatchPage(s: AppSettings, set: ((AppSettings) -> AppSettings) -> Unit) {
    Group("Angaben") {
        ToggleRow("Genaues Upload-Datum", "19.12.2026 statt „vor 2 Tagen“", s.enableExactUploadDate) { v -> set { it.copy(enableExactUploadDate = v) } }
        ToggleRow("Dislikes anzeigen", "Schätzung von Return YouTube Dislike", s.enableRYD) { v -> set { it.copy(enableRYD = v) } }
    }
    Group("Knöpfe") {
        ToggleRow("Kanal anpinnen", "Direkt unter dem Video", s.enableWatchPageChannelBtn) { v -> set { it.copy(enableWatchPageChannelBtn = v) } }
        ToggleRow("Transkript kopieren", "Als Text für KI-Programme", s.enableTranscriptCopy) { v -> set { it.copy(enableTranscriptCopy = v) } }
        if (s.enableTranscriptCopy) {
            ToggleRow("Zeitangaben im Transkript", "[MM:SS] vor jedem Absatz", s.transcriptIncludeTimestamps) { v -> set { it.copy(transcriptIncludeTimestamps = v) } }
        }
    }
    Group("Querformat") {
        ToggleRow("Kommentare neben dem Video", "", s.enableSidebarComments) { v -> set { it.copy(enableSidebarComments = v) } }
    }
}

@Composable
private fun Home(s: AppSettings, set: ((AppSettings) -> AppSettings) -> Unit) {
    Group("Startseite") {
        Options(
            "Unter „Für dich“ zeigen",
            listOf("auto" to "Automatisch", "local_subs" to "Abos", "trending" to "Entdecken"),
            s.defaultHomeTab
        ) { v -> set { it.copy(defaultHomeTab = v) } }
        ToggleRow("Kompakte Listen", "Kleine Vorschaubilder, mehr Videos auf einen Blick", s.compactFeed) { v -> set { it.copy(compactFeed = v) } }
        ToggleRow("Videos begrenzen", "Kein endloses Scrollen", s.enableHomeVideoLimit) { v -> set { it.copy(enableHomeVideoLimit = v) } }
        if (s.enableHomeVideoLimit) {
            StepRow("Höchstens", s.homeVideoLimit, 5, 200, 5, " Videos") { v -> set { it.copy(homeVideoLimit = v) } }
        }
    }
    Group("Wunsch-Kanäle") {
        ToggleRow("Auf der Startseite zeigen", "Ungesehene Videos ganz oben", s.enableChannelInfusion) { v -> set { it.copy(enableChannelInfusion = v) } }
        if (s.enableChannelInfusion) {
            Options("Reihenfolge", listOf("newest" to "Neueste zuerst", "roundrobin" to "Kanäle abwechselnd"), s.infusionSortMode) { v -> set { it.copy(infusionSortMode = v) } }
            StepRow("Videos insgesamt", s.infusionMaxVideos, 1, 30, 1) { v -> set { it.copy(infusionMaxVideos = v) } }
            StepRow("Videos pro Kanal", s.infusionMaxPerChannel, 1, 15, 1) { v -> set { it.copy(infusionMaxPerChannel = v) } }
            StepRow("Als gesehen markieren nach", s.infusionAutoMarkSeconds, 0, 300, 5, " s", zero = "Nie") { v -> set { it.copy(infusionAutoMarkSeconds = v) } }
        }
    }
    Group("Aktualisierung") {
        StepRow("Kanäle neu laden nach", s.infusionCacheMinutes, 5, 360, 5, " Min.") { v -> set { it.copy(infusionCacheMinutes = v) } }
    }
}

@Composable
private fun SponsorBlock(s: AppSettings, set: ((AppSettings) -> AppSettings) -> Unit) {
    fun cat(change: (SponsorBlockCategories) -> SponsorBlockCategories) = set { it.copy(sbCategories = change(it.sbCategories)) }
    Group {
        ToggleRow("SponsorBlock verwenden", "Markiert Werbung in der Zeitleiste (Daten: sponsor.ajay.app)", s.enableSponsorBlock) { v -> set { it.copy(enableSponsorBlock = v) } }
        if (s.enableSponsorBlock) {
            ToggleRow("Automatisch überspringen", "Mit „Zurück“ geht es wieder an die Stelle", s.sbAutoSkip) { v -> set { it.copy(sbAutoSkip = v) } }
        }
    }
    if (s.enableSponsorBlock) {
        val c = s.sbCategories
        Group("Was erkannt wird") {
            ToggleRow("Sponsor", "", c.sponsor) { v -> cat { it.copy(sponsor = v) } }
            ToggleRow("Eigenwerbung und Merch", "", c.selfpromo) { v -> cat { it.copy(selfpromo = v) } }
            ToggleRow("Abo- und Like-Erinnerung", "", c.interaction) { v -> cat { it.copy(interaction = v) } }
            ToggleRow("Intro und Pausen", "", c.intro) { v -> cat { it.copy(intro = v) } }
            ToggleRow("Abspann", "", c.outro) { v -> cat { it.copy(outro = v) } }
            ToggleRow("Vorschau und Rückblick", "", c.preview) { v -> cat { it.copy(preview = v) } }
            ToggleRow("Teile ohne Musik", "In Musikvideos", c.music_offtopic) { v -> cat { it.copy(music_offtopic = v) } }
        }
    }
}

@Composable
private fun Filter(state: CleanTubeUiState, set: ((AppSettings) -> AppSettings) -> Unit, viewModel: CleanTubeViewModel) {
    val s = state.settings
    Group("Shorts") {
        ToggleRow("Shorts entfernen", "Aus Feeds, Suche und Vorschlägen", s.enableRemoveShorts) { v -> set { it.copy(enableRemoveShorts = v) } }
        if (s.enableRemoveShorts) {
            Options("Geteilter Shorts-Link öffnet", listOf("home" to "Startseite", "watch" to "Player"), s.shortsRedirectMode) { v -> set { it.copy(shortsRedirectMode = v) } }
        }
    }
    Group("Blockieren") {
        ToggleRow("Kanäle und Wörter ausblenden", "", s.enableBlacklist) { v -> set { it.copy(enableBlacklist = v) } }
        if (s.enableBlacklist) {
            ToggleRow("„Kanal ausblenden“ im ⋮-Menü", "", s.enableBlacklistQuickBtn) { v -> set { it.copy(enableBlacklistQuickBtn = v) } }
        }
    }
    if (s.enableBlacklist) {
        Group("Geblockte Kanäle") { EditableList("Name oder @Handle", state.blacklistChannels, viewModel::blockChannel, viewModel::unblockChannel) }
        Group("Geblockte Wörter im Titel") { EditableList("Wort", state.blacklistKeywords, viewModel::blockKeyword, viewModel::unblockKeyword) }
    }
}

@Composable
private fun HistorySettings(
    s: AppSettings,
    library: LibraryData,
    set: ((AppSettings) -> AppSettings) -> Unit,
    viewModel: CleanTubeViewModel
) {
    Group {
        ToggleRow("Verlauf führen", "Merkt sich Videos, Wiedergabeposition und Suchbegriffe – nur auf diesem Gerät", s.enableHistory) { v -> set { it.copy(enableHistory = v) } }
    }
    Group("Aufräumen") {
        ActionRow("Verlauf löschen", "${library.history.size} Videos", viewModel::clearHistory)
        ActionRow("Suchverlauf löschen", "${library.searchHistory.size} Suchbegriffe", viewModel::clearSearchHistory)
        ActionRow("Gesehen-Liste leeren", "Bereits gesehene Videos der Wunsch-Kanäle erscheinen wieder", viewModel::resetWatchedList)
    }
}

@Composable
private fun Backup(viewModel: CleanTubeViewModel) {
    val context = LocalContext.current
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            val out = requireNotNull(context.contentResolver.openOutputStream(uri, "wt"))
            out.use { it.write(viewModel.exportBackupJson().toByteArray(Charsets.UTF_8)) }
        }
            .onSuccess { viewModel.showNotice("Backup gespeichert") }
            .onFailure { viewModel.showNotice("Das Backup konnte nicht gespeichert werden.") }
    }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val raw = runCatching {
            requireNotNull(context.contentResolver.openInputStream(uri)).bufferedReader().use { it.readText() }
        }.getOrNull()
        if (raw == null) viewModel.showNotice("Die Datei lässt sich nicht lesen.") else viewModel.importBackupJson(raw)
    }
    Group {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                "Enthält Einstellungen, Kanäle, Verlauf, „Später ansehen“ und Playlists. " +
                    "Deine YouTube-Anmeldung ist nicht dabei. Die Datei passt auch zum Userscript am PC.",
                style = MaterialTheme.typography.bodyMedium,
                color = Palette.TextSoft
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = { export.launch("yt-aio-backup-${LocalDate.now()}.json") }) { Text("Backup speichern") }
                OutlinedButton(onClick = { import.launch(arrayOf("application/json", "text/plain", "*/*")) }) { Text("Einspielen") }
            }
        }
    }
    Group {
        ActionRow("Einstellungen zurücksetzen", "Kanäle und Bibliothek bleiben erhalten", viewModel::resetSettings)
    }
}

@Composable
private fun Account(state: CleanTubeUiState, viewModel: CleanTubeViewModel) {
    Group {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                if (state.auth.isLoggedIn) {
                    "Du bist angemeldet. „Für dich“ zeigt die Empfehlungen deines Kontos, der Reiter „Abos“ auch deine YouTube-Abos."
                } else {
                    "Alles funktioniert ohne Konto. Mit Anmeldung kommen deine YouTube-Empfehlungen und Konto-Abos dazu."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = Palette.TextSoft
            )
            if (state.auth.isLoggedIn) {
                OutlinedButton(onClick = viewModel::logout) { Text("Abmelden") }
            } else {
                Button(onClick = { viewModel.openLoginDialog(true) }) { Text("Bei YouTube anmelden") }
            }
        }
    }
}

// --- Bausteine ---
@Composable
private fun Group(title: String? = null, content: @Composable ColumnScope.() -> Unit) {
    if (title != null) {
        Text(
            title,
            style = MaterialTheme.typography.labelLarge,
            color = Palette.Muted,
            modifier = Modifier.padding(start = 32.dp, top = 14.dp, bottom = 4.dp)
        )
    }
    Column(
        Modifier
            .padding(horizontal = ScreenPadding, vertical = 6.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(Palette.Card)
            .padding(vertical = 4.dp),
        content = content
    )
}

@Composable
private fun NavRow(icon: ImageVector, page: SettingsPage, summary: String, open: (SettingsPage) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable { open(page) }
            .heightIn(min = 62.dp)
            .padding(horizontal = 16.dp, vertical = 9.dp)
    ) {
        Icon(icon, contentDescription = null, tint = Palette.Accent, modifier = Modifier.size(23.dp))
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(page.title, style = MaterialTheme.typography.titleSmall)
            MetaText(summary)
        }
        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null, tint = Palette.Muted)
    }
}

@Composable
private fun ToggleRow(title: String, text: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Switch, onValueChange = onChange)
            .heightIn(min = 56.dp)
            .padding(horizontal = 16.dp, vertical = 7.dp)
    ) {
        Column(Modifier.weight(1f).padding(end = 14.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            MetaText(text, maxLines = 4)
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
private fun ActionRow(title: String, text: String, onClick: () -> Unit) {
    Column(
        verticalArrangement = Arrangement.Center,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .heightIn(min = 56.dp)
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        MetaText(text, maxLines = 3)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Options(title: String, options: List<Pair<String, String>>, selected: String, onSelect: (String) -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(bottom = 8.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEach { (id, label) -> PillChip(selected == id, label, { onSelect(id) }) }
        }
    }
}

@Composable
private fun StepRow(
    title: String,
    value: Int,
    min: Int,
    max: Int,
    step: Int,
    unit: String = "",
    zero: String? = null,
    onChange: (Int) -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 16.dp, end = 10.dp)
    ) {
        Text(title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        FilledTonalIconButton(onClick = { onChange((value - step).coerceAtLeast(min)) }, enabled = value > min) {
            Icon(Icons.Outlined.Remove, contentDescription = "$title verringern")
        }
        Text(
            if (value == 0 && zero != null) zero else "$value$unit",
            style = MaterialTheme.typography.labelLarge,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(min = 62.dp)
        )
        FilledTonalIconButton(onClick = { onChange((value + step).coerceAtMost(max)) }, enabled = value < max) {
            Icon(Icons.Outlined.Add, contentDescription = "$title erhöhen")
        }
    }
}

@Composable
private fun EditableList(label: String, values: List<String>, onAdd: (String) -> Unit, onRemove: (String) -> Unit) {
    var input by rememberSaveable { mutableStateOf("") }
    val submit = {
        if (input.isNotBlank()) {
            onAdd(input)
            input = ""
        }
    }
    OutlinedTextField(
        value = input,
        onValueChange = { input = it },
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { submit() }),
        trailingIcon = {
            IconButton(onClick = submit, enabled = input.isNotBlank()) {
                Icon(Icons.Outlined.Add, contentDescription = "Hinzufügen")
            }
        },
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
    )
    values.forEach { value ->
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp)
        ) {
            Text(value, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            IconButton(onClick = { onRemove(value) }) {
                Icon(Icons.Outlined.Close, contentDescription = "$value wieder zulassen", tint = Palette.Muted)
            }
        }
    }
}
