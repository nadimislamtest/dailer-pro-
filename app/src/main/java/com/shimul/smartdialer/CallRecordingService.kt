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

object RecordingUiState {
    var isRecording by mutableStateOf(false)
    var isPaused by mutableStateOf(false)
    var status by mutableStateOf<String?>(null)
}

/** Visible microphone recorder for cellular calls only; Android may restrict remote-call audio capture. */
class CallRecordingService : Service() {
    private var recorder: MediaRecorder? = null
    private var outputFile: File? = null
    private var active = false
    private var paused = false

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Call recording", NotificationManager.IMPORTANCE_LOW)
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> stopRecording()
            ACTION_PAUSE -> pauseRecording()
            ACTION_RESUME -> resumeRecording()
            ACTION_START -> if (!active) startRecording(intent.getStringExtra(EXTRA_LABEL) ?: "SIM_Call")
        }
        return START_NOT_STICKY
    }

    private fun startRecording(label: String) {
        startForeground(NOTIFICATION_ID, notification("Starting visible microphone recording…"))
        val folder = File(getExternalFilesDir(null), "Recordings").apply { mkdirs() }
        val stamp = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US).format(Date())
        val safeLabel = label.replace(Regex("[^A-Za-z0-9_-]"), "_").take(24)
        val file = File(folder, safeLabel + "_" + stamp + ".m4a")
        val candidate = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(this) else @Suppress("DEPRECATION") MediaRecorder()
        try {
            candidate.setAudioSource(MediaRecorder.AudioSource.MIC)
            candidate.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            candidate.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            candidate.setAudioEncodingBitRate(128000)
            candidate.setAudioSamplingRate(44100)
            candidate.setOutputFile(file.absolutePath)
            candidate.prepare()
            candidate.start()
            recorder = candidate
            outputFile = file
            active = true
            paused = false
            RecordingUiState.isRecording = true
            RecordingUiState.isPaused = false
            RecordingUiState.status = "Microphone recording active; remote voice capture depends on speaker and device routing."
            getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification("Recording active • cellular call"))
        } catch (error: Exception) {
            runCatching { candidate.reset() }
            runCatching { candidate.release() }
            runCatching { file.delete() }
            RecordingUiState.isRecording = false
            RecordingUiState.isPaused = false
            RecordingUiState.status = "Microphone recording unavailable: " + (error.message ?: "permission or device restriction")
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun pauseRecording() {
        if (active && !paused) {
            try {
                recorder?.pause()
                paused = true
                RecordingUiState.isPaused = true
                getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification("Recording paused"))
            } catch (_: Exception) {
                RecordingUiState.status = "Pause is unavailable on this device"
            }
        }
    }

    private fun resumeRecording() {
        if (active && paused) {
            try {
                recorder?.resume()
                paused = false
                RecordingUiState.isPaused = false
                getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification("Recording active • cellular call"))
            } catch (_: Exception) {
                RecordingUiState.status = "Resume is unavailable on this device"
            }
        }
    }

    private fun stopRecording() {
        if (active) {
            val saved = runCatching { recorder?.stop(); true }.getOrDefault(false)
            runCatching { recorder?.reset() }
            runCatching { recorder?.release() }
            recorder = null
            active = false
            paused = false
            RecordingUiState.isRecording = false
            RecordingUiState.isPaused = false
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
        RecordingUiState.isPaused = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun notification(message: String): Notification =
        NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Smart Dialer Pro • SIM call recording")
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
        const val ACTION_PAUSE = "com.shimul.smartdialer.action.PAUSE_RECORDING"
        const val ACTION_RESUME = "com.shimul.smartdialer.action.RESUME_RECORDING"
        const val EXTRA_LABEL = "recording_label"
        private const val CHANNEL = "call_recording"
        private const val NOTIFICATION_ID = 7102

        private fun send(context: android.content.Context, action: String, label: String? = null) {
            val intent = Intent(context, CallRecordingService::class.java).setAction(action)
            if (label != null) intent.putExtra(EXTRA_LABEL, label)
            if (action == ACTION_START && Build.VERSION.SDK_INT >= 26) context.startForegroundService(intent)
            else context.startService(intent)
        }

        fun start(context: android.content.Context, label: String) = send(context, ACTION_START, label)
        fun pause(context: android.content.Context) = send(context, ACTION_PAUSE)
        fun resume(context: android.content.Context) = send(context, ACTION_RESUME)
        fun stop(context: android.content.Context) = send(context, ACTION_STOP)
    }
}
