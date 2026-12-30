plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidKmpLibrary)
    alias(libs.plugins.mavenPublish)
}

description = "Google Play purchases for Weft server-driven UI"

kotlin {
    androidLibrary {
        namespace = "dev.weft.billing"
        compileSdk {
            version = release(libs.versions.androidCompileSdk.get().toInt()) {
                minorApiLevel = libs.versions.androidCompileSdkMinor.get().toInt()
            }
        }
        minSdk = libs.versions.androidMinSdk.get().toInt()
    }

    sourceSets {
        androidMain.dependencies {
            api(project(":weft-core"))
            implementation(libs.play.billing)
        }
    }
}
