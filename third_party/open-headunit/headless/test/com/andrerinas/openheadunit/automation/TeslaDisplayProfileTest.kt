// SPDX-License-Identifier: AGPL-3.0-or-later
package com.andrerinas.openheadunit.automation

import com.andrerinas.openheadunit.aap.protocol.proto.Control.Service.MediaSinkService.VideoConfiguration.VideoCodecResolutionType
import com.andrerinas.openheadunit.utils.HeadUnitScreenConfig
import com.andrerinas.openheadunit.utils.VideoFallbackPolicy
import com.teslahub.app.ProjectionDpi
import com.teslahub.app.ProjectionResolution
import com.teslahub.app.ReceiverBridge
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class TeslaDisplayProfileTest {
    private val screen = HeadUnitScreenConfig

    @After fun reset() {
        TeslaDisplayProfile.select(ProjectionDpi.DEFAULT, ProjectionResolution.DEFAULT)
        screen.initTeslaDisplay()
    }

    @Test fun bothResolutionsHonorDpiAndUseTheSameFrameRateAndCodec() {
        for (height in listOf(720, 480)) {
            for (dpi in ProjectionDpi.choices.reversed() + listOf(0, 145, 600)) {
                TeslaDisplayProfile.select(dpi, height)
                screen.initTeslaDisplay()
                assertEquals(if (dpi in ProjectionDpi.choices) dpi else 140, screen.getDensityDpi())
                assertEquals(height, screen.getNegotiatedHeight())
                assertEquals(30, TeslaDisplayProfile.FPS)
                assertEquals("H.264", TeslaDisplayProfile.CODEC)
            }
        }
    }

    @Test fun switchingInBothDirectionsClearsOldGeometryAndFallbacks() {
        for (height in listOf(480, 720, 480, 720, 0, 1080, -1)) {
            screen.negotiatedResolutionType = VideoCodecResolutionType._1920x1080
            screen.recordAnnouncedFallback(VideoCodecResolutionType._800x480, 0, 0)
            TeslaDisplayProfile.select(180, height)
            screen.initTeslaDisplay()

            val type = if (height == 720) VideoCodecResolutionType._1280x720 else VideoCodecResolutionType._800x480
            assertEquals(type, screen.negotiatedResolutionType)
            assertNull(VideoFallbackPolicy.fallbackFor(type))
            assertFalse(screen.hasOfferedFallback())
            assertEquals(if (height == 720) 1280 else 800, screen.getNegotiatedWidth())
            assertEquals(if (height == 720) 720 else 480, screen.getNegotiatedHeight())
            assertEquals(TeslaDisplayProfile.resolution.width, screen.getNegotiatedWidth())
            assertEquals(TeslaDisplayProfile.resolution.height, screen.getNegotiatedHeight())
            assertEquals(0, screen.getWidthMargin())
            assertEquals(0, screen.getHeightMargin())
            assertEquals(10000, screen.getPixelAspectRatioE4())
            assertEquals(180, screen.getDensityDpi())
        }
    }

    @Test fun native480pIgnoresRememberedCompactLayoutAndPreservesTouchAtEveryEdge() {
        assertEquals(480, ProjectionResolution.DEFAULT)
        val top = ReceiverBridge.COMPACT_VERTICAL_INSET
        TeslaDisplayProfile.select(140, 720)
        assertEquals(ReceiverBridge.Insets(100, top), TeslaDisplayProfile.insets(100, top))
        TeslaDisplayProfile.select(140, 480)
        val full = TeslaDisplayProfile.insets(100, top)
        assertEquals(ReceiverBridge.Insets(), full)
        for (x in listOf(0, 400, 799)) assertEquals(x, full.touchX(x, 800))
        for (y in listOf(0, 240, 479)) assertEquals(y, full.touchY(y, 480))
        TeslaDisplayProfile.select(140, 720)
        assertEquals(ReceiverBridge.Insets(320, top), TeslaDisplayProfile.insets(999, top))
        assertEquals(ReceiverBridge.Insets(100, 0), TeslaDisplayProfile.insets(100, 5))
        assertEquals(ReceiverBridge.Insets(), TeslaDisplayProfile.insets(-1, top))
    }
}
