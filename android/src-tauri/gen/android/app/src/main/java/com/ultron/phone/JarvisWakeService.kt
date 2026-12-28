package com.ultron.phone

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import java.util.Locale

/**
 * User-started, visible microphone foreground service. It only forwards speech
 * after a JARVIS wake phrase. The persistent notification always has a Stop action.
 */
class JarvisWakeService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var active = false
    private var armedUntil = 0L
    private var retryDelay = 700L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopListening()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_PAUSE -> {
                pauseRecognition()
                return START_NOT_STICKY
            }
            ACTION_RESUME -> {
                if (active) startRecognition()
                return START_STICKY
            }
        }
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            stopSelf()
            return START_NOT_STICKY
        }
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                ServiceCompat.startForeground(
                    this, NOTIFICATION_ID, notification(),
                    android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                )
            } else {
                startForeground(NOTIFICATION_ID, notification())
            }
        } catch (_: Exception) {
            stopSelf()
            return START_NOT_STICKY
        }
        active = true
        startRecognition()
        return START_STICKY
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(CHANNEL_ID, "JARVIS - escuta por voz", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Mostra quando o JARVIS está aguardando a palavra de ativação."
                setShowBadge(false)
            }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun notification(): Notification {
        val stop = PendingIntent.getService(
            this, 1, Intent(this, JarvisWakeService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("JARVIS está aguardando")
            .setContentText("Microfone ativo para ouvir “JARVIS”. Toque em Parar para desligar.")
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .addAction(android.R.drawable.ic_media_pause, "Parar escuta", stop)
            .build()
    }

    private fun startRecognition() {
        if (!active || !SpeechRecognizer.isRecognitionAvailable(this)) return
        main.removeCallbacks(restart)
        try {
            val r = recognizer ?: SpeechRecognizer.createSpeechRecognizer(applicationContext).also { recognizer = it }
            r.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: android.os.Bundle?) { retryDelay = 700L }
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onPartialResults(partialResults: android.os.Bundle?) {}
                override fun onEvent(eventType: Int, params: android.os.Bundle?) {}
                override fun onResults(results: android.os.Bundle) {
                    val spoken = results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim().orEmpty()
                    processSpeech(spoken)
                    main.post(restart)
                }
                override fun onError(error: Int) {
                    if (!active) return
                    if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                        stopSelf()
                        return
                    }
                    if (error == SpeechRecognizer.ERROR_SERVER_DISCONNECTED) {
                        runCatching { recognizer?.destroy() }
                        recognizer = null
                    }
                    retryDelay = when (error) {
                        SpeechRecognizer.ERROR_RECOGNIZER_BUSY, SpeechRecognizer.ERROR_SERVER_DISCONNECTED -> 1500L
                        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> 3000L
                        else -> 800L
                    }
                    main.postDelayed(restart, retryDelay)
                }
            })
            r.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "pt-BR")
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "pt-BR")
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                if (Build.VERSION.SDK_INT >= 33) {
                    putStringArrayListExtra(
                        "android.speech.extra.BIASING_STRINGS",
                        arrayListOf("JARVIS", "Olá JARVIS", "Ei JARVIS", "OK JARVIS", "acorda JARVIS")
                    )
                }
            })
        } catch (_: Exception) {
            main.postDelayed(restart, 1800L)
        }
    }

    private val restart = Runnable { startRecognition() }

    private fun processSpeech(spoken: String) {
        if (spoken.isBlank()) return
        val now = System.currentTimeMillis()
        val wake = Regex(
            "^(?:(?:olá|ola|oi|ei|hey|ok|okay|alô|alo|acorda|acorde)[,!.?]?\\s+)*(?:jarvis|jarvish|jarviss|jarvises)\\b[,!.?]?\\s*(.*)$",
            RegexOption.IGNORE_CASE
        ).find(spoken)
        val command = when {
            now < armedUntil -> spoken
            wake != null -> wake.groupValues[1].trim()
            else -> return
        }
        if (wake != null && command.isBlank()) {
            armedUntil = now + 10_000L
            return
        }
        armedUntil = 0L
        sendBroadcast(Intent(ACTION_WAKE).setPackage(packageName).putExtra(EXTRA_TEXT, if (wake == null) "JARVIS $command" else "JARVIS $command"))
    }

    private fun pauseRecognition() {
        main.removeCallbacks(restart)
        runCatching { recognizer?.cancel() }
    }

    private fun stopListening() {
        active = false
        main.removeCallbacks(restart)
        runCatching { recognizer?.cancel() }
        runCatching { recognizer?.destroy() }
        recognizer = null
    }

    override fun onDestroy() {
        stopListening()
        super.onDestroy()
    }

    companion object {
        const val ACTION_WAKE = "com.ultron.phone.JARVIS_WAKE"
        const val ACTION_STOP = "com.ultron.phone.JARVIS_STOP"
        const val ACTION_PAUSE = "com.ultron.phone.JARVIS_PAUSE"
        const val ACTION_RESUME = "com.ultron.phone.JARVIS_RESUME"
        const val EXTRA_TEXT = "spoken_text"
        private const val CHANNEL_ID = "jarvis_wake_listener"
        private const val NOTIFICATION_ID = 6701
    }
}
