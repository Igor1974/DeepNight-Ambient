package com.deepnight.ambient.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.NightsStay
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Thunderstorm
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import com.deepnight.ambient.data.AmbientStation
import com.deepnight.ambient.data.AmbientStrings
import com.deepnight.ambient.data.HudPosition
import com.deepnight.ambient.data.RadioPlaybackStatus
import com.deepnight.ambient.data.WeatherSnapshot
import com.deepnight.ambient.ui.theme.AmbientPalette
import com.deepnight.ambient.ui.theme.NebulaFont
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.time.Duration.Companion.seconds

@Composable
fun MinimalistHud(
    hudPosition: HudPosition,
    weather: WeatherSnapshot?,
    currentStation: AmbientStation?,
    currentTrack: String?,
    playbackStatus: RadioPlaybackStatus,
    sleepRemainingSeconds: Int,
    isQuickHudVisible: Boolean,
    isGlassPanelOpen: Boolean,
    toastTitle: String?,
    toastSubtitle: String?,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    val isRu = remember { AmbientStrings.isRussian() }
    var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(Unit) {
        while (true) {
            nowMillis = System.currentTimeMillis()
            delay(10.seconds)
        }
    }

    val timeFormatter = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
    val dateFormatter = remember(isRu) {
        SimpleDateFormat(
            if (isRu) "EEEE, d MMMM" else "EEEE, MMM d",
            if (isRu) Locale.forLanguageTag("ru") else Locale.ENGLISH
        )
    }

    val timeText = timeFormatter.format(Date(nowMillis))
    val dateText = dateFormatter.format(Date(nowMillis)).replaceFirstChar { it.uppercase() }

    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 40.dp, vertical = 30.dp)
    ) {
        // 1. Minimalist Movable Clock + Weather Corner HUD
        val alignment = when (hudPosition) {
            HudPosition.TOP_LEFT -> Alignment.TopStart
            HudPosition.TOP_RIGHT -> Alignment.TopEnd
            HudPosition.BOTTOM_LEFT -> Alignment.BottomStart
            HudPosition.BOTTOM_RIGHT -> Alignment.BottomEnd
            HudPosition.HIDDEN -> null
        }
        if (alignment != null) {
            val horizontalAlign = when (hudPosition) {
                HudPosition.TOP_LEFT, HudPosition.BOTTOM_LEFT -> Alignment.Start
                else -> Alignment.End
            }

            Column(
                modifier = Modifier.align(alignment),
                horizontalAlignment = horizontalAlign
            ) {
                Text(
                    text = timeText,
                    style = TextStyle(
                        fontFamily = NebulaFont,
                        fontWeight = FontWeight.Thin,
                        fontSize = 62.sp,
                        color = AmbientPalette.StarWhite.copy(alpha = 0.92f),
                        shadow = Shadow(color = Color.Black.copy(alpha = 0.65f), blurRadius = 16f)
                    )
                )
                Text(
                    text = dateText,
                    style = TextStyle(
                        fontFamily = NebulaFont,
                        fontWeight = FontWeight.Light,
                        fontSize = 15.sp,
                        color = AmbientPalette.StarWhite.copy(alpha = 0.72f),
                        shadow = Shadow(color = Color.Black.copy(alpha = 0.7f), blurRadius = 10f)
                    )
                )

                if (weather != null) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = weatherIcon(weather.weatherCode),
                            contentDescription = null,
                            tint = accentColor.copy(alpha = 0.9f),
                            modifier = Modifier.size(16.dp)
                        )
                        val cityPart = weather.cityName?.let { " • $it" } ?: ""
                        Text(
                            text = "${weather.temperatureC}°C • ${AmbientStrings.weatherDesc(weather.weatherCode, isRu)}$cityPart",
                            style = TextStyle(
                                fontFamily = NebulaFont,
                                fontWeight = FontWeight.Light,
                                fontSize = 14.sp,
                                color = AmbientPalette.StarWhite.copy(alpha = 0.78f),
                                shadow = Shadow(color = Color.Black.copy(alpha = 0.75f), blurRadius = 10f)
                            )
                        )
                    }
                }

                if (sleepRemainingSeconds > 0) {
                    Spacer(modifier = Modifier.height(8.dp))
                    val mins = sleepRemainingSeconds / 60
                    val secs = sleepRemainingSeconds % 60
                    val formatted = String.format(Locale.US, "%02d:%02d", mins, secs)
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(Color.Black.copy(alpha = 0.45f))
                            .border(1.dp, AmbientPalette.NebulaGold.copy(alpha = 0.5f), RoundedCornerShape(50))
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Bedtime,
                            contentDescription = null,
                            tint = AmbientPalette.NebulaGold,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = AmbientStrings.sleepRemaining(formatted, isRu),
                            style = TextStyle(
                                fontFamily = NebulaFont,
                                fontWeight = FontWeight.Medium,
                                fontSize = 12.sp,
                                color = AmbientPalette.NebulaGold
                            )
                        )
                    }
                }
            }
        }

        // 2. Auto-hiding Now Playing + D-Pad Quick Feedback Banner (top-left, fades out after 5s)
        AnimatedVisibility(
            visible = isQuickHudVisible && !isGlassPanelOpen,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(top = if (hudPosition == HudPosition.TOP_LEFT) 136.dp else 0.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!toastTitle.isNullOrBlank()) {
                    Column(
                        modifier = Modifier
                            .clip(RoundedCornerShape(16.dp))
                            .background(AmbientPalette.GlassSurface)
                            .border(1.dp, accentColor.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
                            .padding(horizontal = 18.dp, vertical = 12.dp)
                    ) {
                        Text(
                            text = toastTitle,
                            style = TextStyle(
                                fontFamily = NebulaFont,
                                fontWeight = FontWeight.Medium,
                                fontSize = 20.sp,
                                color = AmbientPalette.StarWhite
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (!toastSubtitle.isNullOrBlank()) {
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = toastSubtitle,
                                style = TextStyle(
                                    fontFamily = NebulaFont,
                                    fontWeight = FontWeight.Light,
                                    fontSize = 13.sp,
                                    color = AmbientPalette.StarMuted
                                ),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                // Current Radio + ICY Track Pill
                if (currentStation != null) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(Color.Black.copy(alpha = 0.55f))
                            .border(1.dp, AmbientPalette.GlassBorder, RoundedCornerShape(50))
                            .padding(horizontal = 16.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(accentColor.copy(alpha = 0.2f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (playbackStatus == RadioPlaybackStatus.PAUSED) {
                                    Icons.Rounded.Pause
                                } else {
                                    Icons.Rounded.MusicNote
                                },
                                contentDescription = null,
                                tint = accentColor,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text(
                                text = currentStation.name,
                                style = TextStyle(
                                    fontFamily = NebulaFont,
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 14.sp,
                                    color = AmbientPalette.StarWhite
                                ),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val secondaryLine = when (playbackStatus) {
                                RadioPlaybackStatus.BUFFERING -> AmbientStrings.buffering(isRu)
                                RadioPlaybackStatus.ERROR -> AmbientStrings.streamError(isRu)
                                RadioPlaybackStatus.PAUSED -> AmbientStrings.radioPaused(isRu)
                                else -> currentTrack ?: currentStation.effectiveSubtitle()
                            }
                            if (secondaryLine.isNotBlank()) {
                                Text(
                                    text = secondaryLine,
                                    style = TextStyle(
                                        fontFamily = NebulaFont,
                                        fontWeight = FontWeight.Light,
                                        fontSize = 12.sp,
                                        color = AmbientPalette.StarMuted
                                    ),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                // Minimalist Remote Control Hint
                Text(
                    text = AmbientStrings.dpadHint(isRu),
                    style = TextStyle(
                        fontFamily = NebulaFont,
                        fontWeight = FontWeight.Light,
                        fontSize = 12.sp,
                        color = AmbientPalette.StarWhite.copy(alpha = 0.52f),
                        shadow = Shadow(color = Color.Black.copy(alpha = 0.8f), blurRadius = 8f)
                    )
                )
            }
        }
    }
}

private fun weatherIcon(code: Int): ImageVector = when (code) {
    0 -> Icons.Rounded.WbSunny
    1, 2, 3, 45, 48 -> Icons.Rounded.Cloud
    51, 53, 55, 61, 63, 65, 80, 81, 82 -> Icons.Rounded.WaterDrop
    95, 96, 99 -> Icons.Rounded.Thunderstorm
    else -> Icons.Rounded.NightsStay
}
