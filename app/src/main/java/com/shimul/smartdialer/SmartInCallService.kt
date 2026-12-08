package com.shimul.smartdialer

import android.telecom.Call
import android.telecom.InCallService
import android.telecom.VideoProfile
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Android Telecom entry point. Full call control is available when this app is selected as the default dialer. */
class SmartInCallService : InCallService() {
    private val callback = object : Call.Callback() {
        override fun onStateChanged(call: Call, state: Int) {
            SmartCallState.state = state
        }
    }
    override fun onCallAdded(call: Call) {
        super.onCallAdded(call)
        SmartCallState.currentCall = call
        SmartCallState.state = call.state
        call.registerCallback(callback)
    }
    override fun onCallRemoved(call: Call) {
        call.unregisterCallback(callback)
        if (SmartCallState.currentCall == call) {
            SmartCallState.currentCall = null
            SmartCallState.state = Call.STATE_DISCONNECTED
        }
        super.onCallRemoved(call)
    }
}
object SmartCallState {
    @Volatile var currentCall by mutableStateOf<Call?>(null)
    var state by mutableIntStateOf(Call.STATE_DISCONNECTED)
}
