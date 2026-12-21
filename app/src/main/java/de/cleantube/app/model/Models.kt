package de.cleantube.app.model

import de.cleantube.app.util.Formatters
import kotlinx.serialization.Serializable

@Serializable
data class SponsorBlockCategories(
    val sponsor: Boolean = true,
    val selfpromo: Boolean = true,
    val interaction: Boolean = false,
    val intro: Boolean = false,
    val outro: Boolean = false,
    val preview: Boolean = false,
    val music_offtopic: Boolean = false
) {
    fun activeList(): List<String> = buildList {
        if (sponsor) add("sponsor")
        if (selfpromo) add("selfpromo")
        if (interaction) add("interaction")
        if (intro) add("intro")
        if (outro) add("outro")
        if (preview) add("preview")
        if (music_offtopic) add("music_offtopic")
    }
}

/**
 * 1:1 kompatibel mit dem Settings-Objekt aus youtube-all-in-one-clean-tweaks.user.js v2.2.1
 */
@Serializable
data class AppSettings(
    val enableRYD: Boolean = true,
    val enableSidebarComments: Boolean = true,
    val enableHideHeaderButtons: Boolean = true,
    val enableRemoveShorts: Boolean = true,
    val shortsRedirectMode: String = "home",       // "home" | "watch"
    val enableHomeVideoLimit: Boolean = true,
    val homeVideoLimit: Int = 30,

    val enableChannelInfusion: Boolean = true,
    val enableWatchPageChannelBtn: Boolean = true,
    val infusionSectionTitle: String = "Aus deinen Wunsch-Kanälen",
    val infusionMaxVideos: Int = 5,
    val infusionMaxPerChannel: Int = 3,
    val infusionSortMode: String = "newest",       // "newest" | "roundrobin"
    val infusionWatchedPercent: Int = 10,
    val infusionAutoMarkSeconds: Int = 10,
    val infusionCacheMinutes: Int = 30,

    val enableForceOriginalAudio: Boolean = true,
    val enableDefaultQuality: Boolean = true,
    val defaultQuality: String = "hd1080",         // "highest"|"hd2160"|"hd1440"|"hd1080"|"hd720"|"large"
    val enableExactUploadDate: Boolean = true,
    val enableTranscriptCopy: Boolean = true,
    val transcriptIncludeTimestamps: Boolean = true,
    val enableHideEndcards: Boolean = true,
    val enableHideShopping: Boolean = true,
    val enableRemainingTime: Boolean = true,

    val enableBlacklist: Boolean = true,
    val enableBlacklistQuickBtn: Boolean = true,

    val enableSponsorBlock: Boolean = true,
    val sbAutoSkip: Boolean = true,
    val sbCategories: SponsorBlockCategories = SponsorBlockCategories(),

    // Android-spezifisch (abwärtskompatibel durch Default)
    val defaultHomeTab: String = "auto",           // "auto" | "local_subs" | "trending"
    val compactFeed: Boolean = true,
    val enableHistory: Boolean = true,
    val enableResume: Boolean = true,
    val enableAutoplay: Boolean = false
)

@Serializable
data class BackupPayload(
    val version: String = "2.2.1",
    val exportedAt: String = "",
    val settings: AppSettings = AppSettings(),
    val channels: List<String> = emptyList(),
    val watchedIds: List<String> = emptyList(),
    val blacklistChannels: List<String> = emptyList(),
    val blacklistKeywords: List<String> = emptyList(),
    val localSubscriptions: List<String> = emptyList(),
    // Nur Android: fehlt in Backups des Userscripts und älterer App-Versionen
    val library: LibraryData? = null
)

/** Ein Eintrag im Verlauf samt letzter Wiedergabeposition. */
@Serializable
data class HistoryEntry(
    val video: VideoCardItem,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val watchedAt: Long = 0L
)

@Serializable
data class Playlist(
    val id: String,
    val name: String,
    val videos: List<VideoCardItem> = emptyList(),
    val createdAt: Long = 0L
)

@Serializable
data class LibraryData(
    val history: List<HistoryEntry> = emptyList(),
    val watchLater: List<VideoCardItem> = emptyList(),
    val playlists: List<Playlist> = emptyList(),
    val searchHistory: List<String> = emptyList()
)

@Serializable
data class CachedChannelEntry(
    val ts: Long,
    val channelName: String,
    val videos: List<VideoCardItem>,
    val channelId: String = "",
    val avatarUrl: String = ""
)

@Serializable
data class VideoCardItem(
    val videoId: String,
    val title: String,
    val thumbnailUrl: String,
    val durationSec: Long = -1L,
    val durationText: String = "",
    val viewCountText: String = "",
    val relativePublishedText: String = "",
    val exactDateIso: String? = null,
    val ageMinutes: Long = Long.MAX_VALUE,
    val percentWatched: Int = 0,
    val channelKey: String = "",
    val channelName: String = "",
    val channelAvatarUrl: String = "",
    val channelUrl: String = "",
    val orderInChannel: Int = 0,
    val isShort: Boolean = false
)

data class VideoStreamOption(
    val id: String,
    val label: String,
    val height: Int,
    val fps: Int,
    val url: String,
    val isVideoOnly: Boolean
)

data class AudioStreamOption(
    val id: String,
    val label: String,
    val bitrate: Int,
    val isOriginal: Boolean,
    val url: String
)

data class ResolvedStreamSelection(
    val videoUrl: String?,
    val audioUrl: String?,
    val hlsUrl: String?,
    val qualityLabel: String,
    val audioTrackLabel: String,
    val isOriginalAudio: Boolean,
    val isLive: Boolean
)

data class SubtitleOption(
    val id: String,
    val languageTag: String,
    val displayName: String,
    val isAutoGenerated: Boolean,
    val url: String
)

data class VideoDetail(
    val videoId: String,
    val title: String,
    val description: String,
    val channelName: String,
    val channelKey: String,
    val channelUrl: String,
    val channelAvatarUrl: String,
    val viewCount: Long,
    val likeCount: Long,
    val durationSec: Long,
    val exactDateIso: String?,
    val relativeUploadDate: String,
    val thumbnailUrl: String,
    val stream: ResolvedStreamSelection,
    val availableVideoStreams: List<VideoStreamOption>,
    val availableAudioStreams: List<AudioStreamOption>,
    val selectedVideoStream: VideoStreamOption?,
    val selectedAudioStream: AudioStreamOption?,
    val subtitles: List<SubtitleOption>,
    val relatedVideos: List<VideoCardItem>,
    val chapters: List<Chapter> = emptyList()
) {
    fun toCard(): VideoCardItem = VideoCardItem(
        videoId = videoId,
        title = title,
        thumbnailUrl = thumbnailUrl,
        durationSec = durationSec,
        durationText = if (durationSec > 0) Formatters.formatDurationHMS(durationSec) else "",
        viewCountText = if (viewCount >= 0) "${Formatters.formatCompactCount(viewCount)} Aufrufe" else "",
        relativePublishedText = relativeUploadDate,
        exactDateIso = exactDateIso,
        channelKey = channelKey,
        channelName = channelName,
        channelAvatarUrl = channelAvatarUrl,
        channelUrl = channelUrl
    )
}

data class Chapter(
    val title: String,
    val startSec: Long
)

/** Kanal-Treffer in der Suche. */
data class ChannelCardItem(
    val key: String,
    val name: String,
    val avatarUrl: String,
    val subscriberCount: Long
)

data class ChannelHeader(
    val key: String,
    val channelId: String,
    val name: String,
    val avatarUrl: String,
    val bannerUrl: String,
    val subscriberCount: Long,
    val description: String,
    val url: String,
    val hasLiveTab: Boolean
)

data class CommentItem(
    val author: String,
    val avatarUrl: String,
    val text: String,
    val likeCount: Int,
    val dateText: String
)

data class SponsorSegment(
    val uuid: String,
    val category: String,
    val startSec: Double,
    val endSec: Double,
    val actionType: String = "skip"
)

data class TranscriptSegment(
    val startSec: Double,
    val text: String
)

data class AuthState(
    val isLoggedIn: Boolean = false,
    val cookieHeader: String = "",
    val accountHint: String = ""
)
