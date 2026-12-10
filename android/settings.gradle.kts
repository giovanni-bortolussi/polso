pluginManagement {
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement {
    repositories { google(); mavenCentral() }
}
rootProject.name = "polso-android"
include(":app")
// Ritmo (the agenda widget and the Today card), kept apart from the coach as its own module.
include(":ritmo")
include(":baselineprofile")
