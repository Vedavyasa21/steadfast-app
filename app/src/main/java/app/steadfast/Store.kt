package app.steadfast

import android.content.Context
import android.os.SystemClock
import android.provider.Settings

/**
 * Session timer and block lists, kept in SharedPreferences.
 *
 * Remaining time is counted with the uptime clock, not the wall clock, so
 * changing the phone's date or time can't end a session early. Time while the
 * phone is switched off doesn't count down.
 */
object Store {
    private fun prefs(c: Context) = c.getSharedPreferences("steadfast", Context.MODE_PRIVATE)
    private fun bootCount(c: Context) =
        Settings.Global.getInt(c.contentResolver, Settings.Global.BOOT_COUNT, -1)

    /** [knownApps]: apps installed at start. Anything installed later is blocked until the end. */
    fun startSession(c: Context, durationMs: Long, knownApps: Set<String>) {
        prefs(c).edit()
            .putStringSet("known", knownApps)
            .putLong("remaining", durationMs)
            .putLong("anchor", SystemClock.elapsedRealtime())
            .putInt("boot", bootCount(c))
            .commit()
    }

    @Synchronized
    fun remainingMs(c: Context): Long {
        val p = prefs(c)
        val saved = p.getLong("remaining", 0)
        if (saved <= 0) return 0
        val now = SystemClock.elapsedRealtime()
        val boot = bootCount(c)
        var anchor = p.getLong("anchor", now)
        // After a reboot the uptime clock restarts at 0, so count from boot.
        if (p.getInt("boot", boot) != boot || anchor > now) anchor = 0
        val left = (saved - (now - anchor)).coerceAtLeast(0)
        // Save at most every few seconds; this runs on every screen change.
        if (now - anchor > 5_000 || left == 0L) {
            p.edit().putLong("remaining", left).putLong("anchor", now).putInt("boot", boot).apply()
        }
        return left
    }

    fun active(c: Context) = remainingMs(c) > 0

    /** Adult-content protection. Once on it stays on: there is deliberately no way to turn it off. */
    fun permanent(c: Context) = prefs(c).getBoolean("permanent", false)
    fun enablePermanent(c: Context) {
        prefs(c).edit().putBoolean("permanent", true).putString("language", Rules.systemLanguage()).commit()
    }
    fun language(c: Context): String = prefs(c).getString("language", "")!!

    /** True while anything at all is being enforced. */
    fun protecting(c: Context) = permanent(c) || active(c)

    fun domains(c: Context): Set<String> = prefs(c).getStringSet("domains", emptySet())!!.toSet()
    fun knownApps(c: Context): Set<String> = prefs(c).getStringSet("known", emptySet())!!.toSet()
    fun apps(c: Context): Set<String> = prefs(c).getStringSet("apps", emptySet())!!.toSet()

    /** Lists are frozen while a session runs, so they can only be loosened between sessions. */
    fun setDomains(c: Context, v: Set<String>) { if (!active(c)) prefs(c).edit().putStringSet("domains", v).apply() }
    fun setApps(c: Context, v: Set<String>) { if (!active(c)) prefs(c).edit().putStringSet("apps", v).apply() }
}
