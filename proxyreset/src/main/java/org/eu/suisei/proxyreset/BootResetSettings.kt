package org.eu.suisei.proxyreset

import android.content.Context

/**
 * The "reset the proxy on boot" switch. Kept in device-protected storage, which the boot
 * receiver can read at LOCKED_BOOT_COMPLETED, before the user unlocks the device.
 */
object BootResetSettings {
    private const val PREFS = "boot_reset"
    private const val KEY_ENABLED = "enabled"

    private fun prefs(context: Context) = context.createDeviceProtectedStorageContext()
        .getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_ENABLED, true)

    fun setEnabled(context: Context, enabled: Boolean): Boolean =
        prefs(context).edit().putBoolean(KEY_ENABLED, enabled).commit()
}
