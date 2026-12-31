# Android Auto Parked App Mode

Harbor declares itself as an Android Auto **parked app** so that, from Android 15 onward,
Android Auto can list and launch it on the car screen while the vehicle is parked.

## What is declared

Two localized manifest declarations in `app/src/main/AndroidManifest.xml`:

1. `android:appCategory` on `<application>` — `"video"` by default, `"game"` with
   `-PharborParkedAsGame`.
2. `<category android:name="android.intent.category.CAR_LAUNCHER" />` on `MainActivity`'s
   `MAIN` / `LAUNCHER` intent filter, alongside `LEANBACK_LAUNCHER`.

No `distractionOptimized` metadata, car service, receiver, permission or extra dependency is
added. Android Auto itself blocks launch and exits the app as soon as vehicle motion is
detected; Harbor does not implement any driving-mode bypass.

## Requirements and setup

- Phone on **Android 15 (API 35) or higher** with Android Auto installed.
- Android Auto **18.x+** and a head unit that offers parked apps (availability varies by car
  and is gradually rolled out by Google).
- For a sideloaded / non-Play build such as this fork, enable **Unknown sources** in
  **Android Auto → Developer settings** on the phone; otherwise Android Auto hides
  unlisted apps.
- Video parked apps are officially supported on Android Automotive OS, while **games** are
  the parked category currently supported on Android Auto by Google. Some head units do not
  list `video` apps; on those cars, build with `-PharborParkedAsGame` so Harbor declares
  `android:appCategory="game"` and appears in the parked apps / games list. The app still
  opens only while parked. The category is baked into the installed manifest, so switching
  requires rebuilding and reinstalling the APK (it is not an in-app setting).

```sh
./gradlew -p android-native assembleDebug                      # android:appCategory="video"
./gradlew -p android-native assembleDebug -PharborParkedAsGame # android:appCategory="game"
```

## Side-by-side debug build for testing

Debug builds use `applicationId = "app.harbor.android.autotest"` and the launcher label
`Harbor (Auto Test)`, so the test APK installs next to the Harbor you already have and is
easy to spot in Android Auto's app list. Release builds keep the original id and label.

## Validation

Check the merged manifest in the built APK:

```sh
aapt dump xmltree app/build/outputs/apk/debug/app-debug.apk AndroidManifest.xml \
  | grep -E 'appCategory|CAR_LAUNCHER'
```

To test without a car, use the **Android Auto Desktop Head Unit (DHU)** with an Android 15+
emulator/phone. Note that the DHU does not apply every car's video-app gate, so a real head
unit is the definitive check for the `video` category.

## Upstream sync

All changes live in these three files (`AndroidManifest.xml`, `app/build.gradle.kts`,
`docs/android-auto-parked-mode.md`) as small, localized additions, so future merges from
`9vsv6/Harbor` should apply cleanly. If upstream later adds its own parked-app declarations,
drop this placeholder/category and use theirs.
