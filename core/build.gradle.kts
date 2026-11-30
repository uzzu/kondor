plugins {
    alias(libs.plugins.kotlin.multiplatform)
}

// Releases pass the tag's version with -Pversion=0.1.0; local builds use gradle.properties.
val generateBuildInfo by tasks.registering {
    val kondorVersion = providers.gradleProperty("version")
    val outputDir = layout.buildDirectory.dir("generated/buildInfo/commonMain/kotlin")
    inputs.property("version", kondorVersion)
    outputs.dir(outputDir)
    doLast {
        val file = outputDir.get().file("co/uzzu/kondor/BuildInfo.kt").asFile
        file.parentFile.mkdirs()
        file.writeText(
            """
            |package co.uzzu.kondor
            |
            |internal object BuildInfo {
            |    const val VERSION = "${kondorVersion.get()}"
            |}
            |
            """.trimMargin(),
        )
    }
}

kotlin {
    jvmToolchain(21)
    // JVM target for fast tests during development. Only native binaries are distributed.
    jvm()
    macosArm64()
    linuxX64()
    mingwX64()

    sourceSets {
        commonMain {
            kotlin.srcDir(generateBuildInfo)
            dependencies {
                api(libs.kotlinx.io)
                implementation(project(":kondormark"))
                implementation(project(":highlight"))
                implementation(libs.kaml)
            }
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
    }
}
