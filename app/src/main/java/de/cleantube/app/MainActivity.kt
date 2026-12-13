package de.cleantube.app

import android.app.PictureInPictureParams
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.Color
import de.cleantube.app.player.PlaybackService
import de.cleantube.app.ui.CleanTubeRoot
import de.cleantube.app.ui.CleanTubeViewModel

class MainActivity : ComponentActivity() {
    private val viewModel: CleanTubeViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        runCatching { startService(Intent(this, PlaybackService::class.java)) }
        handleIncomingIntent(intent)

        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Color(0xFF3EA6FF),
                    background = Color(0xFF0F0F0F),
                    surface = Color(0xFF181818),
                    surfaceVariant = Color(0xFF242424)
                )
            ) {
                CleanTubeRoot(
                    viewModel = viewModel,
                    onEnterPip = { enterPipIfPossible() }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingIntent(intent)
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (viewModel.uiState.value.activeVideoId != null &&
            viewModel.player.isPlaying
        ) {
            enterPipIfPossible()
        }
    }

    private fun enterPipIfPossible() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val params = PictureInPictureParams.Builder()
                .setAspectRatio(Rational(16, 9))
                .build()
            runCatching { enterPictureInPictureMode(params) }
        }
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        val rawUrl = when (intent.action) {
            Intent.ACTION_VIEW -> intent.dataString
            Intent.ACTION_SEND -> intent.getStringExtra(Intent.EXTRA_TEXT)
            else -> null
        } ?: return
        viewModel.handleExternalYouTubeUrl(rawUrl)
    }
}
