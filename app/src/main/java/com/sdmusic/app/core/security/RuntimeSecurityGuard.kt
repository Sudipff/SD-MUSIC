package com.sdmusic.app.core.security

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Debug
import com.sdmusic.app.BuildConfig
import java.io.File
import java.security.MessageDigest

data class SecurityPosture(
    val isDebugBuild: Boolean,
    val isDebuggerAttached: Boolean,
    val isDebuggableFlagTampered: Boolean,
    val isRooted: Boolean,
    val isEmulator: Boolean,
    val signingCertSha256: String?
) {
    val isTamperedOrDebuggedInRelease: Boolean
        get() = !isDebugBuild && (isDebuggerAttached || isDebuggableFlagTampered)

    val isCompromisedEnvironmentInRelease: Boolean
        get() = !isDebugBuild && (isRooted || isEmulator)

    val isBlockedInRelease: Boolean
        get() = isTamperedOrDebuggedInRelease || isCompromisedEnvironmentInRelease
}

/**
 * Performs runtime anti-tamper, debugger, root, emulator, and signing certificate posture checks.
 */
object RuntimeSecurityGuard {

    private val ROOT_BINARY_PATHS = arrayOf(
        "/system/bin/su",
        "/system/xbin/su",
        "/sbin/su",
        "/su/bin/su",
        "/data/local/su",
        "/data/local/bin/su",
        "/data/local/xbin/su",
        "/system/sd/xbin/su",
        "/system/app/Superuser.apk",
        "/system/bin/failsafe/su",
        "/vendor/bin/su"
    )

    private val ROOT_PACKAGE_NAMES = arrayOf(
        "com.topjohnwu.magisk",
        "eu.chainfire.supersu",
        "com.noshufou.android.su",
        "com.koushikdutta.superuser",
        "com.thirdparty.superuser",
        "com.yellowes.su"
    )

    fun evaluate(context: Context): SecurityPosture =
        evaluate(context = context, isDebugBuildOverride = BuildConfig.DEBUG)

    internal fun evaluate(
        context: Context,
        isDebugBuildOverride: Boolean
    ): SecurityPosture {
        val appContext = context.applicationContext
        val isDebuggerAttached = runCatching {
            Debug.isDebuggerConnected() || Debug.waitingForDebugger()
        }.getOrDefault(false)
        val isDebuggableFlag = runCatching {
            (appContext.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        }.getOrDefault(false)
        val isDebuggableFlagTampered = !isDebugBuildOverride && isDebuggableFlag

        return SecurityPosture(
            isDebugBuild = isDebugBuildOverride,
            isDebuggerAttached = isDebuggerAttached,
            isDebuggableFlagTampered = isDebuggableFlagTampered,
            isRooted = detectRootIndicators(appContext),
            isEmulator = detectEmulatorIndicators(),
            signingCertSha256 = readSigningCertificateSha256(appContext)
        )
    }

    internal fun detectRootIndicators(context: Context): Boolean {
        val hasTestKeys = Build.TAGS?.contains("test-keys", ignoreCase = true) == true
        if (hasTestKeys) return true

        val hasSuBinary = ROOT_BINARY_PATHS.any { path ->
            runCatching { File(path).exists() }.getOrDefault(false)
        }
        if (hasSuBinary) return true

        val pm = context.packageManager
        return ROOT_PACKAGE_NAMES.any { pkg ->
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0L))
                } else {
                    @Suppress("DEPRECATION")
                    pm.getPackageInfo(pkg, 0)
                }
                true
            }.getOrDefault(false)
        }
    }

    internal fun detectEmulatorIndicators(): Boolean {
        val fingerprint = Build.FINGERPRINT.orEmpty().lowercase()
        val model = Build.MODEL.orEmpty().lowercase()
        val manufacturer = Build.MANUFACTURER.orEmpty().lowercase()
        val brand = Build.BRAND.orEmpty().lowercase()
        val device = Build.DEVICE.orEmpty().lowercase()
        val product = Build.PRODUCT.orEmpty().lowercase()
        val hardware = Build.HARDWARE.orEmpty().lowercase()

        return fingerprint.startsWith("generic") ||
            fingerprint.startsWith("unknown") ||
            fingerprint.contains("emulator") ||
            model.contains("google_sdk") ||
            model.contains("emulator") ||
            model.contains("android sdk built for") ||
            manufacturer.contains("genymotion") ||
            hardware.contains("goldfish") ||
            hardware.contains("ranchu") ||
            product.contains("sdk_gphone") ||
            product.contains("vbox86p") ||
            (brand.startsWith("generic") && device.startsWith("generic"))
    }

    internal fun readSigningCertificateSha256(context: Context): String? {
        return runCatching {
            val pm = context.packageManager
            val pkg = context.packageName
            val certBytes: ByteArray? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getPackageInfo(
                        pkg,
                        PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong())
                    )
                } else {
                    @Suppress("DEPRECATION")
                    pm.getPackageInfo(pkg, PackageManager.GET_SIGNING_CERTIFICATES)
                }
                val signingInfo = info.signingInfo ?: return@runCatching null
                val signers = if (signingInfo.hasMultipleSigners()) {
                    signingInfo.apkContentsSigners
                } else {
                    signingInfo.signingCertificateHistory
                }
                signers?.firstOrNull()?.toByteArray()
            } else {
                @Suppress("DEPRECATION")
                val info = pm.getPackageInfo(pkg, PackageManager.GET_SIGNATURES)
                @Suppress("DEPRECATION")
                info.signatures?.firstOrNull()?.toByteArray()
            }
            if (certBytes == null || certBytes.isEmpty()) return@runCatching null
            val digest = MessageDigest.getInstance("SHA-256").digest(certBytes)
            digest.joinToString(":") { "%02X".format(it) }
        }.getOrNull()
    }
}
