package com.deepnight.ambient.dream

import android.graphics.Color
import android.graphics.Typeface
import android.opengl.GLSurfaceView
import android.os.Handler
import android.os.Looper
import android.service.dreams.DreamService
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.OptIn
import androidx.core.content.res.ResourcesCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.deepnight.ambient.R
import com.deepnight.ambient.data.AmbientPreferences
import com.deepnight.ambient.data.AmbientScene
import com.deepnight.ambient.data.AmbientSceneType
import com.deepnight.ambient.data.DefaultAmbientScenes
import com.deepnight.ambient.data.HudPosition
import com.deepnight.ambient.data.StationRepository
import com.deepnight.ambient.nativecore.NativeAmbientEngine
import com.deepnight.ambient.visuals.NativeGl3Renderer
import com.deepnight.ambient.visuals.createAmbientGlSurfaceView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Android & Android TV System Screensaver (Daydream / DreamService).
 * Supports both C++20 + OpenGL ES 3.0 HDR scenes (with live Weather FX) and muted seamless video loops,
 * plus an OLED burn-in-safe NebulaFont clock overlay.
 */
class AmbientDreamService : DreamService() {

    private var rootLayout: FrameLayout? = null
    private var glSurfaceView: GLSurfaceView? = null
    private var videoSurfaceView: SurfaceView? = null
    private var videoSurfaceCallback: SurfaceHolder.Callback? = null
    private var videoPlayer: ExoPlayer? = null
    private var videoPlayerListener: Player.Listener? = null
    private var clockContainer: LinearLayout? = null
    private var clockView: TextView? = null
    private var dateView: TextView? = null

    private val handler = Handler(Looper.getMainLooper())
    private val timeFormat = SimpleDateFormat("HH:mm", Locale.getDefault())
    private val dateFormat = SimpleDateFormat("EEE, d MMM", Locale.getDefault())
    private var burnInTick = 0

    private val clockTicker = object : Runnable {
        override fun run() {
            val now = Date()
            clockView?.text = timeFormat.format(now)
            dateView?.text = dateFormat.format(now).replaceFirstChar { it.uppercase() }

            // Subtle OLED burn-in pixel shift every minute
            burnInTick = (burnInTick + 1) % 12
            val shiftX = ((burnInTick % 4) - 1.5f) * 3.5f
            val shiftY = ((burnInTick / 4) - 1.0f) * 3.5f
            clockContainer?.translationX = shiftX
            clockContainer?.translationY = shiftY

            handler.postDelayed(this, 30_000L)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        isInteractive = false
        isFullscreen = true
        isScreenBright = true

        val prefs = AmbientPreferences(this)
        val savedScene = resolveSavedScene(prefs)

        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.rgb(6, 9, 16))
        }
        rootLayout = root

        if (savedScene.type == AmbientSceneType.SHADER || savedScene.mediaUri.isNullOrBlank()) {
            attachGlShaderVisual(root, savedScene, prefs)
        } else {
            attachVideoLoopVisual(root, savedScene, prefs)
        }

        attachClockOverlay(root, prefs.hudPosition)
        setContentView(root)
    }

    private fun resolveSavedScene(prefs: AmbientPreferences): AmbientScene {
        val allScenes = buildList {
            addAll(DefaultAmbientScenes.all)
            addAll(StationRepository(this@AmbientDreamService).discoverBundledVideoLoops())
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
                        mediaUri = customUrl
                    )
                )
            }
        }
        return allScenes.firstOrNull { it.id == prefs.lastSceneId } ?: DefaultAmbientScenes.all.first()
    }

    private fun attachGlShaderVisual(root: FrameLayout, scene: AmbientScene, prefs: AmbientPreferences) {
        if (NativeAmbientEngine.isLoaded) {
            NativeAmbientEngine.nativeSetScene(scene.shaderKind.id)
            NativeAmbientEngine.nativeSetWeatherFx(prefs.weatherFxMode.resolveNativeFxId(null))
            NativeAmbientEngine.nativeSetDeckBlur(0.0f)
        }
        val glView = createAmbientGlSurfaceView(this, NativeGl3Renderer())
        glSurfaceView = glView
        root.addView(
            glView,
            0,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
    }

    @OptIn(UnstableApi::class)
    private fun attachVideoLoopVisual(root: FrameLayout, scene: AmbientScene, prefs: AmbientPreferences) {
        val mediaUri = scene.mediaUri ?: return attachGlShaderVisual(root, DefaultAmbientScenes.all.first(), prefs)
        val surfaceView = SurfaceView(this).apply {
            isFocusable = false
            isFocusableInTouchMode = false
        }
        videoSurfaceView = surfaceView

        val player = ExoPlayer.Builder(applicationContext)
            .build()
            .apply {
                volume = 0f
                repeatMode = Player.REPEAT_MODE_ONE
                playWhenReady = true
            }
        videoPlayer = player

        val listener = object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                Log.w(TAG, "Dream video loop error (${error.message}), falling back to GLES3 shader")
                releaseVideoPlayer()
                rootLayout?.let { container ->
                    videoSurfaceView?.let { container.removeView(it) }
                    videoSurfaceView = null
                    attachGlShaderVisual(container, DefaultAmbientScenes.all.first(), prefs)
                    glSurfaceView?.onResume()
                }
            }
        }
        videoPlayerListener = listener
        player.addListener(listener)

        val callback = object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) {
                videoPlayer?.setVideoSurface(holder.surface)
            }

            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = Unit

            override fun surfaceDestroyed(holder: SurfaceHolder) {
                videoPlayer?.clearVideoSurface(holder.surface)
            }
        }
        videoSurfaceCallback = callback
        surfaceView.holder.addCallback(callback)

        val itemBuilder = MediaItem.Builder().setUri(mediaUri)
        if (mediaUri.contains(".m3u8", ignoreCase = true)) {
            itemBuilder.setMimeType(MimeTypes.APPLICATION_M3U8)
        }
        player.setMediaItem(itemBuilder.build())
        player.prepare()
        player.playWhenReady = true

        root.addView(
            surfaceView,
            0,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
    }

    private fun attachClockOverlay(root: FrameLayout, hudPos: HudPosition) {
        if (hudPos == HudPosition.HIDDEN) return

        val thinFont = ResourcesCompat.getFont(this, R.font.ae_thin) ?: Typeface.SANS_SERIF
        val lightFont = ResourcesCompat.getFont(this, R.font.ae_light) ?: Typeface.SANS_SERIF
        val isRight = hudPos == HudPosition.TOP_RIGHT || hudPos == HudPosition.BOTTOM_RIGHT
        val now = Date()

        val clock = TextView(this).apply {
            text = timeFormat.format(now)
            setTextColor(Color.argb(235, 244, 248, 255))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 62f)
            typeface = thinFont
            setShadowLayer(18f, 0f, 4f, Color.argb(180, 0, 0, 0))
        }
        clockView = clock

        val date = TextView(this).apply {
            text = dateFormat.format(now).replaceFirstChar { it.uppercase() }
            setTextColor(Color.argb(175, 210, 224, 244))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            typeface = lightFont
            setShadowLayer(10f, 0f, 2f, Color.argb(170, 0, 0, 0))
        }
        dateView = date

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = if (isRight) Gravity.END else Gravity.START
            addView(clock)
            addView(date)
        }
        clockContainer = container

        val gravity = when (hudPos) {
            HudPosition.TOP_LEFT -> Gravity.TOP or Gravity.START
            HudPosition.TOP_RIGHT -> Gravity.TOP or Gravity.END
            HudPosition.BOTTOM_LEFT -> Gravity.BOTTOM or Gravity.START
            HudPosition.BOTTOM_RIGHT -> Gravity.BOTTOM or Gravity.END
        }

        val density = resources.displayMetrics.density
        val lp = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            gravity
        ).apply {
            val hMargin = (44 * density).toInt()
            val vMargin = (32 * density).toInt()
            setMargins(hMargin, vMargin, hMargin, vMargin)
        }
        root.addView(container, lp)
    }

    override fun onDreamingStarted() {
        super.onDreamingStarted()
        glSurfaceView?.onResume()
        videoPlayer?.playWhenReady = true
        handler.removeCallbacks(clockTicker)
        handler.post(clockTicker)
    }

    override fun onDreamingStopped() {
        handler.removeCallbacks(clockTicker)
        glSurfaceView?.onPause()
        videoPlayer?.playWhenReady = false
        super.onDreamingStopped()
    }

    override fun onDetachedFromWindow() {
        handler.removeCallbacks(clockTicker)
        releaseVideoPlayer()
        glSurfaceView?.onPause()
        glSurfaceView = null
        videoSurfaceView = null
        clockContainer = null
        clockView = null
        dateView = null
        rootLayout = null
        super.onDetachedFromWindow()
    }

    private fun releaseVideoPlayer() {
        videoSurfaceCallback?.let { cb ->
            videoSurfaceView?.holder?.removeCallback(cb)
        }
        videoSurfaceCallback = null

        videoPlayerListener?.let { listener ->
            videoPlayer?.removeListener(listener)
        }
        videoPlayerListener = null

        videoPlayer?.clearVideoSurface()
        videoPlayer?.release()
        videoPlayer = null
    }

    companion object {
        private const val TAG = "AmbientDreamService"
    }
}
