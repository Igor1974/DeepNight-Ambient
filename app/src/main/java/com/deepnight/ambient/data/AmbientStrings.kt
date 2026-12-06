package com.deepnight.ambient.data

import java.util.Locale

/**
 * Bilingual EN/RU localization dictionary adhering to DeepNight Ecosystem standards.
 */
object AmbientStrings {
    fun isRussian(): Boolean = Locale.getDefault().language.equals("ru", ignoreCase = true)

    fun collapseToScreensaver(ru: Boolean) = if (ru) "В заставку" else "Screensaver"
    fun systemScreensaver(ru: Boolean) = if (ru) "Заставка ТВ" else "TV Screensaver"
    fun systemScreensaverActive(ru: Boolean) = if (ru) "Заставка ТВ ✓" else "TV Screensaver ✓"
    fun systemScreensaverHint(ru: Boolean) = if (ru) {
        "Выберите DeepNight Ambient в системных настройках заставки"
    } else {
        "Select DeepNight Ambient in Android TV Screen Saver settings"
    }
    fun systemScreensaverActivated(ru: Boolean) = if (ru) {
        "DeepNight Ambient установлен системной заставкой"
    } else {
        "DeepNight Ambient set as system screensaver"
    }

    fun worldsHeader(ru: Boolean) = if (ru) "КАТАЛОГ РАДИО" else "RADIO CATALOG"
    fun atmosphereHeader(ru: Boolean) = if (ru) "АТМОСФЕРА И ПОГОДА" else "ATMOSPHERE & WEATHER"
    fun sceneLabel(ru: Boolean) = if (ru) "3D СЦЕНА" else "3D SCENE"
    fun weatherFxLabel(ru: Boolean) = if (ru) "ПОГОДНЫЕ ЭФФЕКТЫ" else "LIVE WEATHER FX"
    fun mixerHeader(ru: Boolean) = if (ru) "МИКШЕР ШУМОВ" else "SOUNDSCAPE MIXER"

    fun moodLabel(mood: String, ru: Boolean): String = when (mood.uppercase()) {
        "ALL" -> if (ru) "Все станции" else "All Stations"
        "FAVORITES" -> if (ru) "Избранное" else "Favorites"
        "AMBIENT" -> if (ru) "Эмбиент" else "Ambient"
        "COSMOS" -> if (ru) "Космос" else "Cosmos"
        "SYNTHWAVE" -> if (ru) "Синтвейв" else "Synthwave"
        "LOFI" -> if (ru) "Ло-Фай" else "Lo-Fi"
        "JAZZ" -> if (ru) "Джаз" else "Jazz"
        "CLASSICAL" -> if (ru) "Классика" else "Classical"
        "POP" -> if (ru) "Поп" else "Pop"
        "ROCK" -> if (ru) "Рок" else "Rock"
        "ELECTRONIC" -> if (ru) "Электроника" else "Electronic"
        "DANCE" -> if (ru) "Танцевальная" else "Dance"
        "DEEP HOUSE" -> "Deep House"
        "HOUSE" -> if (ru) "Хаус" else "House"
        "TECHNO" -> if (ru) "Техно" else "Techno"
        "TRANCE" -> if (ru) "Транс" else "Trance"
        "CHILLOUT" -> if (ru) "Чилл-аут" else "Chillout"
        "LOUNGE" -> if (ru) "Лаунж" else "Lounge"
        "RELAX" -> if (ru) "Релакс" else "Relax"
        "RETRO" -> if (ru) "Ретро" else "Retro"
        "DISCO" -> if (ru) "Диско" else "Disco"
        "METAL" -> if (ru) "Метал" else "Metal"
        "RAP" -> if (ru) "Рэп" else "Rap"
        "HIP-HOP", "HIP HOP" -> if (ru) "Хип-Хоп" else "Hip-Hop"
        "CHANSON" -> if (ru) "Шансон" else "Chanson"
        "RUSSIAN" -> if (ru) "Русское" else "Russian"
        "RUSSIAN POP" -> if (ru) "Русский Поп" else "Russian Pop"
        "RUSSIAN ROCK" -> if (ru) "Русский Рок" else "Russian Rock"
        "NEWS" -> if (ru) "Новости" else "News"
        "BLUES" -> if (ru) "Блюз" else "Blues"
        "SOUL" -> if (ru) "Соул" else "Soul"
        "DRUM & BASS", "DRUM AND BASS" -> "Drum & Bass"
        "CLASSIC ROCK" -> if (ru) "Классик Рок" else "Classic Rock"
        "EURODANCE" -> "Eurodance"
        else -> mood.lowercase().replaceFirstChar { it.uppercase() }
    }

    fun radioVolume(ru: Boolean) = if (ru) "Радио" else "Radio"
    fun buffering(ru: Boolean) = if (ru) "Подключение к потоку..." else "Connecting to stream..."
    fun streamError(ru: Boolean) = if (ru) "Переподключение к потоку..." else "Reconnecting stream..."
    fun radioPaused(ru: Boolean) = if (ru) "Радио на паузе" else "Radio Paused"

    fun resetMixer(ru: Boolean) = if (ru) "Тишина" else "Mute FX"
    fun nightModeShort(ru: Boolean) = if (ru) "Ночной DRC" else "Night DRC"
    fun hudShort(ru: Boolean) = if (ru) "Виджет" else "HUD"
    fun visualizerShort(ru: Boolean) = if (ru) "Спектр" else "Spectrum"
    fun sleepShort(ru: Boolean) = if (ru) "Сон" else "Sleep"
    fun sleepOff(ru: Boolean) = if (ru) "Выкл" else "Off"
    fun minutesShort(min: Int, ru: Boolean) = if (ru) "${min}м" else "${min}m"
    fun sleepRemaining(formatted: String, ru: Boolean) = if (ru) "Сон через $formatted" else "Sleep in $formatted"

    fun dpadHint(ru: Boolean) = if (ru) {
        "◀ ▶ Сцена   •   ▲ ▼ Станция   •   OK Голографический тюнер"
    } else {
        "◀ ▶ Scene   •   ▲ ▼ Station   •   OK Holographic Tuner"
    }

    fun weatherDesc(code: Int, ru: Boolean): String = when (code) {
        0 -> if (ru) "Ясно" else "Clear"
        1, 2, 3 -> if (ru) "Облачно" else "Cloudy"
        45, 48 -> if (ru) "Туман" else "Fog"
        51, 53, 55, 61, 63, 65, 80, 81, 82 -> if (ru) "Дождь" else "Rain"
        71, 73, 75, 77, 85, 86 -> if (ru) "Снег" else "Snow"
        95, 96, 99 -> if (ru) "Гроза" else "Storm"
        else -> if (ru) "Атмосфера" else "Ambient"
    }

    fun onLabel(ru: Boolean) = if (ru) "ВКЛ" else "ON"
    fun offLabel(ru: Boolean) = if (ru) "ВЫКЛ" else "OFF"
    fun emptyFavorites(ru: Boolean) = if (ru) "Нажмите ★ на станции, чтобы добавить в избранное" else "Tap ★ on a station to add it to favorites"
}
