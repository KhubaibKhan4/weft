@file:OptIn(org.jetbrains.kotlin.gradle.ExperimentalWasmDsl::class)

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidKmpLibrary)
    alias(libs.plugins.composeCompiler)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.mavenPublish)
}

description = "Compose Multiplatform renderer for Weft server-driven UI"

kotlin {
    androidLibrary {
        namespace = "dev.weft.compose"
        compileSdk {
            version = release(libs.versions.androidCompileSdk.get().toInt()) {
                minorApiLevel = libs.versions.androidCompileSdkMinor.get().toInt()
            }
        }
        minSdk = libs.versions.androidMinSdk.get().toInt()
        // The shared UI tests, on a device or emulator.
        withDeviceTestBuilder { sourceSetTreeName = "test" }.configure { instrumentationRunner = "androidx.test.runner.AndroidJUnitRunner" }
    }
    jvm()
    iosArm64()
    iosSimulatorArm64()
    // The executables only load Skiko for the UI tests; they are not published.
    js { browser(); binaries.executable() }
    wasmJs { browser(); binaries.executable() }

    compilerOptions { freeCompilerArgs.add("-Xexpect-actual-classes") }

    sourceSets {
        commonMain.dependencies {
            api(project(":weft-core"))
            api(libs.compose.runtime)
            api(libs.compose.foundation)
            api(libs.compose.animation)
            api(libs.compose.ui)
            api(libs.compose.material3)
            implementation(libs.navigationevent.compose)
        }
        // Opens the system's photo and file dialogs.
        androidMain.dependencies {
            implementation(libs.activity.compose)
            implementation("com.google.zxing:core:3.5.3")
            implementation("com.journeyapps:zxing-android-embedded:4.3.0")
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.compose.ui.test)
            implementation(project(":weft-server"))
        }
        getByName("androidDeviceTest").dependencies {
            implementation(libs.androidx.test.runner)
            // The version Compose brings in fails on Android 16 and later.
            implementation(libs.androidx.test.espresso)
            implementation(libs.compose.ui.test.manifest)
        }
        jvmTest.dependencies { implementation(compose.desktop.currentOs) }
    }
}

// Documents and values are immutable, so Compose may compare them by content and skip unchanged nodes.
composeCompiler { stabilityConfigurationFiles.add(layout.projectDirectory.file("stability.conf")) }

// Compose's plugin does not support Android device tests here yet and fails on an unset folder. There are no resources to copy.
tasks.matching { it.name == "copyAndroidDeviceTestComposeResourcesToAndroidAssets" }.configureEach { enabled = false }
