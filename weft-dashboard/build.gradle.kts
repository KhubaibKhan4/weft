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
    testImplementation(libs.ktor.server.sse)
    testRuntimeOnly(libs.slf4j.simple)
}

// Share the sample signing fixture without pulling the JVM 21 sample application into the JVM 17 dashboard.
val demoSigner by tasks.registering(Sync::class) {
    from(rootProject.file("sample-server/src/main/kotlin/sample/server/Signer.kt"))
    into(layout.buildDirectory.dir("generated/demoSigner"))
}
kotlin.sourceSets.named("test") { kotlin.srcDir(demoSigner) }

// The demo needs the builder; the tests should not wait for it.
val demo = configurations.create("demo") { isCanBeConsumed = false; isTransitive = false }
configurations.testRuntimeClasspath { exclude(module = "weft-builder") }
dependencies { demo(project(":weft-builder")) }

tasks.test { useJUnitPlatform() }

// Keep the running demo independent of jars rewritten by a test or incremental compile.
val demoHome = layout.buildDirectory.dir("demo-runtime")
val stageDemo = tasks.register<Sync>("stageDemo") {
    from(sourceSets.test.get().runtimeClasspath, demo)
    into(demoHome)
}
tasks.register<JavaExec>("demo") {
    group = "application"
    description = "Opens a dashboard with sample screens on http://localhost:8790/weft/"
    mainClass = "dev.weft.dashboard.DemoKt"
    dependsOn(stageDemo)
    classpath(demoHome, fileTree(demoHome) { include("*.jar") })
}

// Only the maintained application skeleton. Never package local properties, build output or portal data.
val appSkeleton by tasks.registering(Zip::class) {
    archiveFileName.set("app-skeleton.zip")
    destinationDirectory.set(layout.buildDirectory.dir("skeleton"))
    from(rootProject.file("starter")) {
        include("*.gradle.kts", "gradle.properties", ".gitignore", "gradlew", "gradlew.bat",
            "gradle/libs.versions.toml", "gradle/wrapper/gradle-wrapper.*", "*/build.gradle.kts",
            "androidApp/src/**/*.xml", "androidApp/src/**/*.kt", "iosApp/Info.plist",
            "iosApp/Starter.xcodeproj/project.pbxproj", "iosApp/Starter/StarterApp.swift",
            "shared/src/**/*.kt", "portal/src/main/kotlin/starter/Portal.kt")
    }
}
tasks.processResources { from(appSkeleton) { into("dev/weft/dashboard") } }
