package com.deepnight.ambient.ui.components

import android.graphics.Bitmap
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AcUnit
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.NightsStay
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material.icons.rounded.Thunderstorm
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.tv.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.deepnight.ambient.audio.AmbientAudioEngine
import com.deepnight.ambient.data.AmbientScene
import com.deepnight.ambient.data.AmbientStation
import com.deepnight.ambient.data.AmbientStrings
import com.deepnight.ambient.data.HudPosition
import com.deepnight.ambient.data.RadioPlaybackStatus
import com.deepnight.ambient.data.SoundscapeChannel
import com.deepnight.ambient.data.VisualizerMode
import com.deepnight.ambient.data.WeatherFxMode
import com.deepnight.ambient.data.WeatherSnapshot
import com.deepnight.ambient.ui.theme.AmbientPalette
import com.deepnight.ambient.ui.theme.NebulaFont
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/**
 * DeepNight Acoustic Observatory — 3-Column Holographic Hi-Fi Deck for Android TV.
 * Floats cleanly above the real-time C++ GLES 3.0 Dual-Kawase optical Bokeh glass blur
 * and smoothly collapses into pure 4K Screensaver / Cinema Mode on click, BACK, or idle.
 */
@Composable
fun HolographicDeck(
    scenes: List<AmbientScene>,
    activeScene: AmbientScene,
    weatherFxMode: WeatherFxMode,
    weather: WeatherSnapshot?,
    stations: List<AmbientStation>,
    availableGenres: List<String>,
    favoriteIds: Set<String>,
    currentStation: AmbientStation?,
    currentTrack: String?,
    playbackStatus: RadioPlaybackStatus,
    selectedMood: String,
    radioVolume: Float,
    soundscapeLevels: Map<SoundscapeChannel, Float>,
    nightModeDrc: Boolean,
    visualizerMode: VisualizerMode,
    hudPosition: HudPosition,
    sleepTimerMinutes: Int,
    isSystemScreensaverActive: Boolean,
    onCollapseToScreensaver: () -> Unit,
    onConfigureSystemScreensaver: () -> Unit,
    onPrevScene: () -> Unit,
    onNextScene: () -> Unit,
    onCycleWeatherFx: () -> Unit,
    onSelectMood: (String) -> Unit,
    onSelectStation: (AmbientStation) -> Unit,
    onPrevStation: () -> Unit,
    onNextStation: () -> Unit,
    onToggleFavorite: (String) -> Unit,
    onToggleRadio: () -> Unit,
    onAdjustRadioVolume: (Float) -> Unit,
    onAdjustSoundscape: (SoundscapeChannel, Float) -> Unit,
    onMuteAllSoundscapes: () -> Unit,
    onToggleNightModeDrc: () -> Unit,
    onCycleVisualizerMode: () -> Unit,
    onCycleHudPosition: () -> Unit,
    onCycleSleepTimer: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isRu = remember { AmbientStrings.isRussian() }
    val accent = remember(activeScene.accentHex) { Color(activeScene.accentHex) }
    val primaryFocus = remember { FocusRequester() }
    val stationRibbonState = rememberLazyListState()

    val filteredStations = remember(stations, selectedMood, favoriteIds) {
        when (selectedMood) {
            "ALL" -> stations
            "FAVORITES" -> stations.filter { it.id in favoriteIds }
            else -> stations.filter { it.matchesGenre(selectedMood) }
        }
    }

    val activeIndexInFiltered = remember(filteredStations, currentStation) {
        filteredStations.indexOfFirst { it.id == currentStation?.id }.coerceAtLeast(0)
    }
    val dialFractionTarget = remember(activeIndexInFiltered, filteredStations.size) {
        if (filteredStations.size <= 1) 0.5f else activeIndexInFiltered.toFloat() / (filteredStations.size - 1).toFloat()
    }
    val animatedDialFraction by animateFloatAsState(
        targetValue = dialFractionTarget,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessLow
        ),
        label = "hiFiDialSpring"
    )

    LaunchedEffect(currentStation?.id, selectedMood) {
        val idx = filteredStations.indexOfFirst { it.id == currentStation?.id }
        if (idx >= 0) {
            stationRibbonState.animateScrollToItem((idx - 1).coerceAtLeast(0))
        } else if (filteredStations.isNotEmpty()) {
            stationRibbonState.scrollToItem(0)
        }
    }

    var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        delay(120.milliseconds)
        try {
            primaryFocus.requestFocus()
        } catch (_: Exception) {}
        while (true) {
            nowMillis = System.currentTimeMillis()
            delay(15.seconds)
        }
    }

    val timeStr = remember(nowMillis) {
        SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(nowMillis))
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0x52060910))
            .padding(horizontal = 36.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // ═══════════════════════════════════════════════════════════════════════
        // TOP BAR: Brand Identity + Live Weather Pill + Collapse to Screensaver
        // ═══════════════════════════════════════════════════════════════════════
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "DEEPNIGHT",
                    style = TextStyle(
                        fontFamily = NebulaFont,
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp,
                        letterSpacing = 3.5.sp,
                        color = AmbientPalette.StarWhite
                    )
                )
                Text(
                    text = "AMBIENT",
                    style = TextStyle(
                        fontFamily = NebulaFont,
                        fontWeight = FontWeight.Light,
                        fontSize = 18.sp,
                        letterSpacing = 3.5.sp,
                        color = AmbientPalette.StarWhite
                    )
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Live Clock + Real Weather Pill
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Color(0x880B121F))
                        .border(1.dp, AmbientPalette.GlassBorder, RoundedCornerShape(50))
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = timeStr,
                        style = TextStyle(
                            fontFamily = NebulaFont,
                            fontWeight = FontWeight.Medium,
                            fontSize = 15.sp,
                            color = AmbientPalette.StarWhite
                        )
                    )
                    if (weather != null) {
                        Text(
                            text = "•",
                            style = TextStyle(color = AmbientPalette.StarMuted)
                        )
                        Text(
                            text = "${weather.temperatureC}°C ${AmbientStrings.weatherDesc(weather.weatherCode, isRu)}",
                            style = TextStyle(
                                fontFamily = NebulaFont,
                                fontWeight = FontWeight.Light,
                                fontSize = 14.sp,
                                color = AmbientPalette.StarWhite.copy(alpha = 0.86f)
                            )
                        )
                    }
                }

                // Android TV System Screensaver (DreamService) Setup / Active Indicator
                val dreamTint = if (isSystemScreensaverActive) Color(0xFF4ADE80) else AmbientPalette.NebulaCyan
                Surface(
                    onClick = onConfigureSystemScreensaver,
                    shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(50)),
                    colors = ClickableSurfaceDefaults.colors(
                        containerColor = if (isSystemScreensaverActive) dreamTint.copy(alpha = 0.20f) else Color(0x880B121F),
                        focusedContainerColor = dreamTint,
                        contentColor = if (isSystemScreensaverActive) dreamTint else AmbientPalette.StarWhite,
                        focusedContentColor = Color(0xFF061018)
                    ),
                    border = ClickableSurfaceDefaults.border(
                        border = Border(
                            BorderStroke(
                                1.dp,
                                if (isSystemScreensaverActive) dreamTint.copy(alpha = 0.72f) else AmbientPalette.GlassBorder
                            ),
                            shape = RoundedCornerShape(50)
                        ),
                        focusedBorder = Border(BorderStroke(2.dp, Color.White), shape = RoundedCornerShape(50))
                    )
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 15.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Tv,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = if (isSystemScreensaverActive) {
                                AmbientStrings.systemScreensaverActive(isRu)
                            } else {
                                AmbientStrings.systemScreensaver(isRu)
                            },
                            style = TextStyle(
                                fontFamily = NebulaFont,
                                fontWeight = FontWeight.Medium,
                                fontSize = 13.sp
                            )
                        )
                    }
                }

                // Signature Collapse-to-Screensaver Button
                Surface(
                    onClick = onCollapseToScreensaver,
                    shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(50)),
                    colors = ClickableSurfaceDefaults.colors(
                        containerColor = accent.copy(alpha = 0.22f),
                        focusedContainerColor = accent,
                        contentColor = AmbientPalette.StarWhite,
                        focusedContentColor = Color(0xFF061018)
                    ),
                    border = ClickableSurfaceDefaults.border(
                        border = Border(BorderStroke(1.dp, accent.copy(alpha = 0.7f)), shape = RoundedCornerShape(50)),
                        focusedBorder = Border(BorderStroke(2.dp, Color.White), shape = RoundedCornerShape(50))
                    )
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Fullscreen,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = AmbientStrings.collapseToScreensaver(isRu),
                            style = TextStyle(
                                fontFamily = NebulaFont,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 14.sp
                            )
                        )
                    }
                }
            }
        }

        // ═══════════════════════════════════════════════════════════════════════
        // MAIN 3-COLUMN HOLOGRAPHIC DECK
        // ═══════════════════════════════════════════════════════════════════════
        Row(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            // ── COLUMN 1 (19%): ORBITAL MOOD / WORLD RAIL ───────────────────────
            Column(
                modifier = Modifier
                    .weight(0.19f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(24.dp))
                    .background(Color(0x9A0C1321))
                    .border(1.dp, AmbientPalette.GlassBorder, RoundedCornerShape(24.dp))
                    .padding(14.dp)
            ) {
                Text(
                    text = AmbientStrings.worldsHeader(isRu),
                    style = TextStyle(
                        fontFamily = NebulaFont,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp,
                        letterSpacing = 2.sp,
                        color = AmbientPalette.StarMuted
                    ),
                    modifier = Modifier.padding(start = 8.dp, bottom = 10.dp)
                )

                LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(availableGenres, key = { it }) { mood ->
                        val active = mood == selectedMood
                        Surface(
                            onClick = { onSelectMood(mood) },
                            modifier = Modifier.fillMaxWidth(),
                            shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(14.dp)),
                            colors = ClickableSurfaceDefaults.colors(
                                containerColor = if (active) accent.copy(alpha = 0.22f) else Color.Transparent,
                                focusedContainerColor = AmbientPalette.GlassCardFocused,
                                contentColor = if (active) accent else AmbientPalette.StarWhite.copy(alpha = 0.85f),
                                focusedContentColor = Color.White
                            ),
                            border = ClickableSurfaceDefaults.border(
                                border = Border(
                                    BorderStroke(1.dp, if (active) accent.copy(alpha = 0.6f) else Color.Transparent),
                                    shape = RoundedCornerShape(14.dp)
                                ),
                                focusedBorder = Border(BorderStroke(1.5.dp, accent), shape = RoundedCornerShape(14.dp))
                            )
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = AmbientStrings.moodLabel(mood, isRu),
                                    style = TextStyle(
                                        fontFamily = NebulaFont,
                                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Light,
                                        fontSize = 14.sp
                                    ),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
		                            when (mood) {
				                            "ALL" if stations.isNotEmpty() -> {
						                            Text(
								                            text = "${stations.size}",
								                            style = TextStyle(
										                            fontFamily = NebulaFont,
										                            fontWeight = FontWeight.Medium,
										                            fontSize = 11.sp,
										                            color = AmbientPalette.StarMuted
								                            )
						                            )
				                            }
				                            "FAVORITES" if favoriteIds.isNotEmpty() -> {
						                            Text(
								                            text = "${favoriteIds.size}",
								                            style = TextStyle(
										                            fontFamily = NebulaFont,
										                            fontWeight = FontWeight.Bold,
										                            fontSize = 11.sp,
										                            color = AmbientPalette.NebulaGold
								                            )
						                            )
				                            }
		                            }
                            }
                        }
                    }
                }
            }

            // ── COLUMN 2 (50%): ORBITAL FFT CAPSULE + HI-FI FREQUENCY DIAL ─────
            Column(
                modifier = Modifier
                    .weight(0.50f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(24.dp))
                    .background(Color(0x9A0C1321))
                    .border(1.dp, AmbientPalette.GlassBorder, RoundedCornerShape(24.dp))
                    .padding(horizontal = 22.dp, vertical = 18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                // Centerpiece: Orbital 360° FFT Ring + Station Capsule + Transport
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    OrbitalFftRing(
                        accentColor = accent,
                        modifier = Modifier.size(226.dp)
                    )

                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(horizontal = 24.dp)
                    ) {
                        val isPlaying = playbackStatus == RadioPlaybackStatus.PLAYING ||
                            playbackStatus == RadioPlaybackStatus.BUFFERING
                        val isFav = currentStation?.id?.let { it in favoriteIds } ?: false

                        Text(
                            text = currentStation?.name ?: "DeepNight Radio",
                            style = TextStyle(
                                fontFamily = NebulaFont,
                                fontWeight = FontWeight.Light,
                                fontSize = 24.sp,
                                color = AmbientPalette.StarWhite,
                                textAlign = TextAlign.Center
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )

                        Spacer(modifier = Modifier.height(4.dp))

                        val trackLine = when (playbackStatus) {
                            RadioPlaybackStatus.BUFFERING -> AmbientStrings.buffering(isRu)
                            RadioPlaybackStatus.ERROR -> AmbientStrings.streamError(isRu)
                            RadioPlaybackStatus.PAUSED -> AmbientStrings.radioPaused(isRu)
                            else -> currentTrack ?: currentStation?.effectiveSubtitle().orEmpty()
                        }
                        Text(
                            text = trackLine,
                            style = TextStyle(
                                fontFamily = NebulaFont,
                                fontWeight = FontWeight.Light,
                                fontSize = 14.sp,
                                color = accent.copy(alpha = 0.92f),
                                textAlign = TextAlign.Center
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )

                        Spacer(modifier = Modifier.height(14.dp))

                        // Transport Buttons: Prev / Play-Pause / Next / Favorite
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            CircleIconButton(
                                icon = Icons.Rounded.SkipPrevious,
                                accent = accent,
                                onClick = onPrevStation
                            )
                            CircleIconButton(
                                icon = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                accent = accent,
                                primary = true,
                                onClick = onToggleRadio,
                                modifier = Modifier.focusRequester(primaryFocus)
                            )
                            CircleIconButton(
                                icon = Icons.Rounded.SkipNext,
                                accent = accent,
                                onClick = onNextStation
                            )
                            if (currentStation != null) {
                                CircleIconButton(
                                    icon = if (isFav) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                                    accent = AmbientPalette.NebulaGold,
                                    highlighted = isFav,
                                    onClick = { onToggleFavorite(currentStation.id) }
                                )
                            }
                        }

                        if (currentStation != null) {
                            Spacer(modifier = Modifier.height(10.dp))
                            val countSuffix = if (filteredStations.isNotEmpty()) {
                                "  •  ${activeIndexInFiltered + 1}/${filteredStations.size}"
                            } else {
                                ""
                            }
                            Text(
                                text = "${currentStation.formatCodecBitrate()}  •  ${
                                    if (nightModeDrc) "NIGHT DRC" else "PURE DIRECT"
                                }$countSuffix",
                                style = TextStyle(
                                    fontFamily = NebulaFont,
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 11.sp,
                                    letterSpacing = 1.2.sp,
                                    color = AmbientPalette.StarMuted
                                )
                            )
                        }
                    }
                }

                // Hi-Fi Analog Frequency Dial with Spring-Animated Glowing Needle
                HiFiAnalogFrequencyDial(
                    fraction = animatedDialFraction,
                    accentColor = accent,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(42.dp)
                )

                Spacer(modifier = Modifier.height(10.dp))

                // Horizontal Station Ribbon
                if (filteredStations.isEmpty()) {
                    Text(
                        text = AmbientStrings.emptyFavorites(isRu),
                        style = TextStyle(
                            fontFamily = NebulaFont,
                            fontWeight = FontWeight.Light,
                            fontSize = 13.sp,
                            color = AmbientPalette.StarMuted
                        ),
                        modifier = Modifier.padding(vertical = 18.dp)
                    )
                } else {
                    val context = LocalContext.current
                    LazyRow(
                        state = stationRibbonState,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(horizontal = 4.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        itemsIndexed(filteredStations, key = { _, st -> st.id }) { _, station ->
                            val isSelected = station.id == currentStation?.id
                            val faviconReq = remember(station.favicon) {
                                val iconUrl = station.favicon
                                if (!iconUrl.isNullOrBlank()) {
                                    ImageRequest.Builder(context)
                                        .data(iconUrl)
                                        .size(96, 96)
                                        .bitmapConfig(Bitmap.Config.RGB_565)
                                        .allowHardware(false)
                                        .crossfade(false)
                                        .build()
                                } else {
                                    null
                                }
                            }
                            Surface(
                                onClick = { onSelectStation(station) },
                                modifier = Modifier
                                    .width(196.dp)
                                    .height(66.dp),
                                shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(14.dp)),
                                colors = ClickableSurfaceDefaults.colors(
                                    containerColor = if (isSelected) accent.copy(alpha = 0.22f) else AmbientPalette.GlassCard,
                                    focusedContainerColor = AmbientPalette.GlassCardFocused,
                                    contentColor = AmbientPalette.StarWhite,
                                    focusedContentColor = Color.White
                                ),
                                border = ClickableSurfaceDefaults.border(
                                    border = Border(
                                        BorderStroke(1.dp, if (isSelected) accent else AmbientPalette.GlassBorder),
                                        shape = RoundedCornerShape(14.dp)
                                    ),
                                    focusedBorder = Border(BorderStroke(2.dp, accent), shape = RoundedCornerShape(14.dp))
                                )
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(horizontal = 10.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(38.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(
                                                if (isSelected) accent.copy(alpha = 0.25f) else Color.White.copy(alpha = 0.08f)
                                            ),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Radio,
                                            contentDescription = null,
                                            tint = if (isSelected) accent else AmbientPalette.StarMuted,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        if (faviconReq != null) {
                                            AsyncImage(
                                                model = faviconReq,
                                                contentDescription = null,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                        }
                                    }
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = station.name,
                                            style = TextStyle(
                                                fontFamily = NebulaFont,
                                                fontWeight = FontWeight.Medium,
                                                fontSize = 13.sp,
                                                color = if (isSelected) accent else AmbientPalette.StarWhite
                                            ),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Spacer(modifier = Modifier.height(3.dp))
                                        Text(
                                            text = station.effectiveSubtitle().ifBlank { station.formatCodecBitrate() },
                                            style = TextStyle(
                                                fontFamily = NebulaFont,
                                                fontWeight = FontWeight.Light,
                                                fontSize = 11.sp,
                                                color = AmbientPalette.StarMuted
                                            ),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // ── COLUMN 3 (31%): LIVE ATMOSPHERE, WEATHER FX & C++ MIXER RACK ───
            LazyColumn(
                modifier = Modifier
                    .weight(0.31f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(24.dp))
                    .background(Color(0x9A0C1321))
                    .border(1.dp, AmbientPalette.GlassBorder, RoundedCornerShape(24.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                item {
                    Text(
                        text = AmbientStrings.atmosphereHeader(isRu),
                        style = TextStyle(
                            fontFamily = NebulaFont,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.sp,
                            letterSpacing = 1.8.sp,
                            color = AmbientPalette.StarMuted
                        ),
                        modifier = Modifier.padding(start = 4.dp)
                    )
                }

                // 3D GLES 3.0 Scene Selector (◀ / ▶ switches scene live behind glass!)
                item {
                    Surface(
                        onClick = onNextScene,
                        modifier = Modifier
                            .fillMaxWidth()
                            .onPreviewKeyEvent { ev ->
		                            ev.type == KeyEventType.KeyDown && when (ev.key) {
				                            Key.DirectionLeft -> {
						                            onPrevScene()
						                            true
				                            }

				                            Key.DirectionRight -> {
						                            onNextScene()
						                            true
				                            }

				                            else -> false
		                            }
                            },
                        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(14.dp)),
                        colors = ClickableSurfaceDefaults.colors(
                            containerColor = accent.copy(alpha = 0.16f),
                            focusedContainerColor = AmbientPalette.GlassCardFocused,
                            contentColor = AmbientPalette.StarWhite,
                            focusedContentColor = Color.White
                        ),
                        border = ClickableSurfaceDefaults.border(
                            border = Border(BorderStroke(1.dp, accent.copy(alpha = 0.55f)), shape = RoundedCornerShape(14.dp)),
                            focusedBorder = Border(BorderStroke(2.dp, accent), shape = RoundedCornerShape(14.dp))
                        )
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 13.dp, vertical = 10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = AmbientStrings.sceneLabel(isRu),
                                    style = TextStyle(
                                        fontFamily = NebulaFont,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 10.sp,
                                        letterSpacing = 1.2.sp,
                                        color = accent
                                    )
                                )
                                Text(
                                    text = "◀ ${scenes.indexOfFirst { it.id == activeScene.id } + 1}/${scenes.size} ▶",
                                    style = TextStyle(fontFamily = NebulaFont, fontSize = 11.sp, color = AmbientPalette.StarMuted)
                                )
                            }
                            Spacer(modifier = Modifier.height(3.dp))
                            Text(
                                text = activeScene.title(isRu),
                                style = TextStyle(fontFamily = NebulaFont, fontWeight = FontWeight.Medium, fontSize = 15.sp),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                // Live 3D Weather FX Selector (Auto / Snow / Rain / Storm / Fog / Starfall)
                item {
                    Surface(
                        onClick = onCycleWeatherFx,
                        modifier = Modifier.fillMaxWidth(),
                        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(14.dp)),
                        colors = ClickableSurfaceDefaults.colors(
                            containerColor = Color(0x2A40C4FF),
                            focusedContainerColor = AmbientPalette.GlassCardFocused,
                            contentColor = AmbientPalette.StarWhite,
                            focusedContentColor = Color.White
                        ),
                        border = ClickableSurfaceDefaults.border(
                            border = Border(BorderStroke(1.dp, Color(0x6640C4FF)), shape = RoundedCornerShape(14.dp)),
                            focusedBorder = Border(BorderStroke(2.dp, AmbientPalette.NebulaCyan), shape = RoundedCornerShape(14.dp))
                        )
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 13.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = weatherFxIcon(weatherFxMode),
                                    contentDescription = null,
                                    tint = AmbientPalette.NebulaCyan,
                                    modifier = Modifier.size(20.dp)
                                )
                                Column {
                                    Text(
                                        text = AmbientStrings.weatherFxLabel(isRu),
                                        style = TextStyle(
                                            fontFamily = NebulaFont,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 10.sp,
                                            letterSpacing = 1.2.sp,
                                            color = AmbientPalette.NebulaCyan
                                        )
                                    )
                                    Text(
                                        text = weatherFxMode.title(isRu),
                                        style = TextStyle(fontFamily = NebulaFont, fontWeight = FontWeight.Medium, fontSize = 14.sp),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            Text(
                                text = "⟳",
                                style = TextStyle(fontSize = 16.sp, color = AmbientPalette.NebulaCyan)
                            )
                        }
                    }
                }

                // Mixer Header + Mute FX button
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = AmbientStrings.mixerHeader(isRu),
                            style = TextStyle(
                                fontFamily = NebulaFont,
                                fontWeight = FontWeight.Bold,
                                fontSize = 10.sp,
                                letterSpacing = 1.4.sp,
                                color = AmbientPalette.StarMuted
                            ),
                            modifier = Modifier.padding(start = 4.dp)
                        )
                        Surface(
                            onClick = onMuteAllSoundscapes,
                            shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(50)),
                            colors = ClickableSurfaceDefaults.colors(
                                containerColor = Color.White.copy(alpha = 0.08f),
                                focusedContainerColor = AmbientPalette.EmberOrange,
                                contentColor = AmbientPalette.StarMuted,
                                focusedContentColor = Color.White
                            )
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.VolumeOff,
                                    contentDescription = null,
                                    modifier = Modifier.size(12.dp)
                                )
                                Text(
                                    text = AmbientStrings.resetMixer(isRu),
                                    style = TextStyle(fontFamily = NebulaFont, fontWeight = FontWeight.Medium, fontSize = 11.sp)
                                )
                            }
                        }
                    }
                }

                // Radio Volume Bar
                item {
                    CompactMixerBar(
                        title = AmbientStrings.radioVolume(isRu),
                        level = radioVolume,
                        accent = AmbientPalette.NebulaCyan,
                        icon = Icons.AutoMirrored.Rounded.VolumeUp,
                        onAdjust = onAdjustRadioVolume
                    )
                }

                // C++20 6-Channel Soundscape Mixer Bars
                items(SoundscapeChannel.entries, key = { it.id }) { ch ->
                    val chAccent = when (ch) {
                        SoundscapeChannel.FIREPLACE -> AmbientPalette.EmberOrange
                        SoundscapeChannel.RAIN -> AmbientPalette.NebulaCyan
                        SoundscapeChannel.THUNDER -> Color(0xFFB388FF)
                        SoundscapeChannel.OCEAN -> Color(0xFF40C4FF)
                        SoundscapeChannel.STARSHIP -> AmbientPalette.NebulaGold
                        SoundscapeChannel.WIND -> Color(0xFF69F0AE)
                    }
                    CompactMixerBar(
                        title = ch.title(isRu),
                        level = soundscapeLevels[ch] ?: 0f,
                        accent = chAccent,
                        icon = Icons.Rounded.GraphicEq,
                        onAdjust = { d -> onAdjustSoundscape(ch, d) }
                    )
                }

                // Quick DSP / Visualizer / HUD / Sleep Timer Grid (2x2)
                item {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(top = 4.dp)
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MiniTogglePill(
                                label = AmbientStrings.nightModeShort(isRu),
                                value = if (nightModeDrc) AmbientStrings.onLabel(isRu) else AmbientStrings.offLabel(isRu),
                                active = nightModeDrc,
                                icon = Icons.Rounded.Bedtime,
                                accent = AmbientPalette.NebulaCyan,
                                onClick = onToggleNightModeDrc,
                                modifier = Modifier.weight(1f)
                            )
                            MiniTogglePill(
                                label = AmbientStrings.sleepShort(isRu),
                                value = if (sleepTimerMinutes == 0) AmbientStrings.sleepOff(isRu)
                                else AmbientStrings.minutesShort(sleepTimerMinutes, isRu),
                                active = sleepTimerMinutes > 0,
                                icon = Icons.Rounded.Schedule,
                                accent = AmbientPalette.NebulaGold,
                                onClick = onCycleSleepTimer,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MiniTogglePill(
                                label = AmbientStrings.visualizerShort(isRu),
                                value = visualizerMode.label(isRu).substringBefore(" "),
                                active = visualizerMode != VisualizerMode.OFF,
                                icon = Icons.Rounded.GraphicEq,
                                accent = AmbientPalette.NebulaCyan,
                                onClick = onCycleVisualizerMode,
                                modifier = Modifier.weight(1f)
                            )
                            MiniTogglePill(
                                label = AmbientStrings.hudShort(isRu),
                                value = hudPosition.label(isRu).substringBefore(" "),
                                active = hudPosition != HudPosition.HIDDEN,
                                icon = Icons.Rounded.NightsStay,
                                accent = AmbientPalette.NebulaGold,
                                onClick = onCycleHudPosition,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * 360° Orbital FFT Ring powered by live :sdk:dsp-core spectrum data.
 */
@Composable
private fun OrbitalFftRing(
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    val spectrumState = AmbientAudioEngine.visualizerManager.spectrum.collectAsState()
    val goldColor = AmbientPalette.NebulaGold

    Canvas(modifier = modifier) {
        val center = Offset(size.width / 2f, size.height / 2f)
        val baseRadius = size.minDimension * 0.39f
        val spectrum = spectrumState.value

        // Subtle outer orbital glass ring
        drawCircle(
            color = accentColor.copy(alpha = 0.18f),
            radius = baseRadius,
            center = center,
            style = Stroke(width = 1.5.dp.toPx())
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(accentColor.copy(alpha = 0.14f), Color.Transparent),
                center = center,
                radius = baseRadius * 1.15f
            ),
            radius = baseRadius * 1.15f,
            center = center
        )

        val bars = 48
        val maxLen = size.minDimension * 0.11f
        for (i in 0 until bars) {
            val angle = (i.toFloat() / bars.toFloat()) * (2.0 * PI) - PI / 2.0
            val idx = if (spectrum.isNotEmpty()) (i * spectrum.size) / bars else 0
            val power = if (spectrum.isNotEmpty()) spectrum[idx].coerceIn(0f, 1f) else 0.08f
            val len = 3.dp.toPx() + power * maxLen

            val cosA = cos(angle).toFloat()
            val sinA = sin(angle).toFloat()
            val start = Offset(center.x + cosA * baseRadius, center.y + sinA * baseRadius)
            val end = Offset(center.x + cosA * (baseRadius + len), center.y + sinA * (baseRadius + len))

            val barCol = if (power > 0.65f) goldColor else accentColor.copy(alpha = 0.45f + power * 0.55f)
            drawLine(
                color = barCol,
                start = start,
                end = end,
                strokeWidth = 2.6.dp.toPx(),
                cap = StrokeCap.Round
            )
        }
    }
}

/**
 * Physical Analog Hi-Fi Frequency Dial inspired by Bang & Olufsen / Teenage Engineering.
 */
@Composable
private fun HiFiAnalogFrequencyDial(
    fraction: Float,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val padX = 12.dp.toPx()
        val usableW = (size.width - padX * 2f).coerceAtLeast(1f)
        val midY = size.height * 0.58f

        // Base hairline rail
        drawLine(
            color = Color.White.copy(alpha = 0.18f),
            start = Offset(padX, midY),
            end = Offset(size.width - padX, midY),
            strokeWidth = 1.dp.toPx()
        )

        // Analog graduation ticks
        val tickCount = 40
        for (i in 0..tickCount) {
            val t = i.toFloat() / tickCount.toFloat()
            val x = padX + t * usableW
            val isMajor = i % 5 == 0
            val h = if (isMajor) 12.dp.toPx() else 6.dp.toPx()
            val nearNeedle = kotlin.math.abs(t - fraction) < 0.09f
            drawLine(
                color = if (nearNeedle) accentColor.copy(alpha = 0.9f)
                else Color.White.copy(alpha = if (isMajor) 0.45f else 0.22f),
                start = Offset(x, midY - h),
                end = Offset(x, midY),
                strokeWidth = if (isMajor) 1.5.dp.toPx() else 1.dp.toPx(),
                cap = StrokeCap.Round
            )
        }

        // Glowing spring-driven tuner needle
        val needleX = padX + fraction.coerceIn(0f, 1f) * usableW
        drawCircle(
            color = accentColor.copy(alpha = 0.28f),
            radius = 12.dp.toPx(),
            center = Offset(needleX, midY - 6.dp.toPx())
        )
        drawLine(
            color = Color.White,
            start = Offset(needleX, 4.dp.toPx()),
            end = Offset(needleX, size.height - 4.dp.toPx()),
            strokeWidth = 2.5.dp.toPx(),
            cap = StrokeCap.Round
        )
    }
}

@Composable
private fun CircleIconButton(
    modifier: Modifier = Modifier,
    icon: ImageVector,
    accent: Color,
    primary: Boolean = false,
    highlighted: Boolean = false,
    onClick: () -> Unit
) {
    val sizeDp = if (primary) 46.dp else 38.dp
    Surface(
        onClick = onClick,
        modifier = modifier.size(sizeDp),
        shape = ClickableSurfaceDefaults.shape(CircleShape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = when {
                primary -> accent.copy(alpha = 0.28f)
                highlighted -> accent.copy(alpha = 0.22f)
                else -> Color.White.copy(alpha = 0.08f)
            },
            focusedContainerColor = accent,
            contentColor = if (primary || highlighted) accent else AmbientPalette.StarWhite,
            focusedContentColor = Color(0xFF061018)
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border(
                BorderStroke(1.dp, if (primary || highlighted) accent.copy(alpha = 0.7f) else AmbientPalette.GlassBorder),
                shape = CircleShape
            ),
            focusedBorder = Border(BorderStroke(2.dp, Color.White), shape = CircleShape)
        )
    ) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(if (primary) 24.dp else 18.dp)
            )
        }
    }
}

@Composable
private fun CompactMixerBar(
    title: String,
    level: Float,
    accent: Color,
    icon: ImageVector,
    onAdjust: (Float) -> Unit
) {
    val pct = (level * 100f).roundToInt()
    Surface(
        onClick = {
            val next = when {
                pct < 20 -> 0.30f - level
                pct < 55 -> 0.65f - level
                pct < 90 -> 1.00f - level
                else -> -level
            }
            onAdjust(next)
        },
        modifier = Modifier
            .fillMaxWidth()
            .onPreviewKeyEvent { ev ->
		            ev.type == KeyEventType.KeyDown && when (ev.key) {
				            Key.DirectionLeft -> {
						            onAdjust(-0.10f)
						            true
				            }

				            Key.DirectionRight -> {
						            onAdjust(0.10f)
						            true
				            }

				            else -> false
		            }
            },
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(12.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (pct > 0) accent.copy(alpha = 0.13f) else AmbientPalette.GlassCard,
            focusedContainerColor = AmbientPalette.GlassCardFocused,
            contentColor = AmbientPalette.StarWhite,
            focusedContentColor = Color.White
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border(
                BorderStroke(1.dp, if (pct > 0) accent.copy(alpha = 0.48f) else AmbientPalette.GlassBorder),
                shape = RoundedCornerShape(12.dp)
            ),
            focusedBorder = Border(BorderStroke(1.8.dp, accent), shape = RoundedCornerShape(12.dp))
        )
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = if (pct > 0) accent else AmbientPalette.StarMuted,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = title,
                        style = TextStyle(fontFamily = NebulaFont, fontWeight = FontWeight.Medium, fontSize = 13.sp)
                    )
                }
                Text(
                    text = "◀ $pct% ▶",
                    style = TextStyle(
                        fontFamily = NebulaFont,
                        fontWeight = FontWeight.Medium,
                        fontSize = 11.sp,
                        color = if (pct > 0) accent else AmbientPalette.StarMuted
                    )
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color.White.copy(alpha = 0.12f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(level.coerceIn(0f, 1f))
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(50))
                        .background(accent)
                )
            }
        }
    }
}

@Composable
private fun MiniTogglePill(
    label: String,
    value: String,
    active: Boolean,
    icon: ImageVector,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(12.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (active) accent.copy(alpha = 0.16f) else AmbientPalette.GlassCard,
            focusedContainerColor = AmbientPalette.GlassCardFocused,
            contentColor = AmbientPalette.StarWhite,
            focusedContentColor = Color.White
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border(
                BorderStroke(1.dp, if (active) accent.copy(alpha = 0.5f) else AmbientPalette.GlassBorder),
                shape = RoundedCornerShape(12.dp)
            ),
            focusedBorder = Border(BorderStroke(1.8.dp, accent), shape = RoundedCornerShape(12.dp))
        )
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (active) accent else AmbientPalette.StarMuted,
                    modifier = Modifier.size(13.dp)
                )
                Text(
                    text = label,
                    style = TextStyle(fontFamily = NebulaFont, fontWeight = FontWeight.Light, fontSize = 11.sp, color = AmbientPalette.StarMuted),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = value,
                style = TextStyle(
                    fontFamily = NebulaFont,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 12.sp,
                    color = if (active) accent else AmbientPalette.StarWhite
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private fun weatherFxIcon(mode: WeatherFxMode): ImageVector = when (mode) {
    WeatherFxMode.AUTO -> Icons.Rounded.AutoAwesome
    WeatherFxMode.CLEAR -> Icons.Rounded.NightsStay
    WeatherFxMode.SNOW -> Icons.Rounded.AcUnit
    WeatherFxMode.RAIN -> Icons.Rounded.WaterDrop
    WeatherFxMode.STORM -> Icons.Rounded.Thunderstorm
    WeatherFxMode.FOG -> Icons.Rounded.Cloud
    WeatherFxMode.STARFALL -> Icons.Rounded.AutoAwesome
}
