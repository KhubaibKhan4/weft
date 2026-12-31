@file:OptIn(org.jetbrains.kotlin.gradle.ExperimentalWasmDsl::class)

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.composeCompiler)
    alias(libs.plugins.composeMultiplatform)
}

// A web page. The desktop target is only there to run the tests quickly.
kotlin {
    jvm()
    wasmJs {
        browser { commonWebpackConfig { outputFileName = "playground.js" } }
        binaries.executable()
    }
    sourceSets {
        commonMain.dependencies {
            implementation(project(":weft-compose"))
            implementation(project(":weft-lottie"))
            implementation(project(":sample-screens"))
        }
        jvmMain.dependencies { implementation(compose.desktop.currentOs) }
        commonTest.dependencies { implementation(kotlin("test")) }
        jvmTest.dependencies {
            implementation(project(":weft-test"))
            implementation(compose.desktop.currentOs)
        }
    }
}

tasks.matching { it.name.startsWith("checkComposeUiTestConfigurationFor") }.configureEach { enabled = false }

// The icons people can pick in the builder. They are made while building, since the repository should not hold megabytes of them.
val iconSource = configurations.create("iconSource") { isTransitive = false }
dependencies { for (part in listOf("core", "extended")) iconSource("org.jetbrains.compose.material:material-icons-$part-desktop:1.7.3") }
kotlin.sourceSets.getByName("jvmMain").dependencies { compileOnly("org.jetbrains.compose.material:material-icons-core:1.7.3") }
val iconLibrary = tasks.register<JavaExec>("iconLibrary") {
    description = "Writes Google's Material Icons as files for the builder."
    val main = kotlin.jvm().compilations.getByName("main")
    classpath(main.output.allOutputs, main.runtimeDependencyFiles, iconSource)
    mainClass = "playground.IconLibrary"
    val out = layout.buildDirectory.dir("icon-library")
    args(out.get().dir("icons").asFile.path)
    outputs.dir(out)
}
kotlin.sourceSets.getByName("wasmJsMain").resources.srcDir(iconLibrary)

tasks.register<JavaExec>("thumbnails") {
    description = "Draws the gallery pictures from the samples."
    val main = kotlin.jvm().compilations.getByName("main")
    classpath(main.output.allOutputs, main.runtimeDependencyFiles)
    mainClass = "playground.ThumbnailsKt"
    args(layout.projectDirectory.dir("src/wasmJsMain/resources/samples").asFile.path)
}

// They call the function below, which the configuration cache cannot keep.
tasks.matching { it.name == "componentPictures" || it.name == "templatePictures" }.configureEach { notCompatibleWithConfigurationCache("It turns the frames into recordings with ffmpeg") }

/** Turns each folder of frames into a GIF. */
fun films(frames: File, out: File) = frames.listFiles().orEmpty().filter { it.isDirectory }.forEach { folder ->
    val look = "[0]split[a][b];[a]palettegen=max_colors=96:stats_mode=diff[p];[b][p]paletteuse=dither=none:diff_mode=rectangle"
    val done = ProcessBuilder("ffmpeg", "-y", "-loglevel", "error", "-framerate", "12.5", "-i", "${folder.path}/%03d.png", "-filter_complex", look, "-loop", "0", "${out.path}/${folder.name}.gif").inheritIO().start().waitFor()
    check(done == 0) { "ffmpeg could not make ${folder.name}.gif" }
}

val websitePictures = rootProject.file("weft-portal/src/main/resources/weft-portal/pictures")

tasks.register<JavaExec>("componentPictures") {
    description = "Draws the pictures and recordings of the components for the website. Needs ffmpeg."
    val main = kotlin.jvm().compilations.getByName("main")
    classpath(main.output.allOutputs, main.runtimeDependencyFiles)
    mainClass = "playground.ComponentPicturesKt"
    val out = websitePictures; val frames = layout.buildDirectory.dir("component-frames").get().asFile
    args(out.path, frames.path, providers.gradleProperty("only").getOrElse(""))
    doFirst { frames.deleteRecursively() } // Frames of an earlier run would overwrite newer recordings.
    doLast { films(frames, out) }
}

tasks.register<JavaExec>("templatePictures") {
    description = "Draws the pictures and recordings of the website's templates. Needs ffmpeg and Node.js."
    val main = kotlin.jvm().compilations.getByName("main")
    classpath(main.output.allOutputs, main.runtimeDependencyFiles)
    mainClass = "playground.TemplatePictures"
    val out = websitePictures; val frames = layout.buildDirectory.dir("template-frames").get().asFile
    val documents = layout.buildDirectory.file("templates.json").get().asFile; val script = rootProject.file("weft-portal/src/test/browser/templates.cjs")
    args(documents.path, out.path, frames.path, providers.gradleProperty("only").getOrElse(""))
    doFirst { documents.parentFile.mkdirs(); check(ProcessBuilder("node", script.path, documents.path).inheritIO().start().waitFor() == 0) { "The templates could not be read" } }
    doFirst { frames.deleteRecursively() } // Frames of an earlier run would overwrite newer recordings.
    doLast { films(frames, out) }
}
