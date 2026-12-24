import com.vanniktech.maven.publish.MavenPublishBaseExtension

plugins {
    alias(libs.plugins.kotlinMultiplatform) apply false
    alias(libs.plugins.kotlinJvm) apply false
    alias(libs.plugins.kotlinSerialization) apply false
    alias(libs.plugins.composeCompiler) apply false
    alias(libs.plugins.composeMultiplatform) apply false
    alias(libs.plugins.androidKmpLibrary) apply false
    alias(libs.plugins.androidApplication) apply false
    alias(libs.plugins.mavenPublish) apply false
}

subprojects {
    // Without this, published klibs contain the full path of each source file on the computer that built them.
    tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompilationTask<*>>().configureEach {
        if (this is org.jetbrains.kotlin.gradle.tasks.Kotlin2JsCompile || this is org.jetbrains.kotlin.gradle.tasks.KotlinNativeCompile) {
            compilerOptions.freeCompilerArgs.add("-Xklib-relative-path-base=${rootDir.absolutePath}")
        }
    }

    group = providers.gradleProperty("GROUP").get()
    version = providers.gradleProperty("VERSION_NAME").get()

    // Only the library modules apply this plugin. The samples are never published.
    plugins.withId("com.vanniktech.maven.publish") {
        // `checkKotlinAbi` compares the public API with the files in each module's `api` folder.
        extensions.configure<org.jetbrains.kotlin.gradle.dsl.KotlinBaseExtension> {
            @OptIn(org.jetbrains.kotlin.gradle.dsl.abi.ExperimentalAbiValidation::class)
            abiValidation()
        }

        // Apps and servers on an older Java can use the libraries. Left alone, they would need the Java version that built them. The two
        // modules for servers only set 17 themselves.
        plugins.withId("org.jetbrains.kotlin.multiplatform") {
            tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinJvmCompile>().configureEach {
                if ("Test" in name) return@configureEach
                compilerOptions.jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_11
                // Also refuses newer parts of the Java library. Android has its own check for that.
                if ("Android" !in name) compilerOptions.freeCompilerArgs.add("-Xjdk-release=11")
            }
        }

        extensions.configure<MavenPublishBaseExtension> {
            // Uploads and validates. Nothing is public until someone presses Publish on central.sonatype.com.
            publishToMavenCentral(automaticRelease = false)

            // Contributors without a key can still publish to their own machine. Maven Central refuses unsigned files.
            fun has(name: String) = !providers.gradleProperty(name).orNull.isNullOrBlank()
            val inMemory = has("signingInMemoryKey")
            val gpg = has("signing.gnupg.keyName")
            if (inMemory || gpg) signAllPublications()
            if (gpg && !inMemory) extensions.configure<SigningExtension> { useGpgCmd() }

            pom {
                name.set(project.name)
                // Set in each module, after this block runs.
                description.set(provider { project.description })
                url.set("https://github.com/KhubaibKhan4/weft")
                inceptionYear.set("2026")
                licenses {
                    license {
                        name.set("Apache-2.0")
                        url.set("https://www.apache.org/licenses/LICENSE-2.0")
                    }
                }
                developers {
                    developer {
                        id.set("KhubaibKhan4")
                        name.set("KhubaibKhan4")
                        url.set("https://github.com/KhubaibKhan4")
                    }
                }
                scm {
                    url.set("https://github.com/KhubaibKhan4/weft")
                    connection.set("scm:git:https://github.com/KhubaibKhan4/weft.git")
                    developerConnection.set("scm:git:ssh://git@github.com/KhubaibKhan4/weft.git")
                }
            }
        }
    }
}
