package de.cleantube.app.data

import android.content.Context
import de.cleantube.app.model.AppSettings
import de.cleantube.app.model.AuthState
import de.cleantube.app.model.BackupPayload
import de.cleantube.app.model.CachedChannelEntry
import de.cleantube.app.model.LibraryData
import de.cleantube.app.model.VideoCardItem
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

class StorageRepository(context: Context) {
    private val prefs = context.getSharedPreferences("cleantube_store_v1", Context.MODE_PRIVATE)
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
        coerceInputValues = true
    }

    @Volatile
    private var settingsCache: AppSettings? = null

    fun loadSettings(): AppSettings = settingsCache ?: readSettings().also { settingsCache = it }

    private fun readSettings(): AppSettings {
        val raw = prefs.getString(KEY_SETTINGS, null) ?: return AppSettings()
        return runCatching { json.decodeFromString<AppSettings>(raw) }.getOrDefault(AppSettings())
    }

    fun saveSettings(settings: AppSettings) {
        settingsCache = settings
        prefs.edit().putString(KEY_SETTINGS, json.encodeToString(settings)).apply()
    }

    fun loadChannels(): List<String> = loadStringList(KEY_CHANNELS)
    fun saveChannels(channels: List<String>) = saveStringList(KEY_CHANNELS, channels)

    fun loadLocalSubscriptions(): List<String> = loadStringList(KEY_LOCAL_SUBS)
    fun saveLocalSubscriptions(channels: List<String>) = saveStringList(KEY_LOCAL_SUBS, channels)

    private var watchedCache: List<String>? = null

    @Synchronized
    fun loadWatchedIds(): List<String> =
        watchedCache ?: loadStringList(KEY_WATCHED).also { watchedCache = it }

    @Synchronized
    fun saveWatchedIds(ids: List<String>) {
        val trimmed = if (ids.size > 5000) ids.takeLast(5000) else ids
        watchedCache = trimmed
        saveStringList(KEY_WATCHED, trimmed)
    }

    fun markWatched(videoId: String) {
        val current = loadWatchedIds().toMutableList()
        if (!current.contains(videoId)) {
            current.add(videoId)
            saveWatchedIds(current)
        }
    }

    fun unmarkWatched(videoId: String) {
        saveWatchedIds(loadWatchedIds().filterNot { it == videoId })
    }

    fun loadBlacklistChannels(): List<String> = loadStringList(KEY_BL_CHANNELS)
    fun saveBlacklistChannels(list: List<String>) = saveStringList(KEY_BL_CHANNELS, list)

    fun loadBlacklistKeywords(): List<String> = loadStringList(KEY_BL_KEYWORDS)
    fun saveBlacklistKeywords(list: List<String>) = saveStringList(KEY_BL_KEYWORDS, list)

    /** Prüft Karten gegen die Blacklist; Listen werden nur einmal gelesen. */
    fun blockFilter(): (VideoCardItem) -> Boolean {
        if (!loadSettings().enableBlacklist) return { false }
        val channels = loadBlacklistChannels().map { it.lowercase() }.toSet()
        val keywords = loadBlacklistKeywords().filter { it.isNotBlank() }
        return { card ->
            card.channelName.lowercase() in channels ||
                card.channelKey.lowercase() in channels ||
                keywords.any { card.title.contains(it, ignoreCase = true) }
        }
    }

    fun isInfusionCollapsed(): Boolean = prefs.getBoolean(KEY_INFUSION_COLLAPSED, false)
    fun setInfusionCollapsed(collapsed: Boolean) {
        prefs.edit().putBoolean(KEY_INFUSION_COLLAPSED, collapsed).apply()
    }

    // Kanal- und Datums-Cache bleiben im Speicher: Das JSON wurde früher pro Video-Karte neu gelesen.
    private val channelCache: MutableMap<String, CachedChannelEntry> by lazy {
        val raw = prefs.getString(KEY_CACHE, null)
        val loaded = raw?.let {
            runCatching { json.decodeFromString<Map<String, CachedChannelEntry>>(it) }.getOrNull()
        }
        ConcurrentHashMap(loaded.orEmpty())
    }

    fun cachedChannel(channelKey: String): CachedChannelEntry? = channelCache[channelKey.lowercase()]
        ?: channelCache[channelKey]

    fun putCachedChannel(channelKey: String, entry: CachedChannelEntry) {
        channelCache[channelKey.lowercase()] = entry
    }

    /** Einmal nach einem Lade-Durchgang aufrufen, nicht pro Kanal. Nicht mehr genutzte Kanäle fallen heraus. */
    @Synchronized
    fun persistChannelCache() {
        val keep = (loadChannels() + loadLocalSubscriptions()).map { it.lowercase() }.toSet()
        channelCache.keys.filterNot { it in keep }.forEach { channelCache.remove(it) }
        prefs.edit().putString(KEY_CACHE, json.encodeToString(channelCache.toMap())).apply()
    }

    private val dateCache: MutableMap<String, String> by lazy {
        val raw = prefs.getString(KEY_DATE_CACHE, null)
        val loaded = raw?.let { runCatching { json.decodeFromString<Map<String, String>>(it) }.getOrNull() }
        LinkedHashMap(loaded.orEmpty())
    }

    @Synchronized
    fun cachedDate(videoId: String): String? = dateCache[videoId]?.takeIf { it.isNotBlank() }

    @Synchronized
    fun putCachedDate(videoId: String, isoDate: String) {
        if (dateCache.put(videoId, isoDate) == isoDate) return
        while (dateCache.size > 4000) dateCache.remove(dateCache.keys.first())
        prefs.edit().putString(KEY_DATE_CACHE, json.encodeToString<Map<String, String>>(dateCache)).apply()
    }

    fun loadAuth(): AuthState {
        val cookie = prefs.getString(KEY_AUTH_COOKIE, "").orEmpty()
        val hint = prefs.getString(KEY_AUTH_HINT, "").orEmpty()
        val loggedIn = cookie.contains("SAPISID=") || cookie.contains("__Secure-3PAPISID=")
        return AuthState(isLoggedIn = loggedIn, cookieHeader = cookie, accountHint = hint)
    }

    fun saveAuth(cookieHeader: String, hint: String) {
        prefs.edit()
            .putString(KEY_AUTH_COOKIE, cookieHeader)
            .putString(KEY_AUTH_HINT, hint)
            .apply()
    }

    fun clearAuth() {
        prefs.edit()
            .remove(KEY_AUTH_COOKIE)
            .remove(KEY_AUTH_HINT)
            .apply()
    }

    fun exportBackupJson(library: LibraryData): String {
        val payload = BackupPayload(
            version = "2.2.1",
            exportedAt = Instant.now().toString(),
            settings = loadSettings(),
            channels = loadChannels(),
            watchedIds = loadWatchedIds(),
            blacklistChannels = loadBlacklistChannels(),
            blacklistKeywords = loadBlacklistKeywords(),
            localSubscriptions = loadLocalSubscriptions(),
            library = library
        )
        return json.encodeToString(payload)
    }

    fun importBackupJson(rawJson: String): BackupPayload {
        val parsed = json.decodeFromString<BackupPayload>(rawJson)
        saveSettings(parsed.settings)
        saveChannels(parsed.channels)
        saveWatchedIds(parsed.watchedIds)
        saveBlacklistChannels(parsed.blacklistChannels)
        saveBlacklistKeywords(parsed.blacklistKeywords)
        if (parsed.localSubscriptions.isNotEmpty()) {
            saveLocalSubscriptions(parsed.localSubscriptions)
        }
        return parsed
    }

    private fun loadStringList(key: String): List<String> {
        val raw = prefs.getString(key, null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<String>>(raw) }.getOrDefault(emptyList())
    }

    private fun saveStringList(key: String, list: List<String>) {
        prefs.edit().putString(key, json.encodeToString(list)).apply()
    }

    companion object {
        private const val KEY_SETTINGS = "yt_aio_settings_v2"
        private const val KEY_CHANNELS = "yt_aio_infusion_channels_v1"
        private const val KEY_LOCAL_SUBS = "yt_aio_local_subscriptions_v1"
        private const val KEY_WATCHED = "yt_aio_watched_ids_v1"
        private const val KEY_CACHE = "yt_aio_channel_cache_v2"
        private const val KEY_INFUSION_COLLAPSED = "yt_aio_infusion_collapsed_v1"
        private const val KEY_BL_CHANNELS = "yt_aio_blacklist_channels_v1"
        private const val KEY_BL_KEYWORDS = "yt_aio_blacklist_keywords_v1"
        private const val KEY_DATE_CACHE = "yt_aio_upload_dates_v1"
        private const val KEY_AUTH_COOKIE = "yt_aio_auth_cookie_v1"
        private const val KEY_AUTH_HINT = "yt_aio_auth_hint_v1"
    }
}
