package com.roadguard.gps.audio

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.core.content.ContextCompat
import com.roadguard.core.ActiveAlert
import com.roadguard.core.AlertPreferences
import com.roadguard.core.AlertPriority
import com.roadguard.core.AudioOutputMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.PriorityQueue
import java.util.UUID

/**
 * Motor de voz TTS en español (es-ES) con cola priorizada de 4 niveles,
 * supresión de avisos repetidos, AudioFocus ducking (AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
 * y compatibilidad con Bluetooth A2DP y HFP/SCO (radio FM del vehículo).
 */
class VoiceAlertEngine(context: Context) : TextToSpeech.OnInitListener {

    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var tts: TextToSpeech? = TextToSpeech(appContext, this)
    private var isTtsReady = false

    private val queueLock = Any()
    private var sequenceCounter = 0L
    private val speechQueue = PriorityQueue<QueuedUtterance>(
        compareBy<QueuedUtterance> { it.priority.ordinal }
            .thenBy { it.sequence }
    )
    private var currentSpeaking: QueuedUtterance? = null
    private val recentSpokenKeys = mutableMapOf<String, Long>()

    private var activeFocusRequest: AudioFocusRequest? = null
    private var activeScoRouted = false
    private var audioOutputMode: AudioOutputMode = AudioOutputMode.AUTO_A2DP

    private val focusChangeListener = AudioManager.OnAudioFocusChangeListener { change ->
        if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
            stopCurrentSpeech()
        }
    }

    override fun onInit(status: Int) {
        if (status != TextToSpeech.SUCCESS) {
            isTtsReady = false
            return
        }
        val engine = tts ?: return
        val localeResult = engine.setLanguage(Locale.forLanguageTag("es-ES"))
        if (localeResult == TextToSpeech.LANG_MISSING_DATA ||
            localeResult == TextToSpeech.LANG_NOT_SUPPORTED
        ) {
            engine.language = Locale.forLanguageTag("es")
        }
        engine.setSpeechRate(1.04f)
        engine.setPitch(1.0f)
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) = Unit

            override fun onDone(utteranceId: String?) {
                scope.launch { onUtteranceFinished() }
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                scope.launch { onUtteranceFinished() }
            }

            override fun onError(utteranceId: String?, errorCode: Int) {
                scope.launch { onUtteranceFinished() }
            }
        })
        isTtsReady = true
        processNextIfIdle()
    }

    fun setAudioOutputMode(mode: AudioOutputMode) {
        audioOutputMode = mode
    }

    fun dispatchAlerts(alerts: List<ActiveAlert>, preferences: AlertPreferences) {
        if (alerts.isEmpty()) return
        if (!preferences.voiceEnabled && !preferences.soundEnabled) return

        for (alert in alerts) {
            if (preferences.voiceEnabled) {
                enqueueSpeech(
                    dedupKey = "${alert.element.id}:${alert.element.category}:${alert.priority}",
                    text = alert.messageEs,
                    priority = alert.priority
                )
            } else if (preferences.soundEnabled) {
                playAlertTone(alert.priority)
            }
        }
    }

    fun speakTestPhrase(mode: AudioOutputMode = audioOutputMode) {
        audioOutputMode = mode
        enqueueSpeech(
            dedupKey = "manual_test_${System.currentTimeMillis()}",
            text = "Prueba de audio ROADGUARD GPS. Aviso de voz activo y claro.",
            priority = AlertPriority.RELEVANT_SIGN,
            bypassRepeatSuppression = true
        )
    }

    fun enqueueSpeech(
        dedupKey: String,
        text: String,
        priority: AlertPriority,
        bypassRepeatSuppression: Boolean = false
    ) {
        val now = System.currentTimeMillis()
        var shouldFlushCurrent = false

        synchronized(queueLock) {
            if (!bypassRepeatSuppression) {
                val lastSpokenAt = recentSpokenKeys[dedupKey]
                if (lastSpokenAt != null && (now - lastSpokenAt) < REPEAT_SUPPRESSION_MS) {
                    return
                }
                val alreadyQueued = speechQueue.any { it.dedupKey == dedupKey }
                if (alreadyQueued || currentSpeaking?.dedupKey == dedupKey) {
                    return
                }
            }

            recentSpokenKeys[dedupKey] = now
            pruneOldSpokenKeys(now)

            val item = QueuedUtterance(
                utteranceId = UUID.randomUUID().toString(),
                dedupKey = dedupKey,
                text = text,
                priority = priority,
                sequence = ++sequenceCounter
            )

            val active = currentSpeaking
            if (active != null && priority.ordinal < active.priority.ordinal) {
                // Cualquier aviso de mayor prioridad interrumpe avisos de menor prioridad en curso
                shouldFlushCurrent = true
            }
            speechQueue.offer(item)
        }

        if (shouldFlushCurrent) {
            tts?.stop()
            releaseAudioFocusAndSco()
            synchronized(queueLock) {
                currentSpeaking = null
            }
        }

        processNextIfIdle()
    }

    fun playAlertTone(priority: AlertPriority) {
        val toneType = when (priority) {
            AlertPriority.CRITICAL_NAV_HAZARD -> ToneGenerator.TONE_SUP_ERROR
            AlertPriority.RADAR_AND_SPEED -> ToneGenerator.TONE_PROP_BEEP2
            AlertPriority.RELEVANT_SIGN -> ToneGenerator.TONE_PROP_BEEP
            AlertPriority.SECONDARY_INFO -> ToneGenerator.TONE_PROP_ACK
        }
        try {
            val generator = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 80)
            generator.startTone(toneType, 220)
            scope.launch {
                delay(280L)
                generator.release()
            }
        } catch (_: RuntimeException) {
            // Audio hardware ocupado o no disponible
        }
    }

    private fun processNextIfIdle() {
        if (!isTtsReady) return
        val next: QueuedUtterance = synchronized(queueLock) {
            if (currentSpeaking != null) return
            val polled = speechQueue.poll() ?: return
            currentSpeaking = polled
            polled
        }

        // No hablar encima de una llamada telefónica real activa
        if (isRealPhoneCallActive()) {
            playAlertTone(next.priority)
            synchronized(queueLock) {
                currentSpeaking = null
            }
            processNextIfIdle()
            return
        }

        scope.launch {
            val useSco = shouldUseScoChannel()
            requestNavigationAudioFocus()
            if (useSco) {
                openBluetoothScoChannel()
                delay(HFP_SCO_PREROLL_MS)
            }

            val engine = tts
            if (engine == null || !isTtsReady) {
                onUtteranceFinished()
                return@launch
            }

            val attrs = buildNavigationAudioAttributes(useSco)
            engine.setAudioAttributes(attrs)
            val params = Bundle().apply {
                putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, next.utteranceId)
            }
            val result = engine.speak(next.text, TextToSpeech.QUEUE_FLUSH, params, next.utteranceId)
            if (result != TextToSpeech.SUCCESS) {
                onUtteranceFinished()
            }
        }
    }

    private fun onUtteranceFinished() {
        releaseAudioFocusAndSco()
        synchronized(queueLock) {
            currentSpeaking = null
        }
        processNextIfIdle()
    }

    private fun stopCurrentSpeech() {
        tts?.stop()
        releaseAudioFocusAndSco()
        synchronized(queueLock) {
            currentSpeaking = null
        }
    }

    private fun buildNavigationAudioAttributes(useSco: Boolean): AudioAttributes {
        val usage = if (useSco) {
            AudioAttributes.USAGE_VOICE_COMMUNICATION
        } else {
            AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE
        }
        return AudioAttributes.Builder()
            .setUsage(usage)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
    }

    private fun requestNavigationAudioFocus() {
        val attrs = buildNavigationAudioAttributes(useSco = false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(attrs)
                .setAcceptsDelayedFocusGain(false)
                .setOnAudioFocusChangeListener(focusChangeListener)
                .build()
            activeFocusRequest = request
            audioManager.requestAudioFocus(request)
        } else {
            @Suppress("DEPRECATION")
            audioManager.requestAudioFocus(
                focusChangeListener,
                AudioManager.STREAM_MUSIC,
                AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK
            )
        }
    }

    private fun shouldUseScoChannel(): Boolean {
        if (audioOutputMode != AudioOutputMode.BLUETOOTH_HFP_SCO) return false
        if (!hasBluetoothConnectPermission()) return false
        val outputs = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        return outputs.any { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO }
    }

    @SuppressLint("MissingPermission")
    private fun openBluetoothScoChannel() {
        if (!hasBluetoothConnectPermission()) return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
                val scoDevice = audioManager.availableCommunicationDevices.firstOrNull {
                    it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
                }
                if (scoDevice != null) {
                    activeScoRouted = audioManager.setCommunicationDevice(scoDevice)
                } else {
                    audioManager.mode = AudioManager.MODE_NORMAL
                }
            } else {
                @Suppress("DEPRECATION")
                audioManager.startBluetoothSco()
                @Suppress("DEPRECATION")
                audioManager.isBluetoothScoOn = true
                activeScoRouted = true
            }
        } catch (_: SecurityException) {
            activeScoRouted = false
        }
    }

    @SuppressLint("MissingPermission")
    private fun releaseAudioFocusAndSco() {
        if (activeScoRouted) {
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    audioManager.clearCommunicationDevice()
                    audioManager.mode = AudioManager.MODE_NORMAL
                } else {
                    @Suppress("DEPRECATION")
                    audioManager.isBluetoothScoOn = false
                    @Suppress("DEPRECATION")
                    audioManager.stopBluetoothSco()
                }
            } catch (_: SecurityException) {
                // Ignorado si se revocó el permiso Bluetooth
            } finally {
                activeScoRouted = false
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            activeFocusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
            activeFocusRequest = null
        } else {
            @Suppress("DEPRECATION")
            audioManager.abandonAudioFocus(focusChangeListener)
        }
    }

    private fun isRealPhoneCallActive(): Boolean {
        return audioManager.mode == AudioManager.MODE_IN_CALL
    }

    private fun hasBluetoothConnectPermission(): Boolean {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.BLUETOOTH_CONNECT
            ) == PackageManager.PERMISSION_GRANTED
    }

    private fun pruneOldSpokenKeys(nowMs: Long) {
        val iterator = recentSpokenKeys.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            if (nowMs - entry.value > REPEAT_SUPPRESSION_MS * 3) {
                iterator.remove()
            }
        }
    }

    fun shutdown() {
        stopCurrentSpeech()
        tts?.shutdown()
        tts = null
        isTtsReady = false
        scope.cancel()
    }

    private data class QueuedUtterance(
        val utteranceId: String,
        val dedupKey: String,
        val text: String,
        val priority: AlertPriority,
        val sequence: Long
    )

    companion object {
        private const val REPEAT_SUPPRESSION_MS = 15_000L
        private const val HFP_SCO_PREROLL_MS = 750L
    }
}
