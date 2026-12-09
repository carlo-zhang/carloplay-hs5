package com.shilapi.xcertplay.network

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import android.os.Looper
import android.os.Parcel
import android.util.Log

/**
 * Starts the saved hotspot through the network manager exposed by the Qisi adapter service in the
 * Hongqi HS5 Y22 firmware. No hotspot name, password, band or shutdown state is changed here.
 */
object HongqiHotspotTethering {
    private const val TAG = "DiPlay-Hongqi-Hotspot"
    private val SERVICE = ComponentName(
        "ltd.qisi.adapterservice",
        "ltd.qisi.adapterservice.QISIAdapterService",
    )
    private const val REMOTE_CLIENT = "ltd.qisi.adapterproxy.IVehicleRemoteClienter"
    private const val NETWORK_MANAGER = "ltd.qisi.adapterproxy.ICarNetWorkManager"
    private const val NETWORK_MANAGER_ID = 9
    // Transaction IDs recovered from the HS5 Y22 Qisi ICarNetWorkManager proxy.
    private const val TX_OPEN_WIFI = 4
    private const val TX_OPEN_AP = 6
    private const val TX_IS_AP_ON = 18
    private const val TX_IS_WIFI_OPEN = 21
    private const val CONNECT_TIMEOUT_MILLIS = 2_000L

    private val lock = Object()
    @Volatile private var network: IBinder? = null
    private var bindRequested = false

    private val binderDied = IBinder.DeathRecipient {
        synchronized(lock) {
            network = null
            lock.notifyAll()
        }
        Log.w(TAG, "Qisi network binder died")
    }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, service: IBinder) {
            val manager = queryNetworkBinder(service)
            synchronized(lock) {
                network = manager
                lock.notifyAll()
            }
            runCatching { manager?.linkToDeath(binderDied, 0) }
            Log.i(TAG, if (manager != null) "HS5 network manager connected" else "network binder 9 unavailable")
        }

        override fun onServiceDisconnected(name: ComponentName) = clearBinder()
        override fun onBindingDied(name: ComponentName) = clearBinder()
        override fun onNullBinding(name: ComponentName) = clearBinder()
    }

    fun available(context: Context): Boolean = runCatching {
        context.packageManager.resolveService(Intent().setComponent(SERVICE), 0) != null
    }.getOrDefault(false)

    /** True/false when the Qisi manager answered, or null when this is not the supported firmware. */
    fun isEnabled(context: Context): Boolean? = manager(context)?.let(::isEnabled)

    /** True when the OEM accepted the request, false when it rejected it, null when unavailable. */
    fun enable(context: Context): Boolean? {
        val target = manager(context) ?: return null
        if (isEnabled(target) == true) return true
        return open(target).also { Log.i(TAG, "openAP accepted=$it") }
    }

    /** True/false when the HS5 network manager answered, or null on another platform. */
    fun isWifiEnabled(context: Context): Boolean? = manager(context)?.let(::isWifiEnabled)

    /** Ask the OEM network service to enable the Wi-Fi radio used by Wi-Fi Direct. */
    fun enableWifi(context: Context): Boolean? {
        val target = manager(context) ?: return null
        if (isWifiEnabled(target) == true) return true
        return openWifi(target).also { Log.i(TAG, "openWIFI accepted=$it") }
    }

    private fun manager(context: Context): IBinder? {
        network?.takeIf { it.isBinderAlive }?.let { return it }
        if (!available(context)) return null
        requestBind(context.applicationContext)
        // ServiceConnection is delivered on the main thread. Never block it if a caller happens to
        // ask from there; the normal hotspot controller runs this path on its worker thread.
        if (Looper.myLooper() == Looper.getMainLooper()) return network
        val deadline = System.nanoTime() + CONNECT_TIMEOUT_MILLIS * 1_000_000L
        synchronized(lock) {
            while (network?.isBinderAlive != true) {
                val remaining = (deadline - System.nanoTime()) / 1_000_000L
                if (remaining <= 0) break
                try {
                    lock.wait(remaining)
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    break
                }
            }
            return network?.takeIf { it.isBinderAlive }
        }
    }

    private fun requestBind(context: Context) {
        synchronized(lock) {
            if (bindRequested) return
            bindRequested = true
        }
        val bound = runCatching {
            context.bindService(
                Intent(Intent.ACTION_MAIN).setComponent(SERVICE),
                connection,
                Context.BIND_AUTO_CREATE,
            )
        }.onFailure { Log.w(TAG, "Cannot bind Qisi adapter service", it) }.getOrDefault(false)
        if (!bound) clearBinder(resetBinding = true)
    }

    private fun clearBinder(resetBinding: Boolean = false) {
        synchronized(lock) {
            network = null
            if (resetBinding) bindRequested = false
            lock.notifyAll()
        }
    }

    internal fun queryNetworkBinder(client: IBinder): IBinder? = withParcels { data, reply ->
        data.writeInterfaceToken(REMOTE_CLIENT)
        data.writeInt(NETWORK_MANAGER_ID)
        if (!client.transact(1, data, reply, 0)) return@withParcels null
        reply.readException()
        reply.readStrongBinder()
    }

    internal fun isEnabled(target: IBinder): Boolean? = runCatching {
        withParcels { data, reply ->
            data.writeInterfaceToken(NETWORK_MANAGER)
            if (!target.transact(TX_IS_AP_ON, data, reply, 0)) return@withParcels null
            reply.readException()
            reply.readInt() != 0
        }
    }.onFailure { Log.w(TAG, "isAPOn failed", it) }.getOrNull()

    internal fun open(target: IBinder): Boolean? = runCatching {
        withParcels { data, reply ->
            data.writeInterfaceToken(NETWORK_MANAGER)
            if (!target.transact(TX_OPEN_AP, data, reply, 0)) return@withParcels null
            reply.readException()
            reply.readInt() != 0
        }
    }.onFailure { Log.w(TAG, "openAP failed", it) }.getOrNull()

    internal fun isWifiEnabled(target: IBinder): Boolean? = runCatching {
        withParcels { data, reply ->
            data.writeInterfaceToken(NETWORK_MANAGER)
            if (!target.transact(TX_IS_WIFI_OPEN, data, reply, 0)) return@withParcels null
            reply.readException()
            reply.readInt() != 0
        }
    }.onFailure { Log.w(TAG, "isWiFiOpen failed", it) }.getOrNull()

    internal fun openWifi(target: IBinder): Boolean? = runCatching {
        withParcels { data, reply ->
            data.writeInterfaceToken(NETWORK_MANAGER)
            if (!target.transact(TX_OPEN_WIFI, data, reply, 0)) return@withParcels null
            reply.readException()
            reply.readInt() != 0
        }
    }.onFailure { Log.w(TAG, "openWIFI failed", it) }.getOrNull()

    private inline fun <T> withParcels(block: (Parcel, Parcel) -> T): T {
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        return try { block(data, reply) } finally { reply.recycle(); data.recycle() }
    }
}
