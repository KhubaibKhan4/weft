plugins {
    alias(libs.plugins.kotlinJvm)
    application
}

description = "The Weft portal as a program of its own"

kotlin { compilerOptions { jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17; freeCompilerArgs.add("-Xjdk-release=17") } }
java { targetCompatibility = JavaVersion.VERSION_17; sourceCompatibility = JavaVersion.VERSION_17 }

dependencies {
    implementation(project(":weft-portal"))
    implementation(project(":weft-dashboard"))
    implementation(libs.ktor.server.netty)
    implementation(libs.hikari)
    runtimeOnly(libs.postgres.driver)
    runtimeOnly(libs.slf4j.simple)
    testImplementation(kotlin("test"))
}

// `./gradlew :portal-server:run`, or `installDist` for a folder to copy to a server.
application { mainClass = "MainKt" }
