package com.shilapi.xcertplay

import android.content.Context
import com.shilapi.xcertplay.airplay.AirPlayIdentity
import com.shilapi.xcertplay.mfi.LocalMfiAuthenticationClient
import com.shilapi.xcertplay.orchestration.MfiTarget
import java.io.File
import java.security.MessageDigest
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import org.json.JSONArray
import org.json.JSONObject

/** Installs the private beta's experimental identity. It has no remote fallback. */
internal object DiPlayBootstrap {
    @Volatile private var ready = false

    @Synchronized fun ensure(context: Context, mfiTarget: MfiTarget) {
        if (mfiTarget != MfiTarget.LOCAL) return
        if (ready) return
        val target = File(context.noBackupFilesDir, LocalMfiAuthenticationClient.DIRECTORY)
        if (!target.exists()) {
            val staging = File(context.noBackupFilesDir, "offline-mfi-staging")
            staging.deleteRecursively()
            check(staging.mkdirs()) { "Could not prepare local authentication" }
            staging.setReadable(false, false); staging.setReadable(true, true)
            staging.setExecutable(false, false); staging.setExecutable(true, true)
            try {
                installProtectedIdentity(context, staging)
                LocalMfiAuthenticationClient.load(staging)
                check(staging.renameTo(target)) { "Could not install local authentication" }
            } finally {
                staging.deleteRecursively()
            }
        }
        LocalMfiAuthenticationClient.load(target)
        AirPlayPersistence.saveDebugLogsEnabled(context, false)
        ready = true
    }

    private fun installProtectedIdentity(context: Context, staging: File) {
        val encrypted = context.assets.open("offline-mfi/identity.p8e").use { input ->
            input.readBytes().also { require(it.size in 33..(16 * 1024)) }
        }
        val key = credentialAssetKey(context)
        val clear = try {
            require(encrypted.copyOfRange(0, 4).contentEquals("CCP1".toByteArray())) {
                "Unsupported local authentication container"
            }
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(
                Cipher.DECRYPT_MODE,
                SecretKeySpec(key, "AES"),
                GCMParameterSpec(128, encrypted, 4, 12),
            )
            cipher.updateAAD("CarloCar/offline-mfi/identity/v1".toByteArray())
            cipher.doFinal(encrypted, 16, encrypted.size - 16)
        } catch (_: AEADBadTagException) {
            error("Local authentication does not match the installed CarloCar signature")
        } finally {
            encrypted.fill(0)
            key.fill(0)
        }
        try {
            writePrivate(File(staging, "identity.pk8"), clear)
        } finally {
            clear.fill(0)
        }
        context.assets.open("offline-mfi/certificate.p7b").use { input ->
            writePrivate(File(staging, "certificate.p7b"), input.readBytes())
        }
    }

    private fun writePrivate(file: File, bytes: ByteArray) {
        file.outputStream().use { it.write(bytes) }
        file.setReadable(false, false); file.setReadable(true, true)
        file.setWritable(false, false); file.setWritable(true, true)
    }

    private fun credentialAssetKey(context: Context): ByteArray {
        val packageInfo = context.packageManager.getPackageInfo(
            context.packageName,
            android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES,
        )
        val signer = checkNotNull(packageInfo.signingInfo).apkContentsSigners.single().toByteArray()
        val signerDigest = MessageDigest.getInstance("SHA-256").digest(signer)
        signer.fill(0)
        val first = "CarloCar".toByteArray(Charsets.US_ASCII)
        val second = "-MFi-v1".toByteArray(Charsets.US_ASCII)
        return try {
            MessageDigest.getInstance("SHA-256").digest(first + signerDigest + second)
        } finally {
            signerDigest.fill(0)
        }
    }

    fun deviceId(identity: AirPlayIdentity): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(identity.publicKey).take(6).toByteArray()
        bytes[0] = ((bytes[0].toInt() and 0xfc) or 0x02).toByte()
        return bytes.joinToString(":") { "%02X".format(it.toInt() and 0xff) }
    }
}

internal object DiPlayPreferences {
    data class KnownPhone(val address: String, val name: String)

    @Volatile private var connectionPausedForTrip = false
    private fun prefs(context: Context) = context.getSharedPreferences("diplay", Context.MODE_PRIVATE)
    fun phoneAddress(context: Context): String? = prefs(context).getString("phone_address", null)
    fun phoneName(context: Context): String = prefs(context).getString("phone_name", null) ?: "Your iPhone"

    fun knownPhones(context: Context): List<KnownPhone> {
        val saved = runCatching {
            val array = JSONArray(prefs(context).getString("known_phones", "[]"))
            buildList<KnownPhone> {
                for (index in 0 until array.length()) {
                    val item = array.optJSONObject(index) ?: continue
                    val address = item.optString("address").trim()
                    if (address.isNotEmpty() && none { it.address.equals(address, ignoreCase = true) }) {
                        add(KnownPhone(address, item.optString("name", "iPhone").ifBlank { "iPhone" }))
                    }
                }
            }
        }.getOrDefault(emptyList())
        val legacyAddress = phoneAddress(context) ?: return saved
        if (saved.any { it.address.equals(legacyAddress, ignoreCase = true) }) return saved
        return saved + KnownPhone(legacyAddress, phoneName(context))
    }

    fun savePhone(context: Context, address: String, name: String) {
        val normalizedName = name.ifBlank { "iPhone" }
        val phones = knownPhones(context).filterNot { it.address.equals(address, ignoreCase = true) } +
            KnownPhone(address, normalizedName)
        saveKnownPhones(context, phones)
        prefs(context).edit().putString("phone_address", address).putString("phone_name", normalizedName).apply()
    }

    fun selectPhone(context: Context, address: String): Boolean {
        val phone = knownPhones(context).firstOrNull { it.address.equals(address, ignoreCase = true) }
            ?: return false
        prefs(context).edit().putString("phone_address", phone.address).putString("phone_name", phone.name).apply()
        return true
    }

    fun removePhone(context: Context, address: String) {
        saveKnownPhones(context, knownPhones(context).filterNot { it.address.equals(address, ignoreCase = true) })
        if (phoneAddress(context)?.equals(address, ignoreCase = true) == true) {
            prefs(context).edit().remove("phone_address").remove("phone_name").apply()
        }
    }

    private fun saveKnownPhones(context: Context, phones: List<KnownPhone>) {
        val array = JSONArray()
        phones.forEach { phone ->
            array.put(JSONObject().put("address", phone.address).put("name", phone.name))
        }
        prefs(context).edit().putString("known_phones", array.toString()).apply()
    }
    fun autoConnect(context: Context) = prefs(context).getBoolean("auto_connect", false)
    fun saveAutoConnect(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean("auto_connect", value).apply()
    }

    /** Process-local by design: a head-unit reboot begins a new trip and restores normal behavior. */
    fun connectionPausedForTrip(): Boolean = connectionPausedForTrip
    fun pauseConnectionForTrip() { connectionPausedForTrip = true }
    fun resumeConnectionForTrip() { connectionPausedForTrip = false }
}
