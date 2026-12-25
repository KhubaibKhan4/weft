pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement { repositories { google(); mavenCentral() } }

rootProject.name = "starter"
include(":screens", ":shared", ":androidApp", ":portal")

// Inside the Weft repository, use the Weft next to it. A copy of this folder takes it from Maven Central.
if (file("../weft-core").isDirectory) includeBuild("..")
