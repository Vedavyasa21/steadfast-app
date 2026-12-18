# Steadfast

**A free, open-source Android app that blocks adult content for good, plus Freedom-style focus sessions.**

No subscription, no ads, no account, no tracking. Nothing leaves your phone, and the code is all here under the MIT license.

- **Adult and 18+ websites are blocked permanently** in every browser and app, on Wi-Fi and mobile data. SafeSearch and YouTube Restricted Mode are forced. Once it's on, there is no off switch.
- **Focus sessions** block the sites and apps you choose for a set time, from 1 hour to 30 days. A session can't be stopped early.
- **No VPN and no battery drain.** Filtering uses Android's own Private DNS setting, and nothing runs in the background.

## Download

**[⬇ Download the latest APK](../../releases/latest)** from the Releases page. It needs Android 10 or newer.

> ⚠️ **Read before installing.** Steadfast is meant to be hard to remove. After you turn protection on, the only way to uninstall it is from Safe mode (see [Removing Steadfast](#removing-steadfast)). Make sure that's what you want.

## Install

### Option A: phone only

1. Download the APK on your phone and open it. Allow "Install unknown apps" for your browser or Files app if asked.
2. Android 13 and newer block Accessibility for apps installed this way. Allow it once:
   Settings → Apps → **Steadfast** → **⋮** (top right) → **Allow restricted settings**.
3. Open Steadfast and follow the setup list:
   - **Guard:** Accessibility → Steadfast → On.
   - **Uninstall protection:** Activate.
   - **Filter:** tap **Copy & open**, then go to **Private DNS** → *Private DNS provider hostname* → paste `family-filter-dns.cleanbrowsing.org` → Save.
4. Tap **Turn on protection**.

If Private DNS is ever changed in this mode, every app stays closed until it's set back.

### Option B: with a computer (strongest)

This lets Steadfast **put Private DNS back by itself** if it's ever changed. You need [Android platform-tools](https://developer.android.com/tools/releases/platform-tools) (adb) and USB debugging switched on.

```powershell
adb install Steadfast-v1.0.0.apk
adb shell pm grant app.steadfast android.permission.WRITE_SECURE_SETTINGS
adb shell appops set app.steadfast ACCESS_RESTRICTED_SETTINGS allow
```

Then do step 3 above (the Filter row is already ticked) and turn **USB debugging** and **Wireless debugging** off. Steadfast won't turn protection on while debugging is on, because a computer could use it to switch the guard off.

## What it does

| Always, once protection is on | How |
|---|---|
| Blocks adult and 18+ sites, plus proxy and VPN sites; forces SafeSearch | Private DNS pointed at the [CleanBrowsing Family Filter](https://cleanbrowsing.org/filters/). |
| Undoes changes to Private DNS | Option B: puts it back automatically. Option A: closes every app until it's set back. |
| Blocks browsers that get around DNS filtering | Opera, UC, Aloha, Tor Browser, Orbot, Puffin, Brave and Edge are always closed. |
| Protects itself | The guard closes Steadfast's App info page, its Accessibility page, Device admin, the uninstall dialog, Developer options, and Chrome's and Firefox's secure-DNS settings. Device admin stops normal uninstalls. |
| Stops tricks | Turning on USB debugging or changing the phone's language closes every app until it's undone. |

| During a focus session only | |
|---|---|
| Your chosen websites, and their subdomains | Closed in Chrome and Firefox (the guard reads the address bar). |
| Your chosen apps | Closed when opened. |
| Apps installed during the session | Won't open until it ends. |

The session timer counts phone uptime, so changing the date doesn't help. It pauses while the phone is off.

**Privacy:** the guard is an Accessibility service. It reads screen text only on Settings, installer and browser screens, to spot the ones above, and keeps nothing. The app has no analytics. Its only network use is looking up www.google.com while the app is open, to check the filter works. Like any DNS filter, your phone's website lookups go to CleanBrowsing ([privacy policy](https://cleanbrowsing.org/privacy/)).

## Honest limits

- **Safe mode** starts the phone without downloaded apps, so the guard doesn't run there. That's also the way to remove Steadfast.
- **A factory reset** removes everything.
- **Some Wi-Fi networks** (offices, schools, hotels) block encrypted DNS and will show "No internet". Use mobile data there.
- **DNS filtering can't see inside sites.** Pages on mixed sites, and apps with their own encrypted DNS, can slip through. The Family filter blocks some mixed sites, such as Reddit, entirely.
- **Session websites are only caught in Chrome and Firefox.** To block a site in any other browser during a session, add that browser to the session's blocked apps.
- **After an app or phone update**, Android may switch the guard off. Steadfast then shows a red warning; switch it back on in Accessibility.
- **Phone makers name Settings screens differently.** Steadfast was tested on Vivo/iQOO (OriginOS 6, Android 16).

## Removing Steadfast

There's deliberately no off switch in the app. To remove it:

1. Hold Power, then long-press **Power off** → **Safe mode**.
2. Settings → Security → **Device admin apps** → Steadfast → Deactivate.
3. Uninstall Steadfast, then restart normally.
4. Set **Private DNS** back to Automatic if you no longer want filtering.

## Building from source

You need JDK 17 or 21 and the Android SDK (platform 35). Then:

```powershell
gradle testDebugUnitTest assembleRelease
```

The APK is saved to `app/build/outputs/apk/release/`. Adding `-PallowAdb` makes a **test build** that runs with USB debugging on and writes a debug log. Never use one for real protection.

The project is Kotlin with Jetpack Compose. The main files are:

| File | What it does |
|---|---|
| `GuardService.kt` | The Accessibility guard |
| `Rules.kt` | Filter and safety checks |
| `Store.kt` | Session timer and lists |
| `MainActivity.kt` | The app's screen |

## License

[MIT](LICENSE): free to use, change and share.
