plugins {
    alias(libs.plugins.kotlinJvm)
    alias(libs.plugins.composeCompiler)
    alias(libs.plugins.composeMultiplatform)
}

dependencies {
    implementation(project(":weft-compose"))
    implementation(project(":weft-coil"))
    implementation(project(":weft-ktor"))
    implementation(project(":weft-dashboard"))
    implementation(compose.desktop.currentOs)
    implementation(libs.compose.material3)
    implementation(libs.coroutines.swing)
    implementation(libs.ktor.client.okhttp)
    implementation(libs.ktor.server.netty)
    implementation(libs.ktor.server.sse)
    runtimeOnly(libs.slf4j.simple)
    testImplementation(kotlin("test"))
}

// The tests use the dashboard's API, and should not wait for the builder's page.
configurations.testRuntimeClasspath { exclude(module = "weft-builder") }

tasks.test { useJUnitPlatform() }

// `./gradlew :sample-shop:run`
compose.desktop { application { mainClass = "shop.AppKt" } }

tasks.register<JavaExec>("server") {
    group = "application"
    description = "Runs the tea shop's server, with its dashboard on http://localhost:8070/weft/"
    mainClass = "shop.ServerKt"
    classpath = sourceSets.main.get().runtimeClasspath
}
