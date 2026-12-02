# Polso for Android

Kotlin + Jetpack Compose, minSdk 29. Reads only from Health Connect.

- `app/src/main/java/com/polso/app/`: the app (Coach day by day, Trends, Settings, widget).
- Coach AI: Claude through the user's own key (kept in the Android Keystore) or Gemini Nano through ML Kit's Prompt API.
- `polso.sh`: builds and signs with the private release key (kept outside the repository), then installs on a USB phone
  (`./android/polso.sh install`) or creates a GitHub Release (`./android/polso.sh release 0.16.0`).
- `test-signing.jks` is the old public test key (password `polsotest`). Release APKs use key rotation from it to the private
  key, so phones that had a test build updated in place; phones with a release refuse anything signed with the test key alone.
