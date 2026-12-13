package de.cleantube.app.player

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import de.cleantube.app.data.AppDownloader
import de.cleantube.app.model.VideoDetail
import okhttp3.OkHttpClient

class PlayerController(
    context: Context,
    okHttpClient: OkHttpClient
) {
    private val dataSourceFactory = OkHttpDataSource.Factory(okHttpClient)
        .setUserAgent(AppDownloader.USER_AGENT)

    val exoPlayer: ExoPlayer = ExoPlayer.Builder(context.applicationContext)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                .build(),
            true
        )
        .setHandleAudioBecomingNoisy(true)
        .build()

    @OptIn(UnstableApi::class)
    fun loadAndPlay(detail: VideoDetail) {
        val metadata = MediaMetadata.Builder()
            .setTitle(detail.title)
            .setArtist(detail.channelName)
            .setArtworkUri(Uri.parse(detail.thumbnailUrl))
            .build()

        val s = detail.stream
        when {
            !s.hlsUrl.isNullOrBlank() -> {
                val item = MediaItem.Builder()
                    .setUri(s.hlsUrl)
                    .setMediaMetadata(metadata)
                    .build()
                val source = HlsMediaSource.Factory(dataSourceFactory).createMediaSource(item)
                exoPlayer.setMediaSource(source)
            }
            !s.videoUrl.isNullOrBlank() && !s.audioUrl.isNullOrBlank() -> {
                val videoItem = MediaItem.Builder()
                    .setUri(s.videoUrl)
                    .setMediaMetadata(metadata)
                    .build()
                val audioItem = MediaItem.fromUri(s.audioUrl)
                val progressiveFactory = ProgressiveMediaSource.Factory(dataSourceFactory)
                val merged = MergingMediaSource(
                    true,
                    progressiveFactory.createMediaSource(videoItem),
                    progressiveFactory.createMediaSource(audioItem)
                )
                exoPlayer.setMediaSource(merged)
            }
            !s.videoUrl.isNullOrBlank() -> {
                val item = MediaItem.Builder()
                    .setUri(s.videoUrl)
                    .setMediaMetadata(metadata)
                    .build()
                val source = ProgressiveMediaSource.Factory(dataSourceFactory).createMediaSource(item)
                exoPlayer.setMediaSource(source)
            }
            !s.audioUrl.isNullOrBlank() -> {
                val item = MediaItem.Builder()
                    .setUri(s.audioUrl)
                    .setMediaMetadata(metadata)
                    .build()
                val source = ProgressiveMediaSource.Factory(dataSourceFactory).createMediaSource(item)
                exoPlayer.setMediaSource(source)
            }
        }
        exoPlayer.prepare()
        exoPlayer.playWhenReady = true
    }

    fun setSpeed(speed: Float) {
        exoPlayer.playbackParameters = PlaybackParameters(speed)
    }

    fun release() {
        exoPlayer.release()
    }
}
