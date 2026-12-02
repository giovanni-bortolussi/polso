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

Releases are signed with a private key that is not in this repository. `android/polso.sh` builds,
signs and installs (`polso.sh install`) or publishes a release (`polso.sh release 0.16.0`) on the
maintainer's computer. `android/test-signing.jks` is an old, public test key: release APKs keep it
only as the first link of their key rotation, and phones with a release no longer accept anything
signed with it alone.
