@file:OptIn(org.jetbrains.kotlin.gradle.ExperimentalWasmDsl::class)

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidKmpLibrary)
    alias(libs.plugins.composeCompiler)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.mavenPublish)
}

description = "Lottie animations for Weft server-driven UI"

kotlin {
    androidLibrary {
        namespace = "dev.weft.lottie"
        compileSdk {
            version = release(libs.versions.androidCompileSdk.get().toInt()) {
                minorApiLevel = libs.versions.androidCompileSdkMinor.get().toInt()
            }
        }
        minSdk = libs.versions.androidMinSdk.get().toInt()
    }
    jvm()
    iosArm64()
    iosSimulatorArm64()
    js { browser() }
    wasmJs { browser() }

    compilerOptions { freeCompilerArgs.add("-Xexpect-actual-classes") }

    sourceSets {
        commonMain.dependencies {
            api(project(":weft-compose"))
            // "Lite" leaves out the script engine, so an animation from a server cannot run code.
            implementation(libs.compottie.lite)
            implementation(libs.compottie.dot)
            // Uses whichever Ktor engine the app has on its classpath.
            api(libs.ktor.client.core)
        }
        jvmTest.dependencies {
            implementation(kotlin("test"))
            implementation(project(":weft-test"))
            implementation(project(":weft-server"))
            implementation(libs.ktor.client.mock)
            implementation(compose.desktop.currentOs)
        }
    }
}

// The tests here run on the JVM only, so there is no web UI test setup to check.
tasks.matching { it.name.startsWith("checkComposeUiTestConfigurationFor") }.configureEach { enabled = false }
