package com.deepnight.ambient

import android.annotation.SuppressLint
import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.deepnight.ambient.audio.AmbientAudioEngine
import com.deepnight.ambient.data.AmbientPreferences
import com.deepnight.ambient.data.AmbientScene
import com.deepnight.ambient.data.AmbientSceneType
import com.deepnight.ambient.data.AmbientStation
import com.deepnight.ambient.data.AmbientStrings
import com.deepnight.ambient.data.DefaultAmbientScenes
import com.deepnight.ambient.data.HudPosition
import com.deepnight.ambient.data.RadioPlaybackStatus
import com.deepnight.ambient.data.SoundscapeChannel
import com.deepnight.ambient.data.StationRepository
import com.deepnight.ambient.data.VisualizerMode
import com.deepnight.ambient.data.WeatherFxMode
import com.deepnight.ambient.data.WeatherRepository
import com.deepnight.ambient.data.WeatherSnapshot
import com.deepnight.ambient.dream.ScreensaverHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

class AmbientViewModel(application: Application) : AndroidViewModel(application) {
    private val appContext = application.applicationContext
    private val prefs = AmbientPreferences(appContext)
    private val stationRepo = StationRepository(appContext)
    private val weatherRepo = WeatherRepository()

    val playbackStatus: StateFlow<RadioPlaybackStatus> = AmbientAudioEngine.playbackStatus
    val currentStation: StateFlow<AmbientStation?> = AmbientAudioEngine.currentStation
    val currentTrack: StateFlow<String?> = AmbientAudioEngine.currentTrack

    private val _scenes = MutableStateFlow(DefaultAmbientScenes.all)
    val scenes: StateFlow<List<AmbientScene>> = _scenes.asStateFlow()

    private val _activeScene = MutableStateFlow(DefaultAmbientScenes.all.first())
    val activeScene: StateFlow<AmbientScene> = _activeScene.asStateFlow()

    private val _weatherFxMode = MutableStateFlow(prefs.weatherFxMode)
    val weatherFxMode: StateFlow<WeatherFxMode> = _weatherFxMode.asStateFlow()

    private val _stations = MutableStateFlow<List<AmbientStation>>(emptyList())
    val stations: StateFlow<List<AmbientStation>> = _stations.asStateFlow()

    private val _availableGenres = MutableStateFlow(
        listOf("ALL", "FAVORITES", "AMBIENT", "COSMOS", "SYNTHWAVE", "LOFI", "JAZZ", "CLASSICAL")
    )
    val availableGenres: StateFlow<List<String>> = _availableGenres.asStateFlow()

    private val _favoriteStationIds = MutableStateFlow(prefs.favoriteStationIds)
    val favoriteStationIds: StateFlow<Set<String>> = _favoriteStationIds.asStateFlow()

    private val _selectedMood = MutableStateFlow("ALL")
    val selectedMood: StateFlow<String> = _selectedMood.asStateFlow()

    private val _radioVolume = MutableStateFlow(prefs.radioVolume)
    val radioVolume: StateFlow<Float> = _radioVolume.asStateFlow()

    private val _soundscapeLevels = MutableStateFlow(prefs.loadAllSoundscapeLevels())
    val soundscapeLevels: StateFlow<Map<SoundscapeChannel, Float>> = _soundscapeLevels.asStateFlow()

    private val _nightModeDrc = MutableStateFlow(prefs.nightModeDrc)
    val nightModeDrc: StateFlow<Boolean> = _nightModeDrc.asStateFlow()

    private val _hudPosition = MutableStateFlow(prefs.hudPosition)
    val hudPosition: StateFlow<HudPosition> = _hudPosition.asStateFlow()

    private val _visualizerMode = MutableStateFlow(prefs.visualizerMode)
    val visualizerMode: StateFlow<VisualizerMode> = _visualizerMode.asStateFlow()

    private val _weather = MutableStateFlow<WeatherSnapshot?>(null)
    val weather: StateFlow<WeatherSnapshot?> = _weather.asStateFlow()

    private val _isSystemScreensaverActive = MutableStateFlow(ScreensaverHelper.isActiveSystemScreensaver(appContext))
    val isSystemScreensaverActive: StateFlow<Boolean> = _isSystemScreensaverActive.asStateFlow()

    // Starts open in Holographic Hi-Fi Deck so user immediately sees stations & can collapse into Screensaver
    private val _isDeckOpen = MutableStateFlow(true)
    val isDeckOpen: StateFlow<Boolean> = _isDeckOpen.asStateFlow()

    private val _isQuickHudVisible = MutableStateFlow(true)
    val isQuickHudVisible: StateFlow<Boolean> = _isQuickHudVisible.asStateFlow()

    private val _toastBannerTitle = MutableStateFlow<String?>(null)
    val toastBannerTitle: StateFlow<String?> = _toastBannerTitle.asStateFlow()

    private val _toastBannerSubtitle = MutableStateFlow<String?>(null)
    val toastBannerSubtitle: StateFlow<String?> = _toastBannerSubtitle.asStateFlow()

    // Sleep Timer state (3-minute smooth fade-out for audio + screen brightness)
    private val _sleepTimerMinutes = MutableStateFlow(0)
    val sleepTimerMinutes: StateFlow<Int> = _sleepTimerMinutes.asStateFlow()

    private val _sleepRemainingSeconds = MutableStateFlow(0)
    val sleepRemainingSeconds: StateFlow<Int> = _sleepRemainingSeconds.asStateFlow()

    private val _sleepFadeMultiplier = MutableStateFlow(1f)
    val sleepFadeMultiplier: StateFlow<Float> = _sleepFadeMultiplier.asStateFlow()

    private val _sleepCompleted = MutableStateFlow(false)
    val sleepCompleted: StateFlow<Boolean> = _sleepCompleted.asStateFlow()

    private val _isCoreLoaded = MutableStateFlow(false)
    val isCoreLoaded: StateFlow<Boolean> = _isCoreLoaded.asStateFlow()

    private val _loadingStatusText = MutableStateFlow("Инициализация 3D-ядра и настроек...")
    val loadingStatusText: StateFlow<String> = _loadingStatusText.asStateFlow()

    private var hideHudJob: Job? = null
    private var autoCollapseDeckJob: Job? = null
    private var sleepTimerJob: Job? = null

    init {
        bootstrap()
    }

    private fun bootstrap() {
        val isRu = AmbientStrings.isRussian()
        val builtScenes = buildList {
            addAll(DefaultAmbientScenes.all)
            val customUrl = prefs.customStreamUrl
            if (customUrl.isNotBlank()) {
                add(
                    AmbientScene(
                        id = "custom_stream",
                        titleRu = "Внешний 4K поток",
                        titleEn = "External 4K Stream",
                        subtitleRu = customUrl,
                        subtitleEn = customUrl,
                        type = AmbientSceneType.EXTERNAL_STREAM,
                        mediaUri = customUrl,
                        accentHex = 0xFF00E5FF
                    )
                )
            }
        }
        _scenes.value = builtScenes
        _activeScene.value = builtScenes.firstOrNull { it.id == prefs.lastSceneId } ?: builtScenes.first()

        AmbientAudioEngine.setRadioVolume(prefs.radioVolume)
        AmbientAudioEngine.setNightModeDrc(prefs.nightModeDrc)
        AmbientAudioEngine.setAllSoundscapeLevels(_soundscapeLevels.value)

        viewModelScope.launch {
            _loadingStatusText.value = if (isRu) "Инициализация 3D-ядра и настроек..." else "Initializing 3D engine & preferences..."
            delay(350.milliseconds)

            _loadingStatusText.value = if (isRu) "Загрузка радиостанций и аудиопотоков..." else "Loading radio stations & streams..."
            val loaded = stationRepo.loadStations()
            val genres = withContext(Dispatchers.Default) { stationRepo.extractGenres(loaded) }
            _stations.value = loaded
            _availableGenres.value = genres

            _loadingStatusText.value = if (isRu) "Подготовка функций и запуск..." else "Preparing core features..."
            delay(300.milliseconds)

            // Core features finished loading -> release splash screen!
            _isCoreLoaded.value = true

            // NOW play radio station
            if (loaded.isNotEmpty() && AmbientAudioEngine.currentStation.value == null) {
                val initial = loaded.firstOrNull { it.id == prefs.lastStationId } ?: loaded.first()
                AmbientAudioEngine.playStation(appContext, initial)
            }

            val synced = stationRepo.syncRemoteStations()
            if (synced.isNotEmpty()) {
                val syncedGenres = withContext(Dispatchers.Default) { stationRepo.extractGenres(synced) }
                _stations.value = synced
                _availableGenres.value = syncedGenres
            }
        }

        viewModelScope.launch {
            while (true) {
                val fetched = weatherRepo.fetchCurrentWeather()
                if (fetched != null) {
                    _weather.value = fetched
                    delay(30.minutes)
                } else {
                    delay(15.seconds)
                }
            }
        }

        // Auto-collapse tuner into pure 4K screensaver after 25s of idle
        scheduleAutoCollapseDeck()
    }

    fun refreshSystemScreensaverStatus() {
        _isSystemScreensaverActive.value = ScreensaverHelper.isActiveSystemScreensaver(appContext)
    }

    fun configureSystemScreensaver() {
        val isRu = AmbientStrings.isRussian()
        val directlyActivated = ScreensaverHelper.activateOrOpenSettings(appContext)
        refreshSystemScreensaverStatus()
        if (directlyActivated) {
            showQuickToast(
                AmbientStrings.systemScreensaverActive(isRu),
                AmbientStrings.systemScreensaverActivated(isRu)
            )
        } else {
            showQuickToast(
                AmbientStrings.systemScreensaver(isRu),
                AmbientStrings.systemScreensaverHint(isRu)
            )
        }
    }

    fun onUserInteraction() {
        if (_isDeckOpen.value) {
            scheduleAutoCollapseDeck()
        } else {
            _isQuickHudVisible.value = true
            scheduleAutoHideHud()
        }
    }

    private fun scheduleAutoHideHud() {
        hideHudJob?.cancel()
        hideHudJob = viewModelScope.launch {
            delay(5.seconds)
            if (!_isDeckOpen.value) {
                _isQuickHudVisible.value = false
                _toastBannerTitle.value = null
                _toastBannerSubtitle.value = null
            }
        }
    }

    private fun scheduleAutoCollapseDeck() {
        autoCollapseDeckJob?.cancel()
        autoCollapseDeckJob = viewModelScope.launch {
            delay(25.seconds)
            if (_isDeckOpen.value) {
                collapseToScreensaver()
            }
        }
    }

    fun openDeck() {
        hideHudJob?.cancel()
        _isDeckOpen.value = true
        _isQuickHudVisible.value = true
        scheduleAutoCollapseDeck()
    }

    fun collapseToScreensaver() {
        autoCollapseDeckJob?.cancel()
        _isDeckOpen.value = false
        _isQuickHudVisible.value = true
        scheduleAutoHideHud()
    }

    fun toggleDeck() {
        if (_isDeckOpen.value) collapseToScreensaver() else openDeck()
    }

    fun nextScene() {
        val list = _scenes.value
        if (list.isEmpty()) return
        val idx = list.indexOfFirst { it.id == _activeScene.value.id }.coerceAtLeast(0)
        selectScene(list[(idx + 1) % list.size])
    }

    fun prevScene() {
        val list = _scenes.value
        if (list.isEmpty()) return
        val idx = list.indexOfFirst { it.id == _activeScene.value.id }.coerceAtLeast(0)
        selectScene(list[(idx - 1 + list.size) % list.size])
    }

    fun selectScene(scene: AmbientScene) {
        if (_activeScene.value.id == scene.id) return
        val isRu = AmbientStrings.isRussian()
        // GPU C++ GLES 3.0 engine handles seamless multi-pass crossfade natively!
        _activeScene.value = scene
        prefs.lastSceneId = scene.id
        showQuickToast(scene.title(isRu), scene.subtitle(isRu))
    }

    /**
     * Universal external command entry point (DeepNight Launcher AI, deepnightambient:// links,
     * Android TV System Search, Google Assistant).
     */
    fun handleExternalCommand(
        sceneQuery: String? = null,
        radioQuery: String? = null,
        soundQuery: String? = null,
        weatherQuery: String? = null,
        timerMinutes: Int? = null,
        nightMode: Boolean? = null,
        freeQuery: String? = null
    ) {
        val combined = listOfNotNull(sceneQuery, freeQuery).joinToString(" ").lowercase().trim()

        // 1. Scene selection by exact ID or Russian/English voice keywords
        val targetScene = if (!sceneQuery.isNullOrBlank()) {
            _scenes.value.firstOrNull { it.id.equals(sceneQuery.trim(), ignoreCase = true) }
                ?: findSceneByKeywords(sceneQuery.lowercase())
        } else if (combined.isNotBlank()) {
            findSceneByKeywords(combined)
        } else null

        if (targetScene != null) {
            selectScene(targetScene)
            _isDeckOpen.value = false
        }

        // 2. Soundscape mixer channel ("дождь", "гром", "камин", "океан", "звездолёт", "ветер")
        val soundSource = (soundQuery ?: freeQuery)?.lowercase().orEmpty()
        if (soundSource.isNotBlank()) {
            if (soundSource.contains("тишин") || soundSource.contains("выкл") && soundSource.contains("звук")) {
                muteAllSoundscapes()
            } else {
                val matchedChannels = buildList {
                    if (soundSource.contains("камин") || soundSource.contains("огон") || soundSource.contains("кост") || soundSource.contains("fire")) add(SoundscapeChannel.FIREPLACE)
                    if (soundSource.contains("дожд") || soundSource.contains("rain")) add(SoundscapeChannel.RAIN)
                    if (soundSource.contains("гром") || soundSource.contains("гроз") || soundSource.contains("thunder") || soundSource.contains("storm")) add(SoundscapeChannel.THUNDER)
                    if (soundSource.contains("океан") || soundSource.contains("волн") || soundSource.contains("мор") || soundSource.contains("ocean")) add(SoundscapeChannel.OCEAN)
                    if (soundSource.contains("звездол") || soundSource.contains("корабл") || soundSource.contains("starship")) add(SoundscapeChannel.STARSHIP)
                    if (soundSource.contains("ветер") || soundSource.contains("ветр") || soundSource.contains("wind")) add(SoundscapeChannel.WIND)
                }
                for (ch in matchedChannels) {
                    val cur = _soundscapeLevels.value[ch] ?: 0f
                    if (cur < 0.35f) setSoundscapeLevel(ch, 0.55f)
                }
            }
        }

        // 3. Weather FX overlay
        val weatherSource = (weatherQuery ?: freeQuery)?.lowercase().orEmpty()
        when {
            weatherSource.contains("гроз") || weatherSource.contains("storm") -> setWeatherFx(WeatherFxMode.STORM)
            weatherSource.contains("дожд") || weatherSource.contains("rain") -> setWeatherFx(WeatherFxMode.RAIN)
            weatherSource.contains("снег") || weatherSource.contains("snow") -> setWeatherFx(WeatherFxMode.SNOW)
        }

        // 4. Night mode DRC
        if (nightMode != null && _nightModeDrc.value != nightMode) {
            toggleNightModeDrc()
        } else if (combined.contains("ночной режим")) {
            if (!_nightModeDrc.value) toggleNightModeDrc()
        }

        // 5. Sleep timer (explicit parameter or spoken "... 30 минут")
        val resolvedTimer = timerMinutes ?: Regex("(\\d{1,3})\\s*(?:мин|min)").find(combined)?.groupValues?.getOrNull(1)?.toIntOrNull()
        if (resolvedTimer != null && resolvedTimer > 0) {
            setSleepTimerMinutes(resolvedTimer.coerceIn(5, 240))
        }

        // 6. Radio station or mood selection (waits briefly if stations are still loading)
        val radioTarget = (radioQuery ?: freeQuery?.takeIf {
            val l = it.lowercase()
            l.contains("радио") || l.contains("lofi") || l.contains("lo-fi") || l.contains("лоуфай") ||
                l.contains("джаз") || l.contains("jazz") || l.contains("synth") || l.contains("chill") ||
                l.contains("эмбиент") || l.contains("ambient") || l.contains("музык") || l.contains("рок") ||
                l.contains("поп") || l.contains("диско")
        })?.trim()
        if (!radioTarget.isNullOrBlank()) {
            viewModelScope.launch {
                var attempts = 0
                while (_stations.value.isEmpty() && attempts < 20) {
                    delay(150.milliseconds)
                    attempts++
                }
                val lower = radioTarget.lowercase()
                    .replace("радио", "")
                    .replace("музыка", "")
                    .replace("музыку", "")
                    .replace("лоуфай", "lofi")
                    .replace("джаз", "jazz")
                    .replace("синтвейв", "synthwave")
                    .replace("чилл", "chill")
                    .replace("рок", "rock")
                    .replace("поп", "pop")
                    .trim()
                val stations = _stations.value
                val match = if (lower.isNotBlank()) {
                    stations.firstOrNull { it.name.contains(lower, ignoreCase = true) }
                        ?: stations.firstOrNull { it.mood.contains(lower, ignoreCase = true) }
                        ?: stations.firstOrNull { it.tags.contains(lower, ignoreCase = true) }
                        ?: stations.firstOrNull { it.subtitle.contains(lower, ignoreCase = true) }
                } else null
                (match ?: stations.firstOrNull())?.let { selectStation(it) }
            }
        }
    }

    private fun findSceneByKeywords(lower: String): AmbientScene? {
        val idHint = when {
            lower.contains("шоссе") || lower.contains("призм") || lower.contains("дорог") || lower.contains("highway") || lower.contains("prism") || lower.contains("bose") -> "prism_highway_3d"
            lower.contains("кольц") || lower.contains("акустик") || lower.contains("туннел") || lower.contains("sonic") || lower.contains("ripple") || lower.contains("tunnel") -> "sonic_tunnel_3d"
            lower.contains("фонтан") || lower.contains("бас") || lower.contains("fountain") || lower.contains("bass") -> "bass_fountains_3d"
            lower.contains("фонар") || lower.contains("пыл") || lower.contains("lantern") || lower.contains("clarity") -> "clarity_lanterns_3d"
            lower.contains("камин") || lower.contains("огон") || lower.contains("очаг") || lower.contains("hearth") || lower.contains("fireplace") -> "fireplace_3d"
            lower.contains("гаргант") || lower.contains("дыр") || lower.contains("сингуляр") || lower.contains("космос") || lower.contains("singularity") -> "singularity_3d"
            lower.contains("океан") || lower.contains("сад") || lower.contains("подвод") || lower.contains("глубин") || lower.contains("ocean") || lower.contains("garden") -> "abyssal_ocean"
            lower.contains("сиян") || lower.contains("аврор") || lower.contains("озер") || lower.contains("aurora") -> "aurora_lake"
            lower.contains("планет") || lower.contains("орбит") || lower.contains("planet") -> "orbital_planet_3d"
            lower.contains("салют") || lower.contains("фейерверк") || lower.contains("firework") -> "fireworks_3d"
            else -> null
        }
        return _scenes.value.firstOrNull { it.id == idHint }
            ?: _scenes.value.firstOrNull {
                it.titleRu.lowercase().contains(lower) || it.titleEn.lowercase().contains(lower)
            }
    }

    fun fallbackToDefaultShader() {
        val fallback = DefaultAmbientScenes.all.first()
        _activeScene.value = fallback
        prefs.lastSceneId = fallback.id
    }

    fun cycleWeatherFx() {
        val next = _weatherFxMode.value.next()
        setWeatherFx(next)
    }

    fun setWeatherFx(mode: WeatherFxMode) {
        _weatherFxMode.value = mode
        prefs.weatherFxMode = mode
        val isRu = AmbientStrings.isRussian()
        showQuickToast(AmbientStrings.weatherFxLabel(isRu), mode.title(isRu))
    }

    fun selectMood(mood: String) {
        _selectedMood.value = mood
        onUserInteraction()
    }

    fun toggleFavorite(stationId: String) {
        val next = _favoriteStationIds.value.toMutableSet()
        if (!next.add(stationId)) next.remove(stationId)
        _favoriteStationIds.value = next
        prefs.favoriteStationIds = next
        onUserInteraction()
    }

    fun nextStation() {
        val list = activeMoodStations()
        if (list.isEmpty()) return
        val currentId = AmbientAudioEngine.currentStation.value?.id
        val idx = list.indexOfFirst { it.id == currentId }
        val next = list[(idx + 1) % list.size]
        selectStation(next)
    }

    fun prevStation() {
        val list = activeMoodStations()
        if (list.isEmpty()) return
        val currentId = AmbientAudioEngine.currentStation.value?.id
        val idx = list.indexOfFirst { it.id == currentId }.coerceAtLeast(0)
        val prev = list[(idx - 1 + list.size) % list.size]
        selectStation(prev)
    }

    private fun activeMoodStations(): List<AmbientStation> {
        val all = _stations.value
        return when (val mood = _selectedMood.value) {
            "ALL" -> all
            "FAVORITES" -> all.filter { it.id in _favoriteStationIds.value }.ifEmpty { all }
            else -> all.filter { it.matchesGenre(mood) }.ifEmpty { all }
        }
    }

    fun selectStation(station: AmbientStation) {
        prefs.lastStationId = station.id
        AmbientAudioEngine.playStation(appContext, station)
        viewModelScope.launch { stationRepo.notifyClick(station.id) }
        showQuickToast(station.name, station.effectiveSubtitle())
    }

    fun toggleRadioPlayback() {
        AmbientAudioEngine.toggleRadioPlayback(appContext)
        onUserInteraction()
    }

    fun adjustRadioVolume(delta: Float) {
        val next = (_radioVolume.value + delta).coerceIn(0f, 1f)
        _radioVolume.value = next
        prefs.radioVolume = next
        AmbientAudioEngine.setRadioVolume(next)
        onUserInteraction()
    }

    fun setSoundscapeLevel(channel: SoundscapeChannel, level: Float) {
        val clamped = level.coerceIn(0f, 1f)
        val updated = _soundscapeLevels.value.toMutableMap()
        updated[channel] = clamped
        _soundscapeLevels.value = updated
        prefs.setSoundscapeLevel(channel, clamped)
        AmbientAudioEngine.setSoundscapeLevel(channel, clamped)
        onUserInteraction()
    }

    fun adjustSoundscapeLevel(channel: SoundscapeChannel, delta: Float) {
        val cur = _soundscapeLevels.value[channel] ?: 0f
        setSoundscapeLevel(channel, cur + delta)
    }

    fun muteAllSoundscapes() {
        val cleared = SoundscapeChannel.entries.associateWith { 0f }
        _soundscapeLevels.value = cleared
        for (ch in SoundscapeChannel.entries) {
            prefs.setSoundscapeLevel(ch, 0f)
        }
        AmbientAudioEngine.soundscapeMixer.stopAll()
        onUserInteraction()
    }

    fun toggleNightModeDrc() {
        val next = !_nightModeDrc.value
        _nightModeDrc.value = next
        prefs.nightModeDrc = next
        AmbientAudioEngine.setNightModeDrc(next)
        onUserInteraction()
    }

    fun cycleVisualizerMode() {
        val next = _visualizerMode.value.next()
        _visualizerMode.value = next
        prefs.visualizerMode = next
        onUserInteraction()
    }

    fun cycleHudPosition() {
        val next = _hudPosition.value.next()
        _hudPosition.value = next
        prefs.hudPosition = next
        onUserInteraction()
    }

    fun cycleSleepTimer() {
        val presets = listOf(0, 15, 30, 60, 90)
        val idx = presets.indexOf(_sleepTimerMinutes.value)
        val next = presets[(idx + 1) % presets.size]
        setSleepTimerMinutes(next)
        onUserInteraction()
    }

    fun setSleepTimerMinutes(minutes: Int) {
        sleepTimerJob?.cancel()
        _sleepTimerMinutes.value = minutes
        _sleepCompleted.value = false

        if (minutes <= 0) {
            _sleepRemainingSeconds.value = 0
            _sleepFadeMultiplier.value = 1f
            AmbientAudioEngine.setSleepFadeMultiplier(1f)
            return
        }

        val totalSec = minutes * 60
        _sleepRemainingSeconds.value = totalSec
        _sleepFadeMultiplier.value = 1f
        AmbientAudioEngine.setSleepFadeMultiplier(1f)

        val fadeWindowSec = 180
        sleepTimerJob = viewModelScope.launch {
            var remaining = totalSec
            while (remaining > 0) {
                delay(1.seconds)
                remaining--
                _sleepRemainingSeconds.value = remaining
                val fade = if (remaining <= fadeWindowSec) {
                    (remaining.toFloat() / fadeWindowSec.toFloat()).coerceIn(0f, 1f)
                } else {
                    1f
                }
                _sleepFadeMultiplier.value = fade
                AmbientAudioEngine.setSleepFadeMultiplier(fade)
            }
            AmbientAudioEngine.stopPlayback(appContext)
            _sleepCompleted.value = true
        }
    }

    private fun showQuickToast(title: String, subtitle: String) {
        _toastBannerTitle.value = title
        _toastBannerSubtitle.value = subtitle
        onUserInteraction()
    }

    @SuppressLint("EmptySuperCall")
    override fun onCleared() {
        sleepTimerJob?.cancel()
        hideHudJob?.cancel()
        autoCollapseDeckJob?.cancel()
        super.onCleared()
    }
}
