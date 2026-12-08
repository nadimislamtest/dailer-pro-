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
    private val callback = object : Call.Callback() {
        override fun onStateChanged(call: Call, state: Int) {
            SmartCallState.state = state
            if (state == Call.STATE_ACTIVE) {
                runCatching { CallRecordingService.start(this@SmartInCallService, "SIM_Call") }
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
        if (call.state == Call.STATE_ACTIVE) {
            runCatching { CallRecordingService.start(this, "SIM_Call") }
        }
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
}