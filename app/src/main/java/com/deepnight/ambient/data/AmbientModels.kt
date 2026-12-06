package com.deepnight.ambient.data

import com.google.gson.annotations.SerializedName

enum class AmbientSceneType {
    SHADER,
    VIDEO_ASSET,
    EXTERNAL_STREAM
}

enum class ShaderKind(val id: Int) {
    FIREPLACE(0),
    SINGULARITY(1),
    SONIC_TUNNEL(2),
    AURORA_LAKE(4),
    ABYSSAL_OCEAN(5),
    ORBITAL_PLANET(6),
    FIREWORKS(7),
    BASS_FOUNTAINS(8),
    CLARITY_LANTERNS(9),
    PRISM_HIGHWAY(10)
}

/**
 * Live 3D Weather FX Overlay rendered by C++20 GLES 3.0 Instanced Particle Engine.
 */
enum class WeatherFxMode(
    val id: String,
    val nativeId: Int,
    val titleRu: String,
    val titleEn: String
) {
    AUTO("auto", -1, "Авто (по погоде)", "Auto (Live Weather)"),
    CLEAR("clear", 0, "Ясно", "Clear"),
    SNOW("snow", 1, "Снегопад 3D", "3D Snowfall"),
    RAIN("rain", 2, "Дождь 3D", "3D Rain"),
    STORM("storm", 3, "Гроза и молнии", "Thunderstorm"),
    FOG("fog", 4, "Ночной туман", "Nocturnal Fog"),
    STARFALL("starfall", 5, "Искры / Звездопад", "Embers & Starfall");

    fun title(isRu: Boolean): String = if (isRu) titleRu else titleEn

    fun next(): WeatherFxMode {
        val list = entries
        return list[(ordinal + 1) % list.size]
    }

    /**
     * Resolves the C++ GLES 3.0 weather effect ID (0..5), mapping live Open-Meteo WMO codes when in AUTO mode.
     */
    fun resolveNativeFxId(liveWeatherCode: Int?): Int {
        if (this != AUTO) return nativeId
        val code = liveWeatherCode ?: return 0
        return when (code) {
            71, 73, 75, 77, 85, 86 -> SNOW.nativeId
            51, 53, 55, 61, 63, 65, 80, 81, 82 -> RAIN.nativeId
            95, 96, 99 -> STORM.nativeId
            45, 48 -> FOG.nativeId
            else -> CLEAR.nativeId
        }
    }
}

data class AmbientScene(
    val id: String,
    val titleRu: String,
    val titleEn: String,
    val subtitleRu: String,
    val subtitleEn: String,
    val type: AmbientSceneType,
    val shaderKind: ShaderKind = ShaderKind.FIREPLACE,
    val mediaUri: String? = null,
    val accentHex: Long = 0xFFFF6D00,
    val recommendedSoundscape: SoundscapeChannel? = null
) {
    fun title(isRu: Boolean): String = if (isRu) titleRu else titleEn
    fun subtitle(isRu: Boolean): String = if (isRu) subtitleRu else subtitleEn
}

data class AmbientStation(
    @SerializedName("id")
    val id: String = "",
    @SerializedName("name")
    val name: String = "",
    @SerializedName("url")
    val url: String = "",
    @SerializedName("mood")
    val mood: String = "AMBIENT",
    @SerializedName("subtitle")
    val subtitle: String = "",
    @SerializedName("bitrate")
    val bitrate: Int = 128,
    @SerializedName("codec")
    val codec: String = "AAC",
    @SerializedName("favicon")
    val favicon: String? = null,
    @SerializedName("tags")
    val tags: String = "",
    @SerializedName("countryCode")
    val countryCode: String? = null,
    @SerializedName("isCurated")
    val isCurated: Boolean = false
) {
    val normalizedBitrate: Int
        get() = if (bitrate > 1000) bitrate / 1000 else bitrate

    private val codecWeight: Int
        get() {
            val c = codec.uppercase()
            return when {
                c.contains("OPUS") -> 3
                c.contains("AAC") -> 2
                c.contains("MP3") || c.contains("OGG") -> 1
                else -> 0
            }
        }

    val qualityScore: Int
        get() = (codecWeight shl 16) + normalizedBitrate

    fun effectiveSubtitle(): String {
        if (subtitle.isNotBlank()) return subtitle
        if (tags.isNotBlank()) {
            return tags.split(',')
                .map { it.trim() }
                .filter { it.length in 2..22 && !it.startsWith("#") }
                .take(3)
                .joinToString(" • ") { tag -> tag.replaceFirstChar { it.uppercase() } }
                .ifBlank { formatCodecBitrate() }
        }
        return formatCodecBitrate()
    }

    fun formatCodecBitrate(): String {
        val c = codec.ifBlank { "STREAM" }.uppercase()
        val br = normalizedBitrate
        return if (br > 0) "$c $br kbps" else c
    }

    fun matchesGenre(genre: String): Boolean {
        if (genre.equals("ALL", ignoreCase = true)) return true
        if (mood.equals(genre, ignoreCase = true)) return true
        return tags.contains(genre, ignoreCase = true)
    }
}

enum class SoundscapeChannel(
    val id: String,
    val titleRu: String,
    val titleEn: String
) {
    FIREPLACE("fireplace", "Треск камина", "Fireplace Crackle"),
    RAIN("rain", "Ночной дождь", "Night Rain"),
    THUNDER("thunder", "Далёкий гром", "Distant Thunder"),
    OCEAN("ocean", "Шум океана", "Ocean Waves"),
    STARSHIP("starship", "Гул звездолёта", "Starship Hum"),
    WIND("wind", "Ночной ветер", "Night Wind");

    fun title(isRu: Boolean): String = if (isRu) titleRu else titleEn
}

enum class HudPosition(val id: String, val labelRu: String, val labelEn: String) {
    TOP_LEFT("top_left", "Сверху слева", "Top Left"),
    TOP_RIGHT("top_right", "Сверху справа", "Top Right"),
    BOTTOM_LEFT("bottom_left", "Снизу слева", "Bottom Left"),
    BOTTOM_RIGHT("bottom_right", "Снизу справа", "Bottom Right"),
    HIDDEN("hidden", "Скрыт", "Hidden");

    fun label(isRu: Boolean): String = if (isRu) labelRu else labelEn

    fun next(): HudPosition {
        val values = entries
        return values[(ordinal + 1) % values.size]
    }
}

enum class VisualizerMode(val id: String, val labelRu: String, val labelEn: String) {
    DOT_MATRIX("dot_matrix", "Dot-Matrix Спектр", "Dot-Matrix Spectrum"),
    CORNER_MINI("corner_mini", "Мини-спектр", "Corner Mini"),
    OFF("off", "Выключен", "Off");

    fun label(isRu: Boolean): String = if (isRu) labelRu else labelEn

    fun next(): VisualizerMode {
        val values = entries
        return values[(ordinal + 1) % values.size]
    }
}

enum class RadioPlaybackStatus {
    PLAYING,
    PAUSED,
    BUFFERING,
    STOPPED,
    ERROR
}

data class WeatherSnapshot(
    val temperatureC: Int,
    val weatherCode: Int,
    val cityName: String? = null
)

object DefaultAmbientScenes {
    val all: List<AmbientScene> = listOf(
        AmbientScene(
            id = "prism_highway_3d",
            titleRu = "Призматическое Шоссе 3D",
            titleEn = "Neon Prism Highway 3D",
            subtitleRu = "Ночное шоссе, синие огни полосы, световые треугольные порталы и звёздное небо",
            subtitleEn = "Midnight highway, cobalt runway lights, rotating LED prism portals & starry cosmos",
            type = AmbientSceneType.SHADER,
            shaderKind = ShaderKind.PRISM_HIGHWAY,
            accentHex = 0xFF40C4FF,
            recommendedSoundscape = SoundscapeChannel.STARSHIP
        ),
        AmbientScene(
            id = "sonic_tunnel_3d",
            titleRu = "Синий Звёздный Тоннель 3D",
            titleEn = "Blue Cosmic Star Tunnel 3D",
            subtitleRu = "Сапфировый ворп-тоннель из летящих звёзд и пульсирующих световых колец",
            subtitleEn = "Deep sapphire 3D warp tunnel with streaming stars & pulsing energy rings",
            type = AmbientSceneType.SHADER,
            shaderKind = ShaderKind.SONIC_TUNNEL,
            accentHex = 0xFF00E5FF,
            recommendedSoundscape = SoundscapeChannel.STARSHIP
        ),
        AmbientScene(
            id = "bass_fountains_3d",
            titleRu = "Жидкая Корона 3D (Dolby Splash)",
            titleEn = "Dolby Liquid Crown Splash 3D",
            subtitleRu = "Фотореалистичный всплеск жидкой короны с золотой рефракцией и звуковой каплей",
            subtitleEn = "Volumetric Dolby fluid crown splash, amber refraction & acoustic drop impact",
            type = AmbientSceneType.SHADER,
            shaderKind = ShaderKind.BASS_FOUNTAINS,
            accentHex = 0xFFFFAB40,
            recommendedSoundscape = SoundscapeChannel.WIND
        ),
        AmbientScene(
            id = "clarity_lanterns_3d",
            titleRu = "Небесные Фонарики 3D",
            titleEn = "Golden Sky Lanterns 3D",
            subtitleRu = "Тысячи тёплых фонариков над мерцающим горизонтом звёздной пыли",
            subtitleEn = "Rising golden sky lanterns over a shimmering sapphire stardust horizon",
            type = AmbientSceneType.SHADER,
            shaderKind = ShaderKind.CLARITY_LANTERNS,
            accentHex = 0xFFFFAB40,
            recommendedSoundscape = SoundscapeChannel.WIND
        ),
        AmbientScene(
            id = "fireplace_3d",
            titleRu = "Живой камин 3D",
            titleEn = "Volumetric Hearth 3D",
            subtitleRu = "Объёмное пламя, раскалённые дубовые угли и живой треск",
            subtitleEn = "Volumetric flames, glowing oak embers & warm hearth",
            type = AmbientSceneType.SHADER,
            shaderKind = ShaderKind.FIREPLACE,
            accentHex = 0xFFFF6D00,
            recommendedSoundscape = SoundscapeChannel.FIREPLACE
        ),
        AmbientScene(
            id = "singularity_3d",
            titleRu = "Гаргантюа 3D",
            titleEn = "DeepNight Singularity 3D",
            subtitleRu = "Релятивистская чёрная дыра, аккреционный диск и звёздная туманность",
            subtitleEn = "Relativistic black hole, glowing accretion disk & warped cosmos",
            type = AmbientSceneType.SHADER,
            shaderKind = ShaderKind.SINGULARITY,
            accentHex = 0xFF00E5FF,
            recommendedSoundscape = SoundscapeChannel.STARSHIP
        ),
        AmbientScene(
            id = "aurora_lake",
            titleRu = "Озеро Сияния 3D",
            titleEn = "Aurora Lake 3D",
            subtitleRu = "Северное сияние, альпийские горы и живое отражение на воде",
            subtitleEn = "Volumetric northern lights, alpine ridge & mirror water ripples",
            type = AmbientSceneType.SHADER,
            shaderKind = ShaderKind.AURORA_LAKE,
            accentHex = 0xFF00E676,
            recommendedSoundscape = SoundscapeChannel.WIND
        ),
        AmbientScene(
            id = "abyssal_ocean",
            titleRu = "Глубокий Океан 3D",
            titleEn = "Abyssal Ocean 3D",
            subtitleRu = "Подводные лучи света, каустика и биолюминесценция глубин",
            subtitleEn = "Underwater god-rays, shimmering caustics & deep bioluminescence",
            type = AmbientSceneType.SHADER,
            shaderKind = ShaderKind.ABYSSAL_OCEAN,
            accentHex = 0xFF18FFFF,
            recommendedSoundscape = SoundscapeChannel.OCEAN
        ),
        AmbientScene(
            id = "orbital_planet_3d",
            titleRu = "Летающая Планета 3D",
            titleEn = "Orbital Planet 3D",
            subtitleRu = "Облёт планеты с кольцами, атмосферой, огнями городов и луной",
            subtitleEn = "3D orbital flyby around a ringed planet, city lights & moon",
            type = AmbientSceneType.SHADER,
            shaderKind = ShaderKind.ORBITAL_PLANET,
            accentHex = 0xFF38BDF8,
            recommendedSoundscape = SoundscapeChannel.STARSHIP
        ),
        AmbientScene(
            id = "fireworks_3d",
            titleRu = "Ночной Салют 3D",
            titleEn = "Midnight Fireworks 3D",
            subtitleRu = "Праздничные залпы над городом с живым отражением в воде",
            subtitleEn = "Real-time HDR fireworks over night skyline & bay reflections",
            type = AmbientSceneType.SHADER,
            shaderKind = ShaderKind.FIREWORKS,
            accentHex = 0xFFFFB74D,
            recommendedSoundscape = SoundscapeChannel.WIND
        )
    )
}
