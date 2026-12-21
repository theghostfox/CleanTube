package de.cleantube.app.ui

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.VideocamOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import de.cleantube.app.model.LibraryData
import de.cleantube.app.util.Formatters

@Composable
fun ChannelScreen(page: ChannelPageState, state: CleanTubeUiState, library: LibraryData, viewModel: CleanTubeViewModel) {
    val context = LocalContext.current
    var expanded by rememberSaveable(page.key) { mutableStateOf(false) }
    val header = page.header

    LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 20.dp)) {
        item(key = "title") {
            ScreenTitle(page.name, onBack = viewModel::closeChannel) {
                IconButton(onClick = {
                    val url = header?.url ?: Formatters.channelKeyToUrl(page.key)
                    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, url)
                    context.startActivity(Intent.createChooser(send, null))
                }) { Icon(Icons.Outlined.Share, contentDescription = "Kanal teilen") }
            }
        }
        if (!header?.bannerUrl.isNullOrBlank()) {
            item(key = "banner") {
                AsyncImage(
                    model = header?.bannerUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .padding(horizontal = ScreenPadding)
                        .fillMaxWidth()
                        .aspectRatio(5.6f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Palette.Card)
                )
            }
        }
        item(key = "header") {
            Column(Modifier.padding(horizontal = ScreenPadding, vertical = 14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Avatar(page.avatarUrl, page.name, 60.dp)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(page.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        MetaText(header?.let { Formatters.subscribers(it.subscriberCount) }.orEmpty())
                    }
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(top = 12.dp)
                ) {
                    SubscribeButton(state.isSubscribed(page.key)) { viewModel.toggleSubscription(page.key) }
                    if (state.settings.enableChannelInfusion) {
                        PillChip(
                            selected = state.isPinned(page.key),
                            label = if (state.isPinned(page.key)) "Angepinnt" else "Anpinnen",
                            onClick = { viewModel.toggleWishChannel(page.key) }
                        )
                    }
                }
                if (!header?.description.isNullOrBlank()) {
                    Text(
                        text = header?.description.orEmpty(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = Palette.Muted,
                        maxLines = if (expanded) Int.MAX_VALUE else 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 12.dp).clickable { expanded = !expanded }
                    )
                }
            }
        }
        if (header?.hasLiveTab == true) {
            item(key = "tabs") {
                Row(
                    Modifier.padding(start = ScreenPadding, bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    PillChip(!page.liveTab, "Videos", { viewModel.selectChannelTab(live = false) })
                    PillChip(page.liveTab, "Livestreams", { viewModel.selectChannelTab(live = true) })
                }
            }
        }
        items(page.videos, key = { it.videoId }) { video ->
            VideoRow(
                video = video,
                exactDate = state.settings.enableExactUploadDate,
                progress = library.progressOf(video.videoId),
                showChannel = false,
                onClick = { viewModel.openVideo(video) },
                onMenu = { viewModel.openMenu(video) }
            )
        }
        when {
            page.loading -> item(key = "loading") { LoadingRow() }
            page.error != null && !page.hasMore -> item(key = "error") {
                ErrorBox(page.error, {
                    if (header == null) viewModel.loadChannel() else viewModel.selectChannelTab(page.liveTab)
                })
            }
            page.hasMore -> item(key = "more") {
                LoadMore(page.videos.size, page.loadingMore, page.error, viewModel::loadMoreChannelVideos)
            }
            page.videos.isEmpty() -> item(key = "empty") {
                EmptyHint(Icons.Outlined.VideocamOff, "Keine Videos", "Hier gibt es im Moment nichts zu sehen.")
            }
        }
    }
}
