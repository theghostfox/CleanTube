package de.cleantube.app.ui

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.PlaylistAdd
import androidx.compose.material.icons.automirrored.outlined.PlaylistPlay
import androidx.compose.material.icons.automirrored.outlined.QueueMusic
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.cleantube.app.data.isInWatchLater
import de.cleantube.app.model.LibraryData
import de.cleantube.app.model.VideoCardItem

fun shareVideo(context: Context, videoId: String, title: String) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, title)
        putExtra(Intent.EXTRA_TEXT, "https://youtu.be/$videoId")
    }
    context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VideoMenuSheet(menu: VideoMenu, state: CleanTubeUiState, library: LibraryData, viewModel: CleanTubeViewModel) {
    val context = LocalContext.current
    val video = menu.video

    @Composable
    fun entry(icon: ImageVector, label: String, tint: Color = Palette.Text, action: () -> Unit) {
        SheetRow(icon, label, tint) {
            viewModel.closeMenu()
            action()
        }
    }

    ModalBottomSheet(
        onDismissRequest = viewModel::closeMenu,
        containerColor = Palette.Card,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 10.dp)) {
            Text(
                text = video.title,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 22.dp)
            )
            MetaText(video.channelName, Modifier.padding(start = 22.dp, end = 22.dp, top = 2.dp, bottom = 10.dp))
            HorizontalDivider(color = Palette.Line)

            entry(Icons.AutoMirrored.Outlined.PlaylistPlay, "Als Nächstes abspielen") {
                viewModel.watch.enqueue(video, first = true)
            }
            entry(Icons.AutoMirrored.Outlined.QueueMusic, "Zur Warteschlange") {
                viewModel.watch.enqueue(video, first = false)
            }
            entry(
                Icons.Outlined.Schedule,
                if (library.isInWatchLater(video.videoId)) "Aus „Später ansehen“ entfernen" else "Später ansehen"
            ) { viewModel.toggleWatchLater(video) }
            entry(Icons.AutoMirrored.Outlined.PlaylistAdd, "In Playlist speichern") { viewModel.pickPlaylistFor(video) }
            if (video.channelKey.isNotBlank()) {
                entry(Icons.Outlined.AccountCircle, "Kanal ansehen") {
                    viewModel.openChannel(video.channelKey, video.channelName, video.channelAvatarUrl)
                }
            }
            entry(Icons.Outlined.Share, "Teilen") { shareVideo(context, video.videoId, video.title) }

            when (val source = menu.source) {
                MenuSource.WishChannels ->
                    entry(Icons.Outlined.Check, "Als gesehen markieren") { viewModel.markWatched(video) }
                MenuSource.History ->
                    entry(Icons.Outlined.DeleteOutline, "Aus dem Verlauf entfernen") {
                        viewModel.removeFromHistory(video.videoId)
                    }
                is MenuSource.InPlaylist ->
                    entry(Icons.Outlined.DeleteOutline, "Aus der Playlist entfernen") {
                        viewModel.removeFromPlaylist(source.playlistId, video.videoId)
                    }
                MenuSource.WatchLater, MenuSource.Default -> Unit
            }
            if (state.settings.enableBlacklist && state.settings.enableBlacklistQuickBtn && video.channelName.isNotBlank()) {
                entry(Icons.Outlined.Block, "Kanal ausblenden", Palette.Danger) {
                    viewModel.blockChannel(video.channelName)
                }
            }
        }
    }
}

@Composable
fun SheetRow(icon: ImageVector, label: String, tint: Color = Palette.Text, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .heightIn(min = 50.dp)
            .padding(horizontal = 22.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(18.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge, color = tint)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaylistPickerSheet(video: VideoCardItem, library: LibraryData, viewModel: CleanTubeViewModel) {
    var naming by remember { mutableStateOf(false) }
    val close = { viewModel.pickPlaylistFor(null) }

    if (naming) {
        NameDialog("Neue Playlist", "", "Anlegen", onDismiss = close) { name ->
            viewModel.createPlaylist(name, video)
            close()
        }
        return
    }
    ModalBottomSheet(onDismissRequest = close, containerColor = Palette.Card) {
        Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 10.dp)) {
            Text(
                "In Playlist speichern",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(start = 22.dp, end = 22.dp, bottom = 8.dp)
            )
            SheetRow(Icons.AutoMirrored.Outlined.PlaylistAdd, "Neue Playlist", Palette.Accent) { naming = true }
            library.playlists.forEach { pl ->
                val contained = pl.videos.any { it.videoId == video.videoId }
                SheetRow(
                    icon = if (contained) Icons.Outlined.Check else Icons.AutoMirrored.Outlined.PlaylistPlay,
                    label = "${pl.name} (${pl.videos.size})"
                ) {
                    if (contained) viewModel.removeFromPlaylist(pl.id, video.videoId)
                    else viewModel.addToPlaylist(pl.id, video)
                    close()
                }
            }
        }
    }
}

@Composable
fun NameDialog(title: String, initial: String, confirm: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var name by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Palette.Card,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                singleLine = true,
                label = { Text("Name") }
            )
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank(), onClick = { onConfirm(name) }) { Text(confirm) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } }
    )
}
