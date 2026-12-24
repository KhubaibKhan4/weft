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
}
