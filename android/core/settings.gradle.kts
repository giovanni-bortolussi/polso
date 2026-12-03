// Stand-alone build for Polso's data layer, so its tests run on any computer without the Android SDK:
//   cd android/core && gradle test
// The app does not use this build file: app/build.gradle.kts compiles src/main/kotlin straight into the app.
pluginManagement { repositories { gradlePluginPortal(); mavenCentral() } }
dependencyResolutionManagement { repositories { mavenCentral() } }
rootProject.name = "polso-core"
