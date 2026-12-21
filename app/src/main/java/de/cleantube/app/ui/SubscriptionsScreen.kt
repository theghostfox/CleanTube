package de.cleantube.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Subscriptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.cleantube.app.model.LibraryData

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SubscriptionsScreen(state: CleanTubeUiState, library: LibraryData, viewModel: CleanTubeViewModel) {
    var managing by rememberSaveable { mutableStateOf(false) }
    var pulled by remember { mutableStateOf(false) }
    val local = state.subsFeed == Feeds.LOCAL_SUBS
    val feed = state.feed(state.subsFeed)
    if (!feed.loading && pulled) pulled = false

    PullToRefreshBox(
        isRefreshing = pulled && feed.loading,
        onRefresh = {
            pulled = true
            viewModel.loadFeed(state.subsFeed, force = true)
        },
        modifier = Modifier.fillMaxSize()
    ) {
        LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 20.dp)) {
            item(key = "title") {
                ScreenTitle("Abos") {
                    if (local) {
                        IconButton(onClick = { managing = true }) {
                            Icon(Icons.Outlined.Edit, contentDescription = "Abos verwalten")
                        }
                    }
                }
            }
            if (state.auth.isLoggedIn) {
                item(key = "chips") {
                    Row(
                        Modifier.padding(start = ScreenPadding, bottom = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        PillChip(local, "In der App", { viewModel.selectSubsFeed(Feeds.LOCAL_SUBS) })
                        PillChip(!local, "YouTube-Konto", { viewModel.selectSubsFeed(Feeds.YT_SUBS) })
                    }
                }
            }
            if (local && state.localSubscriptions.isNotEmpty()) {
                item(key = "channels") {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 10.dp),
                        modifier = Modifier.padding(bottom = 10.dp)
                    ) {
                        items(state.localSubscriptions, key = { it }) { key ->
                            val label = state.channelLabels[key.lowercase()]
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier
                                    .width(78.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { viewModel.openChannel(key) }
                                    .padding(vertical = 6.dp, horizontal = 4.dp)
                            ) {
                                Avatar(label?.avatarUrl.orEmpty(), label?.name ?: key, 54.dp)
                                Text(
                                    label?.name ?: key,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Palette.TextSoft,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(top = 5.dp)
                                )
                            }
                        }
                    }
                }
            }
            feedItems(state.subsFeed, feed, state, library, viewModel) {
                EmptyHint(
                    icon = Icons.Outlined.Subscriptions,
                    title = if (local) "Noch keine Abos" else "Keine neuen Videos",
                    text = if (local) {
                        "Abos funktionieren hier ganz ohne YouTube-Konto und bleiben auf deinem Gerät."
                    } else {
                        "In der Abo-Box deines Kontos ist gerade nichts zu finden."
                    },
                    actionLabel = if (local) "Kanal hinzufügen" else null,
                    onAction = { managing = true }
                )
            }
        }
    }

    if (managing) {
        ChannelManagerSheet(
            title = "Abos verwalten",
            text = "Abos liegen nur auf deinem Gerät.",
            keys = state.localSubscriptions,
            state = state,
            onAdd = viewModel::addSubscription,
            onRemove = viewModel::removeSubscription,
            onOpen = {
                managing = false
                viewModel.openChannel(it)
            },
            onDismiss = { managing = false },
            extra = {
                if (state.savedChannels.any { !state.isSubscribed(it) }) {
                    TextButton(
                        onClick = viewModel::copyWishChannelsToSubscriptions,
                        modifier = Modifier.padding(horizontal = 10.dp)
                    ) { Text("Wunsch-Kanäle übernehmen") }
                }
            }
        )
    }
}

/** Kanäle hinzufügen und entfernen – für Abos und Wunsch-Kanäle gleich. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChannelManagerSheet(
    title: String,
    text: String,
    keys: List<String>,
    state: CleanTubeUiState,
    onAdd: (String) -> Unit,
    onRemove: (String) -> Unit,
    onOpen: (String) -> Unit,
    onDismiss: () -> Unit,
    extra: @Composable () -> Unit = {}
) {
    var input by rememberSaveable { mutableStateOf("") }
    val submit = {
        if (input.isNotBlank()) {
            onAdd(input)
            input = ""
        }
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = Palette.Card,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        LazyColumn(Modifier.navigationBarsPadding().imePadding(), contentPadding = PaddingValues(bottom = 14.dp)) {
            item {
                Column(Modifier.padding(horizontal = 22.dp)) {
                    Text(title, style = MaterialTheme.typography.titleLarge)
                    MetaText(text, Modifier.padding(top = 3.dp, bottom = 12.dp))
                    OutlinedTextField(
                        value = input,
                        onValueChange = { input = it },
                        label = { Text("@Handle oder Kanal-Link") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.None,
                            imeAction = ImeAction.Done
                        ),
                        keyboardActions = KeyboardActions(onDone = { submit() }),
                        trailingIcon = {
                            IconButton(onClick = submit, enabled = input.isNotBlank()) {
                                Icon(Icons.Outlined.Add, contentDescription = "Hinzufügen")
                            }
                        },
                        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
                    )
                }
                extra()
            }
            items(keys, key = { it }) { key ->
                val label = state.channelLabels[key.lowercase()]
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpen(key) }
                        .heightIn(min = 56.dp)
                        .padding(start = 22.dp, end = 10.dp)
                ) {
                    Avatar(label?.avatarUrl.orEmpty(), label?.name ?: key)
                    Spacer(Modifier.width(13.dp))
                    Text(
                        label?.name ?: key,
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = { onRemove(key) }) {
                        Icon(Icons.Outlined.Close, contentDescription = "Entfernen", tint = Palette.Muted)
                    }
                }
            }
        }
    }
}
