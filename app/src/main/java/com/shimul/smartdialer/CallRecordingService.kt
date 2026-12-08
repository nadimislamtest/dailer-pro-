package com.shimul.smartdialer

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.ContentValues
import android.content.Intent
import android.media.MediaRecorder
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Handler
import android.os.Looper
import android.os.Build
import android.os.IBinder
import android.provider.MediaStore
import androidx.core.app.NotificationCompat
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** User-visible recorder; actual captured channels depend on Android/OEM audio policy. */
class CallRecordingService : Service() {
    private var recorder: MediaRecorder? = null
    private var outputFile: File? = null
    private var active = false
    private var startedAtMillis = 0L

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Call recording", NotificationManager.IMPORTANCE_LOW)
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> stopRecording()
            ACTION_START -> if (!active) startRecording(intent.getStringExtra(EXTRA_LABEL) ?: "Call")
        }
        return START_NOT_STICKY
    }

    private fun startRecording(label: String) {
        startForeground(NOTIFICATION_ID, notification("Preparing audio capture…"))
        val folder = File(getExternalFilesDir(null), "Recordings").apply { mkdirs() }
        val stamp = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US).format(Date())
        val safeLabel = label.replace(Regex("[^A-Za-z0-9_-]"), "_").take(24)
        val file = File(folder, "${safeLabel}_$stamp.m4a")
        val sources = listOf(
            MediaRecorder.AudioSource.VOICE_CALL,
            MediaRecorder.AudioSource.VOICE_COMMUNICATION,
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            MediaRecorder.AudioSource.MIC
        )
        for (source in sources) {
            val candidate = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(this) else @Suppress("DEPRECATION") MediaRecorder()
            try {
                candidate.setAudioSource(source)
                candidate.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                candidate.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                candidate.setAudioEncodingBitRate(96000)
                candidate.setAudioSamplingRate(44100)
                candidate.setOutputFile(file.absolutePath)
                candidate.prepare()
                candidate.start()
                recorder = candidate
                outputFile = file
                startedAtMillis = System.currentTimeMillis()
                active = true
                playRecordingTone()
                getSystemService(NotificationManager::class.java).notify(
                    NOTIFICATION_ID, notification("Recording active • source ${sourceName(source)}")
                )
                return
            } catch (_: Exception) {
                runCatching { candidate.reset() }
                runCatching { candidate.release() }
                runCatching { file.delete() }
            }
        }
        getSystemService(NotificationManager::class.java).notify(
            NOTIFICATION_ID, notification("Audio capture unavailable on this call")
        )
        stopForeground(STOP_FOREGROUND_DETACH)
        stopSelf()
    }

    private fun stopRecording() {
        if (active) {
            runCatching { recorder?.stop() }
            runCatching { recorder?.reset() }
            runCatching { recorder?.release() }
            recorder = null
            active = false
            outputFile?.takeIf { it.exists() && it.length() > 1024L }?.let { publishRecording(it, (System.currentTimeMillis() - startedAtMillis).coerceAtLeast(0L)) }
            outputFile?.let { if (it.exists() && it.length() <= 1024L) it.delete() }
            outputFile = null
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun publishRecording(file: File, durationMs: Long) {
        if (Build.VERSION.SDK_INT >= 29) runCatching {
            val values = ContentValues().apply {
                put(MediaStore.Audio.Media.DISPLAY_NAME, file.name)
                put(MediaStore.Audio.Media.MIME_TYPE, "audio/mp4")
                put(MediaStore.Audio.Media.DURATION, durationMs)
                put(MediaStore.Audio.Media.RELATIVE_PATH, "Music/Smart Dialer Pro")
                put(MediaStore.Audio.Media.IS_PENDING, 1)
            }
            val uri = contentResolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values) ?: return
            contentResolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } }
            values.clear()
            values.put(MediaStore.Audio.Media.IS_PENDING, 0)
            contentResolver.update(uri, values, null, null)
            file.delete()
        }
    }

    private fun playRecordingTone() {
        runCatching {
            val tone = ToneGenerator(AudioManager.STREAM_VOICE_CALL, 80)
            tone.startTone(ToneGenerator.TONE_PROP_BEEP, 500)
            Handler(Looper.getMainLooper()).postDelayed({ runCatching { tone.release() } }, 650L)
        }
    }

    private fun sourceName(source: Int) = when (source) {
        MediaRecorder.AudioSource.VOICE_CALL -> "VOICE_CALL"
        MediaRecorder.AudioSource.VOICE_COMMUNICATION -> "VOICE_COMMUNICATION"
        MediaRecorder.AudioSource.VOICE_RECOGNITION -> "VOICE_RECOGNITION"
        else -> "MIC"
    }

    private fun notification(message: String): Notification =
        NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Smart Dialer Pro")
            .setContentText(message)
            .setOngoing(active || message.startsWith("Preparing"))
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()

    override fun onBind(intent: Intent?): IBinder? = null
    override fun onDestroy() {
        if (active) stopRecording()
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "com.shimul.smartdialer.action.START_RECORDING"
        const val ACTION_STOP = "com.shimul.smartdialer.action.STOP_RECORDING"
        const val EXTRA_LABEL = "recording_label"
        private const val CHANNEL = "call_recording"
        private const val NOTIFICATION_ID = 7102

        fun start(context: android.content.Context, label: String) {
            val intent = Intent(context, CallRecordingService::class.java)
                .setAction(ACTION_START).putExtra(EXTRA_LABEL, label)
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(intent) else context.startService(intent)
        }
        fun stop(context: android.content.Context) {
            context.startService(Intent(context, CallRecordingService::class.java).setAction(ACTION_STOP))
        }
    }
}
