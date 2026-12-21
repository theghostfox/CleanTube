package de.cleantube.app.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import de.cleantube.app.CleanTubeApp
import de.cleantube.app.data.Infusion
import de.cleantube.app.data.YouTubeRepository
import de.cleantube.app.data.addToPlaylist
import de.cleantube.app.data.addToWatchLater
import de.cleantube.app.data.createPlaylist
import de.cleantube.app.data.deletePlaylist
import de.cleantube.app.data.forgetSearch
import de.cleantube.app.data.isInWatchLater
import de.cleantube.app.data.rememberSearch
import de.cleantube.app.data.removeFromHistory
import de.cleantube.app.data.removeFromPlaylist
import de.cleantube.app.data.removeFromWatchLater
import de.cleantube.app.data.renamePlaylist
import de.cleantube.app.model.AppSettings
import de.cleantube.app.model.AuthState
import de.cleantube.app.model.ChannelHeader
import de.cleantube.app.model.LibraryData
import de.cleantube.app.model.VideoCardItem
import de.cleantube.app.util.ErrorMessages
import de.cleantube.app.util.Formatters
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.schabi.newpipe.extractor.channel.tabs.ChannelTabs
import org.schabi.newpipe.extractor.linkhandler.ListLinkHandler
import java.util.UUID

class CleanTubeViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as CleanTubeApp
    private val storage = app.storage
    private val youTube = app.youTubeRepo
    private val libraryRepo = app.library

    val watch: WatchController = app.watch
    val library: StateFlow<LibraryData> = libraryRepo.data

    internal val mutableState = MutableStateFlow(CleanTubeUiState())
    val uiState: StateFlow<CleanTubeUiState> = mutableState.asStateFlow()
    private val state get() = mutableState.value

    /** Ungefilterte Feeds; Einstellungen und Blacklist wirken so sofort, ohne neu zu laden. */
    private val rawFeeds = HashMap<String, List<VideoCardItem>>()
    private val feedJobs = HashMap<String, Job>()
    private var wishPool: List<VideoCardItem> = emptyList()
    private var wishJob: Job? = null

    private var suggestJob: Job? = null
    private var searchJob: Job? = null
    private var searchCursor: YouTubeRepository.SearchCursor? = null
    private var channelJob: Job? = null
    private var channelCursor: YouTubeRepository.ChannelCursor? = null
    private var channelTabs: Map<String, ListLinkHandler> = emptyMap()

    /** Holt echte Veröffentlichungstage für Karten nach, die gerade zu sehen sind. */
    val exactDates = ExactDates(viewModelScope, youTube::resolveExactDateForCard)

    init {
        reloadLocalState()
        mutableState.update { it.copy(kiosks = youTube.getAvailableKiosks()) }
        viewModelScope.launch { watch.notices.collect { n -> mutableState.update { it.copy(snackbar = n) } } }
        viewModelScope.launch { watch.watchedChanged.collect { publishWishChannels() } }
        refreshWishChannels(force = false)
        loadFeed(state.activeHomeFeed)
    }

    private fun reloadLocalState() {
        mutableState.update {
            it.copy(
                settings = storage.loadSettings(),
                auth = storage.loadAuth(),
                savedChannels = storage.loadChannels(),
                localSubscriptions = storage.loadLocalSubscriptions(),
                infusionCollapsed = storage.isInfusionCollapsed(),
                blacklistChannels = storage.loadBlacklistChannels(),
                blacklistKeywords = storage.loadBlacklistKeywords()
            )
        }
        refreshChannelLabels()
        publishWishChannels()
        publishAllFeeds()
    }

    private fun refreshChannelLabels() {
        val labels = (storage.loadChannels() + storage.loadLocalSubscriptions()).mapNotNull { key ->
            storage.cachedChannel(key)?.let { c ->
                key.lowercase() to ChannelLabel(
                    name = c.channelName.ifBlank { key },
                    avatarUrl = c.avatarUrl.ifBlank { c.videos.firstOrNull()?.channelAvatarUrl.orEmpty() },
                    channelId = c.channelId
                )
            }
        }.toMap()
        mutableState.update { it.copy(channelLabels = labels) }
    }

    // --- Navigation ---
    fun selectTab(tab: MainTab) {
        watch.minimize()
        mutableState.update {
            it.copy(
                selectedTab = tab,
                searchOpen = false,
                channelPage = null,
                settingsPage = null,
                openPlaylistId = null
            )
        }
        when (tab) {
            MainTab.HOME -> loadFeed(state.activeHomeFeed)
            MainTab.SUBS -> loadFeed(state.subsFeed)
            else -> Unit
        }
    }

    /** Eine Ebene zurück; siehe [CleanTubeUiState.canGoBack]. */
    fun goBack() {
        val st = state
        when {
            st.channelPage != null -> closeChannel()
            st.searchOpen -> closeSearch()
            st.settingsPage != null -> openSettingsPage(null)
            st.openPlaylistId != null -> openPlaylist(null)
            else -> selectTab(MainTab.HOME)
        }
    }

    fun openSettingsPage(page: SettingsPage?) = mutableState.update { it.copy(settingsPage = page) }

    fun openAccount() {
        if (state.auth.isLoggedIn) {
            selectTab(MainTab.SETTINGS)
            openSettingsPage(SettingsPage.ACCOUNT)
        } else {
            openLoginDialog(true)
        }
    }

    fun openVideo(video: VideoCardItem) = watch.open(video)

    fun handleExternalYouTubeUrl(url: String) {
        val videoId = Formatters.extractVideoIdFromUrl(url)
        if (videoId == null) {
            val channel = Regex("""https?://\S+""").find(url)?.value?.let(Formatters::normalizeChannelInput)
            if (channel != null) openChannel(channel) else showNotice("Mit diesem Link kann CleanTube nichts anfangen.")
            return
        }
        val st = state.settings
        if (url.contains("/shorts/", ignoreCase = true) && st.enableRemoveShorts && st.shortsRedirectMode == "home") {
            selectTab(MainTab.HOME)
            showNotice("Shorts-Link blockiert")
            return
        }
        watch.open(videoId)
    }

    // --- Konto ---
    fun openLoginDialog(open: Boolean) = mutableState.update { it.copy(showLoginDialog = open) }

    fun onLoginSuccess(cookieHeader: String) {
        storage.saveAuth(cookieHeader, "YouTube-Account verbunden")
        mutableState.update { it.copy(auth = storage.loadAuth(), showLoginDialog = false, homeFeed = null) }
        showNotice("Angemeldet – deine Empfehlungen werden geladen")
        loadFeed(Feeds.YT_HOME, force = true)
    }

    fun logout() {
        storage.clearAuth()
        listOf(Feeds.YT_HOME, Feeds.YT_SUBS).forEach {
            feedJobs.remove(it)?.cancel()
            rawFeeds.remove(it)
        }
        mutableState.update {
            it.copy(
                auth = AuthState(),
                homeFeed = null,
                subsFeed = Feeds.LOCAL_SUBS,
                feeds = it.feeds - Feeds.YT_HOME - Feeds.YT_SUBS
            )
        }
        showNotice("Abgemeldet – die App läuft wieder anonym")
        loadFeed(state.activeHomeFeed)
    }

    // --- Feeds ---
    fun selectHomeFeed(key: String?) {
        mutableState.update { it.copy(homeFeed = key) }
        loadFeed(state.activeHomeFeed)
    }

    fun selectSubsFeed(key: String) {
        mutableState.update { it.copy(subsFeed = key) }
        loadFeed(key)
    }

    fun refreshHome() {
        if (state.homeFeed == null) refreshWishChannels(force = true)
        loadFeed(state.activeHomeFeed, force = true)
    }

    fun loadFeed(key: String, force: Boolean = false) {
        if (!force && (feedJobs[key]?.isActive == true || (state.feed(key).loaded && state.feed(key).error == null))) return
        feedJobs[key]?.cancel()
        exactDates.retry()

        if (key == Feeds.LOCAL_SUBS) {
            // Alten Stand sofort zeigen, frische Videos kommen kurz darauf nach
            rawFeeds[key] = sortSubscriptions(youTube.cachedVideos(state.localSubscriptions))
            publishFeed(key)
        }
        updateFeed(key) { it.copy(loading = true, error = null) }
        feedJobs[key] = viewModelScope.launch {
            try {
                var failed = emptyList<String>()
                var partialError: Throwable? = null
                val videos = when (key) {
                    Feeds.YT_HOME -> app.innerTube.fetchBrowseFeed("FEwhat_to_watch")
                    Feeds.YT_SUBS -> app.innerTube.fetchBrowseFeed("FEsubscriptions")
                    Feeds.DISCOVER -> youTube.fetchDiscover()
                    Feeds.LOCAL_SUBS -> {
                        val res = youTube.fetchChannels(
                            state.localSubscriptions, force, state.settings.infusionCacheMinutes
                        )
                        failed = res.failed
                        partialError = res.error
                        refreshChannelLabels()
                        sortSubscriptions(res.videos)
                    }
                    else -> youTube.fetchKiosk(requireNotNull(Feeds.kioskId(key)))
                }
                rawFeeds[key] = videos
                publishFeed(key)
                updateFeed(key) {
                    val allFailed = failed.isNotEmpty() && failed.size == state.localSubscriptions.size
                    it.copy(
                        loading = false,
                        loaded = true,
                        error = if (allFailed) ErrorMessages.describe(partialError) else null,
                        failedChannels = if (allFailed) emptyList() else failed
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                updateFeed(key) { it.copy(loading = false, loaded = true, error = ErrorMessages.describe(e)) }
            }
        }
    }

    private fun sortSubscriptions(videos: List<VideoCardItem>) = videos.distinctBy { it.videoId }.sortedWith(
        compareBy<VideoCardItem> { it.ageMinutes }
            .thenByDescending { it.exactDateIso.orEmpty() }
            .thenBy { it.orderInChannel }
    )

    private fun updateFeed(key: String, change: (FeedState) -> FeedState) =
        mutableState.update { it.copy(feeds = it.feeds + (key to change(it.feed(key)))) }

    private fun publishFeed(key: String) {
        val cfg = state.settings
        val blocked = storage.blockFilter()
        val visible = rawFeeds[key].orEmpty().filter { !(cfg.enableRemoveShorts && it.isShort) && !blocked(it) }
        val limit = if (cfg.enableHomeVideoLimit) cfg.homeVideoLimit.coerceAtLeast(1) else Int.MAX_VALUE
        updateFeed(key) { it.copy(videos = visible.take(limit), limitReached = visible.size > limit) }
    }

    private fun publishAllFeeds() = rawFeeds.keys.toList().forEach(::publishFeed)

    // --- Lokale Abos ---
    fun addSubscription(input: String) {
        val key = parseChannel(input) ?: return
        if (state.isSubscribed(key)) {
            showNotice("Diesen Kanal hast du schon abonniert.")
            return
        }
        saveSubscriptions(state.localSubscriptions + key)
        showNotice("Abonniert")
    }

    fun removeSubscription(key: String) {
        val before = state.localSubscriptions
        val saved = state.savedKey(before, key) ?: return
        saveSubscriptions(before - saved)
        showNotice("Abo entfernt", "Rückgängig") { saveSubscriptions(before) }
    }

    fun toggleSubscription(key: String) {
        if (key.isBlank()) return
        if (state.isSubscribed(key)) removeSubscription(key) else addSubscription(key)
    }

    fun copyWishChannelsToSubscriptions() {
        val merged = (state.localSubscriptions + state.savedChannels).distinctBy { it.lowercase() }
        val added = merged.size - state.localSubscriptions.size
        saveSubscriptions(merged)
        showNotice(if (added == 1) "1 Kanal übernommen" else "$added Kanäle übernommen")
    }

    private fun saveSubscriptions(keys: List<String>) {
        storage.saveLocalSubscriptions(keys)
        mutableState.update { it.copy(localSubscriptions = keys) }
        refreshChannelLabels()
        // Neu zusammenstellen; bereits geladene Kanäle kommen dabei aus dem Cache
        feedJobs.remove(Feeds.LOCAL_SUBS)?.cancel()
        markStale(Feeds.LOCAL_SUBS)
        loadFeed(Feeds.LOCAL_SUBS)
    }

    private fun markStale(key: String) = updateFeed(key) { it.copy(loaded = false) }

    private fun parseChannel(input: String): String? {
        val key = Formatters.normalizeChannelInput(input)
        if (key == null) showNotice("Bitte @Handle, Kanal-Link oder UC-ID eingeben.")
        return key
    }

    // --- Wunsch-Kanäle ---
    fun refreshWishChannels(force: Boolean) {
        wishJob?.cancel()
        val channels = state.savedChannels
        wishPool = youTube.cachedVideos(channels)
        publishWishChannels()
        if (channels.isEmpty()) {
            mutableState.update { it.copy(infusion = FeedState(loaded = true)) }
            return
        }
        mutableState.update { it.copy(infusion = it.infusion.copy(loading = true, error = null)) }
        wishJob = viewModelScope.launch {
            val res = youTube.fetchChannels(channels, force, state.settings.infusionCacheMinutes)
            wishPool = res.videos
            refreshChannelLabels()
            publishWishChannels()
            val allFailed = res.failed.size == channels.size
            mutableState.update {
                it.copy(
                    infusion = it.infusion.copy(
                        loading = false,
                        loaded = true,
                        error = if (allFailed) ErrorMessages.describe(res.error) else null,
                        failedChannels = if (allFailed) emptyList() else res.failed
                    )
                )
            }
        }
    }

    private fun publishWishChannels() {
        val selection = Infusion.select(
            pool = wishPool,
            watched = storage.loadWatchedIds().toHashSet(),
            isBlocked = storage.blockFilter(),
            settings = state.settings
        )
        mutableState.update {
            it.copy(
                infusion = it.infusion.copy(videos = selection.videos),
                infusionTotalUnwatched = selection.totalUnwatched
            )
        }
    }

    fun toggleWishCollapsed() {
        val next = !state.infusionCollapsed
        storage.setInfusionCollapsed(next)
        mutableState.update { it.copy(infusionCollapsed = next) }
    }

    fun addWishChannel(input: String) {
        val key = parseChannel(input) ?: return
        if (state.isPinned(key)) {
            showNotice("Dieser Kanal ist schon angepinnt.")
            return
        }
        saveWishChannels(state.savedChannels + key)
        showNotice("Zu deinen Wunsch-Kanälen hinzugefügt")
    }

    fun removeWishChannel(key: String) {
        val before = state.savedChannels
        val saved = state.savedKey(before, key) ?: return
        saveWishChannels(before - saved)
        showNotice("Wunsch-Kanal entfernt", "Rückgängig") { saveWishChannels(before) }
    }

    fun toggleWishChannel(key: String) {
        if (key.isBlank()) return
        if (state.isPinned(key)) removeWishChannel(key) else addWishChannel(key)
    }

    private fun saveWishChannels(keys: List<String>) {
        storage.saveChannels(keys)
        mutableState.update { it.copy(savedChannels = keys) }
        refreshWishChannels(force = false)
    }

    fun markWatched(video: VideoCardItem) {
        storage.markWatched(video.videoId)
        publishWishChannels()
        showNotice("Als gesehen markiert", "Rückgängig") {
            storage.unmarkWatched(video.videoId)
            publishWishChannels()
        }
    }

    fun resetWatchedList() {
        val before = storage.loadWatchedIds()
        storage.saveWatchedIds(emptyList())
        publishWishChannels()
        showNotice("Gesehen-Liste geleert", "Rückgängig") {
            storage.saveWatchedIds(before)
            publishWishChannels()
        }
    }

    // --- Suche ---
    fun openSearch() = mutableState.update { it.copy(searchOpen = true, channelPage = null) }

    fun closeSearch() {
        suggestJob?.cancel()
        searchJob?.cancel()
        searchCursor = null
        mutableState.update { it.copy(searchOpen = false, search = SearchState()) }
    }

    fun updateSearchQuery(query: String) {
        updateSearch { it.copy(query = query, suggestions = if (query.isBlank()) emptyList() else it.suggestions) }
        suggestJob?.cancel()
        if (query.isBlank()) return
        suggestJob = viewModelScope.launch {
            delay(250)
            // Vorschläge sind Beiwerk – ohne Netz bleibt die Liste einfach leer
            val list = try {
                youTube.searchSuggestions(query.trim())
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                emptyList()
            }
            updateSearch { it.copy(suggestions = list) }
        }
    }

    fun search(query: String = state.search.query) {
        val q = query.trim()
        if (q.isEmpty()) return
        // Eingefügter Link statt Suchbegriff: direkt öffnen
        if (q.startsWith("http") && Formatters.extractVideoIdFromUrl(q) != null) {
            handleExternalYouTubeUrl(q)
            return
        }
        suggestJob?.cancel()
        searchJob?.cancel()
        searchCursor = null
        if (state.settings.enableHistory) libraryRepo.update { it.rememberSearch(q) }
        updateSearch { SearchState(query = q, submitted = q, loading = true) }
        searchJob = viewModelScope.launch {
            try {
                val page = youTube.search(q)
                searchCursor = page.cursor
                updateSearch {
                    it.copy(
                        loading = false,
                        channels = page.channels.distinctBy { c -> c.key },
                        videos = visibleOnly(page.videos),
                        hasMore = page.cursor != null
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                updateSearch { it.copy(loading = false, error = ErrorMessages.describe(e)) }
            }
        }
    }

    fun loadMoreResults() {
        val cursor = searchCursor ?: return
        if (state.search.loading || state.search.loadingMore) return
        updateSearch { it.copy(loadingMore = true, error = null) }
        searchJob = viewModelScope.launch {
            try {
                val page = youTube.searchMore(cursor)
                searchCursor = page.cursor
                updateSearch {
                    it.copy(
                        loadingMore = false,
                        videos = (it.videos + visibleOnly(page.videos)).distinctBy { v -> v.videoId },
                        hasMore = page.cursor != null
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                updateSearch { it.copy(loadingMore = false, error = ErrorMessages.describe(e)) }
            }
        }
    }

    fun forgetSearch(query: String) = libraryRepo.update { it.forgetSearch(query) }

    fun clearSearchHistory() {
        val before = library.value.searchHistory
        libraryRepo.update { it.copy(searchHistory = emptyList()) }
        showNotice("Suchverlauf gelöscht", "Rückgängig") { libraryRepo.update { it.copy(searchHistory = before) } }
    }

    private fun updateSearch(change: (SearchState) -> SearchState) =
        mutableState.update { it.copy(search = change(it.search)) }

    private fun visibleOnly(videos: List<VideoCardItem>): List<VideoCardItem> {
        val blocked = storage.blockFilter()
        return videos.filter { !(state.settings.enableRemoveShorts && it.isShort) && !blocked(it) }
    }

    // --- Kanalseite ---
    fun openChannel(key: String, name: String = "", avatarUrl: String = "") {
        if (Formatters.channelKeyToUrl(key) == null) {
            showNotice("Zu diesem Kanal fehlt die Adresse.")
            return
        }
        watch.minimize()
        val label = state.channelLabels[key.lowercase()]
        mutableState.update {
            it.copy(
                channelPage = ChannelPageState(
                    key = key,
                    name = name.ifBlank { label?.name ?: key },
                    avatarUrl = avatarUrl.ifBlank { label?.avatarUrl.orEmpty() }
                )
            )
        }
        loadChannel()
    }

    fun loadChannel() {
        val key = state.channelPage?.key ?: return
        channelCursor = null
        updateChannel { it.copy(loading = true, error = null, liveTab = false) }
        launchChannel {
            val page = youTube.openChannel(key)
            channelCursor = page.cursor
            channelTabs = page.tabs
            updateChannel {
                it.copy(
                    name = page.header.name,
                    avatarUrl = page.header.avatarUrl.ifBlank { it.avatarUrl },
                    header = page.header,
                    videos = visibleOnly(page.videos),
                    loading = false,
                    hasMore = page.cursor != null
                )
            }
        }
    }

    fun selectChannelTab(live: Boolean) {
        val header: ChannelHeader = state.channelPage?.header ?: return
        val tab = channelTabs[if (live) ChannelTabs.LIVESTREAMS else ChannelTabs.VIDEOS] ?: return
        channelCursor = null
        updateChannel { it.copy(liveTab = live, videos = emptyList(), loading = true, hasMore = false, error = null) }
        launchChannel {
            val (videos, cursor) = youTube.openChannelTab(tab, header)
            channelCursor = cursor
            updateChannel { it.copy(videos = visibleOnly(videos), loading = false, hasMore = cursor != null) }
        }
    }

    fun loadMoreChannelVideos() {
        val page = state.channelPage ?: return
        val header = page.header ?: return
        val cursor = channelCursor ?: return
        if (page.loading || page.loadingMore) return
        updateChannel { it.copy(loadingMore = true, error = null) }
        launchChannel {
            val (videos, next) = youTube.moreChannelVideos(cursor, header)
            channelCursor = next
            updateChannel {
                it.copy(
                    videos = (it.videos + visibleOnly(videos)).distinctBy { v -> v.videoId },
                    loadingMore = false,
                    hasMore = next != null
                )
            }
        }
    }

    private fun launchChannel(block: suspend () -> Unit) {
        channelJob?.cancel()
        channelJob = viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                updateChannel { it.copy(loading = false, loadingMore = false, error = ErrorMessages.describe(e)) }
            }
        }
    }

    private fun updateChannel(change: (ChannelPageState) -> ChannelPageState) =
        mutableState.update { it.copy(channelPage = it.channelPage?.let(change)) }

    fun closeChannel() {
        channelJob?.cancel()
        mutableState.update { it.copy(channelPage = null) }
    }

    // --- Bibliothek ---
    fun openLibrary(section: LibrarySection) {
        selectTab(MainTab.LIBRARY)
        mutableState.update { it.copy(librarySection = section) }
    }

    fun selectLibrarySection(section: LibrarySection) =
        mutableState.update { it.copy(librarySection = section, openPlaylistId = null) }

    fun openPlaylist(id: String?) = mutableState.update { it.copy(openPlaylistId = id) }

    fun toggleWatchLater(video: VideoCardItem) {
        if (library.value.isInWatchLater(video.videoId)) {
            changeLibrary("Aus „Später ansehen“ entfernt") { it.removeFromWatchLater(video.videoId) }
        } else {
            changeLibrary("Für später gemerkt") { it.addToWatchLater(video) }
        }
    }

    fun removeFromHistory(videoId: String) =
        changeLibrary("Aus dem Verlauf entfernt") { it.removeFromHistory(videoId) }

    fun clearHistory() = changeLibrary("Verlauf gelöscht") { it.copy(history = emptyList()) }

    fun createPlaylist(name: String, first: VideoCardItem? = null) {
        if (name.isBlank()) return
        libraryRepo.update {
            it.createPlaylist(UUID.randomUUID().toString(), name, System.currentTimeMillis(), first)
        }
        showNotice("Playlist „${name.trim()}“ angelegt")
    }

    fun renamePlaylist(id: String, name: String) = libraryRepo.update { it.renamePlaylist(id, name) }

    fun deletePlaylist(id: String) {
        openPlaylist(null)
        changeLibrary("Playlist gelöscht") { it.deletePlaylist(id) }
    }

    fun addToPlaylist(id: String, video: VideoCardItem) {
        val name = library.value.playlists.firstOrNull { it.id == id }?.name ?: return
        changeLibrary("In „$name“ gespeichert") { it.addToPlaylist(id, video) }
    }

    fun removeFromPlaylist(id: String, videoId: String) =
        changeLibrary("Aus der Playlist entfernt") { it.removeFromPlaylist(id, videoId) }

    /** Änderung mit „Rückgängig“. Der Verlauf des gerade laufenden Videos wird vom Player ohnehin gleich neu geschrieben. */
    private fun changeLibrary(message: String, change: (LibraryData) -> LibraryData) {
        val before = library.value
        libraryRepo.update(change)
        showNotice(message, "Rückgängig") { libraryRepo.update { before } }
    }

    // --- ⋮-Menü ---
    fun openMenu(video: VideoCardItem, source: MenuSource = MenuSource.Default) =
        mutableState.update { it.copy(menu = VideoMenu(video, source)) }

    fun closeMenu() = mutableState.update { it.copy(menu = null) }

    fun pickPlaylistFor(video: VideoCardItem?) = mutableState.update { it.copy(playlistPickerFor = video) }

    // --- Blacklist ---
    fun blockChannel(value: String) {
        val before = state.blacklistChannels
        val target = value.trim()
        if (target.isEmpty() || before.any { it.equals(target, ignoreCase = true) }) return
        saveBlacklist(channels = before + target)
        showNotice("Kanal ausgeblendet", "Rückgängig") { saveBlacklist(channels = before) }
    }

    fun unblockChannel(value: String) = saveBlacklist(channels = state.blacklistChannels - value)

    fun blockKeyword(value: String) {
        val target = value.trim()
        if (target.isEmpty() || state.blacklistKeywords.any { it.equals(target, ignoreCase = true) }) return
        saveBlacklist(keywords = state.blacklistKeywords + target)
    }

    fun unblockKeyword(value: String) = saveBlacklist(keywords = state.blacklistKeywords - value)

    private fun saveBlacklist(
        channels: List<String> = state.blacklistChannels,
        keywords: List<String> = state.blacklistKeywords
    ) {
        storage.saveBlacklistChannels(channels)
        storage.saveBlacklistKeywords(keywords)
        mutableState.update {
            it.copy(
                blacklistChannels = channels,
                blacklistKeywords = keywords
            )
        }
        publishWishChannels()
        publishAllFeeds()
        updateSearch { it.copy(videos = visibleOnly(it.videos)) }
        updateChannel { it.copy(videos = visibleOnly(it.videos)) }
    }

    // --- Einstellungen & Backup ---
    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        val updated = transform(state.settings)
        storage.saveSettings(updated)
        mutableState.update { it.copy(settings = updated) }
        publishWishChannels()
        publishAllFeeds()
    }

    fun resetSettings() {
        val before = state.settings
        updateSettings { AppSettings() }
        showNotice("Einstellungen zurückgesetzt", "Rückgängig") { updateSettings { before } }
    }

    fun exportBackupJson(): String = storage.exportBackupJson(library.value)

    fun importBackupJson(raw: String) {
        runCatching { storage.importBackupJson(raw) }
            .onSuccess { backup ->
                backup.library?.let { lib -> libraryRepo.update { lib } }
                reloadLocalState()
                refreshWishChannels(force = true)
                markStale(Feeds.LOCAL_SUBS)
                loadFeed(state.activeHomeFeed, force = true)
                showNotice("Backup eingespielt")
            }
            .onFailure { showNotice("Das ist keine gültige Backup-Datei.") }
    }

    // --- Hinweise ---
    fun showNotice(message: String, actionLabel: String? = null, onAction: (() -> Unit)? = null) =
        mutableState.update { it.copy(snackbar = SnackbarNotice(message, actionLabel, onAction)) }

    fun consumeNotice(notice: SnackbarNotice) =
        mutableState.update { if (it.snackbar === notice) it.copy(snackbar = null) else it }
}
