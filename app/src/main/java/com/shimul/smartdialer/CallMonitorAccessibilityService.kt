package com.shimul.smartdialer

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent

/** Optional user-enabled foreground-app monitor for supported VoIP clients. */
class CallMonitorAccessibilityService : AccessibilityService() {
    private val supportedApps = setOf(
        "com.whatsapp", "com.facebook.orca", "com.facebook.mlite",
        "org.telegram.messenger", "com.imo.android.imoim", "com.imo.android.imoimlite"
    )
    private var recordingPackage: String? = null

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || event.eventType !in setOf(
                AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED,
                AccessibilityEvent.TYPE_WINDOWS_CHANGED
            )) return
        val pkg = event.packageName?.toString()
        if (pkg in supportedApps) {
            if (recordingPackage != pkg) {
                recordingPackage = pkg
                runCatching { CallRecordingService.start(this, "VoIP_${pkg!!.substringAfterLast('.')}") }
            }
        } else if (recordingPackage != null && pkg != packageName) {
            recordingPackage = null
            runCatching { CallRecordingService.stop(this) }
        }
    }

    override fun onInterrupt() {
        recordingPackage = null
        runCatching { CallRecordingService.stop(this) }
    }
}
