package app.steadfast

import android.Manifest
import android.app.admin.DevicePolicyManager
import android.content.pm.PackageManager
import android.content.ComponentName
import android.content.Context
import android.content.res.Resources
import android.provider.Settings

/** Fixed rules and checks shared by the screen and the guard. */
object Rules {
    /** Browsers with a built-in VPN, proxy or Tor mode that gets around DNS filtering. Always blocked. */
    val BYPASS_APPS = mapOf(
        "com.opera.browser" to "Opera", "com.opera.browser.beta" to "Opera beta", "com.opera.gx" to "Opera GX",
        "com.opera.mini.native" to "Opera Mini", "com.opera.mini.native.beta" to "Opera Mini beta",
        "com.opera.touch" to "Opera Touch", "com.aloha.browser" to "Aloha", "org.torproject.torbrowser" to "Tor Browser",
        "org.torproject.android" to "Orbot", "com.UCMobile.intl" to "UC Browser", "com.uc.browser.en" to "UC Browser Mini",
        "com.cloudmosa.puffin" to "Puffin", "com.cloudmosa.puffinFree" to "Puffin", "com.brave.browser" to "Brave",
        "com.microsoft.emmx" to "Microsoft Edge",
    )

    fun guardOn(c: Context) =
        Settings.Secure.getString(c.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            ?.contains("${c.packageName}/") == true

    fun adminComponent(c: Context) = ComponentName(c, AdminReceiver::class.java)
    fun adminOn(c: Context) = c.getSystemService(DevicePolicyManager::class.java).isAdminActive(adminComponent(c))

    /**
     * The filter: Android's own Private DNS, pointed at CleanBrowsing's Family Filter (adult, proxy and
     * VPN sites blocked, SafeSearch forced). Android handles it, so there's no VPN and no battery cost.
     */
    const val FILTER_HOST = "family-filter-dns.cleanbrowsing.org"

    fun filterOn(c: Context) = runCatching {
        Settings.Global.getString(c.contentResolver, "private_dns_mode") == "hostname" &&
            Settings.Global.getString(c.contentResolver, "private_dns_specifier") == FILTER_HOST
    }.getOrDefault(false)

    /** Granted once over USB: `adb shell pm grant app.steadfast android.permission.WRITE_SECURE_SETTINGS`. */
    fun canSetFilter(c: Context) =
        c.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

    /** Points Private DNS at the filter. Returns false if that isn't possible. */
    fun applyFilter(c: Context): Boolean {
        if (filterOn(c)) return true
        if (!canSetFilter(c)) return false
        return runCatching {
            Settings.Global.putString(c.contentResolver, "private_dns_specifier", FILTER_HOST)
            Settings.Global.putString(c.contentResolver, "private_dns_mode", "hostname")
        }.isSuccess && filterOn(c)
    }

    /** With USB or wireless debugging on, a computer could switch the guard off. */
    fun debugging(c: Context) = !BuildConfig.ALLOW_ADB && (
        Settings.Global.getInt(c.contentResolver, Settings.Global.ADB_ENABLED, 0) == 1 ||
            Settings.Global.getInt(c.contentResolver, "adb_wifi_enabled", 0) == 1
        )

    fun systemLanguage(): String = Resources.getSystem().configuration.locales[0].language

    /** The guard recognises Settings screens by their English words, so the language is pinned. */
    fun languageChanged(c: Context) = Store.permanent(c) && Store.language(c).let { it.isNotEmpty() && it != systemLanguage() }

    /** A volume-key or button shortcut for Steadfast could switch the guard off without opening Settings. */
    fun shortcutSet(c: Context) = listOf(
        "accessibility_shortcut_target_service", "accessibility_button_targets",
        "accessibility_qs_targets", "accessibility_gesture_targets",
    ).any { k -> runCatching { Settings.Secure.getString(c.contentResolver, k) }.getOrNull()?.contains(c.packageName) == true }

    /** Something that weakens protection and must be fixed before apps can be used again; null if none. */
    fun problem(c: Context): String? = when {
        !applyFilter(c) ->
            if (canSetFilter(c)) "The adult filter is off. Open Steadfast to fix it"
            else "Set Private DNS back to $FILTER_HOST to use apps again"
        debugging(c) -> "Turn off USB debugging and Wireless debugging to use apps again"
        languageChanged(c) -> "Change the phone's language back to use apps again"
        else -> null
    }
}
