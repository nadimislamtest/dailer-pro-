package com.shimul.smartdialer

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent

/** Optional user-enabled monitor for supported VoIP call screens. */
class CallMonitorAccessibilityService : AccessibilityService() {
    private val supportedApps = setOf(
        "com.whatsapp", "com.facebook.orca", "com.facebook.mlite",
        "org.telegram.messenger", "com.imo.android.imoim", "com.imo.android.imoimlite"
    )
    private var recordingPackage: String? = null

    private fun recordingEnabled(): Boolean =
        getSharedPreferences("recording_preferences", MODE_PRIVATE).getBoolean("auto_recording_enabled", false)

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val pkg = event.packageName?.toString()
        if (!recordingEnabled()) {
            if (recordingPackage != null) runCatching { CallRecordingService.stop(this) }
            recordingPackage = null
            return
        }
        if (pkg in supportedApps && looksLikeCallUi(event)) {
            if (recordingPackage != pkg) {
                recordingPackage = pkg
                runCatching { CallRecordingService.start(this, "VoIP_${pkg!!.substringAfterLast('.')}") }
            }
        } else if (recordingPackage != null && pkg != recordingPackage) {
            recordingPackage = null
            runCatching { CallRecordingService.stop(this) }
        }
    }

    private fun looksLikeCallUi(event: AccessibilityEvent): Boolean {
        val clues = buildString {
            append(event.text.joinToString(" "))
            append(' ')
            append(event.contentDescription ?: "")
            append(' ')
            append(event.className ?: "")
        }.lowercase()
        return listOf(
            "end call", "hang up", "mute", "speaker", "calling", "ringing",
            "incoming call", "video call", "voice call", "call in progress",
            "disconnect", "answer call", "decline"
        ).any { clues.contains(it) }
    }

    override fun onInterrupt() {
        recordingPackage = null
        runCatching { CallRecordingService.stop(this) }
    }
}