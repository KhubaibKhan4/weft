plugins {
    alias(libs.plugins.kotlinJvm)
    alias(libs.plugins.mavenPublish)
}

description = "The visual builder's page, as files for weft-dashboard"

// No code, only the playground's page. It is a module of its own because linking Wasm takes minutes, and nothing else should wait for it.
java { targetCompatibility = JavaVersion.VERSION_17; sourceCompatibility = JavaVersion.VERSION_17 }
kotlin { compilerOptions { jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17 } }

tasks.processResources {
    dependsOn(":playground:wasmJsBrowserDistribution")
    from(rootProject.layout.projectDirectory.dir("playground/build/dist/wasmJs/productionExecutable")) { exclude("**/*.map", "samples/**"); into("weft-dashboard/builder") }
    // What is published can never be taken back, so it must not name folders of the computer that built it.
    val here = rootDir.toURI().rawPath.trimEnd('/')
    doLast {
        val script = destinationDir.resolve("weft-dashboard/builder/playground.js").readText()
        check(here !in script && here.replace("%20", " ") !in script) { "playground.js contains the path of this folder" }
    }
}
