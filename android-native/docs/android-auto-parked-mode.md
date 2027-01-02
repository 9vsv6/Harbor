# Android Auto, while parked

The car build of Harbor appears on an Android Auto screen while the car is parked. It is a separate APK,
because Android Auto takes only games as parked apps so far, and that category marks the whole app. The
usual builds declare nothing and are unchanged.

```sh
./gradlew -p android-native assembleRelease -PharborCar         # android:appCategory="game"
./gradlew -p android-native assembleRelease -PharborCar=video   # once Android Auto takes video apps
```

- `app/src/car/AndroidManifest.xml`: the category and the `CAR_LAUNCHER` entry.
- `auto/CarScreen.kt`: tells whether Harbor is on the car's display. There, picture-in-picture is off, and
  playback that stopped when Android Auto covered Harbor can't be resumed from outside the player.
- `auto/AndroidAutoContainer.kt`: keeps pages and player controls clear of the rail on the left.

Android Auto itself opens Harbor only while the car is parked and covers it when the car moves.

Needs Android 15 and a car that offers parked apps. Harbor isn't from Google Play, so turn on **Unknown
sources** in Android Auto's developer settings. The car build has the same id as the usual one and replaces
it; it updates only from a release with `Harbor_X_android-car.apk`.

Google's guide: <https://developer.android.com/training/cars/parked/auto>
