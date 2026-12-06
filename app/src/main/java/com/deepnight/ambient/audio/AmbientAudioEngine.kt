package com.deepnight.ambient.audio

import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.deepnight.ambient.data.AmbientStation
import com.deepnight.ambient.data.RadioPlaybackStatus
import com.deepnight.ambient.data.SoundscapeChannel
import com.deepnight.ambient.nativecore.NativeAmbientEngine
import com.deepnight.dsp.core.AudioVisualizerManager
import com.deepnight.dsp.core.DeepNightDSP
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import okhttp3.Dns
import okhttp3.OkHttpClient
import java.net.Inet4Address
import java.util.concurrent.TimeUnit
import kotlin.time.Duration.Companion.milliseconds

/**
 * Unified 3-Layer Audio Engine for DeepNight Ambient:
 *  - Layer 1: Media3 ExoPlayer (curated Internet Radio & Lo-Fi streams + ICY Metadata)
 *  - Layer 2: SoundscapeMixer (independent real-time procedural stereo nature/sci-fi mixer)
 *  - Layer 3: DeepNight DSP Core (C++ libdspcore.so FFT spectrum + Night Mode DRC Limiter)
 */
@OptIn(UnstableApi::class)
object AmbientAudioEngine {
    private const val TAG = "AmbientAudioEngine"

    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private var reconnectJob: Job? = null

    private val ipv4FirstDns = Dns { hostname ->
        val all = Dns.SYSTEM.lookup(hostname)
        val v4 = all.filterIsInstance<Inet4Address>()
        if (v4.isNotEmpty()) v4 + all.filterNot { it is Inet4Address } else all
    }

    private val okHttpClient = OkHttpClient.Builder()
        .dns(ipv4FirstDns)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true)
        .addInterceptor { chain ->
            chain.request().newBuilder()
                .header("User-Agent", "AppleTV/11.1 DeepNightAmbient/2.0")
                .header("Icy-MetaData", "1")
                .build()
                .let(chain::proceed)
        }
        .build()

    private var radioPlayer: ExoPlayer? = null
    private var dspEngine: DeepNightDSP? = null
    private var attachedDspSessionId: Int = -1

    val soundscapeMixer = SoundscapeMixer()
    val visualizerManager = AudioVisualizerManager(0)

    @OptIn(UnstableApi::class)
    private val pcmSpectrumProcessor = AmbientPcmSpectrumProcessor { spectrum64, bass, mid, high, bands8 ->
        // Scale by effective playback gain so muted/fading radio scales visuals naturally
        val gain = (userRadioVolume * masterFadeGain).coerceIn(0f, 1f)
        val visualGain = if (gain <= 0.01f) 0f else (0.35f + 0.65f * gain)
        if (visualGain <= 0f) {
            visualizerManager.resetSpectrumToZero()
            pushSilenceToGl()
        } else {
            val scaled64 = if (visualGain >= 0.99f) spectrum64 else FloatArray(spectrum64.size) { i ->
                (spectrum64[i] * visualGain).coerceIn(0f, 1f)
            }
            visualizerManager.pushSyntheticSpectrum(scaled64)
            if (NativeAmbientEngine.isLoaded) {
                NativeAmbientEngine.nativeSetAudioSpectrum(
                    (bass * visualGain).coerceIn(0f, 1.2f),
                    (mid * visualGain).coerceIn(0f, 1.2f),
                    (high * visualGain).coerceIn(0f, 1.2f),
                    (bands8[0] * visualGain).coerceIn(0f, 1.2f),
                    (bands8[1] * visualGain).coerceIn(0f, 1.2f),
                    (bands8[2] * visualGain).coerceIn(0f, 1.2f),
                    (bands8[3] * visualGain).coerceIn(0f, 1.2f),
                    (bands8[4] * visualGain).coerceIn(0f, 1.2f),
                    (bands8[5] * visualGain).coerceIn(0f, 1.2f),
                    (bands8[6] * visualGain).coerceIn(0f, 1.2f),
                    (bands8[7] * visualGain).coerceIn(0f, 1.2f)
                )
            }
        }
    }

    private fun pushSilenceToGl() {
        if (NativeAmbientEngine.isLoaded) {
            NativeAmbientEngine.nativeSetAudioSpectrum(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f)
        }
    }

    private val _playbackStatus = MutableStateFlow(RadioPlaybackStatus.STOPPED)
    val playbackStatus: StateFlow<RadioPlaybackStatus> = _playbackStatus.asStateFlow()

    private val _currentStation = MutableStateFlow<AmbientStation?>(null)
    val currentStation: StateFlow<AmbientStation?> = _currentStation.asStateFlow()

    private val _currentTrack = MutableStateFlow<String?>(null)
    val currentTrack: StateFlow<String?> = _currentTrack.asStateFlow()

    private var userRadioVolume: Float = 0.75f
    private var masterFadeGain: Float = 1.0f
    private var nightModeEnabled: Boolean = true

    private fun fixRussianMojibake(raw: String?): String? {
        if (raw.isNullOrBlank()) return raw
        val hasLatin1CyrillicArtifacts = raw.any { it.code in 0x00C0..0x00FF } && raw.none { it in '\u0400'..'\u04FF' }
        if (!hasLatin1CyrillicArtifacts) return raw
        return try {
            val bytes = raw.toByteArray(Charsets.ISO_8859_1)
            val decoded = String(bytes, java.nio.charset.Charset.forName("windows-1251"))
            if (decoded.any { it in '\u0400'..'\u04FF' }) decoded else raw
        } catch (_: Exception) {
            raw
        }
    }

    private val playerListener = object : Player.Listener {
        @OptIn(UnstableApi::class)
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying) {
                _playbackStatus.value = RadioPlaybackStatus.PLAYING
            } else {
                pcmSpectrumProcessor.resetToSilence()
                visualizerManager.resetSpectrumToZero()
                pushSilenceToGl()
                if (radioPlayer?.playWhenReady == false && _currentStation.value != null) {
                    _playbackStatus.value = RadioPlaybackStatus.PAUSED
                }
            }
        }

        override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
            val title = fixRussianMojibake(mediaMetadata.title?.toString()?.trim())
            val artist = fixRussianMojibake(mediaMetadata.artist?.toString()?.trim())
            val formatted = when {
                !artist.isNullOrBlank() && !title.isNullOrBlank() -> "$artist - $title"
                !title.isNullOrBlank() -> title
                else -> null
            }
            if (!formatted.isNullOrBlank()) {
                _currentTrack.value = formatted
            }
        }

        @OptIn(UnstableApi::class)
        override fun onAudioSessionIdChanged(audioSessionId: Int) {
            attachDspAndVisualizer(audioSessionId)
        }

        @OptIn(UnstableApi::class)
        override fun onPlaybackStateChanged(playbackState: Int) {
            when (playbackState) {
                Player.STATE_BUFFERING -> _playbackStatus.value = RadioPlaybackStatus.BUFFERING
                Player.STATE_READY -> {
                    _playbackStatus.value = if (radioPlayer?.playWhenReady == true) {
                        RadioPlaybackStatus.PLAYING
                    } else {
                        RadioPlaybackStatus.PAUSED
                    }
                    radioPlayer?.audioSessionId?.let { attachDspAndVisualizer(it) }
                }
                Player.STATE_IDLE, Player.STATE_ENDED -> {
                    if (_playbackStatus.value != RadioPlaybackStatus.ERROR) {
                        _playbackStatus.value = RadioPlaybackStatus.STOPPED
                    }
                }
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            Log.e(TAG, "Radio stream error: ${error.message} (code=${error.errorCode})")
            _playbackStatus.value = RadioPlaybackStatus.ERROR
            val station = _currentStation.value ?: return
            reconnectJob?.cancel()
            reconnectJob = scope.launch {
                delay(3500.milliseconds)
                if (_currentStation.value?.url == station.url) {
                    _playbackStatus.value = RadioPlaybackStatus.BUFFERING
                    radioPlayer?.prepare()
                    radioPlayer?.playWhenReady = true
                }
            }
        }
    }

    @OptIn(UnstableApi::class)
    fun getOrCreatePlayer(context: Context): ExoPlayer {
        radioPlayer?.let { return it }

        val dataSourceFactory = OkHttpDataSource.Factory(okHttpClient)
            .setUserAgent("DeepNightAmbient/1.0 (AndroidTV)")

        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(12_000, 45_000, 1_800, 3_500)
            .build()

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        val renderersFactory = object : DefaultRenderersFactory(context.applicationContext) {
            override fun buildAudioSink(
                ctx: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean
            ): AudioSink {
                return DefaultAudioSink.Builder(ctx)
                    .setEnableFloatOutput(false)
                    .setAudioProcessors(arrayOf(pcmSpectrumProcessor))
                    .build()
            }
        }

        return ExoPlayer.Builder(context.applicationContext, renderersFactory)
            .setMediaSourceFactory(
                DefaultMediaSourceFactory(context.applicationContext)
                    .setDataSourceFactory(dataSourceFactory)
            )
            .setAudioAttributes(audioAttributes, true)
            .setLoadControl(loadControl)
            .build()
            .also { player ->
                player.addListener(playerListener)
                player.volume = (userRadioVolume * masterFadeGain).coerceIn(0f, 1f)
                radioPlayer = player
                attachDspAndVisualizer(player.audioSessionId)
            }
    }

    private fun attachDspAndVisualizer(sessionId: Int) {
        if (sessionId <= 0) return
        // Real-time FFT is captured directly from ExoPlayer's decoded PCM via pcmSpectrumProcessor
        // (works on all Android TVs & HDMI/Bluetooth soundbars with zero RECORD_AUDIO or Visualizer -3 errors).
        if (attachedDspSessionId != sessionId) {
            try {
                dspEngine?.release()
                dspEngine = DeepNightDSP(sessionId).apply {
                    setNightMode(nightModeEnabled)
                }
                attachedDspSessionId = sessionId
            } catch (e: Exception) {
                Log.w(TAG, "DSP attach skipped on device: ${e.message}")
            }
        }
    }

    @OptIn(UnstableApi::class)
    fun playStation(context: Context, station: AmbientStation, startService: Boolean = true) {
        reconnectJob?.cancel()
        val player = getOrCreatePlayer(context)
        if (_currentStation.value?.url == station.url && player.isPlaying) return

        _currentStation.value = station
        _currentTrack.value = null
        _playbackStatus.value = RadioPlaybackStatus.BUFFERING

        val mediaItemBuilder = MediaItem.Builder()
            .setUri(station.url)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(station.name)
                    .setArtist(station.subtitle.ifBlank { "DeepNight Ambient" })
                    .build()
            )
        if (station.url.contains(".m3u8", ignoreCase = true)) {
            mediaItemBuilder.setMimeType(MimeTypes.APPLICATION_M3U8)
        }

        player.stop()
        player.clearMediaItems()
        player.setMediaItem(mediaItemBuilder.build())
        player.volume = (userRadioVolume * masterFadeGain).coerceIn(0f, 1f)
        player.prepare()
        player.playWhenReady = true

        if (startService) {
            try {
                context.applicationContext.startService(
                    Intent(context.applicationContext, AmbientPlaybackService::class.java)
                )
            } catch (e: Exception) {
                Log.d(TAG, "Background service start deferred: ${e.message}")
            }
        }
    }

    fun toggleRadioPlayback(context: Context) {
        val player = getOrCreatePlayer(context)
        if (player.isPlaying) {
            player.playWhenReady = false
            _playbackStatus.value = RadioPlaybackStatus.PAUSED
        } else if (_currentStation.value != null) {
            if (player.playbackState == Player.STATE_IDLE) {
                player.prepare()
            }
            player.playWhenReady = true
            _playbackStatus.value = RadioPlaybackStatus.PLAYING
        }
    }

    fun resumeAll() {
        soundscapeMixer.setPaused(false)
        if (_currentStation.value != null && _playbackStatus.value == RadioPlaybackStatus.PAUSED) {
            radioPlayer?.playWhenReady = true
        }
    }

    fun setRadioVolume(volume: Float) {
        userRadioVolume = volume.coerceIn(0f, 1f)
        applyVolumes()
    }

    fun setSoundscapeLevel(channel: SoundscapeChannel, level: Float) {
        soundscapeMixer.setChannelLevel(channel, level)
    }

    fun setAllSoundscapeLevels(levels: Map<SoundscapeChannel, Float>) {
        soundscapeMixer.setLevels(levels)
    }

    fun setNightModeDrc(enabled: Boolean) {
        nightModeEnabled = enabled
        try {
            dspEngine?.setNightMode(enabled)
        } catch (_: Exception) {}
    }

    /**
     * Used by the 3-minute Sleep Timer fade-out to smoothly lower both Radio & Soundscape Mixer.
     */
    fun setSleepFadeMultiplier(multiplier: Float) {
        masterFadeGain = multiplier.coerceIn(0f, 1f)
        applyVolumes()
    }

    private fun applyVolumes() {
        radioPlayer?.volume = (userRadioVolume * masterFadeGain).coerceIn(0f, 1f)
        soundscapeMixer.setMasterFadeGain(masterFadeGain)
    }

    @OptIn(UnstableApi::class)
    fun stopPlayback(context: Context) {
        reconnectJob?.cancel()
        radioPlayer?.stop()
        pcmSpectrumProcessor.resetToSilence()
        visualizerManager.resetSpectrumToZero()
        pushSilenceToGl()
        soundscapeMixer.setPaused(true)
        _playbackStatus.value = RadioPlaybackStatus.STOPPED
        try {
            context.applicationContext.stopService(
                Intent(context.applicationContext, AmbientPlaybackService::class.java)
            )
        } catch (_: Exception) {}
    }

    @OptIn(UnstableApi::class)
    fun release() {
        reconnectJob?.cancel()
        pcmSpectrumProcessor.resetToSilence()
        visualizerManager.resetSpectrumToZero()
        pushSilenceToGl()
        soundscapeMixer.release()
        try {
            dspEngine?.release()
        } catch (_: Exception) {}
        dspEngine = null
        attachedDspSessionId = -1
        radioPlayer?.removeListener(playerListener)
        radioPlayer?.release()
        radioPlayer = null
        _playbackStatus.value = RadioPlaybackStatus.STOPPED
    }
}
