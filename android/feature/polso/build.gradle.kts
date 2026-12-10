// Polso, the health coach: Today, Coach, Schedule, Trends, Settings, WHOOP and Garmin sync, Claude, and the Polso widget.
// Its code keeps the package com.polso.app; its resources are com.polso.feature.polso.R.
plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.polso.feature.polso"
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
        disable += setOf("GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion")
    }
}

dependencies {
    api(project(":core:data"))
    api(project(":core:ui"))
    implementation(libs.activity.compose)
    implementation(libs.core.ktx)
    implementation(libs.lifecycle.runtime)
    implementation(libs.lifecycle.compose)
    // Claude API (official Java SDK, works from Kotlin). Called straight from the phone with the user's own key.
    implementation(libs.anthropic)
    // The Polso home screen widget.
    implementation(libs.glance.appwidget)
    // The morning note: a check every 15 minutes between 7 and 10, even when Polso isn't open.
    implementation(libs.work)
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21)
        optIn.addAll("androidx.compose.material3.ExperimentalMaterial3ExpressiveApi")
    }
}
