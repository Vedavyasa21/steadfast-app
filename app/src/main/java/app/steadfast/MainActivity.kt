@file:OptIn(ExperimentalLayoutApi::class)

package app.steadfast

import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.net.InetAddress
import java.text.DateFormat
import java.util.Date

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { AppTheme { Screen(this) } }
    }

    fun enableProtection() {
        Store.enablePermanent(this)
        Rules.applyFilter(this)
    }

    fun beginSession(ms: Long) = Store.startSession(this, ms, installedApps(this))
}

private data class Status(
    val permanent: Boolean,
    val remaining: Long,
    val filterOn: Boolean,
    val canSetFilter: Boolean,
    val guardOn: Boolean,
    val adminOn: Boolean,
    val shortcutSet: Boolean,
    val debugging: Boolean,
    val languageChanged: Boolean,
) {
    val readyToEnable get() = guardOn && adminOn && (canSetFilter || filterOn) && !shortcutSet && !debugging
    val healthy get() = filterOn && guardOn && !debugging && !languageChanged
}

private fun readStatus(c: Context) = Status(
    permanent = Store.permanent(c),
    remaining = Store.remainingMs(c),
    // Reading the screen puts the filter back too, in case the guard hasn't yet.
    filterOn = if (Store.permanent(c)) Rules.applyFilter(c) else Rules.filterOn(c),
    canSetFilter = Rules.canSetFilter(c),
    guardOn = Rules.guardOn(c),
    adminOn = Rules.adminOn(c),
    shortcutSet = Rules.shortcutSet(c),
    debugging = Rules.debugging(c),
    languageChanged = Rules.languageChanged(c),
)

/** Google's SafeSearch-enforced address, which both filter providers return for www.google.com. */
private val SAFESEARCH_IPS = setOf("216.239.38.120", "2001:4860:4802:32::78", "2001:4860:4802:32:0:0:0:78")

/** true = lookups are filtered, false = they aren't, null = couldn't tell (e.g. no internet). */
private suspend fun filterVerified(): Boolean? = withContext(Dispatchers.IO) {
    runCatching { InetAddress.getAllByName("www.google.com").any { it.hostAddress in SAFESEARCH_IPS } }.getOrNull()
}

private fun installedApps(c: Context): Set<String> =
    c.packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
        .map { it.activityInfo.packageName }.toSet()

private val DURATIONS = listOf(
    "1 hour" to 1L, "3 hours" to 3L, "8 hours" to 8L, "1 day" to 24L,
    "3 days" to 72L, "1 week" to 168L, "30 days" to 720L,
).map { (label, h) -> label to h * 3_600_000L }

private val SUGGESTED_SITES = listOf(
    "youtube.com", "instagram.com", "facebook.com", "x.com", "reddit.com", "snapchat.com", "tiktok.com",
)

private fun formatLeft(ms: Long): String {
    val s = ms / 1000
    val d = s / 86400; val h = s % 86400 / 3600; val m = s % 3600 / 60; val sec = s % 60
    return when {
        d > 0 -> "${d}d ${h}h ${m}m"
        h > 0 -> "${h}h ${m}m ${sec}s"
        else -> "${m}m ${sec}s"
    }
}

private fun appLabel(c: Context, pkg: String): String = try {
    c.packageManager.getApplicationLabel(c.packageManager.getApplicationInfo(pkg, 0)).toString()
} catch (_: PackageManager.NameNotFoundException) {
    pkg
}

/** Apps with a home-screen icon, except ones that must never be blocked or are blocked anyway. */
private fun launchableApps(c: Context): List<Pair<String, String>> {
    val pm = c.packageManager
    val never = setOf(
        c.packageName, "com.android.settings", "com.android.dialer", "com.google.android.dialer",
        "com.android.contacts", "com.google.android.contacts", "com.android.phone",
    ) + Rules.BYPASS_APPS.keys
    return pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
        .map { it.activityInfo.packageName to it.loadLabel(pm).toString() }
        .distinctBy { it.first }
        .filter { it.first !in never }
        .sortedBy { it.second.lowercase() }
}

@Composable
private fun AppTheme(content: @Composable () -> Unit) {
    val c = LocalContext.current
    val dark = isSystemInDarkTheme()
    val scheme = when {
        Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(c) else dynamicLightColorScheme(c)
        dark -> darkColorScheme()
        else -> lightColorScheme()
    }
    MaterialTheme(colorScheme = scheme, content = content)
}

@Composable
private fun Screen(act: MainActivity) {
    var status by remember { mutableStateOf(readStatus(act)) }
    var domains by remember { mutableStateOf(Store.domains(act)) }
    var apps by remember { mutableStateOf(Store.apps(act)) }
    var duration by remember { mutableStateOf(DURATIONS[1]) }
    var confirmSession by remember { mutableStateOf(false) }
    var confirmProtection by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf(false) }
    var verified by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(Unit) {
        while (true) {
            status = readStatus(act)
            delay(1000)
        }
    }
    LaunchedEffect(status.permanent && status.filterOn) {
        while (status.permanent && status.filterOn) {
            verified = filterVerified()
            delay(30_000)
        }
    }
    val active = status.remaining > 0

    Scaffold { pad ->
        Column(
            Modifier.padding(pad).verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("Steadfast", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)

            if (status.permanent) ProtectionCard(status, verified, act) else SetupCard(status, act) { confirmProtection = true }

            if (status.permanent) {
                if (active) SessionCard(status)
                Section(if (active) "Blocked this session" else "Focus session") {
                    if (!active) {
                        Text(
                            "Block extra sites and apps for a set time. Once started, a session can't be stopped.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    SitesEditor(domains, locked = active) { domains = it; Store.setDomains(act, it) }
                    HorizontalDivider()
                    AppsEditor(apps, locked = active, onPick = { picking = true }) { apps = it; Store.setApps(act, it) }
                    if (!active) {
                        HorizontalDivider()
                        Text("How long?", style = MaterialTheme.typography.titleSmall)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            DURATIONS.forEach { d ->
                                FilterChip(selected = d == duration, onClick = { duration = d }, label = { Text(d.first) })
                            }
                        }
                        Button(
                            onClick = { confirmSession = true },
                            enabled = status.healthy && (domains.isNotEmpty() || apps.isNotEmpty()),
                            modifier = Modifier.fillMaxWidth().height(52.dp),
                        ) { Text("Start ${duration.first} session") }
                        if (domains.isEmpty() && apps.isEmpty()) {
                            Hint("Add at least one site or app to block.")
                        }
                    }
                }
            }

            Hint(
                "Always blocked: " + Rules.BYPASS_APPS.values.distinct().joinToString() +
                    ". These browsers have built-in VPNs or proxies that get around the filter.",
            )
        }
    }

    if (confirmProtection) {
        AlertDialog(
            onDismissRequest = { confirmProtection = false },
            icon = { Icon(Icons.Filled.Lock, null) },
            title = { Text("Turn on permanent protection?") },
            text = {
                Text(
                    "Adult and 18+ websites will be blocked on this phone from now on, in every browser and app.\n\n" +
                        "There is no off switch, and Steadfast can't be uninstalled the normal way.",
                )
            },
            confirmButton = {
                Button(onClick = { confirmProtection = false; act.enableProtection() }) { Text("Turn on for good") }
            },
            dismissButton = { TextButton(onClick = { confirmProtection = false }) { Text("Not yet") } },
        )
    }
    if (confirmSession) {
        AlertDialog(
            onDismissRequest = { confirmSession = false },
            title = { Text("Start a ${duration.first} session?") },
            text = {
                Text(
                    "${domains.size} site(s) and ${apps.size} app(s) will be blocked until it ends. " +
                        "You can't stop it early, and apps you install during the session won't open.",
                )
            },
            confirmButton = {
                Button(onClick = { confirmSession = false; act.beginSession(duration.second) }) { Text("Start") }
            },
            dismissButton = { TextButton(onClick = { confirmSession = false }) { Text("Cancel") } },
        )
    }
    if (picking) {
        AppPicker(apps, onDismiss = { picking = false }) { apps = it; Store.setApps(act, it); picking = false }
    }
}

@Composable
private fun ProtectionCard(s: Status, verified: Boolean?, act: MainActivity) {
    val good = s.healthy && verified != false
    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (good) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.errorContainer,
        ),
    ) {
        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(if (good) Icons.Filled.Lock else Icons.Filled.Warning, null, Modifier.size(28.dp))
                Spacer(Modifier.width(10.dp))
                Text(
                    if (good) "Adult content blocked" else "Protection needs attention",
                    style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold,
                )
            }
            if (good) {
                Text("Always on, on Wi-Fi and mobile data, in every browser and app. SafeSearch is forced, and proxy and VPN sites are blocked. No VPN, no battery drain.")
                Text(
                    if (verified == true) "✓ Filter checked and working" else "Checking the filter… (needs internet)",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (s.healthy && verified == false) {
                Text("A test lookup wasn't filtered. Turn mobile data or Wi-Fi off and on again, then reopen Steadfast.")
            }
            if (s.languageChanged) Text("The phone's language was changed. Change it back to keep using apps.")
            if (!s.filterOn) {
                Text(
                    if (s.canSetFilter) "The filter is off and Steadfast couldn't switch it back on. Other apps stay closed until it's fixed."
                    else "Private DNS was changed. Other apps stay closed until it's set back to ${Rules.FILTER_HOST}.",
                )
            }
            if (!s.guardOn) {
                Text("The guard was switched off. Turn Steadfast back on in Accessibility.")
                Button(onClick = { act.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }) { Text("Open Accessibility") }
            }
            if (s.debugging) Text("USB or Wireless debugging is on. Turn both off in Developer options.")
        }
    }
}

@Composable
private fun SetupCard(s: Status, act: MainActivity, onEnable: () -> Unit) {
    Text(
        "Blocks adult and 18+ content on this phone for good, with no off switch. " +
            "Optional focus sessions block other sites and apps for a set time.",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Section("Set up") {
        SetupRow(s.guardOn, "Guard", "Accessibility → Downloaded apps → Steadfast → On.") {
            act.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        SetupRow(s.adminOn, "Uninstall protection", "Stops Steadfast being uninstalled.") {
            act.startActivity(
                Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
                    .putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, Rules.adminComponent(act))
                    .putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION, act.getString(R.string.admin_description)),
            )
        }
        if (s.canSetFilter) {
            SetupRow(true, "Filter", "Steadfast keeps Private DNS on the filter by itself.", onClick = null)
        } else {
            val clipboard = LocalClipboardManager.current
            SetupRow(
                s.filterOn, "Filter (Private DNS)",
                "Settings → search \"Private DNS\" → Private DNS provider hostname → paste ${Rules.FILTER_HOST}",
                buttonLabel = "Copy & open",
            ) {
                clipboard.setText(AnnotatedString(Rules.FILTER_HOST))
                act.startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS))
            }
        }
        if (s.shortcutSet) Warn("Remove the Steadfast shortcut", "Accessibility → Steadfast → turn off the volume-key or button shortcut.")
        if (s.debugging) Warn("Turn off debugging", "Developer options → turn off USB debugging and Wireless debugging.")
        Button(onClick = onEnable, enabled = s.readyToEnable, modifier = Modifier.fillMaxWidth().height(52.dp)) {
            Text("Turn on protection")
        }
        if (!s.readyToEnable) Hint("Finish the steps above first.")
    }
}

@Composable
private fun SessionCard(s: Status) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Focus session", style = MaterialTheme.typography.titleMedium)
            Text(formatLeft(s.remaining), style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
            val ends = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
                .format(Date(System.currentTimeMillis() + s.remaining))
            Text("Ends around $ends. The timer pauses while the phone is off.", style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun SetupRow(
    done: Boolean, title: String, body: String, buttonLabel: String = "Turn on", onClick: (() -> Unit)?,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            if (done) Icons.Filled.CheckCircle else Icons.Filled.Info, null,
            tint = if (done) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (!done && onClick != null) {
            Spacer(Modifier.width(8.dp))
            FilledTonalButton(onClick = onClick) { Text(buttonLabel) }
        }
    }
}

@Composable
private fun SitesEditor(domains: Set<String>, locked: Boolean, onChange: (Set<String>) -> Unit) {
    var input by remember { mutableStateOf("") }
    var error by remember { mutableStateOf(false) }
    fun add(raw: String) {
        val d = DomainMatcher.normalize(raw)
        if (d == null) error = true else { onChange(domains + d); input = ""; error = false }
    }
    Text("Websites", style = MaterialTheme.typography.titleSmall)
    if (!locked) {
        OutlinedTextField(
            value = input,
            onValueChange = { input = it; error = false },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            isError = error,
            placeholder = { Text("e.g. youtube.com") },
            supportingText = if (error) ({ Text("That doesn't look like a website address") }) else null,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { add(input) }),
            trailingIcon = { IconButton(onClick = { add(input) }) { Icon(Icons.Filled.Add, "Add site") } },
        )
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        domains.sorted().forEach { d ->
            InputChip(
                selected = false,
                onClick = {},
                label = { Text(d) },
                trailingIcon = if (locked) null else ({
                    Icon(Icons.Filled.Close, "Remove $d", Modifier.size(18.dp).clickable { onChange(domains - d) })
                }),
            )
        }
        if (!locked) {
            SUGGESTED_SITES.filter { it !in domains }.forEach { d ->
                AssistChip(onClick = { onChange(domains + d) }, label = { Text("+ $d") })
            }
        }
    }
    if (!locked) Hint("Subdomains are blocked too (m.youtube.com, www.youtube.com…).")
}

@Composable
private fun AppsEditor(apps: Set<String>, locked: Boolean, onPick: () -> Unit, onChange: (Set<String>) -> Unit) {
    val c = LocalContext.current
    Text("Apps", style = MaterialTheme.typography.titleSmall)
    if (apps.isEmpty()) Hint("No apps chosen.")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        apps.map { it to appLabel(c, it) }.sortedBy { it.second.lowercase() }.forEach { (pkg, label) ->
            InputChip(
                selected = false,
                onClick = {},
                label = { Text(label) },
                trailingIcon = if (locked) null else ({
                    Icon(Icons.Filled.Close, "Remove $label", Modifier.size(18.dp).clickable { onChange(apps - pkg) })
                }),
            )
        }
    }
    if (!locked) OutlinedButton(onClick = onPick) { Text("Choose apps") }
}

@Composable
private fun AppPicker(selected: Set<String>, onDismiss: () -> Unit, onDone: (Set<String>) -> Unit) {
    val c = LocalContext.current
    val all = remember { launchableApps(c) }
    var picked by remember { mutableStateOf(selected) }
    var query by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Block apps") },
        text = {
            Column {
                OutlinedTextField(
                    value = query, onValueChange = { query = it }, singleLine = true,
                    placeholder = { Text("Search") }, modifier = Modifier.fillMaxWidth(),
                    leadingIcon = { Icon(Icons.Filled.Search, null) },
                )
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    items(all.filter { it.second.contains(query, ignoreCase = true) }, key = { it.first }) { (pkg, label) ->
                        Row(
                            Modifier.fillMaxWidth().clickable { picked = if (pkg in picked) picked - pkg else picked + pkg }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(checked = pkg in picked, onCheckedChange = null)
                            Spacer(Modifier.width(12.dp))
                            Text(label)
                        }
                    }
                }
            }
        },
        confirmButton = { Button(onClick = { onDone(picked) }) { Text("Done") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            content()
        }
    }
}

@Composable
private fun Warn(title: String, body: String) = IconRow(Icons.Filled.Warning, title, body, MaterialTheme.colorScheme.error)

@Composable
private fun Hint(text: String) =
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun IconRow(icon: ImageVector, title: String, body: String, tint: Color = MaterialTheme.colorScheme.primary) {
    Row {
        Icon(icon, null, tint = tint)
        Spacer(Modifier.width(12.dp))
        Column {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
