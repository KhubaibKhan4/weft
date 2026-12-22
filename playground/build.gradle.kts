@file:OptIn(org.jetbrains.kotlin.gradle.ExperimentalWasmDsl::class)

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.composeCompiler)
    alias(libs.plugins.composeMultiplatform)
}

// A web page. The desktop target is only there to run the tests quickly.
kotlin {
    jvm()
    wasmJs {
        browser { commonWebpackConfig { outputFileName = "playground.js" } }
        binaries.executable()
    }
    sourceSets {
        commonMain.dependencies {
            implementation(project(":weft-compose"))
            implementation(project(":sample-screens"))
        }
        commonTest.dependencies { implementation(kotlin("test")) }
        jvmTest.dependencies {
            implementation(project(":weft-test"))
            implementation(compose.desktop.currentOs)
        }
    }
}

tasks.matching { it.name.startsWith("checkComposeUiTestConfigurationFor") }.configureEach { enabled = false }
