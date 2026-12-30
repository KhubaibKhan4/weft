plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidKmpLibrary)
    alias(libs.plugins.mavenPublish)
}

description = "Reminders, alarms and background work for Weft server-driven UI"

kotlin {
    androidLibrary {
        namespace = "dev.weft.schedule"
        compileSdk {
            version = release(libs.versions.androidCompileSdk.get().toInt()) {
                minorApiLevel = libs.versions.androidCompileSdkMinor.get().toInt()
            }
        }
        minSdk = libs.versions.androidMinSdk.get().toInt()
        withDeviceTestBuilder { sourceSetTreeName = "device" }.configure { instrumentationRunner = "androidx.test.runner.AndroidJUnitRunner" }
    }
    iosArm64()
    iosSimulatorArm64()

    sourceSets {
        commonMain.dependencies { api(project(":weft-core")) }
        androidMain.dependencies { implementation(libs.androidx.work) }
        getByName("androidDeviceTest").dependencies { implementation(kotlin("test-junit")); implementation(libs.androidx.test.runner) }
    }
}
