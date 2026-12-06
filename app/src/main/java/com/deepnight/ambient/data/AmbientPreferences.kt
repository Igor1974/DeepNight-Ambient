package com.deepnight.ambient.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit

class AmbientPreferences(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("deepnight_ambient_prefs", Context.MODE_PRIVATE)

    var lastSceneId: String
        get() {
            val saved = prefs.getString("last_scene_id", DefaultAmbientScenes.all.first().id)
                ?: DefaultAmbientScenes.all.first().id
            return when {
                saved.startsWith("loop_") -> "sonic_tunnel_3d"
                saved == "blue_star_tunnel" -> "sonic_tunnel_3d"
                saved == "neon_rain_2099" -> "prism_highway_3d"
                saved == "abyssal_garden" -> "abyssal_ocean"
                else -> saved
            }
        }
        set(value) = prefs.edit { putString("last_scene_id", value) }

    var lastStationId: String
        get() = prefs.getString("last_station_id", "somafm-groovesalad") ?: "somafm-groovesalad"
        set(value) = prefs.edit { putString("last_station_id", value) }

    var radioVolume: Float
        get() = prefs.getFloat("radio_volume", 0.75f).coerceIn(0f, 1f)
        set(value) = prefs.edit { putFloat("radio_volume", value.coerceIn(0f, 1f)) }

    var nightModeDrc: Boolean
        get() = prefs.getBoolean("night_mode_drc", true)
        set(value) = prefs.edit { putBoolean("night_mode_drc", value) }

    var weatherFxMode: WeatherFxMode
        get() {
            val id = prefs.getString("weather_fx_mode", WeatherFxMode.AUTO.id)
            return WeatherFxMode.entries.firstOrNull { it.id == id } ?: WeatherFxMode.AUTO
        }
        set(value) = prefs.edit { putString("weather_fx_mode", value.id) }

    var hudPosition: HudPosition
        get() {
            val id = prefs.getString("hud_position", HudPosition.TOP_RIGHT.id)
            return HudPosition.entries.firstOrNull { it.id == id } ?: HudPosition.TOP_RIGHT
        }
        set(value) = prefs.edit { putString("hud_position", value.id) }

    var visualizerMode: VisualizerMode
        get() {
            val id = prefs.getString("visualizer_mode", VisualizerMode.DOT_MATRIX.id)
            return VisualizerMode.entries.firstOrNull { it.id == id } ?: VisualizerMode.DOT_MATRIX
        }
        set(value) = prefs.edit { putString("visualizer_mode", value.id) }

    var favoriteStationIds: Set<String>
        get() = prefs.getStringSet("favorite_stations", emptySet())?.toSet() ?: emptySet()
        set(value) = prefs.edit { putStringSet("favorite_stations", value) }

    var customStreamUrl: String
        get() = prefs.getString("custom_stream_url", "") ?: ""
        set(value) = prefs.edit { putString("custom_stream_url", value.trim()) }

    fun getSoundscapeLevel(channel: SoundscapeChannel): Float {
        return prefs.getFloat("sound_${channel.id}", 0f).coerceIn(0f, 1f)
    }

    fun setSoundscapeLevel(channel: SoundscapeChannel, level: Float) {
        prefs.edit { putFloat("sound_${channel.id}", level.coerceIn(0f, 1f)) }
    }

    fun loadAllSoundscapeLevels(): Map<SoundscapeChannel, Float> =
        SoundscapeChannel.entries.associateWith { getSoundscapeLevel(it) }
}
