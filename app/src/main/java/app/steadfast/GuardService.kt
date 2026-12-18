package app.steadfast

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import java.io.File

/**
 * Event-driven: it only runs when the screen changes, so it costs next to no battery.
 *
 * Always, once protection is on:
 * - keeps Private DNS on the adult filter, putting it back if it's changed;
 * - closes browsers that can get around the filter (Rules.BYPASS_APPS);
 * - closes screens that could switch Steadfast off: its App info, Accessibility and device-admin
 *   pages, the uninstall dialog, Developer options, and browsers' own secure-DNS settings;
 * - if the filter can't be kept on, or debugging / the language was changed, closes every app
 *   until that's fixed (Settings, Phone and the home screen stay usable).
 * During a focus session also:
 * - closes the apps you chose, apps installed after the session started, and browser pages
 *   on the sites you chose.
 */
class GuardService : AccessibilityService() {
    private val settingsApps = setOf(
        "com.android.settings", "com.vivo.settings", "com.iqoo.secure", "com.vivo.permissionmanager",
        "com.android.permissioncontroller", "com.google.android.permissioncontroller",
    )
    private val installerApps = setOf("com.android.packageinstaller", "com.google.android.packageinstaller")
    private val browserDnsSettings = mapOf(
        "com.android.chrome" to "Use secure DNS", "org.mozilla.firefox" to "DNS over HTTPS",
    )
    /** Address-bar views of common browsers, for blocking session sites without a VPN. */
    private val urlBars = mapOf(
        "com.android.chrome" to "com.android.chrome:id/url_bar",
        "org.mozilla.firefox" to "org.mozilla.firefox:id/mozac_browser_toolbar_url_view",
    )
    /** On a settings screen that also shows "Steadfast", any of these means it could switch Steadfast off. */
    private val dangerWords = listOf(
        "Force stop", "Uninstall", "Clear storage", "Clear data", "Clear cache", "Accessibility", "admin", "Shortcut",
    )
    private val alwaysAllowed = setOf(
        "com.android.systemui", "com.android.dialer", "com.google.android.dialer",
        "com.android.incallui", "com.android.server.telecom", "com.android.phone",
    )
    private val launchable = HashMap<String, Boolean>()
    private val handler = Handler(Looper.getMainLooper())
    private var scanPending = false
    private var lastKick = 0L

    override fun onAccessibilityEvent(e: AccessibilityEvent) {
        val pkg = e.packageName?.toString() ?: return
        if (pkg == packageName || !Store.protecting(this)) return

        if (e.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            Rules.applyFilter(this) // cheap when nothing changed; puts Private DNS back if it was switched
            val session = Store.active(this)
            Rules.BYPASS_APPS[pkg]?.let { return kick("$it can get around the adult filter, so it's always blocked") }
            if (session && pkg in Store.apps(this)) return kick("This app is blocked until your session ends")
            if (isUserApp(pkg)) {
                if (session && pkg !in Store.knownApps(this)) return kick("New apps open after your session ends")
                Rules.problem(this)?.let { return kick(it) }
            }
        }

        // Check a moment later: the new screen may not be drawn yet when the event arrives.
        val watched = dangerCheck(pkg) != null || (pkg in urlBars && Store.active(this))
        if (watched && !scanPending) {
            scanPending = true
            handler.postDelayed(scan, 350)
        }
    }

    private val scan = Runnable {
        scanPending = false
        // Judge only the screen that is actually showing, never a stale one.
        val root = rootInActiveWindow ?: return@Runnable
        val pkg = root.packageName?.toString() ?: return@Runnable
        if (Store.active(this)) urlBars[pkg]?.let { id ->
            val site = root.findAccessibilityNodeInfosByViewId(id).firstOrNull()?.text?.toString()
                ?.let { DomainMatcher.normalize(it) }
            if (site != null && DomainMatcher.isBlocked(site, Store.domains(this))) {
                debugLog("blocked site $site in $pkg")
                return@Runnable kick("$site is blocked until your session ends")
            }
        }
        val danger = dangerCheck(pkg) ?: return@Runnable
        val text = screenText(root)
        val hit = danger(text)
        debugLog("scan pkg=$pkg hit=$hit text=${text.replace('\n', '|').take(200)}")
        if (hit) kick("This can't be changed while protection is on")
    }

    /** How to recognise a dangerous screen in [pkg]; null if that app is never checked. */
    private fun dangerCheck(pkg: String): ((String) -> Boolean)? = when {
        pkg in settingsApps -> { t ->
            // Developer options stays reachable while debugging is on, so it can be switched off.
            (t.contains("USB debugging", true) && !Rules.debugging(this)) ||
                (t.contains("Steadfast", true) &&
                    (Rules.languageChanged(this) || dangerWords.any { t.contains(it, true) }))
        }
        // Uninstall only: the "Update Steadfast?" prompt must still work.
        pkg in installerApps -> { t -> t.contains("Steadfast", true) && t.contains("uninstall", true) }
        pkg in browserDnsSettings -> { t -> t.contains(browserDnsSettings.getValue(pkg), true) }
        else -> null
    }

    /** All visible text on the screen, joined into one string. */
    private fun screenText(root: AccessibilityNodeInfo): String {
        val sb = StringBuilder()
        fun walk(n: AccessibilityNodeInfo, depth: Int) {
            if (depth > 40 || sb.length > 20_000) return
            n.text?.let { sb.append(it).append('\n') }
            n.contentDescription?.let { sb.append(it).append('\n') }
            for (i in 0 until n.childCount) n.getChild(i)?.let { walk(it, depth + 1) }
        }
        walk(root, 0)
        return sb.toString()
    }

    /** Apps with a home-screen icon, minus the home screen, phone, settings and keyboards. */
    private fun isUserApp(pkg: String): Boolean {
        if (pkg in alwaysAllowed || pkg in settingsApps || pkg in installerApps) return false
        return launchable.getOrPut(pkg) {
            val home = packageManager.resolveActivity(
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY,
            )?.activityInfo?.packageName
            val ime = getSystemService(InputMethodManager::class.java).enabledInputMethodList.any { it.packageName == pkg }
            pkg != home && !ime && packageManager.getLaunchIntentForPackage(pkg) != null
        }
    }

    private fun kick(msg: String) {
        debugLog("kick: $msg")
        performGlobalAction(GLOBAL_ACTION_HOME)
        val now = SystemClock.uptimeMillis()
        if (now - lastKick > 2000) Toast.makeText(this, "Steadfast: $msg", Toast.LENGTH_LONG).show()
        lastKick = now
    }

    /** Test builds only: read with `adb shell run-as app.steadfast cat files/guard.log`. */
    private fun debugLog(line: String) {
        if (!BuildConfig.ALLOW_ADB) return
        val f = File(filesDir, "guard.log")
        if (f.length() > 64_000) f.delete()
        f.appendText("${System.currentTimeMillis() % 100_000_000} $line\n")
    }

    override fun onServiceConnected() {
        if (Store.protecting(this)) Rules.applyFilter(this)
        debugLog("connected, protecting=${Store.protecting(this)}")
    }

    override fun onInterrupt() {}
}
