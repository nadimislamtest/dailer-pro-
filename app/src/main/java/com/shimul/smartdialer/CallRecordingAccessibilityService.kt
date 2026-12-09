package com.shimul.smartdialer

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent

/**
 * Optional user-enabled recording compatibility helper.
 * Android grants accessibility audio-input priority only while this service is enabled.
 * Recording remains explicit and visibly indicated by the dialer's in-call UI/notification.
 */
class CallRecordingAccessibilityService : AccessibilityService() {
    override fun onServiceConnected() {
        super.onServiceConnected()
        RecordingUiState.accessibilityHelperEnabled = true
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        RecordingUiState.accessibilityHelperEnabled = false
        super.onDestroy()
    }
}
