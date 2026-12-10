// Ritmo: the day at a glance (phase of the day, birthdays, events) from the calendars on this phone: its widget, its Today card
// and Settings › Agenda. Apart from the health coach, and it never uses the internet.
plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.polso.ritmo"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig { minSdk = 35 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
    buildFeatures { compose = true }
    lint {
        warningsAsErrors = true
        abortOnError = true
        // Checked by Dependabot instead, so a build never fails because a newer version came out overnight.
        disable += setOf("GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion")
    }
}

dependencies {
    api(project(":core:ui"))
    implementation(libs.lifecycle.compose)
    // Asking for the calendar and contacts permissions from Settings › Agenda.
    implementation(libs.activity.compose)
    implementation(libs.core.ktx)
    // Home screen widget.
    implementation(libs.glance.appwidget)
    // Keeps the widget current: a check every 15 minutes and a watch on the calendars.
    implementation(libs.work)
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21)
        optIn.addAll("androidx.compose.material3.ExperimentalMaterial3Api", "androidx.compose.material3.ExperimentalMaterial3ExpressiveApi")
    }
}
