@file:OptIn(org.jetbrains.kotlin.gradle.ExperimentalWasmDsl::class)

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidKmpLibrary)
    alias(libs.plugins.kotlinSerialization)
    alias(libs.plugins.mavenPublish)
}

description = "Server-driven UI for Kotlin Multiplatform: documents, expressions, state, actions, patches and signing"

kotlin {
    androidLibrary {
        namespace = "dev.weft.core"
        compileSdk {
            version = release(libs.versions.androidCompileSdk.get().toInt()) {
                minorApiLevel = libs.versions.androidCompileSdkMinor.get().toInt()
            }
        }
        minSdk = libs.versions.androidMinSdk.get().toInt()
        withHostTest { }
    }
    jvm()
    iosArm64()
    iosSimulatorArm64()
    js {
        browser()
        // The randomized and signature tests take seconds on a slow machine. The default limit is two.
        nodejs { testTask { useMocha { timeout = "60s" } } }
    }
    wasmJs { browser(); nodejs() }

    compilerOptions { freeCompilerArgs.add("-Xexpect-actual-classes") }

    applyDefaultHierarchyTemplate()
    sourceSets {
        // The same java.io code runs on Android and the desktop.
        androidMain { kotlin.srcDir("src/jvmCommon/kotlin") }
        jvmMain { kotlin.srcDir("src/jvmCommon/kotlin") }
        commonMain.dependencies {
            api(libs.serialization.json)
            api(libs.coroutines.core)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.coroutines.test)
        }
    }
}

// DocsTest compares the docs with the code.
tasks.named<Test>("jvmTest") { inputs.dir(rootProject.file("docs")) }
