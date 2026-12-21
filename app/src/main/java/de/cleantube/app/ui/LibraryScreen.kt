package de.cleantube.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.PlaylistAdd
import androidx.compose.material.icons.automirrored.outlined.PlaylistPlay
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.cleantube.app.data.fraction
import de.cleantube.app.data.isFinished
import de.cleantube.app.data.resumePositionMs
import de.cleantube.app.model.HistoryEntry
import de.cleantube.app.model.LibraryData
import de.cleantube.app.model.Playlist
import de.cleantube.app.model.VideoCardItem
import de.cleantube.app.util.Formatters

@Composable
fun LibraryScreen(state: CleanTubeUiState, library: LibraryData, viewModel: CleanTubeViewModel) {
    val open = library.playlists.firstOrNull { it.id == state.openPlaylistId }
    if (open != null) {
        PlaylistScreen(open, state, library, viewModel)
        return
    }
    var query by rememberSaveable { mutableStateOf("") }
    var naming by rememberSaveable { mutableStateOf(false) }

    LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 20.dp)) {
        item(key = "title") {
            ScreenTitle("Bibliothek") {
                if (state.librarySection == LibrarySection.HISTORY && library.history.isNotEmpty()) {
                    IconButton(onClick = viewModel::clearHistory) {
                        Icon(Icons.Outlined.DeleteOutline, contentDescription = "Verlauf löschen", tint = Palette.Muted)
                    }
                }
            }
        }
        item(key = "chips") {
            LazyRow(
                contentPadding = PaddingValues(horizontal = ScreenPadding),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(bottom = 12.dp)
            ) {
                item {
                    PillChip(state.librarySection == LibrarySection.HISTORY, "Verlauf", {
                        viewModel.selectLibrarySection(LibrarySection.HISTORY)
                    })
                }
                item {
                    PillChip(state.librarySection == LibrarySection.WATCH_LATER, "Später ansehen", {
                        viewModel.selectLibrarySection(LibrarySection.WATCH_LATER)
                    })
                }
                item {
                    PillChip(state.librarySection == LibrarySection.PLAYLISTS, "Playlists", {
                        viewModel.selectLibrarySection(LibrarySection.PLAYLISTS)
                    })
                }
            }
        }
        when (state.librarySection) {
            LibrarySection.HISTORY -> history(query, { query = it }, state, library, viewModel)
            LibrarySection.WATCH_LATER -> watchLater(state, library, viewModel)
            LibrarySection.PLAYLISTS -> playlists(library, viewModel) { naming = true }
        }
    }

    if (naming) {
        NameDialog("Neue Playlist", "", "Anlegen", onDismiss = { naming = false }) {
            naming = false
            viewModel.createPlaylist(it)
        }
    }
}

private fun LazyListScope.history(
    query: String,
    onQuery: (String) -> Unit,
    state: CleanTubeUiState,
    library: LibraryData,
    viewModel: CleanTubeViewModel
) {
    if (library.history.isEmpty()) {
        item(key = "emptyHistory") {
            if (state.settings.enableHistory) {
                EmptyHint(
                    Icons.Outlined.History,
                    "Noch kein Verlauf",
                    "Angesehene Videos erscheinen hier – mit der Stelle, an der du aufgehört hast. Alles bleibt auf deinem Gerät."
                )
            } else {
                EmptyHint(
                    Icons.Outlined.History,
                    "Verlauf ist ausgeschaltet",
                    "Ohne Verlauf merkt sich die App auch keine Wiedergabeposition.",
                    actionLabel = "Einschalten",
                    onAction = { viewModel.updateSettings { it.copy(enableHistory = true) } }
                )
            }
        }
        return
    }
    item(key = "historySearch") {
        SearchField(query, onQuery, "Verlauf durchsuchen", Modifier.padding(horizontal = ScreenPadding))
    }
    val hits = library.history.filter {
        query.isBlank() || it.video.title.contains(query.trim(), true) || it.video.channelName.contains(query.trim(), true)
    }
    if (hits.isEmpty()) {
        item(key = "noHits") { EmptyHint(Icons.Outlined.Search, "Nichts gefunden", "Im Verlauf passt nichts zu „$query“.") }
    }
    hits.groupBy { Formatters.dayLabel(it.watchedAt) }.forEach { (day, entries) ->
        item(key = "day_$day") { SectionHeader(day, Modifier.padding(top = 8.dp)) }
        items(entries, key = { "h_${it.video.videoId}" }) { entry ->
            VideoRow(
                video = entry.video,
                exactDate = state.settings.enableExactUploadDate,
                progress = if (entry.isFinished) 1f else entry.fraction,
                note = historyNote(entry),
                onClick = { viewModel.openVideo(entry.video) },
                onMenu = { viewModel.openMenu(entry.video, MenuSource.History) }
            )
        }
    }
}

private fun historyNote(entry: HistoryEntry): String? = when {
    entry.isFinished -> "Angesehen"
    entry.resumePositionMs == 0L -> null
    entry.fraction >= 0.5f -> remainingLabel(entry, short = false)
    else -> "Bei ${Formatters.formatDurationHMS(entry.positionMs / 1000)} fortsetzen"
}

private fun LazyListScope.watchLater(state: CleanTubeUiState, library: LibraryData, viewModel: CleanTubeViewModel) {
    if (library.watchLater.isEmpty()) {
        item(key = "emptyLater") {
            EmptyHint(
                Icons.Outlined.Schedule,
                "Nichts vorgemerkt",
                "Über ⋮ an jedem Video kannst du es für später merken."
            )
        }
        return
    }
    item(key = "laterPlay") { PlayAllRow(library.watchLater, viewModel) }
    items(library.watchLater, key = { "l_${it.videoId}" }) { video ->
        VideoRow(
            video = video,
            exactDate = state.settings.enableExactUploadDate,
            progress = library.progressOf(video.videoId),
            onClick = { viewModel.openVideo(video) },
            onMenu = { viewModel.openMenu(video, MenuSource.WatchLater) }
        )
    }
}

private fun LazyListScope.playlists(library: LibraryData, viewModel: CleanTubeViewModel, onCreate: () -> Unit) {
    if (library.playlists.isEmpty()) {
        item(key = "emptyPlaylists") {
            EmptyHint(
                Icons.AutoMirrored.Outlined.PlaylistPlay,
                "Noch keine Playlists",
                "Sammle Videos zu einem Thema und spiele sie am Stück ab.",
                actionLabel = "Playlist anlegen",
                onAction = onCreate
            )
        }
        return
    }
    item(key = "newPlaylist") {
        SheetRow(Icons.AutoMirrored.Outlined.PlaylistAdd, "Neue Playlist", Palette.Accent, onCreate)
    }
    items(library.playlists, key = { it.id }) { playlist ->
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { viewModel.openPlaylist(playlist.id) }
                .padding(horizontal = ScreenPadding, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Thumbnail(
                url = playlist.videos.firstOrNull()?.thumbnailUrl.orEmpty(),
                modifier = Modifier.size(width = 148.dp, height = 84.dp)
            )
            Spacer(Modifier.width(12.dp))
            Column {
                Text(
                    playlist.name,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                MetaText(videoCount(playlist.videos.size), Modifier.padding(top = 3.dp))
            }
        }
    }
}

private fun videoCount(n: Int) = if (n == 1) "1 Video" else "$n Videos"

@Composable
private fun PlaylistScreen(
    playlist: Playlist,
    state: CleanTubeUiState,
    library: LibraryData,
    viewModel: CleanTubeViewModel
) {
    var renaming by rememberSaveable { mutableStateOf(false) }
    LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 20.dp)) {
        item(key = "title") {
            ScreenTitle(playlist.name, onBack = { viewModel.openPlaylist(null) }) {
                IconButton(onClick = { renaming = true }) {
                    Icon(Icons.Outlined.Edit, contentDescription = "Umbenennen")
                }
                IconButton(onClick = { viewModel.deletePlaylist(playlist.id) }) {
                    Icon(Icons.Outlined.DeleteOutline, contentDescription = "Playlist löschen")
                }
            }
        }
        if (playlist.videos.isEmpty()) {
            item(key = "empty") {
                EmptyHint(
                    Icons.AutoMirrored.Outlined.PlaylistAdd,
                    "Playlist ist leer",
                    "Über ⋮ an einem Video und „In Playlist speichern“ füllst du sie."
                )
            }
        } else {
            item(key = "play") { PlayAllRow(playlist.videos, viewModel) }
        }
        items(playlist.videos, key = { it.videoId }) { video ->
            VideoRow(
                video = video,
                exactDate = state.settings.enableExactUploadDate,
                progress = library.progressOf(video.videoId),
                onClick = { viewModel.openVideo(video) },
                onMenu = { viewModel.openMenu(video, MenuSource.InPlaylist(playlist.id)) }
            )
        }
    }
    if (renaming) {
        NameDialog("Playlist umbenennen", playlist.name, "Speichern", onDismiss = { renaming = false }) {
            renaming = false
            viewModel.renamePlaylist(playlist.id, it)
        }
    }
}

@Composable
private fun PlayAllRow(videos: List<VideoCardItem>, viewModel: CleanTubeViewModel) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = ScreenPadding, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        MetaText(videoCount(videos.size), Modifier.weight(1f))
        Button(onClick = { viewModel.watch.playAll(videos) }) {
            Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(6.dp))
            Text("Alle abspielen")
        }
    }
}

@Composable
fun SearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    keyboardOptions: androidx.compose.foundation.text.KeyboardOptions = androidx.compose.foundation.text.KeyboardOptions.Default,
    keyboardActions: androidx.compose.foundation.text.KeyboardActions = androidx.compose.foundation.text.KeyboardActions.Default
) {
    // Von außen gesetzter Text (übernommener Vorschlag) soll den Cursor ans Ende bringen, nicht an den Anfang
    var field by remember { mutableStateOf(TextFieldValue(value, TextRange(value.length))) }
    LaunchedEffect(value) {
        if (value != field.text) field = TextFieldValue(value, TextRange(value.length))
    }
    TextField(
        value = field,
        onValueChange = { new ->
            val textChanged = new.text != field.text
            field = new
            if (textChanged) onValueChange(new.text)
        },
        placeholder = { Text(placeholder, color = Palette.Muted, maxLines = 1) },
        singleLine = true,
        shape = RoundedCornerShape(14.dp),
        leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null, tint = Palette.Muted) },
        trailingIcon = {
            if (value.isNotEmpty()) {
                IconButton(onClick = { onValueChange("") }) {
                    Icon(Icons.Outlined.Close, contentDescription = "Eingabe löschen", tint = Palette.Muted)
                }
            } else {
                Box(Modifier)
            }
        },
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        colors = TextFieldDefaults.colors(
            focusedContainerColor = Palette.Chip,
            unfocusedContainerColor = Palette.Chip,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent
        ),
        modifier = modifier.fillMaxWidth()
    )
}
