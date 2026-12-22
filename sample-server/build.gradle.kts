plugins {
    alias(libs.plugins.kotlinJvm)
    application
}

application { mainClass = "sample.server.MainKt" }

dependencies {
    implementation(project(":sample-screens"))
    implementation(libs.ktor.server.netty)
    implementation(libs.ktor.server.sse)
    implementation(libs.ktor.server.cors)
    runtimeOnly(libs.slf4j.simple)
    testImplementation(kotlin("test"))
    testImplementation(project(":weft-ktor"))
    testImplementation(libs.ktor.client.okhttp)
}

tasks.test { useJUnitPlatform() }
