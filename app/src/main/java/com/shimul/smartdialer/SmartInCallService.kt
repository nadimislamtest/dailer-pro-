package com.shimul.smartdialer

import android.content.Intent
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.os.Build
import androidx.core.app.NotificationCompat
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.InCallService
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Android Telecom entry point for the selected default dialer. */
class SmartInCallService : InCallService() {
    override fun onCreate() {
        super.onCreate()
        instance = this
    }

    private fun recordingEnabled(): Boolean =
        getSharedPreferences("recording_preferences", MODE_PRIVATE)
            .getBoolean("auto_recording_enabled", true)

    private fun startCallRecording(call: Call) {
        if (!recordingEnabled() || call.details.handle?.scheme != "tel") return
        val label = call.details.handle?.schemeSpecificPart?.takeIf { it.isNotBlank() } ?: "SIM_Call"
        runCatching { CallRecordingService.start(this, label) }
    }

    private fun showIncomingCallNotification(call: Call) {
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(INCOMING_CHANNEL, "Incoming calls", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Full-screen incoming call interface"
                lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
                enableVibration(true)
            }
            manager.createNotificationChannel(channel)
        }
        val fullScreen = PendingIntent.getActivity(
            this, 7101, Intent(this, InCallActivity::class.java).addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            ), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val number = call.details.handle?.schemeSpecificPart ?: "Unknown number"
        val notification = NotificationCompat.Builder(this, INCOMING_CHANNEL)
            .setSmallIcon(android.R.drawable.sym_action_call)
            .setContentTitle("Incoming call")
            .setContentText(number)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .setFullScreenIntent(fullScreen, true)
            .setContentIntent(fullScreen)
            .build()
        manager.notify(INCOMING_NOTIFICATION_ID, notification)
    }

    private fun clearIncomingCallNotification() {
        getSystemService(NotificationManager::class.java).cancel(INCOMING_NOTIFICATION_ID)
    }

    private fun openInCallScreen() {
        runCatching {
            startActivity(
                Intent(this, InCallActivity::class.java).addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP
                )
            )
        }
    }

    private val callback = object : Call.Callback() {
        override fun onStateChanged(call: Call, state: Int) {
            SmartCallState.state = state
            if (state == Call.STATE_ACTIVE) {
                clearIncomingCallNotification()
                startCallRecording(call)
                openInCallScreen()
            } else if (state == Call.STATE_DISCONNECTED) {
                clearIncomingCallNotification()
                runCatching { CallRecordingService.stop(this@SmartInCallService) }
            } else if (state == Call.STATE_RINGING) {
                showIncomingCallNotification(call)
            } else if (state != Call.STATE_DISCONNECTED) openInCallScreen()
        }
    }

    override fun onCallAdded(call: Call) {
        super.onCallAdded(call)
        SmartCallState.currentCall = call
        SmartCallState.state = call.state
        call.registerCallback(callback)
        if (call.state == Call.STATE_RINGING) showIncomingCallNotification(call)
        else openInCallScreen()
        if (call.state == Call.STATE_ACTIVE) startCallRecording(call)
    }

    override fun onCallAudioStateChanged(audioState: CallAudioState) {
        super.onCallAudioStateChanged(audioState)
        SmartCallState.isMuted = audioState.isMuted
        SmartCallState.audioRoute = audioState.route
        SmartCallState.supportedAudioRoutes = audioState.supportedRouteMask
    }

    override fun onCallRemoved(call: Call) {
        call.unregisterCallback(callback)
        if (SmartCallState.currentCall == call) {
            val next = calls.firstOrNull()
            SmartCallState.currentCall = next
            SmartCallState.state = next?.state ?: Call.STATE_DISCONNECTED
        }
        if (SmartCallState.currentCall == null) {
            clearIncomingCallNotification()
            runCatching { CallRecordingService.stop(this) }
        }
        super.onCallRemoved(call)
    }

    override fun onDestroy() {
        if (instance == this) instance = null
        super.onDestroy()
    }

    companion object {
        private const val INCOMING_CHANNEL = "incoming_calls_fullscreen"
        private const val INCOMING_NOTIFICATION_ID = 7101
        @Volatile var instance: SmartInCallService? = null
            private set
    }
}

object SmartCallState {
    var currentCall by mutableStateOf<Call?>(null)
    var state by mutableIntStateOf(Call.STATE_DISCONNECTED)
    var isMuted by mutableStateOf(false)
    var audioRoute by mutableIntStateOf(CallAudioState.ROUTE_EARPIECE)
    var supportedAudioRoutes by mutableIntStateOf(CallAudioState.ROUTE_EARPIECE or CallAudioState.ROUTE_SPEAKER)
}
