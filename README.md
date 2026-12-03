# Polso

Polso is an Android app that brings your health data from Health Connect to an AI coach.
It reads sleep, heart rate, breathing and workouts that apps like WHOOP and Garmin write to
Health Connect, and lets a coach (Claude with your own API key, or Gemini Nano on the phone)
write a short daily note, chat with you, and plan your week around your goal.

Everything stays on the phone, encrypted. Nothing is sent anywhere unless you tap to ask the coach.

The app lives in [`android/`](android/): Kotlin and Jetpack Compose.

## Install

Download `Polso-<version>.apk` from the latest [release](../../releases/latest) on an Android phone
(Android 10 or newer) and open it. Android asks once to allow installing apps from your browser.
To update, install the new release's APK the same way: it replaces the old one and keeps your data.

Polso is a fitness app, not a medical device: it never diagnoses or predicts anything.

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
