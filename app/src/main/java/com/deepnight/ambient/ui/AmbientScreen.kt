package com.deepnight.ambient.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import com.deepnight.ambient.AmbientViewModel
import com.deepnight.ambient.audio.AmbientAudioEngine
import com.deepnight.ambient.data.AmbientSceneType
import com.deepnight.ambient.ui.components.DeepNightAmbientWelcomeSplash
import com.deepnight.ambient.ui.components.HolographicDeck
import com.deepnight.ambient.ui.components.MinimalistHud
import com.deepnight.ambient.ui.theme.AmbientPalette
import com.deepnight.ambient.visuals.AmbientGlSurface
import com.deepnight.ambient.visuals.AmbientVideoLayer
import com.deepnight.ambient.visuals.AmbientVisualizerOverlay

@Composable
fun AmbientScreen(
    viewModel: AmbientViewModel,
    onSleepCompleted: () -> Unit
) {
    val scenes by viewModel.scenes.collectAsState()
    val activeScene by viewModel.activeScene.collectAsState()
    val weatherFxMode by viewModel.weatherFxMode.collectAsState()

    val stations by viewModel.stations.collectAsState()
    val availableGenres by viewModel.availableGenres.collectAsState()
    val favoriteIds by viewModel.favoriteStationIds.collectAsState()
    val currentStation by viewModel.currentStation.collectAsState()
    val currentTrack by viewModel.currentTrack.collectAsState()
    val playbackStatus by viewModel.playbackStatus.collectAsState()
    val selectedMood by viewModel.selectedMood.collectAsState()
    val radioVolume by viewModel.radioVolume.collectAsState()

    val soundscapeLevels by viewModel.soundscapeLevels.collectAsState()
    val nightModeDrc by viewModel.nightModeDrc.collectAsState()
    val hudPosition by viewModel.hudPosition.collectAsState()
    val visualizerMode by viewModel.visualizerMode.collectAsState()
    val weather by viewModel.weather.collectAsState()
    val isSystemScreensaverActive by viewModel.isSystemScreensaverActive.collectAsState()

    val isDeckOpen by viewModel.isDeckOpen.collectAsState()
    val isQuickHudVisible by viewModel.isQuickHudVisible.collectAsState()
    val toastTitle by viewModel.toastBannerTitle.collectAsState()
    val toastSubtitle by viewModel.toastBannerSubtitle.collectAsState()

    val sleepTimerMinutes by viewModel.sleepTimerMinutes.collectAsState()
    val sleepRemainingSeconds by viewModel.sleepRemainingSeconds.collectAsState()
    val sleepFadeMultiplier by viewModel.sleepFadeMultiplier.collectAsState()
    val sleepCompleted by viewModel.sleepCompleted.collectAsState()
    val isCoreLoaded by viewModel.isCoreLoaded.collectAsState()
    val loadingStatusText by viewModel.loadingStatusText.collectAsState()

    val lifecycleOwner = LocalLifecycleOwner.current
    val rootFocusRequester = remember { FocusRequester() }
    val accentColor = remember(activeScene.accentHex) { Color(activeScene.accentHex) }

    val resolvedNativeWeatherId = remember(weatherFxMode, weather?.weatherCode) {
        weatherFxMode.resolveNativeFxId(weather?.weatherCode)
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshSystemScreensaverStatus()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(sleepCompleted) {
        if (sleepCompleted) onSleepCompleted()
    }

    LaunchedEffect(isDeckOpen) {
        if (!isDeckOpen) {
            try {
                rootFocusRequester.requestFocus()
            } catch (_: Exception) {}
        }
    }

    // Pressing BACK while Holographic Deck is open smoothly collapses it into 4K Screensaver Mode!
    NavigationBackHandler(
        state = rememberNavigationEventState(NavigationEventInfo.None),
        isBackEnabled = isDeckOpen,
        onBackCompleted = { viewModel.collapseToScreensaver() }
    )

    // 1. Initial Cinema-Style Welcome Splash Screen on Startup (Active until 3D core & features finish loading)
    if (!isCoreLoaded) {
        DeepNightAmbientWelcomeSplash(
            statusText = loadingStatusText,
            isInteractive = true
        )
        return
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(AmbientPalette.DeepSpaceDark)
            .focusRequester(rootFocusRequester)
            .focusable(enabled = !isDeckOpen)
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false

                viewModel.onUserInteraction()

                when (event.key) {
                    Key.MediaPlayPause, Key.MediaPlay, Key.MediaPause -> {
                        viewModel.toggleRadioPlayback()
                        return@onPreviewKeyEvent true
                    }
                    Key.Menu -> {
                        viewModel.toggleDeck()
                        return@onPreviewKeyEvent true
                    }
                    else -> Unit
                }

                // In collapsed 4K Screensaver / Cinema Mode: instant zero-menu D-Pad controls
                if (!isDeckOpen) {
                    when (event.key) {
                        Key.DirectionLeft -> {
                            viewModel.prevScene()
                            true
                        }
                        Key.DirectionRight -> {
                            viewModel.nextScene()
                            true
                        }
                        Key.DirectionUp -> {
                            viewModel.prevStation()
                            true
                        }
                        Key.DirectionDown -> {
                            viewModel.nextStation()
                            true
                        }
                        Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                            viewModel.openDeck()
                            true
                        }
                        else -> false
                    }
                } else {
                    false
                }
            }
    ) {
        // 1. Native C++20 + OpenGL ES 3.0 Multi-Pass HDR Visual World + Live 3D Weather FX + GPU Glass Blur
        if (activeScene.type == AmbientSceneType.SHADER || activeScene.mediaUri.isNullOrBlank()) {
            AmbientGlSurface(
                shaderKind = activeScene.shaderKind,
                weatherFxNativeId = resolvedNativeWeatherId,
                deckBlurAmount = if (isDeckOpen) 1.0f else 0.0f
            )
        } else {
            AmbientVideoLayer(
                mediaUri = activeScene.mediaUri!!,
                onFallbackRequested = { viewModel.fallbackToDefaultShader() }
            )
        }

        // 2. Native C++ Dot-Matrix Spectrum Visualizer Overlay (active in Screensaver Mode)
        if (!isDeckOpen) {
            AmbientVisualizerOverlay(
                visualizerManager = AmbientAudioEngine.visualizerManager,
                mode = visualizerMode,
                accentColor = accentColor
            )
        }

        // 3. Minimalist Clock, Weather & Auto-Hiding Now Playing HUD (active in Screensaver Mode)
        if (!isDeckOpen) {
            MinimalistHud(
                hudPosition = hudPosition,
                weather = weather,
                currentStation = currentStation,
                currentTrack = currentTrack,
                playbackStatus = playbackStatus,
                sleepRemainingSeconds = sleepRemainingSeconds,
                isQuickHudVisible = isQuickHudVisible,
                isGlassPanelOpen = false,
                toastTitle = toastTitle,
                toastSubtitle = toastSubtitle,
                accentColor = accentColor
            )
        }

        // 4. Holographic Hi-Fi Deck (3-column floating receiver with Z-depth collapse into Screensaver)
        AnimatedVisibility(
            visible = isDeckOpen,
            enter = fadeIn(tween(260)) + scaleIn(tween(280), initialScale = 0.94f),
            exit = fadeOut(tween(220)) + scaleOut(tween(240), targetScale = 0.94f)
        ) {
            HolographicDeck(
                scenes = scenes,
                activeScene = activeScene,
                weatherFxMode = weatherFxMode,
                weather = weather,
                stations = stations,
                availableGenres = availableGenres,
                favoriteIds = favoriteIds,
                currentStation = currentStation,
                currentTrack = currentTrack,
                playbackStatus = playbackStatus,
                selectedMood = selectedMood,
                radioVolume = radioVolume,
                soundscapeLevels = soundscapeLevels,
                nightModeDrc = nightModeDrc,
                visualizerMode = visualizerMode,
                hudPosition = hudPosition,
                sleepTimerMinutes = sleepTimerMinutes,
                isSystemScreensaverActive = isSystemScreensaverActive,
                onCollapseToScreensaver = viewModel::collapseToScreensaver,
                onConfigureSystemScreensaver = viewModel::configureSystemScreensaver,
                onPrevScene = viewModel::prevScene,
                onNextScene = viewModel::nextScene,
                onCycleWeatherFx = viewModel::cycleWeatherFx,
                onSelectMood = viewModel::selectMood,
                onSelectStation = viewModel::selectStation,
                onPrevStation = viewModel::prevStation,
                onNextStation = viewModel::nextStation,
                onToggleFavorite = viewModel::toggleFavorite,
                onToggleRadio = viewModel::toggleRadioPlayback,
                onAdjustRadioVolume = viewModel::adjustRadioVolume,
                onAdjustSoundscape = viewModel::adjustSoundscapeLevel,
                onMuteAllSoundscapes = viewModel::muteAllSoundscapes,
                onToggleNightModeDrc = viewModel::toggleNightModeDrc,
                onCycleVisualizerMode = viewModel::cycleVisualizerMode,
                onCycleHudPosition = viewModel::cycleHudPosition,
                onCycleSleepTimer = viewModel::cycleSleepTimer
            )
        }

        // 5. Sleep Timer Smooth Screen Brightness Fade-Out Curtain
        val dimAlpha = (1f - sleepFadeMultiplier).coerceIn(0f, 1f)
        if (dimAlpha > 0.005f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = dimAlpha))
            )
        }
    }
}
