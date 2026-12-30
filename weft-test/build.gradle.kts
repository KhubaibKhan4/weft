@file:OptIn(org.jetbrains.kotlin.gradle.ExperimentalWasmDsl::class, org.jetbrains.kotlin.gradle.ExperimentalKotlinGradlePluginApi::class)

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidKmpLibrary)
    alias(libs.plugins.composeCompiler)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.mavenPublish)
}

description = "Tests for Weft server-driven screens: tap, type, fake the network, compare images"

kotlin {
    androidLibrary {
        namespace = "dev.weft.test"
        compileSdk {
            version = release(libs.versions.androidCompileSdk.get().toInt()) {
                minorApiLevel = libs.versions.androidCompileSdkMinor.get().toInt()
            }
        }
        minSdk = libs.versions.androidMinSdk.get().toInt()
        withDeviceTestBuilder { sourceSetTreeName = "test" }.configure { instrumentationRunner = "androidx.test.runner.AndroidJUnitRunner" }
    }
    jvm()
    iosArm64()
    iosSimulatorArm64()
    // The executables only load Skiko for the tests here; they are not published.
    js { browser(); binaries.executable() }
    wasmJs { browser(); binaries.executable() }

    compilerOptions { freeCompilerArgs.add("-Xexpect-actual-classes") }

    applyDefaultHierarchyTemplate {
        common {
            group("skiko") {
                withJvm()
                withJs()
                withWasmJs()
                group("ios") { withIos() }
            }
        }
    }
    sourceSets {
        commonMain.dependencies {
            api(project(":weft-compose"))
            api(libs.compose.ui.test)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(project(":sample-screens"))
        }
        getByName("androidDeviceTest").dependencies {
            implementation(libs.androidx.test.runner)
            implementation(libs.androidx.test.espresso)
            implementation(libs.compose.ui.test.manifest)
        }
        jvmTest.dependencies { implementation(compose.desktop.currentOs) }
    }
}

// Compose's plugin does not support Android device tests here yet and fails on an unset folder. There are no resources to copy.
tasks.matching { it.name == "copyAndroidDeviceTestComposeResourcesToAndroidAssets" }.configureEach { enabled = false }

// SignInTest.kt is what toTests() writes. Fonts differ between systems, so its pictures are drawn into the build folder and not compared.
val generatedTest = tasks.register<Test>("generatedTest") {
    val all = tasks.named<Test>("jvmTest").get()
    testClassesDirs = all.testClassesDirs; classpath = all.classpath
    filter { includeTestsMatching("SignInTest") }
    environment("WEFT_RECORD", "1"); workingDir = layout.buildDirectory.dir("generated-test").get().asFile; doFirst { workingDir.mkdirs() }
}
tasks.named<Test>("jvmTest") { filter { excludeTestsMatching("SignInTest") }; finalizedBy(generatedTest) }
