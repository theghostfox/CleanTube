package de.cleantube.app.data

import android.content.Context
import de.cleantube.app.model.AppSettings
import de.cleantube.app.model.AuthState
import de.cleantube.app.model.BackupPayload
import de.cleantube.app.model.CachedChannelEntry
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.Instant

class StorageRepository(context: Context) {
    private val prefs = context.getSharedPreferences("cleantube_store_v1", Context.MODE_PRIVATE)
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
        coerceInputValues = true
    }

    fun loadSettings(): AppSettings {
        val raw = prefs.getString(KEY_SETTINGS, null) ?: return AppSettings()
        return runCatching { json.decodeFromString<AppSettings>(raw) }.getOrDefault(AppSettings())
    }

    fun saveSettings(settings: AppSettings) {
        prefs.edit().putString(KEY_SETTINGS, json.encodeToString(settings)).apply()
    }

    fun loadChannels(): List<String> = loadStringList(KEY_CHANNELS)
    fun saveChannels(channels: List<String>) = saveStringList(KEY_CHANNELS, channels)

    fun loadLocalSubscriptions(): List<String> = loadStringList(KEY_LOCAL_SUBS)
    fun saveLocalSubscriptions(channels: List<String>) = saveStringList(KEY_LOCAL_SUBS, channels)

    fun loadWatchedIds(): List<String> = loadStringList(KEY_WATCHED)
    fun saveWatchedIds(ids: List<String>) {
        val trimmed = if (ids.size > 5000) ids.takeLast(5000) else ids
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

    fun isInfusionCollapsed(): Boolean = prefs.getBoolean(KEY_INFUSION_COLLAPSED, false)
    fun setInfusionCollapsed(collapsed: Boolean) {
        prefs.edit().putBoolean(KEY_INFUSION_COLLAPSED, collapsed).apply()
    }

    fun loadChannelCache(): MutableMap<String, CachedChannelEntry> {
        val raw = prefs.getString(KEY_CACHE, null) ?: return mutableMapOf()
        return runCatching {
            json.decodeFromString<Map<String, CachedChannelEntry>>(raw).toMutableMap()
        }.getOrDefault(mutableMapOf())
    }

    fun saveChannelCache(cache: Map<String, CachedChannelEntry>) {
        prefs.edit().putString(KEY_CACHE, json.encodeToString(cache)).apply()
    }

    fun loadDateCache(): MutableMap<String, String> {
        val raw = prefs.getString(KEY_DATE_CACHE, null) ?: return mutableMapOf()
        return runCatching {
            json.decodeFromString<Map<String, String>>(raw).toMutableMap()
        }.getOrDefault(mutableMapOf())
    }

    fun saveDateCache(cache: Map<String, String>) {
        val bounded = if (cache.size > 4000) {
            cache.entries.toList().takeLast(4000).associate { it.key to it.value }
        } else {
            cache
        }
        prefs.edit().putString(KEY_DATE_CACHE, json.encodeToString(bounded)).apply()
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

    fun exportBackupJson(): String {
        val payload = BackupPayload(
            version = "2.2.1",
            exportedAt = Instant.now().toString(),
            settings = loadSettings(),
            channels = loadChannels(),
            watchedIds = loadWatchedIds(),
            blacklistChannels = loadBlacklistChannels(),
            blacklistKeywords = loadBlacklistKeywords(),
            localSubscriptions = loadLocalSubscriptions()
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
