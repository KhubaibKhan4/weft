plugins {
    alias(libs.plugins.kotlinJvm)
    alias(libs.plugins.mavenPublish)
}

description = "Keeps Weft screens and rollouts in PostgreSQL"

kotlin {
    explicitApi()
    // Servers run on older versions than the one that builds this.
    compilerOptions { jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17; freeCompilerArgs.add("-Xjdk-release=17") }
}
java { targetCompatibility = JavaVersion.VERSION_17; sourceCompatibility = JavaVersion.VERSION_17 }

dependencies {
    // Plain JDBC. The app brings its own driver and connection pool.
    api(project(":weft-server"))
    testImplementation(kotlin("test"))
    testImplementation(libs.coroutines.test)
    // A real PostgreSQL, started by the test. It needs no Docker.
    testImplementation(platform(libs.postgres.binaries))
    testImplementation(libs.postgres.embedded)
    testRuntimeOnly(libs.postgres.mac)
    testRuntimeOnly(libs.slf4j.simple)
}

tasks.test { useJUnitPlatform() }
