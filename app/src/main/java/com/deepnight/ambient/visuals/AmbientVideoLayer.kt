package com.deepnight.ambient.visuals

import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Surface
import androidx.annotation.OptIn
import androidx.compose.foundation.AndroidExternalSurface
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener

private const val VIDEO_TAG = "AmbientVideoLayer"

private fun isRealtekTvSoC(): Boolean =
    Build.HARDWARE.contains("rtd", ignoreCase = true) ||
        Build.BOARD.contains("rtd", ignoreCase = true)

/**
 * Pure Compose 4K/1080p seamless video loop & external HLS stream player.
 * Uses AndroidExternalSurface (zero legacy XML PlayerView), always muted so
 * the independent Radio + Soundscape audio mixer stays completely undisturbed.
 *
 * Strictly attaches the real Surface BEFORE calling ExoPlayer.prepare() so
 * Realtek/Amlogic hardware OMX decoders never initialize on a PlaceholderSurface.
 */
@OptIn(UnstableApi::class)
@Composable
fun AmbientVideoLayer(
    mediaUri: String,
    onFallbackRequested: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val latestFallback by rememberUpdatedState(onFallbackRequested)
    val isRealtek = remember { isRealtekTvSoC() }

    var attachedSurface by remember { mutableStateOf<Surface?>(null) }
    var preparedUri by remember { mutableStateOf<String?>(null) }
    val disposingRef = remember { booleanArrayOf(false) }

    val player = remember(context) {
        val renderersFactory = DefaultRenderersFactory(context.applicationContext)
            .setEnableDecoderFallback(true)
        ExoPlayer.Builder(context.applicationContext, renderersFactory)
            .setVideoChangeFrameRateStrategy(C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_ONLY_IF_SEAMLESS)
            .setReleaseTimeoutMs(if (isRealtek) 8_000L else 5_000L)
            .build()
            .apply {
                volume = 0f
                repeatMode = Player.REPEAT_MODE_ONE
                playWhenReady = false
            }
    }

    DisposableEffect(player) {
        disposingRef[0] = false
        val mainHandler = Handler(Looper.getMainLooper())
        val probeRunnable = object : Runnable {
            override fun run() {
                if (disposingRef[0]) return
                val c = player.videoDecoderCounters
                c?.ensureUpdated()
                Log.i(
                    VIDEO_TAG,
                    "PROBE state=${player.playbackState} pwr=${player.playWhenReady} playing=${player.isPlaying} " +
                        "pos=${player.currentPosition}ms buf=${player.bufferedPosition}ms dur=${player.duration}ms " +
                        "size=${player.videoSize.width}x${player.videoSize.height} " +
                        "in=${c?.queuedInputBufferCount} ren=${c?.renderedOutputBufferCount} skip=${c?.skippedOutputBufferCount} drop=${c?.droppedBufferCount}"
                )
                mainHandler.postDelayed(this, 1_500L)
            }
        }
        mainHandler.postDelayed(probeRunnable, 1_500L)

        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                Log.i(VIDEO_TAG, "state=$playbackState playWhenReady=${player.playWhenReady} uri=$mediaUri")
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                Log.i(VIDEO_TAG, "onPlayWhenReadyChanged=$playWhenReady reason=$reason")
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                Log.i(VIDEO_TAG, "videoSize=${videoSize.width}x${videoSize.height} uri=$mediaUri")
            }

            override fun onRenderedFirstFrame() {
                Log.i(VIDEO_TAG, "onRenderedFirstFrame! uri=$mediaUri")
            }

            override fun onPlayerError(error: PlaybackException) {
                Log.w(VIDEO_TAG, "Video loop/stream error (${error.errorCodeName}: ${error.message}), falling back to shader", error)
                latestFallback()
            }
        }
        val analyticsListener = object : AnalyticsListener {
            override fun onVideoDecoderInitialized(
                eventTime: AnalyticsListener.EventTime,
                decoderName: String,
                initializedTimestampMs: Long,
                initializationDurationMs: Long
            ) {
                Log.i(VIDEO_TAG, "videoDecoder=$decoderName initMs=$initializationDurationMs")
            }

            override fun onVideoInputFormatChanged(
                eventTime: AnalyticsListener.EventTime,
                format: Format,
                decoderReuseEvaluation: DecoderReuseEvaluation?
            ) {
                Log.i(VIDEO_TAG, "videoFormat=${format.width}x${format.height}@${format.frameRate} mime=${format.sampleMimeType}")
            }

            override fun onDroppedVideoFrames(
                eventTime: AnalyticsListener.EventTime,
                droppedFrames: Int,
                elapsedMs: Long
            ) {
                Log.w(VIDEO_TAG, "droppedFrames=$droppedFrames elapsedMs=$elapsedMs")
            }
        }
        player.addListener(listener)
        player.addAnalyticsListener(analyticsListener)
        onDispose {
            disposingRef[0] = true
            mainHandler.removeCallbacks(probeRunnable)
            player.removeListener(listener)
            player.removeAnalyticsListener(analyticsListener)
            // On Realtek OMX, avoid clearVideoSurface/stop right before release() to prevent PlaceholderSurface stall.
            if (!isRealtek) {
                runCatching { player.clearVideoSurface() }
            }
            player.release()
        }
    }

    // Only prepare & start playback once the real Surface is attached!
    LaunchedEffect(mediaUri, attachedSurface) {
        val surface = attachedSurface ?: return@LaunchedEffect
        if (!surface.isValid) return@LaunchedEffect
        if (preparedUri == mediaUri && player.playbackState != Player.STATE_IDLE) {
            player.playWhenReady = true
            return@LaunchedEffect
        }
        preparedUri = mediaUri
        Log.i(VIDEO_TAG, "Surface attached -> preparing $mediaUri (isRealtek=$isRealtek)")
        val itemBuilder = MediaItem.Builder().setUri(mediaUri)
        if (mediaUri.contains(".m3u8", ignoreCase = true)) {
            itemBuilder.setMimeType(MimeTypes.APPLICATION_M3U8)
        }
        player.setVideoSurface(surface)
        player.setMediaItem(itemBuilder.build())
        player.prepare()
        player.playWhenReady = true
        Log.i(VIDEO_TAG, "prepare() + playWhenReady=true returned")
    }

    AndroidExternalSurface(
        modifier = modifier.fillMaxSize(),
        onInit = {
            onSurface { surface, width, height ->
                Log.i(VIDEO_TAG, "AndroidExternalSurface created ${width}x${height} valid=${surface.isValid}")
                player.setVideoSurface(surface)
                attachedSurface = surface
                surface.onDestroyed {
                    Log.i(VIDEO_TAG, "AndroidExternalSurface destroyed disposing=${disposingRef[0]}")
                    if (attachedSurface === surface) {
                        attachedSurface = null
                    }
                    if (!disposingRef[0]) {
                        runCatching { player.clearVideoSurface(surface) }
                    }
                }
            }
        }
    )
}
