package de.cleantube.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.NorthWest
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.cleantube.app.model.ChannelCardItem
import de.cleantube.app.model.LibraryData
import de.cleantube.app.util.Formatters

@Composable
fun SearchScreen(state: CleanTubeUiState, library: LibraryData, viewModel: CleanTubeViewModel) {
    val search = state.search
    val focus = LocalFocusManager.current
    val requester = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (search.submitted == null) requester.requestFocus() }

    fun submit(query: String) {
        focus.clearFocus()
        viewModel.search(query)
    }

    Column(Modifier.fillMaxSize().imePadding()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = 4.dp, end = ScreenPadding, top = 8.dp, bottom = 8.dp)
        ) {
            IconButton(onClick = viewModel::closeSearch) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Suche schließen")
            }
            SearchField(
                value = search.query,
                onValueChange = viewModel::updateSearchQuery,
                placeholder = "YouTube durchsuchen",
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { submit(search.query) }),
                modifier = Modifier.weight(1f).focusRequester(requester)
            )
        }
        LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 20.dp)) {
            if (search.showsResults) results(state, library, viewModel) else suggestions(search, library, viewModel, ::submit)
        }
    }
}

private fun LazyListScope.suggestions(
    search: SearchState,
    library: LibraryData,
    viewModel: CleanTubeViewModel,
    submit: (String) -> Unit
) {
    val query = search.query.trim()
    val past = library.searchHistory.filter { query.isEmpty() || it.contains(query, ignoreCase = true) }
        .take(if (query.isEmpty()) 30 else 4)

    if (query.isEmpty() && past.isNotEmpty()) {
        item(key = "pastTitle") {
            SectionHeader("Zuletzt gesucht") {
                TextButton(onClick = viewModel::clearSearchHistory) { Text("Löschen", color = Palette.Muted) }
            }
        }
    }
    items(past, key = { "p_$it" }) { text ->
        SuggestionRow(Icons.Outlined.History, text, { submit(text) }) {
            IconButton(onClick = { viewModel.forgetSearch(text) }) {
                Icon(Icons.Outlined.Close, "Aus dem Suchverlauf entfernen", tint = Palette.Muted, modifier = Modifier.size(19.dp))
            }
        }
    }
    val fresh = search.suggestions.filter { s -> past.none { it.equals(s, ignoreCase = true) } }.distinct()
    items(fresh, key = { "s_$it" }) { text ->
        SuggestionRow(Icons.Outlined.Search, text, { submit(text) }) {
            IconButton(onClick = { viewModel.updateSearchQuery(text) }) {
                Icon(Icons.Outlined.NorthWest, "Ins Suchfeld übernehmen", tint = Palette.Muted, modifier = Modifier.size(19.dp))
            }
        }
    }
    if (query.isEmpty() && past.isEmpty()) {
        item(key = "searchHint") {
            EmptyHint(Icons.Outlined.Search, "Wonach suchst du?", "Du kannst auch einen YouTube-Link einfügen.")
        }
    }
}

@Composable
private fun SuggestionRow(icon: ImageVector, text: String, onClick: () -> Unit, trailing: @Composable () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .heightIn(min = 50.dp)
            .padding(start = 20.dp, end = 8.dp)
    ) {
        Icon(icon, contentDescription = null, tint = Palette.Muted, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(16.dp))
        Text(
            text,
            style = MaterialTheme.typography.bodyLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        trailing()
    }
}

private fun LazyListScope.results(state: CleanTubeUiState, library: LibraryData, viewModel: CleanTubeViewModel) {
    val search = state.search
    if (search.loading) {
        item(key = "loading") { LoadingRow() }
        return
    }
    if (search.videos.isEmpty() && search.channels.isEmpty() && !search.hasMore) {
        item(key = "none") {
            if (search.error != null) {
                ErrorBox(search.error, { viewModel.search() })
            } else {
                EmptyHint(Icons.Outlined.SearchOff, "Keine Treffer", "Zu „${search.submitted}“ wurde nichts gefunden.")
            }
        }
        return
    }
    items(search.channels, key = { "c_${it.key}" }) { channel ->
        ChannelRow(channel, state.isSubscribed(channel.key), { viewModel.toggleSubscription(channel.key) }) {
            viewModel.openChannel(channel.key, channel.name, channel.avatarUrl)
        }
    }
    items(search.videos, key = { "v_${it.videoId}" }) { video ->
        VideoRow(
            video = video,
            exactDate = state.settings.enableExactUploadDate,
            progress = library.progressOf(video.videoId),
            onClick = { viewModel.openVideo(video) },
            onMenu = { viewModel.openMenu(video) }
        )
    }
    if (search.hasMore) {
        item(key = "more") { LoadMore(search.videos.size, search.loadingMore, search.error, viewModel::loadMoreResults) }
    }
}

@Composable
private fun ChannelRow(channel: ChannelCardItem, subscribed: Boolean, onSubscribe: () -> Unit, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = ScreenPadding, vertical = 10.dp)
    ) {
        Avatar(channel.avatarUrl, channel.name, 52.dp)
        Spacer(Modifier.width(13.dp))
        Column(Modifier.weight(1f)) {
            Text(channel.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            MetaText(Formatters.subscribers(channel.subscriberCount))
        }
        SubscribeButton(subscribed, onSubscribe)
    }
}
