pluginManagement {
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement {
    repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
    repositories { google(); mavenCentral() }
}
rootProject.name = "polso-android"

// One app, built from small modules (versions for all of them: gradle/libs.versions.toml):
include(":app")              // the frame: the one screen and its navigation, the manifest, both widgets registered
include(":core:data")        // the data layer: plain Kotlin, tested without a phone
include(":core:ui")          // Polso's look: theme, Inter font, lists, buttons, page frames
include(":feature:polso")    // the health coach: Today, Coach, Schedule, Trends, settings, WHOOP, Garmin, the Polso widget
include(":feature:ritmo")    // the agenda: the Ritmo widget, the Today card, Settings › Agenda
include(":baselineprofile")
