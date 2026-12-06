package com.deepnight.ambient.dream

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings

/**
 * Helper for inspecting and configuring DeepNight Ambient as Android / Android TV System Screensaver.
 */
object ScreensaverHelper {
    const val DREAM_COMPONENT_SHORT = "com.deepnight.ambient/.dream.AmbientDreamService"

    fun isActiveSystemScreensaver(context: Context): Boolean {
        return try {
            val active = Settings.Secure.getString(
                context.applicationContext.contentResolver,
                "screensaver_components",
            ).orEmpty()
            active.contains("com.deepnight.ambient") && active.contains("AmbientDreamService")
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Tries to directly activate DeepNight Ambient as the system screensaver if WRITE_SECURE_SETTINGS
     * is granted (e.g. via ADB/DeepNight OS), otherwise opens Android / Android TV Screen Saver settings.
     *
     * @return true if activated directly without needing system UI, false if settings UI was opened.
     */
    fun activateOrOpenSettings(context: Context): Boolean {
        // 1. Direct activation when WRITE_SECURE_SETTINGS is available
        try {
            val resolver = context.applicationContext.contentResolver
            val ok1 = Settings.Secure.putInt(resolver, "screensaver_enabled", 1)
            val ok2 = Settings.Secure.putInt(resolver, "screensaver_activate_on_sleep", 1)
            val ok3 = Settings.Secure.putString(resolver, "screensaver_components", DREAM_COMPONENT_SHORT)
            if (ok1 && ok2 && ok3 && isActiveSystemScreensaver(context)) {
                return true
            }
        } catch (_: SecurityException) {
            // Normal non-privileged app path: launch system Screensaver settings UI
        } catch (_: Exception) {
        }

        // 2. Launch Android / Android TV / Google TV system Screensaver picker
        val candidates = listOf(
            Intent(Settings.ACTION_DREAM_SETTINGS),
            Intent("com.google.android.tv.settings.ambient"),
            Intent().setComponent(
                ComponentName(
                    "com.android.tv.settings",
                    "com.android.tv.settings.device.display.daydream.DaydreamActivity"
                )
            ),
            Intent(Settings.ACTION_DISPLAY_SETTINGS),
            Intent(Settings.ACTION_SETTINGS)
        )

        for (intent in candidates) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try {
                context.startActivity(intent)
                return false
            } catch (_: Exception) {
                // Try next candidate
            }
        }
        return false
    }
}
