// Firebase stays out of ordinary Weft builds, including the dependency graph.
buildscript {
    if (providers.gradleProperty("weftCrashlytics").orNull == "true") {
        repositories { google(); mavenCentral() }
        dependencies {
            classpath("com.google.gms:google-services:4.6.0")
            classpath("com.google.firebase:firebase-crashlytics-gradle:3.0.8")
        }
    }
}

plugins {
    alias(libs.plugins.androidApplication)
    alias(libs.plugins.composeCompiler)
}

val crashlytics = providers.gradleProperty("weftCrashlytics").orNull == "true"
if (crashlytics) {
    apply(plugin = "com.google.gms.google-services")
    apply(plugin = "com.google.firebase.crashlytics")
}
val demoPort = providers.gradleProperty("weftDemoPort").orNull?.toInt()?.also { require(it in 1..65535) } ?: 0

android {
    buildFeatures { buildConfig = true }
    sourceSets.getByName("main").kotlin.srcDir(if (crashlytics) "src/firebase/kotlin" else "src/offline/kotlin")
    namespace = "sample.android"
    compileSdk {
        version = release(libs.versions.androidCompileSdk.get().toInt()) {
            minorApiLevel = libs.versions.androidCompileSdkMinor.get().toInt()
        }
    }
    defaultConfig {
        applicationId = "dev.weft.sample"
        minSdk = libs.versions.androidMinSdk.get().toInt()
        targetSdk = libs.versions.androidTargetSdk.get().toInt()
        buildConfigField("int", "DEMO_PORT", demoPort.toString())
        versionCode = if (demoPort == 0) 1 else providers.gradleProperty("weftDemoBuild").orNull?.toInt() ?: 110
        versionName = "0.2.0"
    }
}

dependencies {
    implementation(project(":sample"))
    implementation(project(":weft-ktor"))
    implementation(libs.ktor.client.okhttp)
    implementation(libs.compose.material3)
    if (crashlytics) {
        implementation(platform("com.google.firebase:firebase-bom:35.3.0"))
        implementation("com.google.firebase:firebase-crashlytics")
    }
    implementation(project(":weft-compose"))
    implementation(libs.activity.compose)
}
