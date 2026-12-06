package com.deepnight.ambient.visuals

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import com.deepnight.ambient.data.VisualizerMode
import com.deepnight.dsp.core.AudioVisualizerManager
import com.deepnight.dsp.core.NativeDspBridge

/**
 * C++ Native Dot-Matrix Spectrum Visualizer powered by :sdk:dsp-core (libdspcore.so).
 * Defers reading spectrum values into drawBehind so 60 FPS updates cause zero recompositions.
 */
@Composable
fun AmbientVisualizerOverlay(
    visualizerManager: AudioVisualizerManager,
    mode: VisualizerMode,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    if (mode == VisualizerMode.OFF) return

    val spectrumState = visualizerManager.spectrum.collectAsState()
    val rectPaint = remember {
        Paint().apply {
            style = Paint.Style.FILL
            isAntiAlias = true
        }
    }
    val barHeightsBuffer = remember { FloatArray(64) }

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .drawBehind {
                val spectrum = spectrumState.value
                val count = spectrum.size
                if (count == 0) return@drawBehind

                var energySum = 0f
                for (i in 0 until count) energySum += spectrum[i]
                if (energySum < 0.01f) return@drawBehind

                val bassBins = minOf(14, count)
                var bassSum = 0f
                for (i in 0 until bassBins) bassSum += spectrum[i]
                val bass = if (bassBins > 0) bassSum / bassBins else 0f

                val bandsToDraw = if (mode == VisualizerMode.CORNER_MINI) 24 else minOf(48, count)
                if (NativeDspBridge.isNativeLoaded() && barHeightsBuffer.size >= bandsToDraw) {
                    NativeDspBridge.calculateVisualizerBarsNative(spectrum, barHeightsBuffer, bandsToDraw)
                } else {
                    for (i in 0 until bandsToDraw) {
                        val srcIdx = (i * count) / bandsToDraw
                        barHeightsBuffer[i] = spectrum[srcIdx].coerceIn(0f, 1f)
                    }
                }

                val isMini = mode == VisualizerMode.CORNER_MINI
                val drawWidth = if (isMini) size.width * 0.22f else size.width * 0.88f
                val startX = if (isMini) 36.dp.toPx() else (size.width - drawWidth) * 0.5f
                val bottomMargin = if (isMini) 32.dp.toPx() else 22.dp.toPx()
                val maxHeight = if (isMini) size.height * 0.11f else size.height * 0.24f

                val step = drawWidth / bandsToDraw
                val barWidth = step * 0.62f
                val dotHeight = if (isMini) 3.5.dp.toPx() else 4.5.dp.toPx()
                val gap = if (isMini) 2.5.dp.toPx() else 3.dp.toPx()
                val cornerRadius = dotHeight * 0.5f
                val maxDots = (maxHeight / (dotHeight + gap)).toInt().coerceAtLeast(3)

                val goldAccent = Color(0xFFFFD54F)

                drawIntoCanvas { canvas ->
                    val nativeCanvas = canvas.nativeCanvas
                    val dynamicScale = 0.55f + bass.coerceIn(0f, 1f) * 0.45f

                    for (i in 0 until bandsToDraw) {
                        val x = startX + i * step + (step - barWidth) * 0.5f
                        val power = barHeightsBuffer[i].coerceIn(0f, 1f)
                        val dots = (power * maxDots * dynamicScale).toInt().coerceAtMost(maxDots)
                        if (dots <= 0) continue

                        val ratio = i.toFloat() / (bandsToDraw - 1).coerceAtLeast(1)
                        val baseCol = lerp(accentColor, goldAccent, ratio * 0.55f)

                        for (j in 0 until dots) {
                            val y = size.height - bottomMargin - j * (dotHeight + gap) - dotHeight
                            val vProg = j.toFloat() / maxDots.toFloat()
                            val dotColor = when {
                                vProg > 0.78f -> Color.White.copy(alpha = 0.92f)
                                vProg > 0.48f -> lerp(baseCol, Color.White, (vProg - 0.48f) / 0.35f).copy(alpha = 0.82f)
                                else -> baseCol.copy(alpha = 0.68f)
                            }
                            rectPaint.color = dotColor.toArgb()
                            nativeCanvas.drawRoundRect(
                                x,
                                y,
                                x + barWidth,
                                y + dotHeight,
                                cornerRadius,
                                cornerRadius,
                                rectPaint
                            )
                        }
                    }
                }
            }
    ) {}
}
