import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// Optional local-only input. CI and ordinary source builds contain no accessory identity.
val localAuthenticationAssets = providers.environmentVariable("DIPLAY_AUTH_ASSETS_DIR")
    .orNull?.let { file(it).canonicalFile }
// Reuse signer-bound encrypted assets for incremental vehicle-test builds without restoring the
// raw accessory private key to disk. This directory must contain only identity.p8e + certificate.
val preparedAuthenticationAssets = providers.environmentVariable("DIPLAY_PREPARED_AUTH_ASSETS_DIR")
    .orNull?.let { file(it).canonicalFile }
val carlocarDebugKeystore = providers.environmentVariable("CARLOCAR_DEBUG_KEYSTORE_PATH")
    .orNull?.let { file(it).canonicalFile }
val carlocarOptimize = providers.environmentVariable("CARLOCAR_OPTIMIZE")
    .orNull?.toBooleanStrictOrNull() ?: false
val carlocarSignerCertificateSha256 = providers.environmentVariable("CARLOCAR_SIGNER_CERT_SHA256")
    .getOrElse("e43b7d539215734573e6f6a7868a4369141a4f08ce9f9a3e6f5a9ebc68b4acc9")
val diplayAndroidApi = providers.gradleProperty("diplay.androidApi").orNull?.toInt() ?: 36

fun String.hexBytes(): ByteArray {
    require(length % 2 == 0 && all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }) {
        "Expected an even-length hexadecimal value"
    }
    return chunked(2).map { it.toInt(16).toByte() }.toByteArray()
}

fun credentialAssetKey(certificateSha256: ByteArray): ByteArray {
    val first = "CarloCar".toByteArray(Charsets.US_ASCII)
    val second = "-MFi-v1".toByteArray(Charsets.US_ASCII)
    return MessageDigest.getInstance("SHA-256").digest(first + certificateSha256 + second)
}

val protectedAuthenticationAssets = layout.buildDirectory.dir("generated/protected-auth-assets")
val prepareProtectedAuthenticationAssets by tasks.registering {
    group = "build"
    description = "Encrypt the standalone accessory identity and bind it to the APK signer."
    val sourceDirectory = localAuthenticationAssets
    val signerDigest = carlocarSignerCertificateSha256
    sourceDirectory?.let { inputs.files(
        it.resolve("offline-mfi/identity.pk8"),
        it.resolve("offline-mfi/certificate.p7b"),
    ) }
    inputs.property("signerCertificateSha256", signerDigest)
    outputs.dir(protectedAuthenticationAssets)
    // The cryptographic action intentionally uses fresh randomness on the execution host.
    notCompatibleWithConfigurationCache("standalone credential encryption uses build-local secret material")
    doLast {
        val source = checkNotNull(sourceDirectory) {
            "Protected authentication assets require DIPLAY_AUTH_ASSETS_DIR"
        }
        val identity = source.resolve("offline-mfi/identity.pk8").readBytes()
        val certificate = source.resolve("offline-mfi/certificate.p7b").readBytes()
        require(identity.isNotEmpty() && certificate.isNotEmpty()) {
            "Authentication files must not be empty"
        }
        val nonce = ByteArray(12).also(SecureRandom()::nextBytes)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        val key = credentialAssetKey(signerDigest.hexBytes())
        try {
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
            cipher.updateAAD("CarloCar/offline-mfi/identity/v1".toByteArray())
            val encrypted = cipher.doFinal(identity)
            val output = protectedAuthenticationAssets.get().asFile.resolve("offline-mfi")
            output.mkdirs()
            output.resolve("identity.p8e").writeBytes("CCP1".toByteArray() + nonce + encrypted)
            output.resolve("certificate.p7b").writeBytes(certificate)
        } finally {
            identity.fill(0)
            key.fill(0)
        }
    }
}

android {
    namespace = "com.shilapi.xcertplay"
    compileSdk {
        version = release(diplayAndroidApi)
    }

    defaultConfig {
        applicationId = "com.shihab.diplay"
        minSdk = 28
        targetSdk = diplayAndroidApi
        versionCode = 51
        versionName = "0.2.5"

    }


    // Never add the raw provisioning directory as an Android asset source. Standalone builds
    // package only the signer-bound encrypted identity prepared above.
    val packagedAuthenticationAssets = when {
        localAuthenticationAssets != null -> protectedAuthenticationAssets.get().asFile
        preparedAuthenticationAssets != null -> preparedAuthenticationAssets
        else -> null
    }
    packagedAuthenticationAssets?.let {
        sourceSets.getByName("main").assets.directories.add(
            it.absolutePath,
        )
    }

    if (carlocarOptimize) {
        // The HS5 build never uses Picnic. Keep the rest of the provider's resources intact.
        packaging.resources.excludes.add("org/bouncycastle/pqc/crypto/picnic/lowmc*.bin.properties")
    }

    signingConfigs {
        if (carlocarDebugKeystore != null) {
            create("carloDebug") {
                storeFile = carlocarDebugKeystore
                storePassword = providers.environmentVariable("CARLOCAR_DEBUG_KEYSTORE_PASSWORD")
                    .getOrElse("android")
                keyAlias = providers.environmentVariable("CARLOCAR_DEBUG_KEY_ALIAS")
                    .getOrElse("carlocar")
                keyPassword = providers.environmentVariable("CARLOCAR_DEBUG_KEY_PASSWORD")
                    .getOrElse("android")
            }
        }
        create("release") {
            storeFile = file(
                providers.environmentVariable("ANDROID_KEYSTORE_PATH")
                    .getOrElse("missing-release-keystore.jks"),
            )
            storePassword = providers.environmentVariable("ANDROID_KEYSTORE_PASSWORD").getOrElse("")
            keyAlias = providers.environmentVariable("ANDROID_KEY_ALIAS").getOrElse("")
            keyPassword = providers.environmentVariable("ANDROID_KEY_PASSWORD").getOrElse("")
        }
    }

    buildTypes {
        debug {
            versionNameSuffix = if (carlocarOptimize) "" else "-test"
            // Vehicle-test deliveries may opt into the same R8/resource shrinking used by the
            // compact FAW builds while ordinary debug builds retain readable stack traces.
            optimization {
                enable = carlocarOptimize
            }
            isDebuggable = !carlocarOptimize
            isJniDebuggable = false
            if (carlocarDebugKeystore != null) {
                signingConfig = signingConfigs.getByName("carloDebug")
            }
        }
        release {
            optimization {
                enable = false
            }
            signingConfig = signingConfigs.getByName("release")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(project(":common"))
    implementation(project(":shared"))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.app.projected)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    // The Compose inspector contributes tens of megabytes and must not enter protected car APKs.
    if (!carlocarOptimize) {
        debugImplementation(libs.androidx.compose.ui.tooling)
    }
}

// No implicit import. Only the two explicitly selected local runtime assets are allowed.
val credentialAssets = files(android.sourceSets.flatMap { source ->
    source.assets.directories.map { directory ->
        fileTree(directory) {
            include("**/offline-mfi/**", "**/*.pk8", "**/*.p8e", "**/*.p7b", "**/*.key",
                "**/*.pem", "**/*.p12", "**/*.pfx", "**/*.jks", "**/*.keystore")
        }
    }
})
val rejectBundledCredentials by tasks.registering {
    group = "verification"
    description = "Reject unexpected credential files in APK assets."
    val filesToCheck = credentialAssets
    val packagedDirectory = when {
        localAuthenticationAssets != null -> protectedAuthenticationAssets.get().asFile
        preparedAuthenticationAssets != null -> preparedAuthenticationAssets
        else -> null
    }
    val allowed = packagedDirectory?.let { dir ->
        listOf("identity.p8e", "certificate.p7b").map { dir.resolve("offline-mfi/$it").canonicalFile }.toSet()
    } ?: emptySet()
    inputs.files(filesToCheck)
    localAuthenticationAssets?.let { dependsOn(prepareProtectedAuthenticationAssets) }
    doLast {
        check(allowed.all { it.isFile }) { "Explicit local authentication assets are incomplete" }
        val unexpected = filesToCheck.files.filter { it.canonicalFile !in allowed }
        check(unexpected.isEmpty()) { "Unexpected credential files in APK assets" }
    }
}
tasks.named("preBuild") {
    localAuthenticationAssets?.let { dependsOn(prepareProtectedAuthenticationAssets) }
    dependsOn(rejectBundledCredentials)
}

// Car-test packages must be standalone. Keep ordinary source/CI builds identity-free.
val verifyStandaloneAuthentication by tasks.registering {
    group = "verification"
    description = "Require the explicit runtime authentication input for a standalone car-test APK."
    val rawDirectory = localAuthenticationAssets
    val preparedDirectory = preparedAuthenticationAssets
    doLast {
        val ready = when {
            rawDirectory != null -> listOf("identity.pk8", "certificate.p7b").all {
                rawDirectory.resolve("offline-mfi/$it").let { file -> file.isFile && file.length() > 0 }
            }
            preparedDirectory != null -> listOf("identity.p8e", "certificate.p7b").all {
                preparedDirectory.resolve("offline-mfi/$it").let { file -> file.isFile && file.length() > 0 }
            }
            else -> false
        }
        check(ready) {
            "Standalone car builds require complete DIPLAY_AUTH_ASSETS_DIR or " +
                "DIPLAY_PREPARED_AUTH_ASSETS_DIR; assembleDebug alone is source-only."
        }
    }
}
tasks.named("preBuild") { mustRunAfter(verifyStandaloneAuthentication) }
tasks.register("assembleStandaloneDebug") {
    group = "build"
    description = "Build a standalone car-test APK with explicitly provisioned authentication."
    dependsOn(verifyStandaloneAuthentication, "assembleDebug")
}
