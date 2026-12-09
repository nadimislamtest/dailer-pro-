package com.shimul.smartdialer

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.media.MediaRecorder
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object RecordingUiState { var isRecording by mutableStateOf(false); var status by mutableStateOf<String?>(null) }

/** Visible microphone recorder; remote caller audio may not reach the microphone. */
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
        startForeground(NOTIFICATION_ID, notification("Starting microphone recording…"))
        val folder = File(getExternalFilesDir(null), "Recordings").apply { mkdirs() }
        val stamp = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US).format(Date())
        val safeLabel = label.replace(Regex("[^A-Za-z0-9_-]"), "_").take(24)
        val file = File(folder, "${safeLabel}_$stamp.m4a")
        // VOICE_CALL is attempted only as an OEM/platform-authorized source.
        // Never fall back to ambient microphone capture and mislabel it as a call recording.
        val sources = listOf(MediaRecorder.AudioSource.MIC)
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
                RecordingUiState.isRecording = true
                RecordingUiState.status = null
                getSystemService(NotificationManager::class.java).notify(
                    NOTIFICATION_ID, notification("Microphone recording active • remote voice may be quiet")
                )
                return
            } catch (error: Exception) {
                runCatching { candidate.reset() }
                runCatching { candidate.release() }
                runCatching { file.delete() }
                RecordingUiState.isRecording = false
                RecordingUiState.status = "Microphone recording unavailable"
            }
        }
        getSystemService(NotificationManager::class.java).notify(
            NOTIFICATION_ID, notification("Microphone recording unavailable")
        )
        stopForeground(STOP_FOREGROUND_DETACH)
        stopSelf()
    }

    private fun stopRecording() {
        if (active) {
            val saved = runCatching { recorder?.stop(); true }.getOrDefault(false)
            runCatching { recorder?.reset() }
            runCatching { recorder?.release() }
            recorder = null
            active = false
            RecordingUiState.isRecording = false
            val file = outputFile
            if (saved && file != null && file.exists() && file.length() > 1024L) {
                RecordingUiState.status = "Recording saved to Smart Dialer Pro library"
            } else {
                file?.let { runCatching { it.delete() } }
                RecordingUiState.status = "Recording was too short or could not be saved"
            }
            outputFile = null
        }
        RecordingUiState.isRecording = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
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
            .setContentTitle("Smart Dialer Pro • Call recording")
            .setContentText(message)
            .setOngoing(active || message.startsWith("Starting"))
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
