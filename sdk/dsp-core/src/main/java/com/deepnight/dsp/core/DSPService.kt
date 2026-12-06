package com.deepnight.dsp.core

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.media.audiofx.AudioEffect
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat

/**
 * Сервис для автоматического отслеживания аудиосессий в библиотеке :sdk:dsp-core.
 * Поддерживает системный глобальный перехват (sessionId = 0) для работы на любых ТВ (включая TCL).
 */
open class DSPService : Service() {

    private val activeDSPs = mutableMapOf<Int, DeepNightDSP>()
    private val activeVisualizers = mutableMapOf<Int, AudioVisualizerManager>()
    private val maxSessions = 10
    private var isEngineCrashed = false

    private val audioSessionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val settings = DspSettingsProvider.get(this@DSPService)

            if (!settings.isPro(this@DSPService)) {
                if (activeDSPs.isNotEmpty()) {
                    activeDSPs.values.forEach { it.release() }
                    activeDSPs.clear()
                    activeVisualizers.values.forEach { it.release() }
                    activeVisualizers.clear()
                }
                return
            }

            if (isEngineCrashed) return

            val action = intent?.action

            if (action == "com.deepnight.dsp.UPDATE_SETTINGS" || action == "com.deepnight.launcher.dsp.UPDATE_SETTINGS") {
                val enabled = intent.getBooleanExtra("enabled", true)
                val nightMode = intent.getBooleanExtra("night_mode", false)
                val preset = intent.getStringExtra("preset")
                val customGains = intent.getFloatArrayExtra("custom_gains") ?:
                                 if (preset == "Custom") settings.getAudioCustomGains(this@DSPService) else null
                val loudness = intent.getFloatExtra("loudness", -1f)
                val bassBoost = intent.getIntExtra("bass_boost", -1)
                val virtualizer = intent.getIntExtra("virtualizer", -1)
                val reverb = intent.getShortExtra("reverb", (-1).toShort())
                val balance = intent.getFloatExtra("balance", -99f)
                val spectrum = intent.getFloatArrayExtra("spectrum")

                activeDSPs.values.forEach { dsp ->
                    if (intent.hasExtra("enabled")) dsp.setEnabled(enabled)
                    if (intent.hasExtra("night_mode")) dsp.setNightMode(nightMode)
                    if (intent.hasExtra("preset") && preset != null) dsp.applyPreset(preset)
                    if (customGains != null) dsp.setCustomGains(customGains)
                    if (loudness >= 0) dsp.setLoudness(loudness)
                    if (bassBoost >= 0) dsp.setBassBoostStrength(bassBoost)
                    if (virtualizer >= 0) dsp.setVirtualizerStrength(virtualizer)
                    if (reverb >= 0) dsp.setReverbPreset(reverb)
                    if (balance >= -1f) dsp.setChannelBalance(balance)
                    if (spectrum != null) dsp.applyAutoEq(spectrum)
                }
                return
            }

            val sessionId = intent?.getIntExtra(AudioEffect.EXTRA_AUDIO_SESSION, AudioEffect.ERROR_BAD_VALUE) ?: return
            if (sessionId == AudioEffect.ERROR_BAD_VALUE) return

            when (action) {
                AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION -> {
                    if (isEngineCrashed) return

                    if (!activeDSPs.containsKey(sessionId)) {
                        Log.i("DSPServiceCore", "Открыта новая аудиосессия: $sessionId")
                        if (activeDSPs.size >= maxSessions) {
                            val oldestSession = activeDSPs.keys.firstOrNull { it != 0 }
                            if (oldestSession != null) {
                                Log.i("DSPServiceCore", "Удаление старой сессии: $oldestSession")
                                activeDSPs.remove(oldestSession)?.release()
                            }
                        }
                        try {
                            val dsp = DeepNightDSP(sessionId)
                            applyCurrentSettingsToDsp(dsp)
                            activeDSPs[sessionId] = dsp

                            val visualizer = AudioVisualizerManager(sessionId) { spectrum ->
                                if (settings.isAudioEffectEnabled(this@DSPService)) {
                                    activeDSPs[sessionId]?.applyAutoEq(spectrum)
                                }
                            }
                            activeVisualizers[sessionId] = visualizer

                        } catch (_: Exception) {
                            Log.e("DSPServiceCore", "Критическая ошибка инициализации DSP сессии $sessionId")
                        }
                    }
                }
                AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION -> {
                    if (sessionId != 0) {
                        Log.i("DSPServiceCore", "Закрыта аудиосессия: $sessionId")
                        activeDSPs.remove(sessionId)?.release()
                        activeVisualizers.remove(sessionId)?.release()
                    }
                }
            }
        }
    }

    override fun onCreate() {
        startAsForeground()
        super.onCreate()

        // 1. Инициализируем глобальный системный DSP процессор (sessionId = 0) для перехвата всего системного звука ТВ
        try {
            val globalDsp = DeepNightDSP(0)
            applyCurrentSettingsToDsp(globalDsp)
            activeDSPs[0] = globalDsp
            Log.i("DSPServiceCore", "Глобальный системный DSP процессор (sessionId = 0) успешно запущен!")
        } catch (e: Exception) {
            Log.e("DSPServiceCore", "Ошибка инициализации глобального DSP (sessionId = 0): ${e.message}")
        }

        val filter = IntentFilter().apply {
            addAction(AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION)
            addAction(AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION)
            addAction("com.deepnight.dsp.UPDATE_SETTINGS")
            addAction("com.deepnight.launcher.dsp.UPDATE_SETTINGS")
        }

        ContextCompat.registerReceiver(
            this,
            audioSessionReceiver,
            filter,
            ContextCompat.RECEIVER_EXPORTED
        )
    }

    private fun applyCurrentSettingsToDsp(dsp: DeepNightDSP) {
        val settings = DspSettingsProvider.get(this)
        dsp.setEnabled(settings.isAudioEffectEnabled(this))
        dsp.setNightMode(settings.isAudioNightMode(this))
        val preset = settings.getAudioPreset(this)
        dsp.applyPreset(preset)
        if (preset == "Custom") {
            dsp.setCustomGains(settings.getAudioCustomGains(this))
        }
        dsp.setLoudness(settings.getAudioLoudness(this))
        dsp.setBassBoostStrength(settings.getAudioBassBoost(this))
        dsp.setVirtualizerStrength(settings.getAudioVirtualizer(this))
        dsp.setReverbPreset(settings.getAudioReverb(this))
        dsp.setChannelBalance(settings.getAudioChannelBalance(this))
    }

    private fun startAsForeground() {
        val channelId = "dsp_service_channel"
        val notificationManager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            channelId,
            "DSP Audio Service",
            NotificationManager.IMPORTANCE_MIN
        )
        notificationManager.createNotificationChannel(channel)

        val notification = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("DSP Эффекты")
            .setContentText("Улучшение звука активно")
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(101, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(101, notification)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startAsForeground()
        return START_STICKY
    }

    override fun onDestroy() {
        try {
            unregisterReceiver(audioSessionReceiver)
        } catch (e: Exception) {
            Log.e("DSPServiceCore", "Error unregistering receiver: ${e.message}")
        }
        activeDSPs.values.forEach { it.release() }
        activeDSPs.clear()
        activeVisualizers.values.forEach { it.release() }
        activeVisualizers.clear()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
