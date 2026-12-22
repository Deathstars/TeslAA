package com.teslahub.app

import android.os.ParcelFileDescriptor
import java.io.Closeable
import java.io.DataInputStream
import java.io.IOException
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/** Owns a single browser output and discards the whole GOP on congestion. */
internal object ProjectionVideo {
    @Volatile var access = ProjectionAccess()
        private set
    private var configured = false
    @Synchronized fun configure(context: android.content.Context) {
        if (configured) return
        access = ProjectionAccess(BrowserTrust.onPhone(context.applicationContext))
        configured = true
    }
    private var nextId = 0
    private var viewer: Viewer? = null
    private var resolution = ProjectionResolution.DEFAULT
    @Volatile private var active = false

    val receiverReady get() = active

    @Synchronized fun hasViewer(): Boolean = viewer != null

    fun setActive(enabled: Boolean, resolution: Int = ProjectionResolution.DEFAULT) {
        val oldViewer = synchronized(this) {
            this.resolution = resolution
            active = enabled
            access.setReady(enabled)
            if (enabled) null else viewer
        }
        oldViewer?.close()
    }

    fun disconnect(id: Int) {
        val target = synchronized(this) { viewer?.takeIf { it.id == id } }
        target?.close()
    }

    fun forgetBrowser(all: Boolean = false): Boolean {
        val cleared: Boolean
        val target = synchronized(this) {
            cleared = if (all) access.forgetAll() else { access.forget(); true }
            viewer
        }
        target?.close()
        return cleared
    }
    @Synchronized fun attach(mode: ProjectionWebSocket.Mode, margin: Int, mediaCard: Boolean, closeSocket: () -> Unit): Viewer? {
        if (!active || viewer != null) return null
        val side = ProjectionResolution.sideMargin(resolution, margin)
        val target = Viewer(++nextId, mode, side, mediaCard && side > 0, closeSocket)
        viewer = target
        TeslaReceiverClient.attachVideo(target)
        return target
    }

    private fun released(target: Viewer) {
        synchronized(this) { if (viewer === target) viewer = null }
        TeslaReceiverClient.detachVideo(target.id)
    }

    @Synchronized fun layoutApplied(data: android.os.Bundle) {
        val margin = data.getInt("sideMargin")
        val current = viewer?.takeIf { it.id == data.getInt("viewerId") && margin == it.margin } ?: return
        if (data.getInt("topMargin") != current.topMargin) return
        if (current.mediaCard && data.containsKey("song")) {
            current.media = org.json.JSONArray().put(data.getString("mediaSource")).put(data.getString("song"))
                .put(data.getString("artist")).put(data.getBoolean("playing")).toString()
        }
        current.appliedMargin = margin
    }

    class Viewer(val id: Int, val mode: ProjectionWebSocket.Mode, val margin: Int, val mediaCard: Boolean,
        private val closeSocket: () -> Unit) : Closeable {
        val topMargin = if (mediaCard) ReceiverBridge.COMPACT_VERTICAL_INSET else 0
        @Volatile var appliedMargin = 0
        @Volatile var media = ""
        private val queue = ArrayBlockingQueue<AvcFragmentMuxer.Segment>(12)
        private val closed = AtomicBoolean(false)
        private var reader: ParcelFileDescriptor? = null
        val isClosed get() = closed.get()

        @Synchronized fun pipe(): ParcelFileDescriptor? {
            if (isClosed || reader != null) return null
            val (input, output) = ParcelFileDescriptor.createPipe()
            reader = input
            thread(name = "Teslink H.264 pipe", isDaemon = true) {
                try {
                    DataInputStream(ParcelFileDescriptor.AutoCloseInputStream(input).buffered()).use { stream ->
                        val muxer = AvcFragmentMuxer(mode == ProjectionWebSocket.Mode.CANVAS)
                        while (!isClosed) {
                            val timestamp = stream.readLong()
                            val width = stream.readUnsignedShort()
                            val height = stream.readUnsignedShort()
                            val length = stream.readInt()
                            if (length !in 1..ReceiverBridge.MAX_ACCESS_UNIT) break
                            val bytes = ByteArray(length)
                            stream.readFully(bytes)
                            // Width zero identifies optional PCM in the negotiated pipe extension.
                            if (width == 0) {
                                if (mode != ProjectionWebSocket.Mode.LEGACY && queue.remainingCapacity() > 5)
                                    muxer.audio(timestamp, height, bytes)?.let { queue.offer(it) }
                                continue
                            }
                            for (segment in muxer.accept(bytes, timestamp, width, height)) {
                                if (!queue.offer(segment)) { close(); break }
                            }
                        }
                    }
                } catch (_: IOException) { }
                finally { close() }
            }
            return output
        }

        fun next() = queue.poll(2, TimeUnit.SECONDS)

        override fun close() {
            if (!closed.compareAndSet(false, true)) return
            try { closeSocket() } catch (_: IOException) { }
            synchronized(this) {
                try { reader?.close() } catch (_: IOException) { }
                reader = null
            }
            queue.clear()
            released(this)
        }
    }
}
