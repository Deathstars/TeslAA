// SPDX-License-Identifier: AGPL-3.0-or-later
package com.andrerinas.openheadunit.automation

import android.app.KeyguardManager
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.ParcelFileDescriptor
import android.hardware.display.DisplayManager
import android.view.Display
import android.view.KeyEvent
import android.os.RemoteException
import android.os.SystemClock
import com.andrerinas.openheadunit.App
import com.andrerinas.openheadunit.connection.CommManager
import com.andrerinas.openheadunit.aap.protocol.Channel
import com.andrerinas.openheadunit.aap.protocol.messages.TouchEvent
import com.andrerinas.openheadunit.aap.protocol.proto.Input
import com.teslahub.app.AnnexB
import com.andrerinas.openheadunit.utils.HeadUnitScreenConfig
import com.andrerinas.openheadunit.utils.Settings
import com.teslahub.app.ReceiverBridge
import com.teslahub.app.ReceiverBridge.State
import kotlinx.coroutines.*

/** The private receiver process owns protocol I/O and never instantiates a projection Activity or renderer. */
class TeslinkReceiverService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val handler = Handler(Looper.getMainLooper())
    private val component by lazy { App.provide(this) }
    private val keyguard by lazy { getSystemService(KeyguardManager::class.java) }
    private val displays by lazy { getSystemService(DisplayManager::class.java) }
    private var attempt: Job? = null
    private var client: Messenger? = null
    private var state = State.CONNECTING
    private var tearingDown = false
    @Volatile private var probe = HeadlessVideoProbe()
    private var lastDisplayCheck = 0L
    private var screenLocked = false
    private var screenOff = false
    private val videoLock = Any()
    private var writer: EncodedVideoWriter? = null
    @Volatile private var browserAudio = false
    private var viewerAcceptsPcm = false
    private var requestedMargin = ReceiverBridge.Insets()
    private var appliedMargin = ReceiverBridge.Insets()
    private var pendingMargin: ReceiverBridge.Insets? = null
    private var song = ""
    private var artist = ""
    private var mediaSource = ""
    private var playing = false

    private fun updateLayout() {
        val comm = component.commManager
        if (pendingMargin != null || requestedMargin == appliedMargin || probe.snapshot().frames == 0L ||
            comm.connectionState.value !is CommManager.ConnectionState.TransportStarted) return
        pendingMargin = requestedMargin
        val (side, top) = requestedMargin
        comm.sendUpdateUiConfigRequest(side, top, side, top)
    }
    private var sps: ByteArray? = null
    private var pps: ByteArray? = null
    private var lastKeyframeRequest = 0L
    private var pointerDown = false
    private var pointerX = 0
    private var pointerY = 0
    private val touchEvents = LongArray(4)

    private val messenger = Messenger(object : Handler(Looper.getMainLooper()) {
        override fun handleMessage(message: Message) {
            val uid = message.sendingUid
            if (message.arg1 != ReceiverBridge.VERSION ||
                packageManager.checkSignatures(applicationInfo.uid, uid) != PackageManager.SIGNATURE_MATCH ||
                packageManager.getPackagesForUid(uid)?.contains(ReceiverBridge.CONTROLLER) != true) return
            val sender = message.replyTo ?: return
            if (client != null && sender.binder != client?.binder) return
            when (message.what) {
                ReceiverBridge.START -> {
                    if (client == null) {
                        browserAudio = message.data.getBoolean("browserAudio")
                        TeslaDisplayProfile.select(
                            message.data.getInt(ReceiverBridge.PROJECTION_DPI),
                            message.data.getInt(ReceiverBridge.PROJECTION_RESOLUTION)
                        )
                    }
                    client = sender
                    if (attempt == null && !tearingDown) begin()
                    sendStatus(sender)
                }
                ReceiverBridge.STATUS -> if (client != null) sendStatus(sender)
                ReceiverBridge.OPEN_VIDEO -> if (client != null) openVideo(message)
                ReceiverBridge.CLOSE_VIDEO -> if (client != null) stopVideo(message.arg2)
                ReceiverBridge.MEDIA_KEY -> if (client != null && writer?.id == message.arg2 && appliedMargin.top > 0) {
                    val key = when (message.data.getInt("button", -1)) {
                        0 -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
                        1 -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
                        2 -> KeyEvent.KEYCODE_MEDIA_NEXT
                        else -> return
                    }
                    component.commManager.sendKey(key, true, source = "browser-media")
                    component.commManager.sendKey(key, false, source = "browser-media")
                }
                ReceiverBridge.TOUCH -> if (client != null && writer?.id == message.arg2) {
                    touch(message.data.getInt("action"), message.data.getInt("x"), message.data.getInt("y"))
                }
                ReceiverBridge.STOP -> {
                    client = sender
                    close(State.STOPPED)
                }
            }
        }
    })

    override fun onBind(intent: Intent): IBinder = messenger.binder

    private fun begin() {
        // A viewer may attach before discovery, even after a different size ran in this process.
        HeadUnitScreenConfig.initTeslaDisplay()
        probe = HeadlessVideoProbe()
        touchEvents.fill(0)
        instance = this
        state = State.CONNECTING
        val settings = component.settings
        TeslaDisplayProfile.applyTo(settings)
        settings.useHeadUnitMicrophone = false
        settings.useGpsForNavigation = false
        settings.aaExitAction = Settings.ExitAction.DISCONNECT
        settings.enableAudioSink = browserAudio
        if (browserAudio) {
            settings.useAacAudio = false
            settings.staticAudioFocus = false
        }
        val comm = component.commManager
        comm.onAaMediaMetadata = { meta ->
            val title = meta.song.take(200)
            val by = meta.artist.take(200)
            handler.post {
                song = title
                artist = by
                client?.let(::sendStatus)
            }
        }
        comm.onAaPlaybackStatus = { status ->
            val source = status.mediaSource.take(100)
            val active = status.state == com.andrerinas.openheadunit.aap.protocol.proto.MediaPlayback.MediaPlaybackStatus.State.PLAYING
            handler.post {
                if (source != mediaSource || active != playing) {
                    mediaSource = source
                    playing = active
                    client?.let(::sendStatus)
                }
            }
        }
        comm.onUpdateUiConfigReplyReceived = {
            handler.post {
                if (!tearingDown) {
                    pendingMargin?.let { appliedMargin = it }
                    pendingMargin = null
                    updateLayout()
                    client?.let(::sendStatus)
                }
            }
        }
        attempt = scope.launch {
            var socketConnected = false
            try {
                val started = withTimeoutOrNull(22_000L) {
                    comm.connect("127.0.0.1", 5277)
                    socketConnected = comm.isConnected
                    comm.startHandshake()
                    comm.startReading()
                    comm.connectionState.value is CommManager.ConnectionState.TransportStarted
                } == true
                if (!started) {
                    close(if (socketConnected) State.SESSION_FAILED else State.SETUP_REQUIRED)
                    return@launch
                }
                state = State.WAITING_FOR_VIDEO
                updateLayout()
                withTimeoutOrNull(12_000L) {
                    while (probe.snapshot().frames == 0L &&
                        comm.connectionState.value is CommManager.ConnectionState.TransportStarted) delay(200)
                }
                if (probe.snapshot().frames == 0L) {
                    close(State.SESSION_FAILED)
                    return@launch
                }
                state = State.VIDEO
                updateLayout()
                while (comm.connectionState.value is CommManager.ConnectionState.TransportStarted) delay(500)
                close(State.CONNECTION_LOST)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                close(if (socketConnected) State.SESSION_FAILED else State.SETUP_REQUIRED)
            }
        }
    }

    private fun sendStatus(target: Messenger) {
        val snap = probe.snapshot()
        val reply = Message.obtain(null, ReceiverBridge.REPLY, ReceiverBridge.VERSION, state.ordinal)
        reply.data = Bundle().apply {
            putInt("viewerId", writer?.id ?: 0)
            putInt("sideMargin", appliedMargin.side)
            putInt("topMargin", appliedMargin.top)
            if (appliedMargin.top > 0) {
                putString("song", song)
                putString("artist", artist)
                putString("mediaSource", mediaSource)
                putBoolean("playing", playing)
            }
            putLong("units", snap.units)
            putLong("frames", snap.frames)
            putLong("keyframes", snap.keyframes)
            putLong("lockedFrames", snap.lockedFrames)
            putLong("displayOffFrames", snap.displayOffFrames)
            putLong("lockedDisplayOffFrames", snap.lockedDisplayOffFrames)
            if (snap.units > 0) {
                putInt("width", HeadUnitScreenConfig.getNegotiatedWidth())
                putInt("height", HeadUnitScreenConfig.getNegotiatedHeight())
            }
            putLong("age", if (snap.lastFrameMillis < 0) -1L else SystemClock.elapsedRealtime() - snap.lastFrameMillis)
            putBoolean("sps", snap.hasSps)
            putBoolean("pps", snap.hasPps)
            putLongArray("touchEvents", touchEvents.copyOf())
        }
        try { target.send(reply) } catch (_: RemoteException) { close(State.STOPPED) }
    }

    @Suppress("DEPRECATION")
    private fun openVideo(message: Message) {
        val pipe = message.data.getParcelable<ParcelFileDescriptor>("pipe") ?: return
        if (tearingDown) { pipe.close(); return }
        stopVideo()
        synchronized(videoLock) {
            val next = EncodedVideoWriter(message.arg2, pipe)
            writer = next
            viewerAcceptsPcm = message.data.getBoolean("pcm")
            requestedMargin = TeslaDisplayProfile.insets(
                message.data.getInt("sideMargin"), message.data.getInt("topMargin")
            )
            val width = HeadUnitScreenConfig.getNegotiatedWidth()
            val height = HeadUnitScreenConfig.getNegotiatedHeight()
            for (config in listOfNotNull(sps, pps)) next.offer(config, 0, config.size, -1L, width, height)
        }
        updateLayout()
        client?.let(::sendStatus)
        val now = SystemClock.elapsedRealtime()
        if (probe.snapshot().frames > 0 && now - lastKeyframeRequest >= 3_000) {
            lastKeyframeRequest = now
            val comm = component.commManager
            val cycle = comm.releaseVideoFocusForKeyframe()
            if (cycle != null) handler.postDelayed({ comm.retakeVideoFocusForKeyframe(cycle) }, 350L)
            else comm.retakeVideoFocusForKeyframe()
        }
    }

    private fun stopVideo(id: Int? = null) = synchronized(videoLock) {
        val current = writer ?: return@synchronized
        if (id != null && current.id != id) return@synchronized
        if (pointerDown) touch(3, pointerX, pointerY)
        writer = null
        current.close()
    }

    private fun touch(action: Int, x: Int, y: Int) {
        if (action !in 0..3 || action == 0 && pointerDown || action != 0 && !pointerDown) return
        val width = HeadUnitScreenConfig.getNegotiatedWidth()
        val height = HeadUnitScreenConfig.getNegotiatedHeight()
        if (x !in 0 until width || y !in 0 until height) return
        pointerDown = action == 0 || action == 2
        pointerX = x
        pointerY = y
        val event = Input.TouchEvent.PointerAction.forNumber(action) ?: return
        component.commManager.send(TouchEvent(SystemClock.elapsedRealtime(), event,
            appliedMargin.touchX(x, width), appliedMargin.touchY(y, height)))
        touchEvents[action]++
    }

    private fun recordVideo(data: ByteArray, offset: Int, size: Int, timestampUs: Long) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastDisplayCheck >= 500L) {
            lastDisplayCheck = now
            screenLocked = keyguard.isKeyguardLocked
            // Android Auto can keep a virtual display interactive while the phone panel is off.
            screenOff = displays.getDisplay(Display.DEFAULT_DISPLAY)?.state == Display.STATE_OFF
        }
        // Share one scan between diagnostics and parameter set caching, outside the writer lock.
        val nals = AnnexB.units(data, offset, size)
        probe.record(nals, now, screenLocked, screenOff)
        synchronized(videoLock) {
            for (nal in nals) {
                if (nal.type !in 7..8 || nal.end - nal.start !in 2..4096) continue
                val config = byteArrayOf(0, 0, 0, 1) + data.copyOfRange(nal.start, nal.end)
                if (nal.type == 7) sps = config else pps = config
            }
            val resolution = TeslaDisplayProfile.resolution
            writer?.offer(data, offset, size, timestampUs, resolution.width, resolution.height)
        }
    }

    private fun close(finalState: State) {
        if (tearingDown) return
        tearingDown = true
        stopVideo()
        val wasActive = attempt != null
        val target = client
        state = State.STOPPING
        attempt?.cancel()
        attempt = null
        scope.launch {
            if (wasActive) {
                val comm = component.commManager
                comm.disconnect(sendByeBye = true, honorKillOnDisconnect = false)
                withTimeoutOrNull(7_000L) { comm.awaitDisconnectComplete() }
            }
            if (instance === this@TeslinkReceiverService) instance = null
            state = finalState
            // The controller releases the binding only after this final reply.
            if (target != null) sendStatus(target)
        }
    }

    override fun onUnbind(intent: Intent): Boolean {
        client = null
        close(State.STOPPED)
        return false
    }

    override fun onDestroy() {
        component.commManager.onAaMediaMetadata = null
        component.commManager.onAaPlaybackStatus = null
        component.commManager.onUpdateUiConfigReplyReceived = null
        stopVideo()
        if (instance === this) {
            instance = null
            component.commManager.disconnect(sendByeBye = false, honorKillOnDisconnect = false)
        }
        handler.removeCallbacksAndMessages(null)
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        @Volatile private var instance: TeslinkReceiverService? = null
        internal val browserAudioActive get() = instance?.browserAudio == true

        internal fun receivePcm(channel: Int, data: ByteArray, offset: Int, size: Int, timestampUs: Long) {
            val service = instance ?: return
            val track = when (channel) {
                Channel.ID_AUD -> 1 // 48 kHz stereo
                Channel.ID_AU1 -> 2 // 16 kHz mono guidance
                Channel.ID_AU2 -> 3 // 16 kHz mono system sounds
                else -> return
            }
            synchronized(service.videoLock) {
                if (service.viewerAcceptsPcm && size in 1..ReceiverBridge.MAX_PCM)
                    service.writer?.offer(data, offset, size, timestampUs, 0, track)
            }
        }
        internal fun hasReceivedPictures(): Boolean = (instance?.probe?.snapshot()?.frames ?: 0L) > 0L

        internal fun receiveVideo(data: ByteArray, offset: Int, size: Int, timestampUs: Long) {
            instance?.recordVideo(data, offset, size, timestampUs)
        }
    }
}
