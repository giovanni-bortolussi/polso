plugins {
    id("com.android.application") version "9.5.3" apply false
    id("com.android.library") version "9.5.3" apply false
    id("com.android.test") version "9.5.3" apply false
    id("androidx.baselineprofile") version "1.5.0" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.5.0" apply false
    // Screenshots of the screens and widgets on the JVM (Robolectric), for pull requests.
    id("io.github.takahirom.roborazzi") version "1.81.0" apply false
}
