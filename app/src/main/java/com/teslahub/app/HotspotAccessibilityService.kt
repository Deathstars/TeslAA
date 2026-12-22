package com.teslahub.app

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.view.accessibility.AccessibilityEvent

/** Keep the existing component. Both actions require their own explicit approval. */
class HotspotAccessibilityService : AccessibilityService() {
    private val headunit = HeadunitSettingsTask(this)
    private val hotspot = HotspotSettingsTask(this)
    val busy: Boolean get() = headunit.busy || hotspot.busy

    override fun onServiceConnected() {
        super.onServiceConnected()
        HotspotController.service = this
        HotspotController.settingsFinished()
        DriveAssistance.lifecycle(this, true, "Android connected the service")
        DriveEvents.changed(this)
    }

    override fun onInterrupt() {
        hotspot.interrupt()
        headunit.disconnect()
    }

    private fun disconnected() {
        if (HotspotController.service === this) {
            HotspotController.service = null
            DriveAssistance.lifecycle(this, false, "Android disconnected the service")
            DriveEvents.changed(this)
        }
        hotspot.cancel()
        headunit.disconnect()
    }

    override fun onUnbind(intent: Intent?): Boolean {
        disconnected()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        disconnected()
        super.onDestroy()
    }

    internal fun requestHotspot(on: Boolean, allowed: () -> Boolean, done: (HotspotSettingsTask.Result) -> Unit) =
        hotspot.request(on, allowed, done)

    internal fun cancelHotspot() = hotspot.cancel()

    internal fun requestHeadunit(on: Boolean, done: (String?) -> Unit) {
        headunit.request(on, done)
    }

    internal fun cancelHeadunitStart() = headunit.cancelStart()

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (hotspot.busy && event != null) hotspot.event(event)
        if (headunit.busy && event?.packageName?.toString() == HeadunitSettingsTask.PACKAGE) {
            headunit.advance()
        }
    }
}
