# Polso for Android

Kotlin + Jetpack Compose, minSdk 29. Reads from WHOOP's API and Garmin's Personal API, with the user's own keys.

- `app/src/main/java/com/polso/app/`: the app (Coach day by day, Settings, widget).
- `core/`: the data layer, plain Kotlin with its own tests (`gradle -p android/core test`, no phone needed). Three floors:
  the raw WHOOP and Garmin records (encrypted on the phone), the clean tables built from them (`Schema`, `Loader`; a SQLite file in the app's private storage, where each run's detail is added once and kept),
  and what Claude is told about them (`Dictionary`, `Summary`). `Agent` lets Claude run read-only queries (`Query`) and
  draw charts (`Chart`) before it answers. The app compiles these same files as part of itself.
- Coach AI: Claude through the user's own key (kept in the Android Keystore).
- `smoke/`: starts the app on an emulator with sample data and checks the main screens. It runs on GitHub when the
  "Android build" workflow is started by hand.
- `polso.sh`: builds and signs with the private release key (kept outside the repository), then installs on a USB phone
  (`./android/polso.sh install`) or creates a GitHub Release (`./android/polso.sh release 0.16.0`).
- `test-signing.jks` is the old public test key (password `polsotest`). Release APKs use key rotation from it to the private
  key, so phones that had a test build updated in place; phones with a release refuse anything signed with the test key alone.
