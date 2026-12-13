package de.cleantube.app.player

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import de.cleantube.app.data.AppDownloader
import de.cleantube.app.model.AudioStreamOption
import de.cleantube.app.model.SubtitleOption
import de.cleantube.app.model.VideoDetail
import de.cleantube.app.model.VideoStreamOption
import okhttp3.OkHttpClient

@OptIn(UnstableApi::class)
class PlayerController(
    context: Context,
    okHttpClient: OkHttpClient
) {
    private val appContext = context.applicationContext
    private val dataSourceFactory = OkHttpDataSource.Factory(okHttpClient)
        .setUserAgent(AppDownloader.USER_AGENT)

    val exoPlayer: ExoPlayer = ExoPlayer.Builder(appContext)
        .setMediaSourceFactory(
            DefaultMediaSourceFactory(appContext).setDataSourceFactory(dataSourceFactory)
        )
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                .build(),
            true
        )
        .setHandleAudioBecomingNoisy(true)
        .apply {
            val hasWakeLock = ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.WAKE_LOCK
            ) == PackageManager.PERMISSION_GRANTED
            if (hasWakeLock) {
                setWakeMode(C.WAKE_MODE_LOCAL)
            }
        }
        .build()

    fun loadAndPlay(
        detail: VideoDetail,
        videoOption: VideoStreamOption? = detail.selectedVideoStream,
        audioOption: AudioStreamOption? = detail.selectedAudioStream,
        subtitleOption: SubtitleOption? = null,
        startPositionMs: Long = 0L,
        autoPlay: Boolean = true
    ) {
        val metadataBuilder = MediaMetadata.Builder()
            .setTitle(detail.title)
            .setDisplayTitle(detail.title)
            .setArtist(detail.channelName)
        if (detail.thumbnailUrl.isNotBlank()) {
            metadataBuilder.setArtworkUri(Uri.parse(detail.thumbnailUrl))
        }
        val metadata = metadataBuilder.build()

        val subtitleLang = subtitleOption?.languageTag?.ifBlank { "und" }
        val subtitleConfigs = if (subtitleOption != null) {
            val vttUrl = toVttSubtitleUrl(subtitleOption.url)
            listOf(
                MediaItem.SubtitleConfiguration.Builder(Uri.parse(vttUrl))
                    .setMimeType(MimeTypes.TEXT_VTT)
                    .setLanguage(subtitleLang)
                    .setLabel(subtitleOption.displayName)
                    .setSelectionFlags(C.SELECTION_FLAG_DEFAULT or C.SELECTION_FLAG_FORCED)
                    .build()
            )
        } else {
            emptyList()
        }

        val defaultFactory = DefaultMediaSourceFactory(appContext)
            .setDataSourceFactory(dataSourceFactory)
        val progressiveFactory = ProgressiveMediaSource.Factory(dataSourceFactory)

        val videoUrl = videoOption?.url ?: detail.stream.videoUrl
        val audioUrl = if (videoOption != null) {
            if (videoOption.isVideoOnly) (audioOption?.url ?: detail.stream.audioUrl) else null
        } else {
            audioOption?.url ?: detail.stream.audioUrl
        }
        val hlsUrl = detail.stream.hlsUrl

        when {
            !hlsUrl.isNullOrBlank() -> {
                val item = MediaItem.Builder()
                    .setUri(hlsUrl)
                    .setMediaMetadata(metadata)
                    .setSubtitleConfigurations(subtitleConfigs)
                    .build()
                exoPlayer.setMediaSource(defaultFactory.createMediaSource(item), startPositionMs)
            }
            !videoUrl.isNullOrBlank() && !audioUrl.isNullOrBlank() -> {
                val videoItem = MediaItem.Builder()
                    .setUri(videoUrl)
                    .setMediaMetadata(metadata)
                    .setSubtitleConfigurations(subtitleConfigs)
                    .build()
                val audioItem = MediaItem.fromUri(audioUrl)
                val merged = MergingMediaSource(
                    true,
                    defaultFactory.createMediaSource(videoItem),
                    progressiveFactory.createMediaSource(audioItem)
                )
                exoPlayer.setMediaSource(merged, startPositionMs)
            }
            !videoUrl.isNullOrBlank() -> {
                val item = MediaItem.Builder()
                    .setUri(videoUrl)
                    .setMediaMetadata(metadata)
                    .setSubtitleConfigurations(subtitleConfigs)
                    .build()
                exoPlayer.setMediaSource(defaultFactory.createMediaSource(item), startPositionMs)
            }
            !audioUrl.isNullOrBlank() -> {
                val item = MediaItem.Builder()
                    .setUri(audioUrl)
                    .setMediaMetadata(metadata)
                    .setSubtitleConfigurations(subtitleConfigs)
                    .build()
                exoPlayer.setMediaSource(defaultFactory.createMediaSource(item), startPositionMs)
            }
        }

        exoPlayer.playlistMetadata = metadata
        val trackParamsBuilder = exoPlayer.trackSelectionParameters
            .buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, subtitleOption == null)
        if (subtitleOption != null) {
            trackParamsBuilder
                .setPreferredTextLanguage(subtitleLang)
                .setSelectUndeterminedTextLanguage(true)
                .setIgnoredTextSelectionFlags(0)
        } else {
            trackParamsBuilder.setPreferredTextLanguage(null)
        }
        exoPlayer.trackSelectionParameters = trackParamsBuilder.build()

        exoPlayer.prepare()
        exoPlayer.playWhenReady = autoPlay
    }

    fun setSpeed(speed: Float) {
        exoPlayer.playbackParameters = PlaybackParameters(speed)
    }

    fun stopPlayback() {
        exoPlayer.stop()
        exoPlayer.clearMediaItems()
    }

    fun release() {
        exoPlayer.release()
    }

    private fun toVttSubtitleUrl(baseUrl: String): String {
        return when {
            baseUrl.contains("fmt=", ignoreCase = true) ->
                baseUrl.replace(Regex("fmt=[^&]+", RegexOption.IGNORE_CASE), "fmt=vtt")
            baseUrl.contains("?") -> "$baseUrl&fmt=vtt"
            else -> "$baseUrl?fmt=vtt"
        }
    }
}
