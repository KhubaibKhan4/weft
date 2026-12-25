plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidKmpLibrary)
}

kotlin {
    android {
        namespace = "starter.screens"
        compileSdk { version = release(37) { minorApiLevel = 1 } }
        minSdk = 24
    }
    jvm()
    iosArm64()
    iosSimulatorArm64()
    sourceSets { commonMain.dependencies { api(libs.weft.server) } }
}
