plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

// A number that goes up every minute (minutes since 1970, minus a fixed amount), so a build from Android Studio and a build from GitHub
// can both install over whichever came before, without "newer version" errors.
val buildNumber = ((System.currentTimeMillis() / 60_000L) - 29_000_000L).toInt().coerceAtLeast(1000)

android {
    namespace = "com.polso.app"
    compileSdk { version = release(37) { minorApiLevel = 1 } }

    defaultConfig {
        applicationId = "com.polso.app"
        minSdk = 29
        targetSdk = 37
        versionCode = buildNumber
        // A release (./polso.sh release 0.16.0 sets RELEASE_VERSION=v0.16.0) shows that version; other builds show 0.1.<build>.
        versionName = System.getenv("RELEASE_VERSION")?.removePrefix("v")?.takeIf { it.isNotBlank() } ?: "0.1.$buildNumber"
    }

    signingConfigs {
        // Throwaway test key, committed on purpose so new builds install over old ones.
        create("test") {
            storeFile = file("../test-signing.jks")
            storePassword = "polsotest"
            keyAlias = "polsotest"
            keyPassword = "polsotest"
        }
    }

    buildTypes {
        // Debug builds use the same test key, so a build from Android Studio installs over the shared APK and keeps your data.
        debug { signingConfig = signingConfigs.getByName("test") }
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("test")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true }
    packaging {
        resources {
            excludes += setOf(
                "META-INF/DEPENDENCIES", "META-INF/LICENSE*", "META-INF/NOTICE*", "META-INF/INDEX.LIST",
                "META-INF/*.md", "META-INF/versions/**", "META-INF/native-image/**", "/META-INF/{AL2.0,LGPL2.1}",
            )
        }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2026.12.00")
    implementation(composeBom)
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.core:core-ktx:1.19.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.11.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.1")
    implementation("androidx.health.connect:connect-client:1.1.0")
    // Claude API (official Java SDK, works from Kotlin). Called straight from the phone with the user's own key.
    implementation("com.anthropic:anthropic-java:3.16.0")
    // Home screen widget.
    // Gemini Nano on the phone (Google ML Kit Prompt API, beta).
    implementation("com.google.mlkit:genai-prompt:1.0.0-beta5")
    implementation("androidx.glance:glance-appwidget:1.2.0")
    implementation("androidx.glance:glance-material3:1.2.0")
    // A once-a-day check for Gemini Nano updates, even when Polso isn't open.
    implementation("androidx.work:work-runtime-ktx:2.12.0")
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        // Material 3 Expressive (buttons that change shape, loading indicator, expressive motion) is still marked experimental in Material 3 1.5.
        optIn.add("androidx.compose.material3.ExperimentalMaterial3ExpressiveApi")
    }
}
