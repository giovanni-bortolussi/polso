# Polso for Android

Kotlin + Jetpack Compose, minSdk 29. Reads only from Health Connect.

- `app/src/main/java/com/polso/app/`: the app (Coach day by day, Trends, Settings, widget).
- Coach AI: Claude through the user's own key (kept in the Android Keystore) or Gemini Nano through ML Kit's Prompt API.
- `test-signing.jks` is a throwaway test key (password `polsotest`) so debug builds install over each other. Never use it for a public release.
