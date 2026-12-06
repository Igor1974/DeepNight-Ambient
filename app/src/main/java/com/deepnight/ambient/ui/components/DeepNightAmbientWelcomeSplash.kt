package com.deepnight.ambient.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import com.deepnight.ambient.ui.theme.AmbientPalette
import com.deepnight.ambient.ui.theme.NebulaFont

/**
 * Приветственный экран запуска DeepNight Ambient 2.0 (Cinema Style).
 * Минималистичный баннер и заголовок строго по центру экрана.
 * Экран заставки и радио НЕ включаются до завершения полной загрузки ядра и функций.
 */
@Composable
fun DeepNightAmbientWelcomeSplash(
    statusText: String,
    modifier: Modifier = Modifier,
    isInteractive: Boolean = true
) {
    var detailsRevealed by remember { mutableStateOf(false) }
    val splashFocus = remember { FocusRequester() }

    LaunchedEffect(isInteractive) {
        detailsRevealed = true
        if (isInteractive) {
            runCatching { splashFocus.requestFocus() }
        }
    }

    val detailsAlpha by animateFloatAsState(
        targetValue = if (detailsRevealed) 1f else 0f,
        animationSpec = tween(durationMillis = 360, easing = FastOutSlowInEasing),
        label = "ambientSplashAlpha"
    )

    val interactionModifier = if (isInteractive) {
        Modifier
            .focusRequester(splashFocus)
            .focusable()
            .onPreviewKeyEvent { true }
    } else {
        Modifier
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(AmbientPalette.DeepSpaceDark)
            .then(interactionModifier),
        contentAlignment = Alignment.Center
    ) {
        // Свечение и логотип сразу видимы точно в центре
        Box(
            modifier = Modifier
                .size(520.dp)
                .background(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            AmbientPalette.NebulaCyan.copy(alpha = 0.22f),
                            Color(0xFF14223B).copy(alpha = 0.14f),
                            Color.Transparent
                        )
                    ),
                    shape = CircleShape
                )
        )

        // Заголовок, тонкий градиентный разделитель и статус плавно проявляются под эмблемой
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .align(Alignment.Center)
                .alpha(detailsAlpha)
        ) {
            Text(
                text = "DEEPNIGHT",
                fontFamily = NebulaFont,
                fontWeight = FontWeight.Light,
                fontSize = 38.sp,
                letterSpacing = 8.sp,
                color = Color.White
            )

            Spacer(modifier = Modifier.height(4.dp))

            Text(
                text = "AMBIENT 2.0",
                fontFamily = NebulaFont,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                letterSpacing = 6.sp,
                color = AmbientPalette.NebulaCyan
            )

            Spacer(modifier = Modifier.height(24.dp))

            Box(
                modifier = Modifier
                    .width(160.dp)
                    .height(1.5.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(
                        brush = Brush.horizontalGradient(
                            colors = listOf(
                                Color.Transparent,
                                AmbientPalette.NebulaCyan.copy(alpha = 0.65f),
                                Color.White.copy(alpha = 0.65f),
                                AmbientPalette.NebulaCyan.copy(alpha = 0.65f),
                                Color.Transparent
                            )
                        )
                    )
            )

            Spacer(modifier = Modifier.height(16.dp))

            Text(
                text = statusText,
                fontFamily = NebulaFont,
                fontWeight = FontWeight.Light,
                fontSize = 13.5.sp,
                letterSpacing = 1.sp,
                color = AmbientPalette.StarMuted
            )
        }

        Text(
            text = "ЭКОСИСТЕМА DEEPNIGHT",
            fontFamily = NebulaFont,
            fontWeight = FontWeight.Thin,
            fontSize = 11.sp,
            letterSpacing = 3.2.sp,
            color = AmbientPalette.StarMuted.copy(alpha = 0.55f * detailsAlpha),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 34.dp)
        )
    }
}
