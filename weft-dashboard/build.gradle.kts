plugins {
    alias(libs.plugins.kotlinJvm)
    alias(libs.plugins.mavenPublish)
}

description = "A web page for editing Weft screens and releasing them step by step, for Ktor servers"

kotlin {
    explicitApi()
    compilerOptions { jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17; freeCompilerArgs.add("-Xjdk-release=17") }
}
java { targetCompatibility = JavaVersion.VERSION_17; sourceCompatibility = JavaVersion.VERSION_17 }

dependencies {
    api(project(":weft-server"))
    api(libs.ktor.server.core)
    runtimeOnly(project(":weft-builder"))
    testImplementation(kotlin("test"))
    testImplementation(libs.ktor.server.test)
    testImplementation(libs.ktor.server.netty)
    testRuntimeOnly(libs.slf4j.simple)
}

// The demo needs the builder; the tests should not wait for it.
val demo = configurations.create("demo") { isCanBeConsumed = false; isTransitive = false }
configurations.testRuntimeClasspath { exclude(module = "weft-builder") }
dependencies { demo(project(":weft-builder")) }

tasks.test { useJUnitPlatform() }

tasks.register<JavaExec>("demo") {
    group = "application"
    description = "Opens a dashboard with sample screens on http://localhost:8790/weft/"
    mainClass = "dev.weft.dashboard.DemoKt"
    classpath(sourceSets.test.get().runtimeClasspath, demo)
}
