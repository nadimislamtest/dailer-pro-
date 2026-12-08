package com.shimul.smartdialer

import android.telecom.Call
import android.telecom.InCallService

/** Android Telecom entry point. Actual call controls are exposed by Telecom only to the active default dialer. */
class SmartInCallService : InCallService() {
    override fun onCallAdded(call: Call) {
        super.onCallAdded(call)
        SmartCallState.currentCall = call
    }
    override fun onCallRemoved(call: Call) {
        if (SmartCallState.currentCall == call) SmartCallState.currentCall = null
        super.onCallRemoved(call)
    }
}
object SmartCallState { @Volatile var currentCall: Call? = null }
