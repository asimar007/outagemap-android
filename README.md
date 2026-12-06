# OutageMap for Android

**The status of the 53 cloud, AI and developer services your stack depends on, read straight from each provider's official status page, on your phone. When a service you follow goes down, you get an alert, even with the app closed.**

![Version 3.0.1](https://img.shields.io/badge/version-3.0.1-FAFAFA?labelColor=18181B)
![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B-22C55E?labelColor=18181B&logo=android&logoColor=white)
![Kotlin 2.0](https://img.shields.io/badge/Kotlin-2.0-3B82F6?labelColor=18181B&logo=kotlin&logoColor=white)
![No dependencies](https://img.shields.io/badge/dependencies-none-A1A1AA?labelColor=18181B)

No server, no account, no tracking, no WebView. The phone checks the status pages itself, and nothing about you leaves it.

---

## Contents

- [Highlights](#highlights)
- [Screens](#screens)
- [How it works](#how-it-works)
- [Alerts](#alerts)
- [Supported services](#supported-services)
- [Install](#install)
- [Using the app](#using-the-app)
- [Design system](#design-system)
- [Build from source](#build-from-source)
- [Tests](#tests)
- [Project structure](#project-structure)
- [Common tasks](#common-tasks)
- [Privacy](#privacy)
- [Version history](#version-history)
- [Credits and licences](#credits-and-licences)

---

## Highlights

- **Fast access to incidents.** Outages come first, then degraded services, then maintenance. Four counts at the top show the whole picture at a glance.
- **Official sources only.** Every status comes from the provider's own status page or API. Twelve parsers cover Atlassian Statuspage, incident.io, RSS and the custom formats.
- **Alerts that don't nag.** You get one notification per incident, an update only if it gets worse, and an optional recovery notice. A status page that doesn't answer never triggers an alert.
- **Built for developers.** The app is a dense, dark dashboard in the spirit of Linear, Vercel and Grafana, with mono numbers and timestamps, keyboard shortcuts, and the source format of every service.
- **Native and light.** Kotlin on Android's own views, with no AndroidX, no Compose, no WebView and no library dependencies. The APK is about 1.6 MB.

---

## Screens

The app has four tabs, a fixed app bar and a monitoring line.

| Screen | What's on it |
| --- | --- |
| **App bar** | The OutageMap mark, the title and subtitle, and a bell that opens the last day's status changes. A red dot on the bell means alerts are on but Android is blocking them. |
| **Monitoring line** | A status dot with its state (*Monitoring active*, *Connecting*, *Offline*, *Refresh failed*, *Can't reach status pages*), the time of the last check in mono, and a refresh button. |
| **Overview** | Four counts in a 2×2 grid (operational, degraded, outages, maintenance). Tap a count to filter by it. Below come search with a filter sheet (status, category, sort), the **active incidents**, worst first, and **other services** as a three-column grid or a list. |
| **Services** | Every service grouped by category, each group with a summary such as *2 of 9 affected*. It has its own search, status segments (All, Issues, Operational, No data) and filter sheet. |
| **Watchlist** | The services you follow, problems first, and the ones you don't, with one-tap follow and unfollow (and Undo). Following is the same list the alerts use, so the two always agree. |
| **Settings** | Alerts on or off, what to alert about, the background check interval, battery access, a test notification, and the about section. |
| **Service sheet** | Opens from any service. It shows the status and what it means, the last change (*Operational → Degraded · 12m ago*), when and where the service was checked, the source format, its alert switch, and a button to its status page. |

Every screen has pull to refresh, skeletons while the first check runs, and offline and error states that keep the last good check on screen. The layout adapts to the screen width: the grid gains columns on large phones and tablets, the counts sit in one row, and content is centred at most 840dp wide.

---

## How it works

There is no backend: the phone checks the status pages itself, directly and in parallel.

```mermaid
flowchart LR
    open["App open<br/>every minute"] --> monitor
    job["Background job<br/>every 15, 30 or 60 min"] --> monitor
    monitor["Monitor<br/>one check at a time"] --> checker["StatusChecker<br/>8 threads, 60 s deadline"]
    checker --> parsers["12 parsers"]
    parsers --> rules["AlertRules"]
    rules --> store[("Store")]
    rules --> notifier["Notifier"]
    store --> ui["AppShell and pages"]
```

- **One check at a time.** The app and the background job share [`Monitor`](android/app/src/main/java/com/outagemap/app/Monitor.kt), so they share one memory of what was last seen and never alert twice. The app reuses a check under 15 seconds old, and the job reuses one under a minute old. A check you ask for (pull, refresh, `r`) always goes to the network.
- **Light on data.** Services that share an endpoint are polled once. An HTTP cache lets unchanged pages answer *304 Not Modified*. Each page gets two attempts.
- **Honest about failure.** A page that doesn't answer shows **No data**, which is not evidence of an outage. If nothing answers at all, the phone is treated as offline. The last good check stays on screen, and a catch-up check runs as soon as Android sees a connection again.
- **Proven parsers.** [`StatusParsers`](android/app/src/main/java/com/outagemap/app/StatusParsers.kt) and [`StatusChecker`](android/app/src/main/java/com/outagemap/app/StatusChecker.kt) are a Kotlin port of OutageMap's original TypeScript checker, verified against it on about 20,000 status-page responses with identical verdicts.

---

## Alerts

A background job checks every 15 or 30 minutes, or every hour, even with the app closed. [`AlertRules`](android/app/src/main/java/com/outagemap/app/AlertRules.kt) decides what to send, based on what you have actually been told rather than on what changed between two checks:

- **One alert per incident**, with the service's logo. After that, only getting worse alerts again. Easing off quietly updates the existing notification.
- **Nothing missed.** A followed service that is down and that you haven't been told about alerts on the next check. That covers problems that started while the phone was offline, problems already ongoing at the first check, and problems first seen while notifications were blocked.
- **Recoveries** post a notice (optional) or clear the alert. So do unfollowing a service and turning alerts off.
- **No false alarms.** A status page that doesn't answer leaves the last known status in place, so a flaky page can never raise an alert, or raise one again when it comes back.
- **Tapping an alert** opens the app on that service. **Open status page** goes straight to the provider.

| Channel | Importance | When |
| --- | --- | --- |
| Outages and degraded performance | High | A followed service went down or got worse |
| Scheduled maintenance | Default | A followed service started planned work (off by default) |
| Recoveries | Default | A followed service is operational again |

Alerts are not instant. Android decides exactly when background jobs run and may hold them back while the phone sleeps. **Allow background checks** in Settings helps. Instant push would need a server and Firebase Cloud Messaging, which this app avoids by design.

---

## Supported services

53 services in 11 categories. The list lives in [`services.json`](android/app/src/main/assets/services.json).

| Category | # | Services |
| --- | ---: | --- |
| Cloud | 9 | AWS, Google Cloud, Microsoft Azure, DigitalOcean, Vercel, Netlify, Render, Railway, Heroku |
| AI | 7 | Claude, OpenAI, DeepSeek, Kimi, Groq, Perplexity, Hugging Face |
| Developer Tools | 12 | GitHub, GitLab, Bitbucket, NPM, Figma, Jira, Notion, Docker, Linear, Clerk, Postman, HashiCorp |
| Databases | 6 | MongoDB, Supabase, Firebase, PlanetScale, Upstash, Pinecone |
| Communication | 7 | Slack, Discord, Zoom, Loom, Twilio, Reddit, HubSpot |
| CDN & DNS | 3 | Cloudflare, Cloudinary, ImageKit |
| CI/CD | 1 | CircleCI |
| Email | 3 | SendGrid, Mailgun, Resend |
| Analytics | 3 | Datadog, Sentry, Grafana |
| Education | 1 | Udemy |
| Payments | 1 | Stripe |

37 services use the Atlassian Statuspage API. The others use incident.io (3), RSS (2), Google Cloud's feed (2), Statuspage summaries (2), Instatus, Better Stack, Status.io, Heroku, Slack, Railway and FlashDuty (1 each).

---

## Install

1. Download `outage-map-<version>.apk` to your phone.
2. Open it, and allow your browser or file manager to install apps when Android asks.
3. On Android 13 and newer, allow notifications when OutageMap asks. Alerts are the point of the app.

It needs **Android 8.0 (API 26) or newer**. A new version installs over any earlier one (3.0.x, 2.x and the 1.0 WebView version) and keeps your followed services, alert settings, alert history and background schedule.

| Permission | Why |
| --- | --- |
| `INTERNET`, `ACCESS_NETWORK_STATE` | To read status pages, and to know when the phone is offline |
| `POST_NOTIFICATIONS` | To show alerts (Android 13+) |
| `RECEIVE_BOOT_COMPLETED` | To keep the background check scheduled after a restart |
| `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | Only for the optional **Allow background checks** prompt |

---

## Using the app

- **Find a service.** Type in the search bar. It matches names first, then categories ("cloud", "tools"). The sliders icon opens filters for status, category and sort, and a dot on the icon means filters are applied.
- **Focus on one status.** Tap a count on the Overview, or pick a status in the filter sheet. Tap the same count again to clear it.
- **Grid or list.** The toggle next to *Other services* switches views. The app remembers your choice.
- **Follow less.** Unfollow services on the Watchlist tab, or switch alerts off for one service in its sheet.
- **Back** from any tab returns to the Overview before it leaves the app.

With a keyboard attached (Chromebooks, tablets, DeX):

| Key | Action |
| --- | --- |
| `/` or `Ctrl`/`Cmd` + `K` | Search |
| `j` / `k` | Move to the next or previous service |
| `o` | Open the focused service's status page |
| `r` | Refresh now |
| `1` to `4` | Switch tabs |

---

## Design system

Every colour, size, radius and type style is a token in [`Tokens.kt`](android/app/src/main/java/com/outagemap/app/Tokens.kt), and every screen is assembled from the components in [`Components.kt`](android/app/src/main/java/com/outagemap/app/Components.kt). A change to a token reaches every screen.

**Rules.** Flat surfaces with 1dp borders. No gradients, glassmorphism or shadows. Small radii. Short motion, and only to show a change. Colour is reserved for status, so it always means status. Switches and buttons are monochrome.

**Colour** (`Tokens.Color`)

| Token | Value | Use |
| --- | --- | --- |
| `BG` | `#09090B` | App background |
| `CARD` | `#18181B` | Cards, inputs, sheets, rows |
| `BORDER` | `#27272A` | 1dp borders and dividers |
| `TEXT` | `#FAFAFA` | Primary text, active tab, primary button |
| `TEXT_SECONDARY` | `#A1A1AA` | Secondary text |
| `TEXT_MUTED` | `#71717A` | Placeholders, inactive tabs, zero counts |
| `OPERATIONAL` | `#22C55E` | Operational |
| `DEGRADED` | `#F59E0B` | Degraded performance |
| `OUTAGE` | `#EF4444` | Major outage |
| `MAINTENANCE` | `#3B82F6` | Under maintenance |
| `UNKNOWN` | `#71717A` | No data |

**Space and shape.** Screen padding 16dp (24dp from 600dp wide). Component spacing 12dp, with 8dp inside grids and 24dp between sections. Radii are 8dp (inputs, buttons, tiles), 10dp (service cards) and 12dp (metric cards, grouped lists, sheets). Borders are 1dp. Touch targets are at least 48dp.

**Type.** Inter is used for words and JetBrains Mono for counts and timestamps.

| Style | Size / line | Weight | Font |
| --- | --- | --- | --- |
| `APP_TITLE` | 16 / 20 sp | 700 | Inter |
| `SHEET_TITLE` | 16 / 22 sp | 600 | Inter |
| `SECTION` | 14 / 20 sp | 600 | Inter |
| `TITLE` | 14 / 20 sp | 500 | Inter |
| `BODY` / `BODY_SM` | 14 / 20, 13 / 18 sp | 400 | Inter |
| `LABEL` / `CAPTION` / `MICRO` | 12 / 16, 12 / 16, 11 / 14 sp | 500, 400, 500 | Inter |
| `METRIC` | 24 / 28 sp | 600 | JetBrains Mono |
| `MONO` / `MONO_SM` | 12 / 16, 11 / 14 sp | 400, 500 | JetBrains Mono |

**Components.** `MetricCard`, `SearchField`, `Segmented`, `ToggleSwitch`, `RadioDot`, `Group` and `SettingRow` (grouped lists), `Callout`, `EmptyState`, `StatusDot` and `StatusBadge`, `ServiceRow`, `ServiceTile`, `FlowGrid`, `BottomNav`, `Snackbar`, `Skeleton`, and the bottom sheets in [`Sheets.kt`](android/app/src/main/java/com/outagemap/app/Sheets.kt). Motion (easing curves and 120, 200 and 280 ms durations) lives in [`Motion.kt`](android/app/src/main/java/com/outagemap/app/Motion.kt) and follows the phone's animation setting.

---

## Build from source

| Tool | Version | Notes |
| --- | --- | --- |
| JDK | 17+ | |
| Kotlin compiler (`kotlinc`) | 2.0+ | e.g. `sdk install kotlin`, or the zip from JetBrains' releases |
| Android build tools | `aapt2`, `zipalign`, `apksigner`, and `d8` or `dx` | From the Android SDK, or Debian/Ubuntu: `apt install aapt zipalign apksigner dalvik-exchange` |
| Android platform | API 34 `android.jar` | From the SDK (`platforms;android-34`) |
| Python | 3 | Used by the build checks |

From the repository root:

```bash
ANDROID_HOME=~/Android/Sdk ./android/scripts/build-apk.sh   # builds, signs and verifies dist/outage-map-<version>.apk
./android/scripts/test-android.sh                            # unit tests and drawable checks
```

| Variable | Default | Use |
| --- | --- | --- |
| `ANDROID_HOME` | `~/Android/Sdk` | Finds the newest build tools and the platform |
| `ANDROID_JAR` | `$ANDROID_HOME/platforms/android-34/android.jar` | An `android.jar` kept outside the SDK |
| `KOTLINC` / `KOTLIN_HOME` | from `PATH` | A Kotlin compiler that isn't on the PATH |

The build runs without Gradle: `aapt2` compiles the resources, `kotlinc` compiles the code, `d8` or `dx` converts it to dex, and the APK is aligned, signed with the key in `keystore/` and verified. It prints the package, SDK levels and permissions at the end.

**d8 or dx.** The build uses `d8` when it's installed. Without it, it falls back to `dx`, which can't desugar `invokedynamic`. The app is compiled with class-based lambdas, so its own code never needs desugaring. [`scripts/dex_safety.py`](android/scripts/dex_safety.py) then proves, by reachability from the app's code, that the few Kotlin standard library methods that use `invokedynamic` are never run. If that ever changes, the build stops and prints the call path.

**Android Studio.** Open `android/` to build the same app with Gradle (`app/build.gradle`). The only plugin is Kotlin 2.0.21, and there are no library dependencies. The release builds come from `build-apk.sh`, and the Gradle files have not been run.

---

## Tests

```bash
./android/scripts/test-android.sh
```

The tests run on the JVM, with no phone or emulator, and cover:

- **Alert rules:** one alert per incident, escalation, easing off, recoveries, unfollowing, offline gaps, blocked notifications.
- **Settings:** storage and lenient parsing.
- **The checker:** retries, the 60-second deadline, shared endpoints.
- **Notification wording**, and the screen's wording and verdicts.
- **Filtering and ordering:** search ranking, status scopes, categories, sort order, recent changes.
- **The real service list:** 53 services, known parsers, HTTPS endpoints, unique names and notification IDs.
- **Every vector drawable** is checked against a port of Android's own path parser ([`scripts/logos/pathdata.py`](android/scripts/logos/pathdata.py)), because a path Android can't read crashes the app when it's first drawn.

---

## Project structure

```text
outage-map/
├── README.md
├── .gitignore
└── android/
    ├── app/src/main/
    │   ├── AndroidManifest.xml
    │   ├── assets/
    │   │   ├── services.json            the 53 services
    │   │   └── fonts/                   Inter and JetBrains Mono (subset), with their licences
    │   ├── java/com/outagemap/app/
    │   │   ├── MainActivity.kt          state, checks, permissions, navigation
    │   │   ├── AppShell.kt              app bar, monitoring line, tabs, insets
    │   │   ├── OverviewPage.kt          counts, search, incidents, grid / list
    │   │   ├── ServicesPage.kt          services by category
    │   │   ├── WatchlistPage.kt         followed services
    │   │   ├── SettingsPage.kt          alerts, interval, about
    │   │   ├── Sheets.kt                service details, filters, activity
    │   │   ├── Tokens.kt                design tokens and fonts
    │   │   ├── Components.kt            the component library
    │   │   ├── Ui.kt, Motion.kt         view helpers, motion tokens
    │   │   ├── PullRefresh.kt           pull to refresh
    │   │   ├── ServiceFilter.kt         filtering and ordering (unit tested)
    │   │   ├── StatusMeta.kt            wording and verdicts (unit tested)
    │   │   ├── Monitor.kt               one check at a time, offline handling
    │   │   ├── StatusChecker.kt         fetching, retries, deadline
    │   │   ├── StatusParsers.kt         the 12 status-page formats
    │   │   ├── AlertRules.kt            when to notify
    │   │   ├── Notifier.kt              notifications and channels
    │   │   ├── CheckJobService.kt       the background job
    │   │   ├── Scheduler.kt             scheduling the job
    │   │   ├── Store.kt                 what the phone remembers
    │   │   ├── Snapshot.kt, Status.kt, ServiceInfo.kt, NotifySettings.kt, NotificationText.kt
    │   │   ├── Logos.kt                 service name to logo
    │   │   ├── CrashReport.kt           shows the last crash on the next launch
    │   │   └── BuildInfo.kt             the version
    │   └── res/
    │       ├── drawable/logo_*.xml      53 service logos (vector)
    │       ├── drawable/lucide_*.xml    interface icons (vector)
    │       ├── mipmap-*/                launcher icon
    │       └── values*/                 window colour, logo fills, theme
    ├── scripts/
    │   ├── build-apk.sh                 build, sign, verify
    │   ├── test-android.sh              all tests
    │   ├── dex_safety.py                the dx reachability check
    │   ├── icons/lucide_to_vector.py    Lucide SVG to vector drawable
    │   └── logos/                       pathdata.py (checks every drawable) and the SVG logo converters
    ├── test/                            unit tests, and the parser parity fixtures
    ├── keystore/                        the signing key (private, git-ignored)
    ├── app/build.gradle, build.gradle, settings.gradle, gradle.properties
    └── gradle/wrapper/
```

The build writes to `build/` and `dist/` at the repository root. Both are git-ignored, as are `android/keystore/` and Android Studio's files.

---

## Common tasks

### Add a service

1. Add an entry to [`services.json`](android/app/src/main/assets/services.json):
   ```json
   {
     "name": "Example",
     "category": "Developer Tools",
     "url": "https://status.example.com/",
     "apiUrl": "https://status.example.com/api/v2/status.json",
     "apiType": "statuspage"
   }
   ```
   `url` is the page people open. `apiUrl` is what the app polls, and `apiType` names its parser: `statuspage`, `atlassian_summary`, `incidentio`, `instatus`, `betterstack`, `statusio`, `rss`, `google`, `heroku`, `slack`, `railway_html` or `flashduty_html`.
2. Add the official logo as a vector drawable, `android/app/src/main/res/drawable/logo_example.xml`. In Android Studio, use **File → New → Vector Asset → Local file** with the provider's SVG. Then map it in [`Logos.kt`](android/app/src/main/java/com/outagemap/app/Logos.kt): `"Example" to R.drawable.logo_example`.
3. Update the service count (53) in the catalog checks of [`AppTests.kt`](android/test/kotlin/com/outagemap/app/AppTests.kt).
4. Run the tests, then rebuild. The tests check the parser type, the HTTPS endpoint, unique names and notification IDs, and that Android can read the logo's paths.

### Add an interface icon

```bash
npm pack lucide-static && tar xzf lucide-static-*.tgz
python3 android/scripts/icons/lucide_to_vector.py package/icons android/app/src/main/res/drawable <icon-name> ...
python3 android/scripts/logos/pathdata.py check android/app/src/main/res/drawable
```

### Release an update

1. Bump `VERSION_CODE` and `VERSION_NAME` in [`BuildInfo.kt`](android/app/src/main/java/com/outagemap/app/BuildInfo.kt). Both builds read them from there.
2. Run `./android/scripts/test-android.sh`, then `./android/scripts/build-apk.sh`.
3. Attach `dist/outage-map-<version>.apk` to a new release on the repository's **Releases** page (tag it `v<version>`).

### The signing key

`android/keystore/` holds the release key and its password. **Every update must be signed with the same key, or Android will refuse to install it over the existing app.** Back the folder up privately. It is git-ignored: never push it to a public repository. If it's missing, the build creates a new key, and that APK can't update existing installs.

---

## Privacy

- The app checks the status pages from the phone. No server of ours is involved.
- There is no account and no analytics, and nothing about you is sent anywhere.
- Requests carry a user agent with the app's name, version and website (`OutageMap/<version> (+https://outagemap.vercel.app)`), and nothing about you.
- Settings and the last check are stored locally in the app's private storage.
- If the app crashes, the report stays on the phone until you choose to copy it.

---

## Version history

**3.0.1**
- Removed the category chip row under the search bar. Category filtering is now in the filter sheet, with status and sort, and the active filters show in one line under the search bar.
- Fixed buttons and icon buttons losing their padding. Ripple backgrounds built from inset layers replaced it, which made button text touch the edges and icons draw too large.

**3.0.0**
- Redesigned as a dark infrastructure dashboard: a token-based design system, Inter and JetBrains Mono, four tabs (Overview, Services, Watchlist, Settings), service, filter and activity sheets, grid and list views, skeletons, offline states and haptics.
- The app is now always dark, so the light/dark switch of 2.x is gone. Its saved choice is kept and ignored.

**2.2.0.** A native Kotlin app, replacing the WebView version. Version 2.0.0 crashed on launch on Android 11 and newer.

**Upgrading.** Every version installs over the earlier ones and keeps settings, followed services, alert history and the background schedule. The package name, signing key, storage keys, notification channels and IDs, background job ID, launcher icon and notification icon have never changed. After an update from 2.0.x, a followed service that is down at that moment alerts once, because those versions didn't record which alerts were shown.

---

## Credits and licences

- Built by **Asim**. Free and open source, no signup.
- **[Inter](https://github.com/rsms/inter)** and **[JetBrains Mono](https://github.com/JetBrains/JetBrainsMono)**: SIL Open Font License 1.1 (licences in [`assets/fonts`](android/app/src/main/assets/fonts)). They're shipped subset to Latin.
- **[Lucide](https://lucide.dev)** icons: ISC License.
- Service names and logos are trademarks of their owners and are used only to identify each service's status. OutageMap is not affiliated with any of them.
