# Polso

Polso is an Android app that brings your health data from Health Connect to an AI coach.
It reads sleep, heart rate, breathing and workouts that apps like WHOOP and Garmin write to
Health Connect, and lets a coach (Claude with your own API key, or Gemini Nano on the phone)
write a short daily note, chat with you, and plan your week around your goal.

Everything stays on the phone, encrypted. Nothing is sent anywhere unless you tap to ask the coach.

The app lives in [`android-test-app/`](android-test-app/): Kotlin and Jetpack Compose.

## Build

Open `android-test-app/` in Android Studio, or from the repository root:

    ./android-test-app/gradlew -p android-test-app :app:installDebug

Needs Java 17 or 21.
