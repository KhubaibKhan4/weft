@file:OptIn(org.jetbrains.kotlin.gradle.ExperimentalWasmDsl::class)

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidKmpLibrary)
    alias(libs.plugins.composeCompiler)
    alias(libs.plugins.composeMultiplatform)
}

kotlin {
    androidLibrary {
        namespace = "dev.weft.sample"
        compileSdk {
            version = release(libs.versions.androidCompileSdk.get().toInt()) {
                minorApiLevel = libs.versions.androidCompileSdkMinor.get().toInt()
            }
        }
        minSdk = libs.versions.androidMinSdk.get().toInt()
    }
    jvm()
    listOf(iosArm64(), iosSimulatorArm64()).forEach { it.binaries.framework { baseName = "Sample"; isStatic = true } }
    js { browser(); binaries.executable() }
    wasmJs { browser(); binaries.executable() }
    applyDefaultHierarchyTemplate()

    sourceSets {
        commonMain.dependencies {
            implementation(project(":weft-compose"))
            implementation(project(":weft-coil"))
            implementation(project(":weft-ktor"))
            implementation(project(":weft-lottie"))
            api(project(":sample-screens"))
        }
        androidMain.dependencies { implementation(libs.ktor.client.okhttp) }
        iosMain.dependencies { implementation(libs.ktor.client.darwin) }
        webMain.dependencies { implementation(libs.ktor.client.js) }
        jvmMain.dependencies {
            implementation(libs.ktor.client.okhttp)
            implementation(compose.desktop.currentOs)
            implementation(libs.coroutines.swing)
        }
    }
}

compose.desktop { application { mainClass = "sample.MainKt" } }

tasks.register<JavaExec>("screenshots") {
    description = "Renders the README pictures from the sample screens."
    val main = kotlin.jvm().compilations.getByName("main")
    classpath(main.output.allOutputs, main.runtimeDependencyFiles)
    mainClass = "sample.ScreenshotsKt"
    args(rootProject.file("docs/images").path, layout.buildDirectory.dir("live").get().asFile.path)
}
