package com.deepnight.ambient

import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.deepnight.ambient.audio.AmbientAudioEngine
import com.deepnight.ambient.ui.AmbientScreen
import com.deepnight.ambient.ui.theme.DeepNightAmbientTheme

class MainActivity : ComponentActivity() {

    private val viewModel: AmbientViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Keep TV screen awake while playing ambient visuals until sleep timer finishes
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        hideSystemBars()
        handleDeepLink(intent)

        setContent {
            DeepNightAmbientTheme {
                AmbientScreen(
                    viewModel = viewModel,
                    onSleepCompleted = {
                        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                        finish()
                    }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleDeepLink(intent)
    }

    override fun onResume() {
        super.onResume()
        hideSystemBars()
        AmbientAudioEngine.resumeAll()
    }

    override fun onStop() {
        super.onStop()
        if (isFinishing) {
            AmbientAudioEngine.stopPlayback(this)
        }
    }

    private fun handleDeepLink(intent: Intent?) {
        if (intent == null) return
        val uri = intent.data
        if (uri?.scheme.equals("deepnightambient", ignoreCase = true)) {
            viewModel.handleExternalCommand(
                sceneQuery = uri?.getQueryParameter("scene"),
                radioQuery = uri?.getQueryParameter("radio"),
                soundQuery = uri?.getQueryParameter("sound"),
                weatherQuery = uri?.getQueryParameter("weather"),
                timerMinutes = uri?.getQueryParameter("timer")?.toIntOrNull(),
                nightMode = uri?.getQueryParameter("night")?.toBooleanStrictOrNull(),
                freeQuery = uri?.getQueryParameter("q") ?: uri?.getQueryParameter("query")
            )
            return
        }

        // Standard Android TV system search / Google Assistant / external voice commands
        val rawQuery = intent.getStringExtra(android.app.SearchManager.QUERY)
            ?: intent.getStringExtra(android.provider.MediaStore.EXTRA_MEDIA_TITLE)
            ?: intent.getStringExtra("query")
            ?: intent.getStringExtra(Intent.EXTRA_TEXT)
        if (!rawQuery.isNullOrBlank()) {
            viewModel.handleExternalCommand(freeQuery = rawQuery.trim())
        }
    }

    private fun hideSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }
}
