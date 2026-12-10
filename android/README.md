# Polso for Android

Kotlin + Jetpack Compose, minSdk 35 (Android 15), targetSdk 37. Reads from WHOOP's API and Garmin's Personal API, with the
user's own keys. In English, and in Italian when the phone is set to Italian.

One app, in small modules (all versions in `gradle/libs.versions.toml`):

- `app/`: the frame. The one screen and its navigation, the manifest (both widgets, permissions), icon, signing, release.
  It joins the two features (`RitmoAgenda.kt`), so neither depends on the other.
- `core/data/`: the data layer, plain Kotlin with its own tests (`./gradlew :core:data:test`, no phone needed). Three floors:
  the raw WHOOP and Garmin records (encrypted on the phone), the clean tables built from them (`Schema`, `Loader`; a SQLite file in the app's private storage, where each run's detail is added once and kept),
  and what Claude is told about them (`Dictionary`, `Summary`). `Agent` lets Claude run read-only queries (`Query`) and
  draw charts (`Chart`) before it answers.
- `core/ui/`: Polso's look. Material 3 Expressive theme, Inter font, lists, buttons, page frames.
- `feature/polso/`: the health coach. Today, Coach, Schedule, Trends, Settings, WHOOP and Garmin sync, Claude, the Polso widget.
- `feature/ritmo/`: the agenda (from the Ritmo app). The Ritmo widget, the Today card and Settings › Agenda. It never uses the
  internet, and asks for the calendar and contacts permissions only when you turn the agenda on.
- Coach AI: Claude through the user's own key (kept in the Android Keystore).
- `smoke/`: starts the app on an emulator with sample data and checks the main screens. It runs on GitHub when the
  "Android build" workflow is started by hand.
- `polso.sh`: builds and signs with the private release key (kept outside the repository), then installs on a USB phone
  (`./android/polso.sh install`) or creates a GitHub Release (`./android/polso.sh release 0.16.0`).
- Every merge to `main` that changes `android/` publishes a GitHub Release by itself (`.github/workflows/release.yml`):
  the newest `vX.Y.Z` tag one minor step up (0.17.0 → 0.18.0), signed in CI with the release key from the Actions secrets.
- `test-signing.jks` is the old public test key (password `polsotest`). Release APKs use key rotation from it to the private
  key, so phones that had a test build updated in place; phones with a release refuse anything signed with the test key alone.
