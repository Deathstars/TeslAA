package com.teslahub.app

import org.junit.Assert.*
import org.junit.Test
import java.nio.ByteBuffer

class ProjectionBridgeTest {
    private val config = byteArrayOf(0, 0, 0, 1, 0x67, 0x42, 0xe0.toByte(), 0x1f,
        0, 0, 1, 0x68, 0x22)
    private val idr = byteArrayOf(0, 0, 1, 0x65, 0x11)
    private val predicted = byteArrayOf(0, 0, 0, 1, 0x41, 0x22)

    @Test fun fmp4KeepsMicrosecondTimingAndOriginalNalPayload() {
        val muxer = AvcFragmentMuxer()
        assertTrue(muxer.accept(config, -1, 1280, 720).isEmpty())
        assertTrue(muxer.accept(predicted, 2_000_000, 1280, 720).isEmpty())
        val init = muxer.accept(idr, 2_030_000, 1280, 720).single() as AvcFragmentMuxer.Segment.Init
        assertEquals("video/mp4; codecs=\"avc1.42E01F\"", init.mime)
        assertEquals(1280, init.width)
        assertTrue(String(init.bytes, Charsets.ISO_8859_1).contains("avcC"))
        val keyframe = muxer.accept(predicted, 2_062_000, 1280, 720).single() as AvcFragmentMuxer.Segment.Media
        val delta = muxer.accept(predicted, 2_096_000, 1280, 720).single() as AvcFragmentMuxer.Segment.Media
        assertEquals(0L, keyframe.keyframeTimeUs)
        assertNull(delta.keyframeTimeUs)
        val first = keyframe.bytes
        val second = delta.bytes
        val firstText = String(first, Charsets.ISO_8859_1)
        val secondText = String(second, Charsets.ISO_8859_1)
        assertEquals(0L, ByteBuffer.wrap(first).getLong(firstText.indexOf("tfdt") + 8))
        assertEquals(32_000L, ByteBuffer.wrap(second).getLong(secondText.indexOf("tfdt") + 8))
        assertEquals(34_000, ByteBuffer.wrap(second).getInt(secondText.indexOf("trun") + 16))
        assertArrayEquals(byteArrayOf(0, 0, 0, 2, 0x65, 0x11), first.takeLast(6).toByteArray())
    }

    @Test fun discontinuousSourceWaitsForAnotherIdr() {
        val muxer = AvcFragmentMuxer()
        muxer.accept(config, -1, 1280, 720)
        assertTrue(muxer.accept(idr, 100, 1280, 720).single() is AvcFragmentMuxer.Segment.Init)
        assertTrue(muxer.accept(predicted, 100, 1280, 720).isEmpty())
        assertTrue(muxer.accept(predicted, 33_300, 1280, 720).isEmpty())
        assertTrue(muxer.accept(idr, 66_600, 1280, 720).single() is AvcFragmentMuxer.Segment.Init)
    }

    private fun pair(access: ProjectionAccess, address: String): ProjectionAccess.Result.Opened {
        assertEquals(ProjectionAccess.Result.NeedsPin, access.open(null, address, null))
        val pin = checkNotNull(access.pairingCode())
        assertTrue(pin.matches(Regex("[0-9]{6}")))
        val result = access.open(null, address, pin) as ProjectionAccess.Result.Opened
        assertNull(access.pairingCode())
        assertNotNull(result.trusted)
        return result
    }

    @Test fun receiverMustBeReadyAndEachSessionHasOnlyOneClient() {
        var now = 1_000L
        val access = ProjectionAccess { now }
        assertEquals(ProjectionAccess.Result.Waiting, access.open(null, "client", null))
        assertNull(access.pairingCode())
        access.setReady(true)
        val first = pair(access, "client")
        val cookie = "other=value; teslink_viewer=" + first.token
        val permanent = access.cookieName + "=" + first.trusted
        assertFalse(access.permits(permanent, "client"))
        assertTrue(access.permits(cookie, "client"))
        assertFalse(access.permits(cookie, "different"))
        assertEquals(ProjectionAccess.Result.InUse, access.open(null, "client", null))
        assertEquals(ProjectionAccess.Result.InUse, access.open(cookie, "different", null))
        assertEquals(ProjectionAccess.Result.InUse, access.open(permanent, "different", null))
        now += 7_000_000L
        val renewed = access.open(cookie, "client", null) as ProjectionAccess.Result.Opened
        assertEquals(first.token, renewed.token)
        now += 300_000L
        assertTrue(access.permits(cookie, "client"))
        now += 7_200_000L
        assertFalse(access.permits(cookie, "client"))
        assertFalse(access.hasOwner())
    }

    @Test fun stopKeepsBrowserTrustAcrossRestartAndAllowsAddressChangeButNeverReusesTheLiveCookie() {
        val trust = BrowserTrust.inMemory()
        val access = ProjectionAccess(trust)
        access.setReady(true)
        val first = pair(access, "client")
        val jar = "teslink_viewer=" + first.token + "; " + access.cookieName + "=" + first.trusted
        access.setReady(false)
        assertFalse(access.permits(jar, "client"))
        assertEquals(ProjectionAccess.Result.Waiting, access.open(jar, "new-address", null))
        val next = ProjectionAccess(trust)
        next.setReady(true)
        val result = next.open(jar, "new-address", null) as ProjectionAccess.Result.Opened
        assertEquals(first.trusted, result.trusted)
        assertNotEquals(first.token, result.token)
        assertNull(next.pairingCode())
        assertFalse(next.permits(jar, "new-address"))
        assertTrue(next.permits("teslink_viewer=" + result.token, "new-address"))
    }

    @Test fun twoPhonesAndTwoBrowsersKeepIndependentTrustAndOneViewerAtATime() {
        val a = ProjectionAccess().apply { setReady(true) }
        val b = ProjectionAccess().apply { setReady(true) }
        val carA = a.cookieName + "=" + pair(a, "tesla").trusted
        a.forget()
        assertEquals(ProjectionAccess.Result.NeedsPin, b.open(carA, "tesla", null))
        val carB = b.cookieName + "=" + pair(b, "tesla").trusted
        b.forget()
        val other = a.cookieName + "=" + pair(a, "other").trusted
        val jar = carA + "; " + carB
        assertEquals(ProjectionAccess.Result.InUse, a.open(jar, "tesla", null))
        val stale = a.generation
        a.forget()
        assertEquals(ProjectionAccess.Result.Revoked, a.open(other, "other", null, stale))
        assertTrue(a.open(jar, "tesla", null) is ProjectionAccess.Result.Opened)
        a.forget()
        assertTrue(a.open(other, "other", null) is ProjectionAccess.Result.Opened)
        assertTrue(a.forgetAll())
        assertEquals(ProjectionAccess.Result.NeedsPin, a.open(jar, "tesla", null))
        assertEquals(ProjectionAccess.Result.NeedsPin, a.open(other, "other", null))
        assertTrue(b.open(jar, "tesla", null) is ProjectionAccess.Result.Opened)
    }

    @Test fun badPinsAreThrottledAndIdlePromptsExpire() {
        var now = 0L
        val access = ProjectionAccess { now }
        access.setReady(true)
        assertEquals(ProjectionAccess.Result.NeedsPin, access.open(null, "client", null))
        val pin = checkNotNull(access.pairingCode())
        val wrong = if (pin == "123456") "234567" else "123456"
        repeat(4) {
            assertEquals(ProjectionAccess.Result.Invalid, access.open(null, "client-$it", wrong))
        }
        assertEquals(ProjectionAccess.Result.Throttled, access.open(null, "fifth", wrong))
        now += 59_999L
        assertEquals(ProjectionAccess.Result.Throttled, access.open(null, "last", pin))
        now += 1L
        assertEquals(ProjectionAccess.Result.NeedsPin, access.open(null, "last", pin))
        now += 300_000L
        assertNull(access.pairingCode())
        assertEquals(ProjectionAccess.Result.NeedsPin, access.open(null, "last", pin))
        assertFalse(access.hasOwner())
    }

    @Test fun simultaneousReturningClientsCannotBothClaimTheViewer() {
        val access = ProjectionAccess().apply { setReady(true) }
        val jars = (1..2).map { index ->
            val value = access.cookieName + "=" + pair(access, index.toString()).trusted
            access.forget()
            value
        }
        val go = java.util.concurrent.CyclicBarrier(2)
        val pool = java.util.concurrent.Executors.newFixedThreadPool(2)
        try {
            val tasks = jars.mapIndexed { i, jar ->
                pool.submit<ProjectionAccess.Result> {
                    go.await(5, java.util.concurrent.TimeUnit.SECONDS)
                    access.open(jar, i.toString(), null)
                }
            }
            val results = tasks.map { it.get(8, java.util.concurrent.TimeUnit.SECONDS) }
            assertEquals(1, results.count { it is ProjectionAccess.Result.Opened })
            assertEquals(1, results.count { it == ProjectionAccess.Result.InUse })
        } finally { pool.shutdownNow() }
    }

    @Test fun websocketRequiresVersionThirteenAValidKeyAndUpgradeHeaders() {
        val headers = mapOf("upgrade" to "websocket", "connection" to "keep-alive, Upgrade",
            "sec-websocket-version" to "13", "sec-websocket-key" to "dGhlIHNhbXBsZSBub25jZQ==")
        assertEquals("s3pPLMBiTxaQ9kYGzzhZRbK+xOo=", ProjectionWebSocket.acceptKey(headers))
        assertNull(ProjectionWebSocket.acceptKey(headers - "connection"))
        assertNull(ProjectionWebSocket.acceptKey(headers + ("sec-websocket-version" to "12")))
        assertNull(ProjectionWebSocket.acceptKey(headers + ("sec-websocket-key" to "x")))
    }

    @Test fun compactViewportAcceptsOnlyBoundedPixelAlignedInsets() {
        val protocol = "teslink.frames.v1"
        assertEquals(256, ProjectionWebSocket.sideMargin("$protocol, teslink.compact.256"))
        for (invalid in listOf("-4", "1", "324", "x.128")) {
            assertEquals(0, ProjectionWebSocket.sideMargin("$protocol, teslink.compact.$invalid"))
        }
        assertEquals(0, ProjectionWebSocket.sideMargin(protocol))
    }

    @Test fun androidAutoTouchCoordinatesStartAtTheVisibleContentsOrigin() {
        val compact = ReceiverBridge.Insets(176, 0)
        assertEquals(336, compact.touchX(512, 1280)) // Waze icon in the 773 × 601 Tesla viewport.
        assertEquals(669, compact.touchY(669, 720))
        assertEquals(0, compact.touchX(175, 1280))
        assertEquals(927, compact.touchX(1104, 1280))
        val stacked = ReceiverBridge.Insets(256, 120)
        assertEquals(240, stacked.touchY(360, 720))
        assertEquals(479, stacked.touchY(600, 720))
        assertEquals(512, ReceiverBridge.Insets().touchX(512, 1280))
        assertEquals(669, ReceiverBridge.Insets().touchY(669, 720))
    }
}
