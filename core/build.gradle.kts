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
            |    const val Version = "${kondorVersion.get()}"
            |}
            |
            """.trimMargin(),
        )
    }
}

// Built-in templates in the Kotlin-style syntax, kept as files under src/templates and compiled in as strings.
val generateBuiltinTemplates by tasks.registering {
    val inputDir = layout.projectDirectory.dir("src/templates")
    val outputDir = layout.buildDirectory.dir("generated/builtinTemplates/commonMain/kotlin")
    inputs.dir(inputDir)
    outputs.dir(outputDir)
    doLast {
        val escapes = mapOf('\\' to "\\\\", '"' to "\\\"", '$' to "\\$", '\n' to "\\n", '\r' to "\\r", '\t' to "\\t")
        fun quote(text: String): String = buildString {
            append('"')
            text.forEach { c -> append(escapes[c] ?: c.toString()) }
            append('"')
        }
        val root = inputDir.asFile
        val entries = root.walkTopDown().filter { it.isFile && it.name != "README.md" }.sortedBy { it.path }.map { file ->
            val name = file.relativeTo(root).invariantSeparatorsPath
            "        ${quote(name)} to ${quote(file.readText())},"
        }
        val file = outputDir.get().file("co/uzzu/kondor/render/BuiltinTemplates.kt").asFile
        file.parentFile.mkdirs()
        file.writeText(
            buildString {
                appendLine("package co.uzzu.kondor.render")
                appendLine()
                appendLine("/** The built-in templates in the Kotlin-style syntax, generated from core/src/templates. */")
                appendLine("internal object BuiltinTemplates {")
                appendLine("    val templates: Map<String, String> = mapOf(")
                entries.forEach { appendLine(it) }
                appendLine("    )")
                appendLine("}")
            },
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
            kotlin.srcDir(generateBuiltinTemplates)
            dependencies {
                api(libs.kotlinx.io)
                implementation(project(":kondormark"))
                implementation(project(":highlight"))
                implementation(libs.kaml)
            }
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(project(":testing"))
        }
    }
}
