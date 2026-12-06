# Outage Map for Android

The Outage Map status page as a native Android app, written in Kotlin, that notifies you when a service you follow goes down.

## How it works

The web app checks providers from a server because browsers block cross-site requests. An Android app has no such restriction, so the phone checks the 53 official status pages itself. It needs no server or account and sends nothing anywhere.

- **The screen** is native: Kotlin on the Android framework's own views, with no WebView, AndroidX or Compose. It follows Material 3: colours from the phone's wallpaper on Android 12 and newer (status colours stay fixed, because colour means status), edge-to-edge drawing behind the system bars, and the Figtree font (`assets/fonts`, SIL Open Font License). The hero card shows the verdict, tinted by the worst status, with one bar per service, worst first. Below it come active issues as cards and every service in segmented groups that chips filter by category. There is pull to refresh, a full-screen search, a draggable notification settings sheet, and a circular reveal when switching between light and dark. All motion uses one set of easing curves (`Motion.kt`) and follows the phone's animation setting. The 53 logos are vector drawables converted from `web/components/icons` and checked against the originals in both themes.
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

## Updating from 1.x (the WebView version)

Version 2.2.0 installs over 2.1.0, 2.0.x and 1.0.0 (2.0.0 crashed on launch on Android 11 and newer). After updating from 2.0.x, a followed service that is down at that moment alerts once, because older versions didn't record which alerts were shown. Users keep their notification settings, followed services, alert history and scheduled background check. The package name, signing key, storage keys, notification channels and IDs, background job ID, launcher icon and notification icon are all unchanged. The in-app theme choice starts from "follow the phone" again, because the old one lived in the web page's storage.

## Building

From the repository root:

```bash
./scripts/build-apk.sh                               # → dist/outage-map-<version>.apk
./scripts/test-android.sh                            # unit tests; parser parity when web/ is present
```

The build needs a JDK 17 or newer, the Kotlin compiler (`kotlinc` 2.0 or newer, e.g. `sdk install kotlin`), python3, and Android SDK build tools with platform 34. Set `ANDROID_HOME` (or `ANDROID_JAR`); the script also looks in `~/Library/Android/sdk` and `~/Android/Sdk`. bun is optional: when the upstream `web/` checkout is next to `android/`, the build refreshes the service list from `web/lib/services.ts`. The tests need `kotlinc` and python3; parser parity also needs `web/` and bun.

You can also open `android/` in Android Studio, which builds the same app with Gradle. The only plugin added is Kotlin 2.0.21; the app has no library dependencies. The Gradle files have not been run here, and `scripts/build-apk.sh` is the canonical build. The Gradle wrapper scripts are not included: Android Studio downloads the Gradle version named in `android/gradle/wrapper/gradle-wrapper.properties`.

To add a service:

1. Add it to `android/app/src/main/assets/services.json`.
2. Add a `logo_<name>.xml` vector drawable under `android/app/src/main/res/drawable/`, and the name → drawable mapping in `android/app/src/main/java/com/outagemap/app/Logos.kt` (the key must match the service's `name` in `services.json`).
3. Rebuild.

With the upstream `web/` checkout next to `android/`, the original flow also works: add the service to `web/lib/services.ts`, run `scripts/logos/convert.sh` to convert its logo, then rebuild. That needs node and npm.

To release an update, bump the two lines in `android/app/src/main/java/com/outagemap/app/BuildInfo.kt`, then rebuild.

The app targets Android 14 (API 34). Google Play requires a newer target SDK for new releases; before publishing there, raise `compileSdk`/`targetSdk` in `android/app/build.gradle` and `TARGET_SDK` in `scripts/build-apk.sh` together, along with the Android Gradle plugin.

## Signing key

`android/keystore/` holds the key the APK is signed with, and its password. Every future update must be signed with the same key, or Android will refuse to install it over the existing app.

- Back up this folder privately.
- It is listed in `.gitignore`. Never push it to the public repo.
- If the folder is missing, `scripts/build-apk.sh` stops instead of creating a new key. For a genuinely first build, run `ALLOW_NEW_KEY=1 ./scripts/build-apk.sh`.

## Layout

- `android/`: the app. Open this folder in Android Studio.
  - `app/src/main/java/com/outagemap/app/` (Kotlin):
    - `StatusParsers` and `StatusChecker`: the status checks.
    - `AlertRules`: when to notify.
    - `Notifier`, `CheckJobService` and `Scheduler`: notifications and the background job.
    - `Monitor` and `Store`: one check at a time, and what the phone remembers.
    - `MainActivity`, `Dashboard`, `ServiceRow`, `SearchDialog`, `SettingsSheet` and `Ui`: the screen.
    - `StatusMeta` and `Snapshot`: the screen's wording and verdicts, unit tested.
    - `Logos`: generated by `scripts/logos/convert.sh`.
    - `CrashReport`: if the app ever crashes, the next launch shows the error with a Copy button instead of closing again.
  - `app/src/main/res/`: colour tokens for light and dark themes (`values`, `values-night`), the logos (`drawable/logo_*`), the Lucide icons (`drawable/lucide_*`), and the unchanged launcher and notification icons.
  - `test/`: the Kotlin unit tests, and the parity fixtures and oracle.
- `scripts/`: `build-apk.sh`, `test-android.sh`, and the logo tooling.
  - `scripts/logos/pathdata.py`: checks every vector drawable against a port of Android's own path parser (run by `test-android.sh`).
  - `scripts/logos/convert.sh`: regenerates the logos and `Logos.kt` when the upstream `web/` checkout is present.
- `web/` (optional): the upstream Next.js website, when checked out next to `android/`. Its `lib/services.ts` is the source of the service list, and `lib/status-fetcher.ts` is the parser the Kotlin port is tested against. The app builds and ships without it.

The app runs on Android 8.0 and newer.
