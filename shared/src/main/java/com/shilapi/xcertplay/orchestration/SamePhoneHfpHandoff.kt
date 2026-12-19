package com.shilapi.xcertplay.orchestration

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothProfile
import android.content.Context
import java.util.concurrent.atomic.AtomicBoolean

/** Temporarily yields the selected iPhone's factory HFP call profile to CarPlay. */
internal class SamePhoneHfpHandoff(
    context: Context,
    private val adapter: BluetoothAdapter?,
    private val log: (String) -> Unit,
) {
    companion object {
        // Automotive head units use the hidden HFP client profile for phone calls.
        private const val HFP_CLIENT_PROFILE = 16
        private const val PREFS = "carlo_hfp_handoff"
        private const val KEY_PENDING = "pending"
        private const val KEY_ADDRESS = "address"
    }

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val handoffInFlight = AtomicBoolean(false)
    private val restoreInFlight = AtomicBoolean(false)

    @Volatile private var restoreRequested = false

    fun handoff(device: BluetoothDevice, recheck: Boolean = false) {
        val address = runCatching { device.address }.getOrNull() ?: return
        if (adapter == null || restoreInFlight.get()) return
        val pending = prefs.getBoolean(KEY_PENDING, false)
        if (!FactoryAudioProfile.shouldRequest(pending, prefs.getString(KEY_ADDRESS, null) == address, recheck)) return
        if (!handoffInFlight.compareAndSet(false, true)) return

        restoreRequested = false
        // Preserve the original restore obligation across automatic OEM reconnections.
        if (!pending) prefs.edit().putBoolean(KEY_PENDING, true).putString(KEY_ADDRESS, address).apply()
        requestProfile(
            device = device,
            methodName = "disconnect",
            inFlight = handoffInFlight,
            checkConnected = recheck,
            onAlreadyDisconnected = {
                if (!pending) prefs.edit().remove(KEY_PENDING).remove(KEY_ADDRESS).apply()
            },
            onSuccess = { log("same-phone HFP call profile handed off to CarPlay") },
            onFailure = {
                if (!pending) prefs.edit().remove(KEY_PENDING).remove(KEY_ADDRESS).apply()
                log("same-phone HFP handoff unavailable; factory call overlay may remain")
            },
            onComplete = {
                if (restoreRequested) restore(device)
            },
        )
    }

    fun restore(device: BluetoothDevice? = null) {
        val currentAdapter = adapter ?: return
        if (!prefs.getBoolean(KEY_PENDING, false)) return

        restoreRequested = true
        if (handoffInFlight.get()) return

        val address = prefs.getString(KEY_ADDRESS, null) ?: return
        val suppliedAddress = runCatching { device?.address }.getOrNull()
        val target =
            if (device != null && suppliedAddress == address) {
                device
            } else {
                runCatching { currentAdapter.getRemoteDevice(address) }.getOrNull() ?: return
            }

        if (!restoreInFlight.compareAndSet(false, true)) return
        requestProfile(
            device = target,
            methodName = "connect",
            inFlight = restoreInFlight,
            onSuccess = {
                prefs.edit().remove(KEY_PENDING).remove(KEY_ADDRESS).apply()
                restoreRequested = false
                log("same-phone HFP call profile returned to factory Bluetooth")
            },
            onFailure = { log("same-phone HFP restore deferred") },
        )
    }

    private fun requestProfile(
        device: BluetoothDevice,
        methodName: String,
        inFlight: AtomicBoolean,
        onSuccess: () -> Unit,
        onFailure: () -> Unit,
        checkConnected: Boolean = false,
        onAlreadyDisconnected: () -> Unit = {},
        onComplete: () -> Unit = {},
    ) {
        val finished = AtomicBoolean(false)
        fun finish() {
            if (!finished.compareAndSet(false, true)) return
            inFlight.set(false)
            onComplete()
        }

        val listener = object : BluetoothProfile.ServiceListener {
            override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                try {
                    if (finished.get()) return
                    if (checkConnected && (restoreRequested || proxy.getConnectionState(device) != BluetoothProfile.STATE_CONNECTED)) {
                        // A call can also arrive with the factory profile already disconnected.
                        onAlreadyDisconnected()
                        return
                    }
                    if (invokeDeviceMethod(proxy, methodName, device)) {
                        onSuccess()
                    } else {
                        onFailure()
                    }
                } catch (_: ReflectiveOperationException) {
                    onFailure()
                } catch (_: SecurityException) {
                    onFailure()
                } catch (_: RuntimeException) {
                    onFailure()
                } finally {
                    runCatching { adapter?.closeProfileProxy(HFP_CLIENT_PROFILE, proxy) }
                    finish()
                }
            }

            override fun onServiceDisconnected(profile: Int) {
                if (!finished.get()) onFailure()
                finish()
            }
        }

        val accepted = try {
            adapter?.getProfileProxy(appContext, listener, HFP_CLIENT_PROFILE) == true
        } catch (_: SecurityException) {
            false
        } catch (_: RuntimeException) {
            false
        }
        if (!accepted) {
            onFailure()
            finish()
        }
    }

    private fun invokeDeviceMethod(
        proxy: BluetoothProfile,
        methodName: String,
        device: BluetoothDevice,
    ): Boolean {
        fun matches(method: java.lang.reflect.Method): Boolean =
            method.name == methodName &&
                method.parameterTypes.size == 1 &&
                BluetoothDevice::class.java.isAssignableFrom(method.parameterTypes[0])

        val method =
            proxy.javaClass.methods.firstOrNull(::matches)
                ?: proxy.javaClass.declaredMethods.firstOrNull(::matches)?.also {
                    it.isAccessible = true
                }
                ?: return false
        return method.invoke(proxy, device) as? Boolean == true
    }
}
