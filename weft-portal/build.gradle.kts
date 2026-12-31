plugins {
    alias(libs.plugins.kotlinJvm)
    alias(libs.plugins.kotlinSerialization)
    alias(libs.plugins.mavenPublish)
}

description = "A web portal for Weft: accounts, several apps, screens, flows, A/B tests and events, for Ktor servers"

kotlin {
    explicitApi()
    compilerOptions { jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17; freeCompilerArgs.add("-Xjdk-release=17") }
}
java { targetCompatibility = JavaVersion.VERSION_17; sourceCompatibility = JavaVersion.VERSION_17 }

dependencies {
    api(project(":weft-dashboard"))
    api(project(":weft-postgres"))
    implementation(libs.angus.mail)
    testImplementation(project(":weft-ktor"))
    testImplementation(kotlin("test"))
    testImplementation(libs.ktor.server.test)
    testImplementation(libs.ktor.server.netty)
    testImplementation(platform(libs.postgres.binaries))
    testImplementation(libs.postgres.embedded)
    testRuntimeOnly(libs.postgres.mac)
    testRuntimeOnly(libs.slf4j.simple)
}

// The tests use the API, and should not wait for the builder's page.
configurations.testRuntimeClasspath { exclude(module = "weft-builder") }

// The portal shows the same guide as the repository, so the two cannot differ.
tasks.processResources {
    from(rootDir.resolve("docs")) { include("guide.md", "tutorial.md", "components.md", "protocol.md", "dashboard.md", "app-services.md"); into("weft-portal/docs") }
    from(rootDir.resolve("docs/images")) { include("live.gif", "figma.gif"); into("weft-portal/pictures"); rename { "f-$it" } }
    from(rootDir) { include("CHANGELOG.md"); into("weft-portal/docs"); rename { "changelog.md" } }
}

tasks.test { useJUnitPlatform() }

// The demo needs the builder; the tests should not wait for it.
val demo = configurations.create("demo") { isCanBeConsumed = false; isTransitive = false }
dependencies { demo(project(":weft-builder")) }

tasks.register<JavaExec>("demo") {
    group = "application"
    description = "Opens a portal with two sample apps on http://localhost:8792"
    mainClass = "dev.weft.portal.DemoKt"
    classpath(sourceSets.test.get().runtimeClasspath, demo)
}
