package de.cleantube.app.ui

import de.cleantube.app.model.AppSettings
import de.cleantube.app.model.AuthState
import de.cleantube.app.model.ChannelCardItem
import de.cleantube.app.model.ChannelHeader
import de.cleantube.app.model.VideoCardItem

enum class MainTab { HOME, SUBS, LIBRARY, SETTINGS }

enum class SettingsPage(val title: String) {
    PLAYBACK("Wiedergabe"),
    HOME("Startseite & Wunsch-Kanäle"),
    WATCH_PAGE("Videoseite"),
    SPONSORBLOCK("SponsorBlock"),
    FILTER("Ausblenden & Blockieren"),
    HISTORY("Verlauf"),
    BACKUP("Backup"),
    ACCOUNT("YouTube-Konto")
}

enum class LibrarySection { HISTORY, WATCH_LATER, PLAYLISTS }

class SnackbarNotice(
    val message: String,
    val actionLabel: String? = null,
    val onAction: (() -> Unit)? = null
)

/** Schlüssel der Feeds, die sich Startseite und Abos-Reiter teilen. */
object Feeds {
    const val LOCAL_SUBS = "local_subs"
    const val YT_HOME = "yt_home"
    const val YT_SUBS = "yt_subs"
    const val DISCOVER = "discover"
    private const val KIOSK = "kiosk:"

    fun kiosk(id: String) = KIOSK + id
    fun kioskId(key: String): String? = key.takeIf { it.startsWith(KIOSK) }?.removePrefix(KIOSK)
}

data class FeedState(
    val loading: Boolean = false,
    val loaded: Boolean = false,
    val videos: List<VideoCardItem> = emptyList(),
    val limitReached: Boolean = false,
    val error: String? = null,
    /** Kanäle, die beim letzten Laden nicht erreichbar waren, obwohl andere geklappt haben. */
    val failedChannels: List<String> = emptyList()
)

data class SearchState(
    val query: String = "",
    /** Zuletzt abgeschickte Suche; weicht [query] davon ab, tippt der Nutzer gerade. */
    val submitted: String? = null,
    val suggestions: List<String> = emptyList(),
    val loading: Boolean = false,
    val loadingMore: Boolean = false,
    val error: String? = null,
    val channels: List<ChannelCardItem> = emptyList(),
    val videos: List<VideoCardItem> = emptyList(),
    val hasMore: Boolean = false
) {
    val showsResults: Boolean get() = submitted != null && submitted == query
}

data class ChannelPageState(
    val key: String,
    val name: String,
    val avatarUrl: String = "",
    val header: ChannelHeader? = null,
    val liveTab: Boolean = false,
    val videos: List<VideoCardItem> = emptyList(),
    val loading: Boolean = true,
    val loadingMore: Boolean = false,
    val hasMore: Boolean = false,
    val error: String? = null
)

data class ChannelLabel(val name: String, val avatarUrl: String, val channelId: String)

/** Wo das ⋮-Menü geöffnet wurde – davon hängt ab, was „Entfernen“ bedeutet. */
sealed interface MenuSource {
    data object Default : MenuSource
    data object WishChannels : MenuSource
    data object History : MenuSource
    data object WatchLater : MenuSource
    data class InPlaylist(val playlistId: String) : MenuSource
}

data class VideoMenu(val video: VideoCardItem, val source: MenuSource)

data class CleanTubeUiState(
    val selectedTab: MainTab = MainTab.HOME,
    val settings: AppSettings = AppSettings(),
    val settingsPage: SettingsPage? = null,
    val auth: AuthState = AuthState(),
    val showLoginDialog: Boolean = false,

    val savedChannels: List<String> = emptyList(),
    val localSubscriptions: List<String> = emptyList(),
    /** Anzeigename und Bild je gespeichertem Kanal (Schlüssel klein geschrieben). */
    val channelLabels: Map<String, ChannelLabel> = emptyMap(),

    val infusionCollapsed: Boolean = false,
    val infusion: FeedState = FeedState(),
    val infusionTotalUnwatched: Int = 0,

    val kiosks: List<Pair<String, String>> = emptyList(),
    /** null = „Für dich“, sonst ein Schlüssel aus [Feeds]. */
    val homeFeed: String? = null,
    val subsFeed: String = Feeds.LOCAL_SUBS,
    val feeds: Map<String, FeedState> = emptyMap(),

    val librarySection: LibrarySection = LibrarySection.HISTORY,
    val openPlaylistId: String? = null,

    val searchOpen: Boolean = false,
    val search: SearchState = SearchState(),
    val channelPage: ChannelPageState? = null,

    val blacklistChannels: List<String> = emptyList(),
    val blacklistKeywords: List<String> = emptyList(),

    val menu: VideoMenu? = null,
    val playlistPickerFor: VideoCardItem? = null,
    val snackbar: SnackbarNotice? = null
) {
    /** Welcher Feed unter „Für dich“ steht. */
    val forYouFeed: String
        get() = when {
            auth.isLoggedIn -> Feeds.YT_HOME
            settings.defaultHomeTab == "local_subs" -> Feeds.LOCAL_SUBS
            settings.defaultHomeTab == "trending" -> Feeds.DISCOVER
            localSubscriptions.isNotEmpty() -> Feeds.LOCAL_SUBS
            else -> Feeds.DISCOVER
        }

    val canGoBack: Boolean
        get() = channelPage != null || searchOpen || settingsPage != null || openPlaylistId != null ||
            selectedTab != MainTab.HOME

    val activeHomeFeed: String get() = homeFeed ?: forYouFeed

    fun feed(key: String): FeedState = feeds[key] ?: FeedState()

    fun isSubscribed(channelKey: String) = savedKey(localSubscriptions, channelKey) != null
    fun isPinned(channelKey: String) = savedKey(savedChannels, channelKey) != null

    /** Findet den gespeicherten Schlüssel auch dann, wenn einmal @Handle und einmal UC-ID verwendet wird. */
    fun savedKey(saved: List<String>, channelKey: String): String? {
        if (channelKey.isBlank()) return null
        return saved.firstOrNull { it.equals(channelKey, ignoreCase = true) }
            ?: saved.firstOrNull { channelLabels[it.lowercase()]?.channelId == channelKey }
    }
}
