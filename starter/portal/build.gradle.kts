plugins {
    alias(libs.plugins.kotlinJvm)
    application
}

kotlin { compilerOptions { jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17 } }
java { targetCompatibility = JavaVersion.VERSION_17; sourceCompatibility = JavaVersion.VERSION_17 }

dependencies {
    implementation(project(":screens"))
    implementation(libs.weft.portal)
    runtimeOnly(libs.weft.builder)
    implementation(libs.ktor.server.netty)
    // A PostgreSQL database inside this program, so there is nothing to install.
    implementation(platform(libs.postgres.binaries))
    implementation(libs.postgres.embedded)
    runtimeOnly(libs.postgres.mac)
    runtimeOnly(libs.postgres.linux.arm)
    implementation(libs.hikari)
    runtimeOnly(libs.slf4j.simple)

    testImplementation(kotlin("test"))
    testImplementation(libs.weft.ktor)
    testImplementation(libs.ktor.client.okhttp)
}

application {
    mainClass = "starter.PortalKt"
    applicationDefaultJvmArgs = listOf("-Dorg.slf4j.simpleLogger.defaultLogLevel=warn")
}
tasks.named<JavaExec>("run") { workingDir = projectDir }
tasks.test { useJUnitPlatform() }
