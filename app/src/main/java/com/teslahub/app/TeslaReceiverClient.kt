package com.teslahub.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.RemoteException
import android.os.SystemClock
import org.json.JSONObject

/** Main-thread owner of one bound receiver session. The receiver stops when this binding dies. */
internal object TeslaReceiverClient {
    private val handler = Handler(Looper.getMainLooper())
    private val pendingTouches = java.util.concurrent.atomic.AtomicInteger()
    private var app: Context? = null
    private var service: ServiceConnection? = null
    private var remote: Messenger? = null
    private var stopping = false
    private var startedWhileLocked = false
    private var waitingSince = 0L
    private var reply: Messenger? = null
    private var state = ReceiverBridge.State.STOPPED
    private var units = 0L
    private var frames = 0L
    private var lastFrameAge = -1L
    private var lockedFrames = 0L
    private var displayOffFrames = 0L
    private var lockedDisplayOffFrames = 0L
    private var width = 0
    private var height = 0
    private var keyFrames = 0L
    private var sps = false
    private var pps = false
    private var detail: String? = null
    private var automaticOwner = false
    private var touchEvents = longArrayOf(0, 0, 0, 0)

    val active get() = service != null
    val isStopping get() = stopping
    val streaming get() = state == ReceiverBridge.State.VIDEO && !stopping && detail == null
    val label: String
        get() = detail ?: when (state) {
            ReceiverBridge.State.CONNECTING -> "Starting Android Auto…"
            ReceiverBridge.State.WAITING_FOR_VIDEO -> "Connected · waiting for the first picture"
            ReceiverBridge.State.VIDEO -> "Android Auto is ready"
            ReceiverBridge.State.STOPPING -> "Stopping Tesla projection"
            ReceiverBridge.State.STOPPED -> "Tesla projection stopped"
            ReceiverBridge.State.SETUP_REQUIRED -> "Android Auto setup required · start its developer headunit server"
            ReceiverBridge.State.CONNECTION_LOST -> "Android Auto disconnected"
            ReceiverBridge.State.SESSION_FAILED -> "Android Auto connected but did not provide H.264 video"
        }

    fun diagnostics() = JSONObject().put("state", state.name).put("label", label)
        .put("accessUnits", units).put("videoFrames", frames).put("lastFrameAgeMs", lastFrameAge)
        .put("keyFrames", keyFrames).put("sps", sps).put("pps", pps)
        .put("lockedVideoFrames", lockedFrames).put("displayOffVideoFrames", displayOffFrames)
        .put("lockedDisplayOffVideoFrames", lockedDisplayOffFrames).put("announcedWidth", width).put("announcedHeight", height)
        .put("touchEvents", org.json.JSONArray(touchEvents.asList()))
        .put("startedAutomatically", active && automaticOwner)

    fun compatibleReceiver(context: Context): Boolean =
        context.packageManager.checkSignatures(context.packageName, ReceiverBridge.RECEIVER) == PackageManager.SIGNATURE_MATCH

    fun problem(context: Context, text: String): String {
        detail = text
        DriveEvents.changed(context)
        return text
    }

    fun start(context: Context, automatic: Boolean): String? {
        if (active) {
            if (!automatic) automaticOwner = false
            return null
        }
        val ctx = context.applicationContext
        val packages = ctx.packageManager
        if (!compatibleReceiver(ctx)) return problem(ctx, "The receiver is unavailable. Check your installation.")
        app = ctx
        automaticOwner = automatic
        startedWhileLocked = PhoneUnlockMonitor.locked(ctx)
        detail = null
        units = 0L; frames = 0L; lockedFrames = 0L; displayOffFrames = 0L; keyFrames = 0L
        lastFrameAge = -1L; sps = false; pps = false
        lockedDisplayOffFrames = 0L; width = 0; height = 0
        touchEvents = LongArray(4)
        state = ReceiverBridge.State.CONNECTING
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, binder: IBinder) {
                if (service !== this) return
                remote = Messenger(binder)
                if (stopping) {
                    send(ReceiverBridge.STOP)
                    return
                }
                val resolution = HubPreferences(ctx).projectionResolution
                send(ReceiverBridge.START, resolution)
                if (!stopping && service === this) ProjectionVideo.setActive(true, resolution)
            }
            override fun onServiceDisconnected(name: ComponentName) {
                if (service === this) finish(ReceiverBridge.State.CONNECTION_LOST)
            }
            override fun onNullBinding(name: ComponentName) = onServiceDisconnected(name)
            override fun onBindingDied(name: ComponentName) = onServiceDisconnected(name)
        }
        service = connection
        reply = Messenger(object : Handler(Looper.getMainLooper()) {
            override fun handleMessage(message: Message) {
                if (service === connection && message.what == ReceiverBridge.REPLY &&
                    message.arg1 == ReceiverBridge.VERSION &&
                    packages.getPackagesForUid(message.sendingUid)?.contains(ReceiverBridge.RECEIVER) == true) {
                    receive(message)
                }
            }
        })
        val intent = Intent().setComponent(ComponentName(ReceiverBridge.RECEIVER, ReceiverBridge.SERVICE))
        try {
            // HubService already holds the foreground session. Keep the receiver bound
            // for the drive, including if the browser opens after the phone backgrounds.
            if (!ctx.bindService(intent, connection, Context.BIND_AUTO_CREATE)) {
                finish(ReceiverBridge.State.CONNECTION_LOST)
                return "Unable to connect to the Android Auto receiver"
            }
        } catch (_: RuntimeException) {
            detail = "Android blocked receiver startup · open TeslAA and retry"
            finish(ReceiverBridge.State.CONNECTION_LOST)
            notifyAttention(ctx, label)
            return label
        }
        waitingSince = SystemClock.elapsedRealtime()
        handler.postDelayed(poll, 2_000)
        DriveEvents.changed(ctx)
        return null
    }

    fun stop(automaticOnly: Boolean = false) {
        if (!active || stopping || automaticOnly && !automaticOwner) return
        stopping = true
        ProjectionVideo.setActive(false)
        state = ReceiverBridge.State.STOPPING
        send(ReceiverBridge.STOP)
        app?.let(DriveEvents::changed)
    }

    fun attachVideo(viewer: ProjectionVideo.Viewer) {
        handler.post {
            val pipe = try { viewer.pipe() } catch (_: java.io.IOException) { null }
            if (pipe == null) {
                viewer.close()
                return@post
            }
            try {
                if (!sendMediaCommand(ReceiverBridge.OPEN_VIDEO, viewer.id) {
                    putParcelable("pipe", pipe)
                    putBoolean("pcm", viewer.mode != ProjectionWebSocket.Mode.LEGACY)
                    putInt("sideMargin", viewer.margin)
                    putInt("topMargin", viewer.topMargin)
                }) viewer.close()
            } finally {
                pipe.close()
            }
        }
    }

    fun detachVideo(id: Int) {
        handler.post { sendMediaCommand(ReceiverBridge.CLOSE_VIDEO, id) {} }
    }

    fun sendMediaKey(id: Int, button: Int) {
        handler.post { sendMediaCommand(ReceiverBridge.MEDIA_KEY, id) { putInt("button", button) } }
    }

    fun sendTouch(id: Int, action: Int, x: Int, y: Int) {
        if (pendingTouches.incrementAndGet() > 32) {
            pendingTouches.decrementAndGet()
            ProjectionVideo.disconnect(id)
            return
        }
        handler.post {
            try {
                sendMediaCommand(ReceiverBridge.TOUCH, id) {
                    putInt("action", action); putInt("x", x); putInt("y", y)
                }
            } finally {
                pendingTouches.decrementAndGet()
            }
        }
    }

    private fun sendMediaCommand(command: Int, id: Int, payload: android.os.Bundle.() -> Unit): Boolean {
        val target = remote ?: return false
        if (stopping) return false
        return try {
            target.send(Message.obtain(null, command, ReceiverBridge.VERSION, id).apply {
                replyTo = reply
                data = android.os.Bundle().apply(payload)
            })
            true
        } catch (_: RemoteException) { false }
    }

    private val poll = object : Runnable {
        override fun run() {
            if (!active) return
            if (waitingSince != 0L && SystemClock.elapsedRealtime() - waitingSince >= 12_000) {
                finish(ReceiverBridge.State.CONNECTION_LOST)
                return
            }
            if (remote != null && waitingSince == 0L) send(ReceiverBridge.STATUS)
            handler.postDelayed(this, 2_000)
        }
    }

    private fun send(command: Int, resolution: Int = ProjectionResolution.DEFAULT) {
        val target = remote ?: return
        try {
            target.send(Message.obtain(null, command, ReceiverBridge.VERSION, 0).apply {
                replyTo = reply
                if (command == ReceiverBridge.START) {
                    // SharedPreferences is process-local. Send the committed selection on every start.
                    val prefs = HubPreferences(checkNotNull(app))
                    data.putBoolean("browserAudio", prefs.browserAudio)
                    data.putInt(ReceiverBridge.PROJECTION_DPI, prefs.projectionDpi)
                    data.putInt(ReceiverBridge.PROJECTION_RESOLUTION, resolution)
                }
            })
            waitingSince = SystemClock.elapsedRealtime()
        } catch (_: RemoteException) {
            finish(ReceiverBridge.State.CONNECTION_LOST)
        }
    }

    private fun receive(message: Message) {
        waitingSince = 0L
        val status = ReceiverBridge.State.entries.getOrNull(message.arg2) ?: return
        ProjectionVideo.layoutApplied(message.data)
        units = message.data.getLong("units")
        frames = message.data.getLong("frames")
        keyFrames = message.data.getLong("keyframes")
        lockedFrames = message.data.getLong("lockedFrames")
        displayOffFrames = message.data.getLong("displayOffFrames")
        lockedDisplayOffFrames = message.data.getLong("lockedDisplayOffFrames")
        width = message.data.getInt("width")
        height = message.data.getInt("height")
        lastFrameAge = message.data.getLong("age", -1)
        sps = message.data.getBoolean("sps")
        pps = message.data.getBoolean("pps")
        message.data.getLongArray("touchEvents")?.takeIf { it.size == 4 }?.let { touchEvents = it }
        when (status) {
            ReceiverBridge.State.SETUP_REQUIRED, ReceiverBridge.State.CONNECTION_LOST, ReceiverBridge.State.SESSION_FAILED -> {
                val context = app
                val retryOnUnlock = status == ReceiverBridge.State.SETUP_REQUIRED && !stopping && automaticOwner && startedWhileLocked
                finish(status)
                context?.let {
                    notifyAttention(it, label)
                    if (retryOnUnlock) DriveEvents.engineChanged(it, teslaLockedSetup = true)
                }
            }
            ReceiverBridge.State.STOPPED -> finish(status)
            else -> {
                val enteredVideo = status == ReceiverBridge.State.VIDEO && state != status && !stopping
                if (!stopping) state = status
                app?.let {
                    if (enteredVideo) it.getSystemService(NotificationManager::class.java).cancel(87655)
                    DriveEvents.changed(it)
                }
            }
        }
    }

    private fun finish(status: ReceiverBridge.State) {
        val ctx = app
        val connection = service
        ProjectionVideo.setActive(false)
        service = null
        reply = null
        remote = null
        app = null
        waitingSince = 0L
        stopping = false
        automaticOwner = false
        state = status
        handler.removeCallbacks(poll)
        if (ctx != null && connection != null) {
            try { ctx.unbindService(connection) } catch (_: IllegalArgumentException) { }
            NetworkControl.receiverClosed(ctx, status)
            AndroidAutoController.receiverChanged(ctx)
            DriveEvents.changed(ctx)
        }
    }

    private fun notifyAttention(context: Context, text: String) {
        val manager = context.getSystemService(NotificationManager::class.java)
        val channel = "teslink_receiver_attention"
        manager.createNotificationChannel(NotificationChannel(channel, "Tesla projection setup", NotificationManager.IMPORTANCE_DEFAULT))
        val setup = PendingIntent.getActivity(context, 55, context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return, PendingIntent.FLAG_IMMUTABLE)
        manager.notify(87655, Notification.Builder(context, channel).setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.teslaa_name)).setContentText(text).setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(setup).setAutoCancel(true).build())
    }
}
