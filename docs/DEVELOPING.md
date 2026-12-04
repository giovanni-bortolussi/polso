# Developing Polso

The app lives in [`android/`](../android/): Kotlin and Jetpack Compose, minSdk 29 (Android 10).
See [`android/README.md`](../android/README.md) for a short tour of the code.

## Build

Open `android/` in Android Studio, or from the repository root (needs Java 17 or 21):

    ./android/gradlew -p android :app:assembleRelease

Releases are signed with a private key that is not in this repository: GitHub keeps it as an Actions secret, and the
maintainer's computer keeps the original. The APK uses key rotation from the old public test key (`android/test-signing.jks`)
to the private key, described by the public lineage in `android/signing/`. Phones with a release refuse anything signed with
the test key alone.

## Releasing

Any of these builds `Polso-<version>.apk`, signs it and publishes a GitHub Release with it:

- **From a browser**: Actions → Release → Run workflow → type the version (e.g. `0.17.0`). Untick "Publish" to only build and sign.
- **With a tag**: `git tag v0.17.0 && git push origin v0.17.0`.
- **From the maintainer's Mac**, without GitHub Actions: `./android/polso.sh release 0.17.0` (or `./android/polso.sh install`
  to put a signed build on a phone over USB).

The secrets are set once with `./android/set-release-secrets.sh` on the computer that has the key.

Obtainium users get the new version from the GitHub Release automatically, so every release needs the APK attached.

## README screenshots

The images in `docs/images/` use the app's sample data, never real health data. To take them again, on an emulator:

    adb install -r android/app/build/outputs/apk/debug/app-debug.apk
    adb shell appwidget grantbind --package com.polso.app
    adb shell am start -n com.polso.app/.MainActivity --ez demo true                  # Coach
    adb shell am start -n com.polso.app/.MainActivity --ez demo true --es page data   # What is on this phone
    adb shell am start -n com.polso.app/.WidgetPreviewActivity --ez demo true         # widget
    adb shell cmd uimode night yes                                                     # dark theme

Demo mode only starts on a fresh install (an emulator or a test phone) or one that has been in demo mode before.
On a phone that holds your own keys or chats the `demo` extra is ignored, so no other app can swap your data for the samples.

Then `adb exec-out screencap -p > shot.png`. The swipe GIF is an `adb shell screenrecord` of a few horizontal swipes
on the Coach screen, converted with ffmpeg.
