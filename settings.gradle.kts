pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
    }
}
rootProject.name = "weft"
include(":weft-core", ":weft-server", ":weft-postgres", ":weft-dashboard", ":weft-portal", ":portal-server", ":weft-builder", ":weft-ktor", ":weft-compose", ":weft-coil", ":weft-lottie", ":weft-play-billing", ":weft-revenuecat", ":weft-schedule", ":weft-test", ":sample-screens", ":sample-server", ":sample", ":sample-android", ":sample-shop", ":playground")
