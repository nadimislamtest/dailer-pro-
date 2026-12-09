package com.shimul.smartdialer

import android.telecom.Call
import android.telecom.InCallService
import android.telecom.VideoProfile
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Android Telecom entry point for the selected default dialer. */
class SmartInCallService : InCallService() {
    override fun onCreate() { super.onCreate(); SmartCallState.service = this }
    override fun onDestroy() { SmartCallState.service = null; super.onDestroy() }
    private fun recordingEnabled(): Boolean =
        getSharedPreferences("recording_preferences", MODE_PRIVATE).getBoolean("auto_recording_enabled", true)

    private fun startCallRecording(call: Call) {
        if (!recordingEnabled()) return
        val label = call.details.handle?.schemeSpecificPart?.takeIf { it.isNotBlank() } ?: "SIM_Call"
        runCatching { CallRecordingService.start(this, label) }
    }

    private val callback = object : Call.Callback() {
        override fun onStateChanged(call: Call, state: Int) {
            SmartCallState.state = state
            if (state == Call.STATE_ACTIVE) {
                startCallRecording(call)
            } else if (state == Call.STATE_DISCONNECTED) {
                runCatching { CallRecordingService.stop(this@SmartInCallService) }
            }
        }
    }

    override fun onCallAdded(call: Call) {
        super.onCallAdded(call)
        SmartCallState.currentCall = call
        SmartCallState.state = call.state
        call.registerCallback(callback)
        if (call.state == Call.STATE_ACTIVE) startCallRecording(call)
    }

    override fun onCallRemoved(call: Call) {
        call.unregisterCallback(callback)
        if (SmartCallState.currentCall == call) {
            SmartCallState.currentCall = null
            SmartCallState.state = Call.STATE_DISCONNECTED
        }
        runCatching { CallRecordingService.stop(this) }
        super.onCallRemoved(call)
    }
}

object SmartCallState {
    var currentCall by mutableStateOf<Call?>(null)
    var state by mutableIntStateOf(Call.STATE_DISCONNECTED)
    var service: SmartInCallService? = null
}