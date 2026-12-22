// SPDX-License-Identifier: AGPL-3.0-or-later
package com.andrerinas.openheadunit.automation

import com.andrerinas.openheadunit.utils.ProjectionGeometryPolicy
import com.andrerinas.openheadunit.utils.Settings
import com.teslahub.app.ProjectionDpi
import com.teslahub.app.ProjectionResolution
import com.teslahub.app.ReceiverBridge

/** Each session uses one native Android Auto size for service discovery, video and touch. */
internal object TeslaDisplayProfile {
    private fun resolutionFor(height: Int) = when (ProjectionResolution.validated(height)) {
        720 -> Settings.Resolution._1280x720
        else -> Settings.Resolution._800x480
    }

    @Volatile var resolution = resolutionFor(ProjectionResolution.DEFAULT)
        private set
    // The pinned HeadUnitScreenConfig reads this during service discovery.
    @Volatile var DPI = ProjectionDpi.DEFAULT
        private set

    fun select(dpi: Int, height: Int) {
        DPI = ProjectionDpi.validated(dpi)
        resolution = resolutionFor(height)
    }

    fun insets(requestedSide: Int, requestedTop: Int): ReceiverBridge.Insets {
        // The browser can offer its remembered 720p layout before it sees the new stream.
        // Native 480p already uses all 480 rows and has no room for the media card.
        if (resolution != Settings.Resolution._1280x720) return ReceiverBridge.Insets()
        val side = requestedSide.coerceIn(0, 320)
        val top = if (side > 0 && requestedTop == ReceiverBridge.COMPACT_VERTICAL_INSET) requestedTop else 0
        return ReceiverBridge.Insets(side, top)
    }

    const val FPS = 30
    const val CODEC = "H.264"

    fun applyTo(settings: Settings) {
        settings.resolutionId = resolution.id
        settings.videoCodec = CODEC
        settings.fpsLimit = FPS
        settings.dpiPixelDensity = DPI
        settings.pixelAspectRatioE4 = ProjectionGeometryPolicy.SQUARE_PIXELS_E4
        settings.forceSoftwareDecoding = false
    }
}
