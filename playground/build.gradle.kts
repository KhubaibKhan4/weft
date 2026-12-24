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
            implementation(project(":weft-lottie"))
            implementation(project(":sample-screens"))
        }
        jvmMain.dependencies { implementation(compose.desktop.currentOs) }
        commonTest.dependencies { implementation(kotlin("test")) }
        jvmTest.dependencies {
            implementation(project(":weft-test"))
            implementation(compose.desktop.currentOs)
        }
    }
}

tasks.matching { it.name.startsWith("checkComposeUiTestConfigurationFor") }.configureEach { enabled = false }

tasks.register<JavaExec>("thumbnails") {
    description = "Draws the gallery pictures from the samples."
    val main = kotlin.jvm().compilations.getByName("main")
    classpath(main.output.allOutputs, main.runtimeDependencyFiles)
    mainClass = "playground.ThumbnailsKt"
    args(layout.projectDirectory.dir("src/wasmJsMain/resources/samples").asFile.path)
}
