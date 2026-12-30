package dev.abdus.apps.shimmer.rear

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build

/** Check capability even while the physical panel is off or absent from the display list. */
internal object RearDeviceSupport {
    @Suppress("DEPRECATION")
    fun isSupported(context: Context): Boolean {
        val systemHost = runCatching {
            context.packageManager.getApplicationInfo(HOST, PackageManager.MATCH_SYSTEM_ONLY)
        }.isSuccess
        return supportsDevice(Build.DEVICE, systemHost)
    }

    // Xiaomi 17 Pro and 17 Pro Max are the models supported by the current host integration.
    internal fun supportsDevice(device: String, systemHost: Boolean): Boolean =
        systemHost && (device.equals("pandora", ignoreCase = true) || device.equals("popsicle", ignoreCase = true))
}
