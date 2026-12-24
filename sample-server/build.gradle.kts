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

// The screens reload while you edit them. Run `./gradlew -t :sample-server:classes` in a second terminal to compile each change.
tasks.register<JavaExec>("dev") {
    group = "application"
    mainClass = "sample.server.DevKt"
    classpath = sourceSets.main.get().runtimeClasspath
}
