package com.shilapi.xcertplay

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.media.AudioManager
import android.os.SystemClock
import android.view.KeyEvent
import android.os.Binder
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Parcel
import android.util.Log
import com.shilapi.xcertplay.airplay.CarPlayMediaButton
import com.shilapi.xcertplay.airplay.CarPlayTelephonyButton
import com.shilapi.xcertplay.orchestration.CarPlayController
import com.shilapi.xcertplay.media.AndroidMediaSink

/**
 * Direct steering-wheel bridge for the Hongqi HS5 Y22 Qisi system service.
 *
 * Unlike Android media-session routing, this is the same hard-key listener used by the factory
 * Carlink application. It is deliberately independent of the firmware media-source whitelist.
 * On non-Qisi systems the explicit service is absent and the bridge remains a no-op.
 */
internal object HongqiWheelControls {
    private const val TAG = "DiPlay-Hongqi-Wheel"
    private val SERVICE = ComponentName(
        "ltd.qisi.systemservice",
        "ltd.qisi.systemservice.QisiSystemService",
    )
    private const val SYSTEM_DESCRIPTOR = "ltd.qisi.systemmanager.ISystemServiceInterface"
    private const val LISTENER_DESCRIPTOR = "ltd.qisi.systemmanager.IHardKeyListener"
    private const val TX_REGISTER = 12
    private const val TX_UNREGISTER = 13
    private const val TX_ON_HARD_KEY = 1

    // Values used by the HS5 Y22 factory Carlink build.
    private const val KEY_PREVIOUS = 0x58
    private const val KEY_NEXT = 0x57
    private const val KEY_PHONE = 0x05
    private const val KEY_VOICE = 0x103
    private const val KEY_MODE = 0x6e
    private val KEYS = intArrayOf(KEY_PREVIOUS, KEY_NEXT, KEY_PHONE, KEY_VOICE, KEY_MODE)

    private const val ACTION_SHORT_PRESS = 0
    private const val ACTION_LONG_PRESS = 1
    private const val ACTION_LONG_PRESS_COMPLETE = 2
    private const val RECONNECT_DELAY_MILLIS = 1_500L

    private val mainHandler = Handler(Looper.getMainLooper())
    @Volatile private var app: Context? = null
    @Volatile private var controller: CarPlayController? = null
    @Volatile private var service: IBinder? = null
    @Volatile private var bound = false
    @Volatile private var registered = false
    private var phoneLongPressHandled = false
    private var phoneKeys = PhoneKeyPolicy()
    private var sink: AndroidMediaSink? = null
    private var diagnosticLog: SessionLogFile? = null

    private val listener = object : Binder() {
        init { attachInterface(null, LISTENER_DESCRIPTOR) }

        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            if (code == INTERFACE_TRANSACTION) {
                reply?.writeString(LISTENER_DESCRIPTOR)
                return true
            }
            if (code != TX_ON_HARD_KEY) return super.onTransact(code, data, reply, flags)
            data.enforceInterface(LISTENER_DESCRIPTOR)
            val keyCode = data.readInt()
            val action = data.readInt()
            val target = controller
            mainHandler.post {
                if (target != null && controller === target) onHardKey(keyCode, action)
            }
            reply?.writeNoException()
            return true
        }
    }

    private val binderDied = IBinder.DeathRecipient {
        Log.w(TAG, "Qisi hard-key binder died")
        service = null
        registered = false
        scheduleReconnect()
    }

    private val connection: ServiceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            mainHandler.removeCallbacks(reconnect)
            service = binder
            runCatching { binder.linkToDeath(binderDied, 0) }
            registered = register(binder)
            AsyncDiagnosticLog.append(diagnosticLog, "Audio: telephony qisi registered=$registered")
            Log.i(TAG, "HS5 hard-key service connected; registered=$registered")
            if (!registered) scheduleReconnect()
        }

        override fun onServiceDisconnected(name: ComponentName) = lostConnection()
        override fun onBindingDied(name: ComponentName) = lostConnection()
        override fun onNullBinding(name: ComponentName) = lostConnection()
    }

    private val reconnect: Runnable = Runnable {
        val context = app ?: return@Runnable
        if (controller == null) return@Runnable
        if (bound) runCatching { context.unbindService(connection) }
        bound = false
        service = null
        registered = false
        bind(context)
    }

    @Synchronized
    fun attach(context: Context, next: CarPlayController, renderer: AndroidMediaSink, log: SessionLogFile?) {
        if (controller !== next) phoneKeys = PhoneKeyPolicy()
        sink = renderer
        diagnosticLog = log
        app = context.applicationContext
        controller = next
        phoneLongPressHandled = false
        if (!bound) bind(requireNotNull(app))
    }

    @Synchronized
    fun detach(expected: CarPlayController?) {
        if (expected == null || controller !== expected) return
        controller = null
        sink = null
        diagnosticLog = null
        phoneLongPressHandled = false
        mainHandler.removeCallbacks(reconnect)
        val context = app
        service?.let { if (registered) unregister(it) }
        registered = false
        service = null
        if (bound && context != null) runCatching { context.unbindService(connection) }
        bound = false
    }

    private fun bind(context: Context) {
        if (controller == null || !available(context)) return
        bound = runCatching {
            context.bindService(
                Intent("android.intent.action.MAIN").setComponent(SERVICE),
                connection,
                Context.BIND_AUTO_CREATE,
            )
        }.onFailure { Log.w(TAG, "Cannot bind HS5 hard-key service", it) }.getOrDefault(false)
        if (!bound) scheduleReconnect()
    }

    private fun available(context: Context): Boolean = runCatching {
        context.packageManager.resolveService(Intent().setComponent(SERVICE), 0) != null
    }.getOrDefault(false)

    private fun lostConnection() {
        service = null
        registered = false
        if (controller != null) scheduleReconnect()
    }

    private fun scheduleReconnect() {
        mainHandler.removeCallbacks(reconnect)
        if (controller != null) mainHandler.postDelayed(reconnect, RECONNECT_DELAY_MILLIS)
    }

    private fun ringing(): Boolean = runCatching {
        app?.getSystemService(AudioManager::class.java)?.mode == AudioManager.MODE_RINGTONE
    }.getOrDefault(false)

    fun onPhoneKey(event: KeyEvent, source: String): Boolean {
        val target = controller ?: return false
        if (event.keyCode != KeyEvent.KEYCODE_HEADSETHOOK &&
            CarPlayTelephonyButton.forKeyCode(event.keyCode) == null) return false
        val selector = phoneKeys.selector(event.keyCode, ringing(), sink?.isTelephonyActive() == true)
            ?: return false
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            return sendPhoneKey(target, selector, source)
        }
        return true
    }

    private fun sendPhoneKey(target: CarPlayController, selector: Int, source: String): Boolean {
        val now = SystemClock.elapsedRealtime()
        val duplicate = phoneKeys.duplicate(now)
        val queued = !duplicate && target.sendTelephonyButton(selector)
        if (queued) phoneKeys.sent(now)
        AsyncDiagnosticLog.append(diagnosticLog, "Audio: telephony key source=$source selector=$selector " +
            "ringing=${ringing()} active=${sink?.isTelephonyActive()} duplicate=$duplicate queued=$queued")
        return duplicate || queued
    }

    private fun onHardKey(keyCode: Int, action: Int) {
        val target = controller ?: return
        val handled = when (action) {
            ACTION_SHORT_PRESS -> when (keyCode) {
                KEY_PREVIOUS -> target.sendMediaButton(CarPlayMediaButton.PREVIOUS)
                KEY_NEXT -> target.sendMediaButton(CarPlayMediaButton.NEXT)
                KEY_PHONE -> {
                    // A ringing iPhone may not have opened its audio stream yet.
                    if (phoneLongPressHandled) true
                    else sendPhoneKey(target, CarPlayTelephonyButton.ANSWER_OR_END, "qisi-short")
                }
                KEY_VOICE -> target.requestSiri()
                KEY_MODE -> true // Keep the factory mode key from producing an unrelated key event.
                else -> false
            }
            ACTION_LONG_PRESS -> when (keyCode) {
                KEY_PHONE -> if (!phoneLongPressHandled) {
                    phoneLongPressHandled = true
                    sendPhoneKey(target, CarPlayTelephonyButton.HANG_UP, "qisi-long")
                } else true
                KEY_VOICE -> target.requestSiri()
                else -> false
            }
            ACTION_LONG_PRESS_COMPLETE -> {
                if (keyCode == KEY_PHONE) phoneLongPressHandled = false
                keyCode == KEY_PHONE || keyCode == KEY_VOICE
            }
            else -> false
        }
        Log.d(TAG, "hard key code=$keyCode action=$action handled=$handled")
    }

    private fun register(target: IBinder): Boolean = transact(target, TX_REGISTER) { data ->
        data.writeString(requireNotNull(app).packageName)
        data.writeString(Application.getProcessName())
        data.writeIntArray(KEYS)
        data.writeInt(0) // Temporary registration, removed when CarloCar disconnects.
        data.writeStrongBinder(listener)
    }

    private fun unregister(target: IBinder): Boolean = transact(target, TX_UNREGISTER) { data ->
        data.writeString(requireNotNull(app).packageName)
        data.writeString(Application.getProcessName())
        data.writeInt(0)
        data.writeIntArray(KEYS)
        data.writeStrongBinder(listener)
    }

    private fun transact(target: IBinder, code: Int, write: (Parcel) -> Unit): Boolean = runCatching {
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        try {
            data.writeInterfaceToken(SYSTEM_DESCRIPTOR)
            write(data)
            if (!target.transact(code, data, reply, 0)) return@runCatching false
            reply.readException()
            true
        } finally {
            reply.recycle()
            data.recycle()
        }
    }.onFailure { Log.w(TAG, "hard-key transaction $code failed", it) }.getOrDefault(false)
}

/** All sources dispatch on the main looper. The dedicated phone key also works before audio starts. */
internal class PhoneKeyPolicy {
    private var lastSentMs: Long? = null

    fun selector(code: Int, ringing: Boolean, active: Boolean): Int? =
        if (code == KeyEvent.KEYCODE_HEADSETHOOK && (ringing || active)) CarPlayTelephonyButton.ANSWER_OR_END
        else CarPlayTelephonyButton.forKeyCode(code)

    fun duplicate(nowMs: Long): Boolean = lastSentMs?.let { nowMs - it in 0L until 350L } ?: false

    fun sent(nowMs: Long) { lastSentMs = nowMs }
}
