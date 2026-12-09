package com.shilapi.xcertplay.hud

import android.app.Presentation
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.graphics.Point
import android.hardware.display.DisplayManager
import android.os.Binder
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Parcel
import android.provider.Settings
import android.util.Log
import android.view.Display
import android.view.WindowManager
import com.shilapi.xcertplay.iap2.wire.Iap2Frame
import java.util.WeakHashMap

/**
 * Best-effort adapter for the Qisi HUD service shipped in Hongqi HS5 (Y22) firmware.
 *
 * The service is optional: on other cars this object never binds and all calls are no-ops.  The
 * protocol constants below were recovered from QisiAdapterProxy/ICarHUDManager in HS5 firmware
 * 250626. Keeping the OEM transport in one file makes firmware-specific changes easy to audit.
 */
object HongqiHudBridge {
    private const val TAG = "DiPlay-Hongqi-HUD"
    private val SERVICE = ComponentName(
        "ltd.qisi.adapterservice",
        "ltd.qisi.adapterservice.QISIAdapterService",
    )
    private val HONGQI_PACKAGES = listOf(
        "ltd.qisi.adapterservice",
        "ltd.qisi.settings",
        "ltd.qisi.navi",
        "ltd.qisi.androidauto",
    )
    private const val REMOTE_CLIENT = "ltd.qisi.adapterproxy.IVehicleRemoteClienter"
    private const val HUD_MANAGER = "ltd.qisi.adapterproxy.ICarHUDManager"
    private const val INSTRUMENT_MANAGER = "ltd.qisi.adapterproxy.ICarInstrumentRelatedManager"
    private const val SYSTEM_CONTROL_MANAGER = "ltd.qisi.adapterproxy.ICarSystemControlManager"
    private const val VEHICLE_STATE_MANAGER = "ltd.qisi.adapterproxy.ICarVehicleStateManager"
    private const val AMBIENT_LIGHT_MANAGER = "ltd.qisi.adapterproxy.ICarALCUManager"
    private const val HUD_MANAGER_ID = 23
    private const val INSTRUMENT_MANAGER_ID = 8
    private const val SYSTEM_CONTROL_MANAGER_ID = 13
    private const val VEHICLE_STATE_MANAGER_ID = 15
    private const val MANAGER_SCAN_MAX = 64

    // Calls used by the working FAW MEDIA32/NAVI29 builds. The distance call is a pair:
    // 0=immediate, 1=metres, 2=hundreds of metres, 3=kilometres.
    private const val TX_HUD_DIRECTION = 5
    private const val TX_HUD_ROUNDABOUT_EXIT = 6
    private const val TX_HUD_DISTANCE = 70

    // The FAW UI35 build uses these two managers to switch the factory cluster between its normal
    // screen and the CarPlay instrument stream. Keep this separate from the HUD transactions: HS5
    // firmware variants may expose the HUD without exposing full-map projection.
    private const val TX_INSTRUMENT_FULL_MAP = 5
    private const val TX_INSTRUMENT_MODE = 10
    private const val TX_SYSTEM_CLUSTER_MAP = 69
    private const val TX_SYSTEM_REGISTER_LISTENER = 64
    private const val TX_SYSTEM_UNREGISTER_LISTENER = 65
    // Read-only getters recovered from the HS5 Y22 Qisi adapter interfaces. These transactions
    // never write vehicle state; they are used only by the diagnostic report.
    private const val TX_HUD_CAR_SPEED = 23
    private const val TX_VEHICLE_SENSOR_TYPE_GEAR = 6
    private const val TX_VEHICLE_CAR_SPEED = 7
    private const val TX_POSITION_LIGHT_STATUS = 19
    private const val TX_AMBIENT_SET_MUSIC_MODE = 5
    private const val TX_AMBIENT_GET_MUSIC_MODE = 6
    private const val TX_AMBIENT_SET_HEAD_UNIT_MUSIC_STATE = 13

    private val route = BydHudRouteState()
    @Volatile private var app: Context? = null
    @Volatile private var remoteClient: IBinder? = null
    @Volatile private var hud: IBinder? = null
    @Volatile private var instrument: IBinder? = null
    @Volatile private var systemControl: IBinder? = null
    @Volatile private var vehicleState: IBinder? = null
    @Volatile private var ambientLight: IBinder? = null
    @Volatile private var bound = false
    @Volatile private var clusterMapShown = false
    @Volatile private var clusterStreamReady = false
    @Volatile private var instrumentMusicActive = false
    @Volatile private var ambientPlaybackRequested = false
    @Volatile private var factoryInstrumentReturnListener: (() -> Unit)? = null
    private var clusterMapActive = false
    private var ambientOriginalMusicMode: Boolean? = null
    private var ambientMusicActive = false
    private var factoryListener: HongqiFactoryInstrumentExitListener? = null
    private var factoryListenerTarget: IBinder? = null
    private var last: BydClusterFrame? = null
    private val windows = WeakHashMap<Presentation, Boolean>()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val reconnect = Runnable {
        val context = app ?: return@Runnable
        if (bound) runCatching { context.unbindService(connection) }
        bound = false
        remoteClient = null
        hud = null
        instrument = null
        systemControl = null
        vehicleState = null
        resetAmbientManager()
        dropFactoryInstrumentListener(unregister = false)
        clusterMapActive = false
        initialize(context)
    }
    private val binderDied = IBinder.DeathRecipient {
        Log.w(TAG, "Qisi adapter binder died; scheduling reconnect")
        scheduleReconnect()
    }

    private val connection: ServiceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, service: IBinder) {
            mainHandler.removeCallbacks(reconnect)
            remoteClient = service
            hud = queryManagerBinder(service, HUD_MANAGER_ID, HUD_MANAGER)
            instrument = queryManagerBinder(service, INSTRUMENT_MANAGER_ID, INSTRUMENT_MANAGER)
            systemControl = queryManagerBinder(service, SYSTEM_CONTROL_MANAGER_ID, SYSTEM_CONTROL_MANAGER)
            vehicleState = queryManagerBinder(service, VEHICLE_STATE_MANAGER_ID, VEHICLE_STATE_MANAGER)
            ambientLight = findManagerBinder(service, AMBIENT_LIGHT_MANAGER)
            runCatching { service.linkToDeath(binderDied, 0) }
            runCatching { hud?.linkToDeath(binderDied, 0) }
            runCatching { instrument?.linkToDeath(binderDied, 0) }
            runCatching { systemControl?.linkToDeath(binderDied, 0) }
            runCatching { vehicleState?.linkToDeath(binderDied, 0) }
            runCatching { ambientLight?.linkToDeath(binderDied, 0) }
            Log.i(
                TAG,
                "HS5 navigation modules hud=${hud != null} instrument=${instrument != null} " +
                    "control=${systemControl != null} lights=${vehicleState != null} " +
                    "ambient=${ambientLight != null}",
            )
            if (hud == null && instrument == null) scheduleReconnect()
            registerFactoryInstrumentListener()
            last?.let { frame ->
                if (app?.let(BydOutputSettings::hongqiHud) == true) publish(frame)
            }
            applyClusterMapState()
            applyMusicReactiveAmbientState()
        }

        override fun onServiceDisconnected(name: ComponentName) {
            remoteClient = null
            hud = null
            instrument = null
            systemControl = null
            vehicleState = null
            resetAmbientManager()
            dropFactoryInstrumentListener(unregister = false)
            clusterMapActive = false
            scheduleReconnect()
        }

        override fun onBindingDied(name: ComponentName) {
            remoteClient = null
            hud = null
            instrument = null
            systemControl = null
            vehicleState = null
            resetAmbientManager()
            dropFactoryInstrumentListener(unregister = false)
            clusterMapActive = false
            scheduleReconnect()
        }

        override fun onNullBinding(name: ComponentName) = scheduleReconnect()
    }

    private fun scheduleReconnect() {
        mainHandler.removeCallbacks(reconnect)
        mainHandler.postDelayed(reconnect, RECONNECT_DELAY_MILLIS)
    }

    fun available(context: Context): Boolean {
        val manager = context.packageManager
        if (runCatching { manager.resolveService(Intent().setComponent(SERVICE), 0) != null }
                .getOrDefault(false)) return true
        // Some HS5 Android 9 builds hide the exported service from resolveService even though an
        // explicit bind works. Treat the factory Qisi stack as the capability marker.
        return HONGQI_PACKAGES.any { packageName ->
            runCatching { manager.getApplicationInfo(packageName, 0) }.isSuccess
        }
    }

    /** HS5 Y22 exposes the instrument video plane as this non-default presentation display. */
    fun findDisplay(context: Context): Display? {
        if (!available(context) || !Settings.canDrawOverlays(context)) return null
        val manager = context.getSystemService(DisplayManager::class.java) ?: return null
        return manager.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION).firstOrNull { display ->
            val size = Point().also {
                @Suppress("DEPRECATION")
                display.getRealSize(it)
            }
            display.isValid && display.displayId != Display.DEFAULT_DISPLAY &&
                display.name == "Cluster-Display" && size.x == 1920 && size.y == 720
        }
    }

    /** The factory display only accepts an application-overlay presentation on Android 9. */
    fun preparePresentation(presentation: Presentation) {
        if (!available(presentation.context)) return
        initialize(presentation.context)
        presentation.window?.apply {
            setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
            addFlags(
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            )
        }
        synchronized(windows) { windows[presentation] = false }
        setWindowVisible(presentation, false)
    }

    fun streamActive(presentation: Presentation, active: Boolean) {
        synchronized(windows) {
            if (windows.containsKey(presentation)) windows[presentation] = active
            clusterStreamReady = windows.any { (window, ready) -> ready && window.isShowing }
        }
        updateWindows()
        mainHandler.post(::applyClusterMapState)
    }

    fun presentationStopped(presentation: Presentation) {
        setWindowVisible(presentation, false)
        synchronized(windows) {
            windows.remove(presentation)
            clusterStreamReady = windows.any { (window, ready) -> ready && window.isShowing }
        }
        mainHandler.post(::applyClusterMapState)
    }

    fun initialize(context: Context) {
        val application = context.applicationContext
        app = application
        if (bound || !available(application)) return
        bound = runCatching {
            application.bindService(Intent("android.intent.action.MAIN").setComponent(SERVICE), connection, Context.BIND_AUTO_CREATE)
        }.onFailure { Log.w(TAG, "Cannot bind Qisi adapter service", it) }.getOrDefault(false)
        if (!bound) scheduleReconnect()
    }

    /** Returns the HS5 exterior/position-light state, or null until the OEM service is ready. */
    fun positionLightsOn(context: Context): Boolean? {
        initialize(context)
        val target = vehicleState?.takeIf(IBinder::isBinderAlive) ?: return null
        return positionLightOn(
            transact(target, VEHICLE_STATE_MANAGER, TX_POSITION_LIGHT_STATUS) {},
        )
    }

    /**
     * Takes a one-shot, read-only snapshot from the Hongqi/Qisi vehicle service.
     *
     * The values are deliberately reported as raw integers until they have been correlated with
     * the physical cluster on a real HS5. This avoids silently applying another model's units or
     * gear enumeration. Reopen the report once if the first call only started the async bind.
     */
    fun readOnlyVehicleDiagnosticReport(context: Context): String {
        initialize(context)
        val remoteTarget = remoteClient?.takeIf(IBinder::isBinderAlive)
        val hudTarget = hud?.takeIf(IBinder::isBinderAlive)
        val stateTarget = vehicleState?.takeIf(IBinder::isBinderAlive)
        fun value(target: IBinder?, descriptor: String, code: Int): String = when {
            target == null && bound -> "pending (reopen report after Qisi bind completes)"
            target == null -> "unavailable"
            else -> transact(target, descriptor, code) {}?.toString()
                ?: "blocked-or-not-supported"
        }
        return buildString {
            appendLine("servicePresent=${available(context)} bindRequested=$bound")
            appendLine("remoteClientAlive=${remoteTarget != null}")
            appendLine("hudManagerAlive=${hudTarget != null}")
            appendLine("vehicleStateManagerAlive=${stateTarget != null}")
            appendLine("hudCarSpeedRaw=${value(hudTarget, HUD_MANAGER, TX_HUD_CAR_SPEED)}")
            appendLine(
                "vehicleCarSpeedRaw=${value(stateTarget, VEHICLE_STATE_MANAGER, TX_VEHICLE_CAR_SPEED)}",
            )
            appendLine(
                "sensorTypeGearRaw=${value(stateTarget, VEHICLE_STATE_MANAGER, TX_VEHICLE_SENSOR_TYPE_GEAR)}",
            )
            appendLine(
                "positionLightsRaw=${value(stateTarget, VEHICLE_STATE_MANAGER, TX_POSITION_LIGHT_STATUS)}",
            )
        }.trimEnd()
    }

    /** Firmware values other than the two documented states are treated as unavailable. */
    internal fun positionLightOn(raw: Int?): Boolean? = when (raw) {
        0 -> false
        1 -> true
        else -> null
    }

    fun onFrame(frame: Iap2Frame) {
        val change = route.accept(frame.messageId, frame.payload)
        if (change == BydHudRouteChange.NONE) return
        val next = route.currentApple()?.let { BydClusterFrame.from(it) }
        last = next
        if (next == null) {
            clearHud()
        } else if (app?.let(BydOutputSettings::hongqiHud) == true) {
            publish(next)
        } else {
            clearHud()
        }
        mainHandler.post(::updateWindows)
        applyClusterMapState()
    }

    private fun publish(frame: BydClusterFrame) {
        applyClusterMapState()
        val target = hud ?: return
        val icon = frame.icon.takeIf { it in 0..31 } ?: 0
        val exit = frame.roundaboutExit.takeIf { it in 0..16 } ?: 0
        val distance = nativeDistance(frame.distanceMeters)
        transactInt(target, TX_HUD_DIRECTION, icon)
        transactInts(target, HUD_MANAGER, TX_HUD_DISTANCE, distance.first, distance.second)
        transactInt(target, TX_HUD_ROUNDABOUT_EXIT, exit)
        mainHandler.post(::updateWindows)
    }

    fun clear() {
        last = null
        route.clear()
        clearHud()
        mainHandler.post(::updateWindows)
        applyClusterMapState()
    }

    private fun clearHud() {
        hud?.let {
            transactInt(it, TX_HUD_DIRECTION, 0)
            transactInts(it, HUD_MANAGER, TX_HUD_DISTANCE, 0, 0)
            transactInt(it, TX_HUD_ROUNDABOUT_EXIT, 0)
        }
    }

    /** Apply the independent factory-HUD switch without disturbing the instrument map route. */
    fun hudSettingChanged(enabled: Boolean) {
        val frame = last
        if (enabled && frame != null) publish(frame) else clearHud()
    }

    /** Music text is rendered by CarloCar, so it can keep the projection plane alive without a route. */
    fun setInstrumentMusicActive(active: Boolean) {
        if (instrumentMusicActive == active) return
        instrumentMusicActive = active
        mainHandler.post(::updateWindows)
        mainHandler.post(::applyClusterMapState)
    }

    /**
     * Lets the factory ALCU perform its own music animation while CarPlay media is audible.
     * CarloCar only switches the OEM mode; it never writes colour or CAN frames directly.
     */
    fun setMusicReactivePlaybackState(context: Context, active: Boolean) {
        app = context.applicationContext
        ambientPlaybackRequested = active
        initialize(context)
        mainHandler.post(::applyMusicReactiveAmbientState)
    }

    fun musicReactiveAmbientSettingChanged(context: Context) {
        app = context.applicationContext
        initialize(context)
        mainHandler.post(::applyMusicReactiveAmbientState)
    }

    /** Called by the cluster presentation owner; route state is checked again before switching. */
    fun setClusterMapShown(shown: Boolean) {
        clusterMapShown = shown
        updateWindows()
        mainHandler.post(::applyClusterMapState)
    }

    /**
     * HS5 reports a driver-initiated return to the stock instrument screen as `HardKeyQuit`.
     * Keep this callback optional so non-Hongqi builds never retain an Activity through the bridge.
     */
    fun setFactoryInstrumentReturnListener(listener: (() -> Unit)?) {
        factoryInstrumentReturnListener = listener
        mainHandler.post {
            if (listener == null) dropFactoryInstrumentListener(unregister = true)
            else registerFactoryInstrumentListener()
        }
    }

    private fun registerFactoryInstrumentListener() {
        if (factoryInstrumentReturnListener == null) return
        val target = systemControl ?: return
        if (factoryListener != null && factoryListenerTarget === target) return
        dropFactoryInstrumentListener(unregister = true)
        val listener = HongqiFactoryInstrumentExitListener { source ->
            mainHandler.post {
                if (factoryListener !== source) return@post
                val wasShown = clusterMapShown || clusterMapActive
                clusterMapShown = false
                updateWindows()
                applyClusterMapState()
                if (wasShown) {
                    Log.i(TAG, "Factory instrument return: map hidden")
                    factoryInstrumentReturnListener?.invoke()
                }
            }
        }
        if (transactFactoryListener(target, TX_SYSTEM_REGISTER_LISTENER, listener)) {
            factoryListener = listener
            factoryListenerTarget = target
            Log.i(TAG, "Factory instrument exit listener registered")
        } else {
            Log.w(TAG, "Factory instrument exit listener unavailable")
        }
    }

    private fun dropFactoryInstrumentListener(unregister: Boolean) {
        val listener = factoryListener
        val target = factoryListenerTarget
        factoryListener = null
        factoryListenerTarget = null
        if (unregister && listener != null && target != null) {
            if (!transactFactoryListener(target, TX_SYSTEM_UNREGISTER_LISTENER, listener)) {
                Log.w(TAG, "Factory instrument exit listener release unavailable")
            }
        }
    }

    private fun transactFactoryListener(target: IBinder, code: Int, listener: IBinder): Boolean =
        runCatching {
            withParcels { data, reply ->
                data.writeInterfaceToken(SYSTEM_CONTROL_MANAGER)
                data.writeStrongBinder(listener)
                if (!target.transact(code, data, reply, 0)) return@withParcels false
                reply.readException()
                true
            }
        }.onFailure { Log.w(TAG, "Factory instrument listener transaction $code failed", it) }
            .getOrDefault(false)

    private fun updateWindows() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post(::updateWindows)
            return
        }
        // Stream 111 changes from turn guidance to a cruising map when the route ends. Its video
        // readiness, not the presence of a next maneuver, owns the projection lifetime.
        val contentReady = clusterStreamReady || instrumentMusicActive
        val visible = mapInterfacesReady() && clusterMapShown && contentReady
        synchronized(windows) {
            windows.forEach { (presentation, ready) ->
                setWindowVisible(
                    presentation,
                    visible && (ready || instrumentMusicActive) && presentation.isShowing,
                )
            }
        }
    }

    private fun setWindowVisible(presentation: Presentation, visible: Boolean) {
        presentation.window?.let { window ->
            val alpha = if (visible) 1f else 0f
            if (window.attributes.alpha != alpha) {
                window.attributes = window.attributes.apply { this.alpha = alpha }
            }
        }
    }

    private fun mapInterfacesReady(): Boolean = instrument != null && systemControl != null

    @Synchronized
    private fun applyClusterMapState() {
        val context = app
        val shouldShow = clusterMapShown &&
            (clusterStreamReady || instrumentMusicActive) && context != null
        if (shouldShow == clusterMapActive) return
        val instrumentTarget = instrument ?: return
        val controlTarget = systemControl ?: return
        val accepted = if (shouldShow) {
            // UI35 sequence: prepare the full-map layer, select the projection source, ask the
            // cluster controller to expose it, then make that layer visible.
            transactInts(instrumentTarget, INSTRUMENT_MANAGER, TX_INSTRUMENT_FULL_MAP, 1) &&
                setInstrumentMode(instrumentTarget, 2) &&
                transactInts(controlTarget, SYSTEM_CONTROL_MANAGER, TX_SYSTEM_CLUSTER_MAP, 1, 0) &&
                setInstrumentMode(instrumentTarget, 4)
        } else {
            val hidden = setInstrumentMode(instrumentTarget, 0)
            val released = transactInts(
                controlTarget,
                SYSTEM_CONTROL_MANAGER,
                TX_SYSTEM_CLUSTER_MAP,
                0,
                0,
            )
            val fullMapOff = transactInts(
                instrumentTarget,
                INSTRUMENT_MANAGER,
                TX_INSTRUMENT_FULL_MAP,
                0,
            )
            hidden && released && fullMapOff
        }
        if (accepted) {
            clusterMapActive = shouldShow
            Log.i(TAG, "HS5 instrument map active=$clusterMapActive")
            mainHandler.post(::updateWindows)
        }
    }

    private fun resetAmbientManager() {
        ambientLight = null
        ambientMusicActive = false
        ambientOriginalMusicMode = null
    }

    @Synchronized
    private fun applyMusicReactiveAmbientState() {
        val context = app ?: return
        val target = ambientLight?.takeIf(IBinder::isBinderAlive) ?: return
        val shouldEnable =
            BydOutputSettings.hongqiMusicReactiveAmbient(context) && ambientPlaybackRequested

        if (shouldEnable) {
            if (ambientMusicActive) return
            if (ambientOriginalMusicMode == null) {
                ambientOriginalMusicMode = transact(
                    target,
                    AMBIENT_LIGHT_MANAGER,
                    TX_AMBIENT_GET_MUSIC_MODE,
                ) {}?.takeIf { it >= 0 }?.let { it != 0 }
            }
            val modeResult = transact(
                target,
                AMBIENT_LIGHT_MANAGER,
                TX_AMBIENT_SET_MUSIC_MODE,
            ) { writeInt(1) }
            val stateResult = transact(
                target,
                AMBIENT_LIGHT_MANAGER,
                TX_AMBIENT_SET_HEAD_UNIT_MUSIC_STATE,
            ) { writeInt(1) }
            if (modeResult != null && modeResult >= 0 &&
                stateResult != null && stateResult >= 0
            ) {
                ambientMusicActive = true
                Log.i(TAG, "HS5 music-reactive ambient lighting enabled")
            } else {
                transact(
                    target,
                    AMBIENT_LIGHT_MANAGER,
                    TX_AMBIENT_SET_HEAD_UNIT_MUSIC_STATE,
                ) { writeInt(0) }
                val restore = ambientOriginalMusicMode == true
                transact(
                    target,
                    AMBIENT_LIGHT_MANAGER,
                    TX_AMBIENT_SET_MUSIC_MODE,
                ) { writeInt(if (restore) 1 else 0) }
                ambientOriginalMusicMode = null
                Log.w(TAG, "HS5 music-reactive ambient lighting command rejected")
            }
        } else if (ambientMusicActive || ambientOriginalMusicMode != null) {
            transact(
                target,
                AMBIENT_LIGHT_MANAGER,
                TX_AMBIENT_SET_HEAD_UNIT_MUSIC_STATE,
            ) { writeInt(0) }
            val restore = ambientOriginalMusicMode == true
            transact(
                target,
                AMBIENT_LIGHT_MANAGER,
                TX_AMBIENT_SET_MUSIC_MODE,
            ) { writeInt(if (restore) 1 else 0) }
            ambientMusicActive = false
            ambientOriginalMusicMode = null
            Log.i(TAG, "HS5 music-reactive ambient lighting restored")
        }
    }

    internal fun nativeDistance(meters: Int): Pair<Int, Int> = when {
        meters < 15 -> 0 to 0
        meters < 1_000 -> 1 to meters
        meters < 10_000 -> 2 to meters / 100
        else -> 3 to meters / 1_000
    }

    private fun setInstrumentMode(target: IBinder, mode: Int): Boolean =
        transactInts(target, INSTRUMENT_MANAGER, TX_INSTRUMENT_MODE, 1, 0, mode)

    private fun queryManagerBinder(client: IBinder, id: Int, descriptor: String): IBinder? =
        runCatching {
            queryManagerBinderUnchecked(client, id)?.takeIf {
                it.interfaceDescriptor == descriptor
            }
        }.getOrNull()

    private fun queryManagerBinderUnchecked(client: IBinder, id: Int): IBinder? =
        withParcels { data, reply ->
            data.writeInterfaceToken(REMOTE_CLIENT)
            data.writeInt(id)
            if (!client.transact(1, data, reply, 0)) return@withParcels null
            reply.readException()
            reply.readStrongBinder()
        }

    private fun findManagerBinder(client: IBinder, descriptor: String): IBinder? {
        for (id in 0..MANAGER_SCAN_MAX) {
            queryManagerBinder(client, id, descriptor)?.let { return it }
        }
        return null
    }

    private fun transactInt(target: IBinder, code: Int, value: Int): Int? =
        transact(target, code) { writeInt(value) }

    private fun transactString(target: IBinder, code: Int, value: String): Int? =
        transact(target, code) { writeString(value) }

    private fun transactInts(target: IBinder, descriptor: String, code: Int, vararg values: Int): Boolean =
        transact(target, descriptor, code) { values.forEach(::writeInt) }?.let { it >= 0 } == true

    private fun transact(target: IBinder, code: Int, write: Parcel.() -> Unit): Int? =
        transact(target, HUD_MANAGER, code, write)

    private fun transact(
        target: IBinder,
        descriptor: String,
        code: Int,
        write: Parcel.() -> Unit,
    ): Int? =
        runCatching {
            withParcels { data, reply ->
                data.writeInterfaceToken(descriptor)
                data.write()
                if (!target.transact(code, data, reply, 0)) return@withParcels null
                reply.readException()
                reply.readInt()
            }
        }.onFailure { Log.w(TAG, "$descriptor transaction $code failed", it) }.getOrNull()

    private inline fun <T> withParcels(block: (Parcel, Parcel) -> T): T {
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        return try { block(data, reply) } finally { reply.recycle(); data.recycle() }
    }

    private const val RECONNECT_DELAY_MILLIS = 2_000L
}

/** Binder callback implemented by Qisi's IVehicleSystemControlListener. */
internal class HongqiFactoryInstrumentExitListener(
    private val onExit: (HongqiFactoryInstrumentExitListener) -> Unit,
) : Binder() {
    override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
        if (code == INTERFACE_TRANSACTION) {
            reply?.writeString(DESCRIPTOR)
            return true
        }
        if (code !in 1..MAX_TRANSACTION_ID) return super.onTransact(code, data, reply, flags)
        data.enforceInterface(DESCRIPTOR)
        if (code == TX_INSTRUMENT_EVENT && data.readString() == HARD_KEY_QUIT) onExit(this)
        reply?.writeNoException()
        return true
    }

    companion object {
        internal const val DESCRIPTOR =
            "ltd.qisi.adapterproxy.listener.IVehicleSystemControlListener"
        internal const val TX_INSTRUMENT_EVENT = 15
        private const val MAX_TRANSACTION_ID = 29
        private const val HARD_KEY_QUIT = "HardKeyQuit"
    }
}
