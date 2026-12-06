# Outage Map for Android

The Outage Map status page as a native Android app, written in Kotlin, that notifies you when a service you follow goes down.

## How it works

The web app checks providers from a server because browsers block cross-site requests. An Android app has no such restriction, so the phone checks the 53 official status pages itself. It needs no server or account and sends nothing anywhere.

- **The screen** is native: Kotlin on the Android framework's own views, with no WebView, AndroidX or Compose. Version 3 is a dark infrastructure dashboard in the spirit of Linear, Vercel and Grafana: flat surfaces with 1dp borders, no gradients or shadows, small radii, dense type, and colour reserved for status. Every colour, size, radius and type style comes from one place (`Tokens.kt`), and every screen is built from one component library (`Components.kt`). Inter is used for words and JetBrains Mono for counts and timestamps (`assets/fonts`, both SIL Open Font License, subset to Latin). Four tabs:
  - **Overview**: the app bar (OutageMap, the bell), a monitoring line with the last update and a refresh button, four counts (operational, degraded, outages, maintenance) that filter the lists when tapped, search with a filter sheet, category chips, the active incidents (outages before degradations), and every other service as a three-column grid or a list.
  - **Services**: every service grouped by category with a summary per group ("2 of 9 affected"), its own search, status segments and filter sheet.
  - **Watchlist**: the services you follow, problems first, and the ones you don't. Following is the notification settings' follow list, so the watchlist and the alerts always agree.
  - **Settings**: alerts on or off, what to alert about, how often to check in the background, battery access, a test notification, and the about section.

  Tapping any service opens its details in a bottom sheet: status and what it means, the last change, when and where it was checked, its alerts, and its status page. The bell opens the last day's status changes. There is pull to refresh, skeletons while the first check runs, offline and error states that keep the last check on screen, haptic ticks on selections, and a short crossfade between grid and list and between tabs. All motion uses one set of easing curves (`Motion.kt`) and follows the phone's animation setting. The 53 logos are vector drawables converted from `web/components/icons`.
- **The checking** is a Kotlin port of `web/lib/status-fetcher.ts`. All 12 parsers are tested against the original TypeScript on about 20,000 responses and give identical verdicts.
- **Notifications** come from a background job that Android runs every 15 or 30 minutes, or every hour, even with the app closed:
  - You get one alert per incident, with the service's logo, plus an update if it gets worse and an optional recovery notice.
  - A followed service that is down and that you haven't been told about alerts on the next check. That includes problems that started while the phone was offline, problems already ongoing at the first check, and problems first seen while notifications were blocked.
  - When the phone gets back online, a check runs as soon as Android allows, instead of waiting for the next interval.
  - Unfollowing a service or turning alerts off removes its notification.
  - A status page that doesn't answer never triggers an alert.
  - Tapping an alert opens the app on that service.
  - The bell opens the settings. There you can choose major outages only, or outages and degraded performance. You can also turn maintenance and recovery alerts on or off, and follow or unfollow each service.

Alerts are not instant. Android decides exactly when background jobs run, and may hold them back while the phone sleeps. "Allow background checks" in the settings sheet helps. Instant push would need a server and Firebase Cloud Messaging.

## Updating

Version 3.0.0 installs over every earlier version (2.2.0, 2.1.0, 2.0.x and 1.0.0). Users keep their notification settings, followed services, alert history and scheduled background check. The package name, signing key, storage keys, notification channels and IDs, background job ID, launcher icon and notification icon are all unchanged. The app is now always dark, so the light/dark switch of 2.x is gone; its saved choice is left in storage and ignored. The overview remembers grid or list in a new key.

After updating from 2.0.x, a followed service that is down at that moment alerts once, because those versions didn't record which alerts were shown.

## Building

```bash
ANDROID_HOME=~/Android/Sdk ./android/scripts/build-apk.sh   # → dist/outage-map-<version>.apk
./android/scripts/test-android.sh                            # unit tests (+ parser parity when web/ is present)
```

The scripts run from `android/scripts/` or, as before, from a `scripts/` folder at the repository root. The build needs a JDK 17 or newer, the Kotlin compiler (`kotlinc` 2.0 or newer, e.g. `sdk install kotlin`), and Android build tools with platform 34. Set `ANDROID_JAR` to use an `android.jar` outside the SDK, and `KOTLINC` for a compiler that isn't on the PATH. Bun is optional: with it and `web/`, the build refreshes the service list from `web/lib/services.ts`; otherwise it uses the committed `assets/services.json`. The tests need `kotlinc` and python3, plus bun and `web/` for the parity check.

The build dexes with `d8` when it is installed. Without it (Debian and Ubuntu package the build tools without d8: `apt install aapt zipalign apksigner dalvik-exchange`), it uses `dx`, which can't desugar `invokedynamic`. The app is compiled with class-based lambdas so its own bytecode has none, and `scripts/dex_safety.py` proves, by reachability from the app's code, that the few Kotlin standard library methods that use it are never run; the build stops if that ever changes.

You can also open `android/` in Android Studio, which builds the same app with Gradle. The only plugin added is Kotlin 2.0.21; the app has no library dependencies. These Gradle files have not been run here.

To add a service:

1. Add it to `web/lib/services.ts`.
2. Run `scripts/logos/convert.sh` to convert its logo. This needs node and npm.
3. Rebuild.

To release an update, bump the two lines in `android/app/src/main/java/com/outagemap/app/BuildInfo.kt`, then rebuild.

## Signing key

`android/keystore/` holds the key the APK is signed with, and its password. Every future update must be signed with the same key, or Android will refuse to install it over the existing app.

- Back up this folder privately.
- It is listed in `.gitignore`. Never push it to the public repo.

## Layout

- `web/`: the Next.js website, unchanged. Its `lib/services.ts` is still the source of the service list. The app no longer uses `lib/native.ts` or `components/status/notification-settings.tsx`, which bridged to the old WebView. The website runs the same with or without them.
- `android/app/src/main/java/com/outagemap/app/` (Kotlin):
  - `StatusParsers` and `StatusChecker`: the status checks.
  - `AlertRules`: when to notify.
  - `Notifier`, `CheckJobService` and `Scheduler`: notifications and the background job.
  - `Monitor` and `Store`: one check at a time, and what the phone remembers.
  - `Tokens` (colours, spacing, radii, sizes, type), `Motion` (easing and durations), `Ui` (view helpers) and `Components` (metric cards, search, chips, segmented control, switches, grouped lists, callouts, empty states, service rows and tiles, the grid, bottom navigation, snackbar): the design system.
  - `MainActivity`, `AppShell` (app bar, monitoring line, tabs, insets), `OverviewPage`, `ServicesPage`, `WatchlistPage`, `SettingsPage`, `Sheets` (service details, filters, activity) and `PullRefresh`: the screen.
  - `StatusMeta`, `ServiceFilter` and `Snapshot`: the screen's wording, verdicts, filtering and ordering, unit tested.
  - `Logos`: generated by `scripts/logos/convert.sh`.
  - `CrashReport`: if the app ever crashes, the next launch shows the error with a Copy button instead of closing again.
- `android/app/src/main/res/`: the window colour and the logos' fills (`values`, `values-night`), the logos (`drawable/logo_*`), the Lucide icons (`drawable/lucide_*`, made by `scripts/icons/lucide_to_vector.py`), and the unchanged launcher and notification icons.
- `android/test/`: the Kotlin unit tests, and the parity fixtures and oracle.
- `scripts/logos/pathdata.py`: checks every vector drawable, logos and icons, against a port of Android's own path parser (run by `test-android.sh`).

The app runs on Android 8.0 and newer.
