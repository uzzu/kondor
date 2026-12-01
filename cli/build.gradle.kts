plugins {
    alias(libs.plugins.kotlin.multiplatform)
}

kotlin {
    jvmToolchain(21)
    jvm()
    listOf(macosArm64(), linuxX64(), mingwX64()).forEach { target ->
        target.binaries.executable {
            baseName = "kondor"
            entryPoint = "co.uzzu.kondor.cli.main"
            // TEMP: file and line numbers in Linux release stack traces while the release-only crash is fixed.
            if (target.name == "linuxX64") {
                freeCompilerArgs += "-Xadd-light-debug=enable"
                binaryOption("sourceInfoType", "libbacktrace")
            }
        }
    }

    sourceSets {
        commonMain.dependencies {
            implementation(project(":core"))
            implementation(libs.clikt)
            implementation(libs.ktor.server.core)
            implementation(libs.ktor.server.cio)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.ktor.client.cio)
        }
    }
}

// Convenience task to run the CLI on the JVM: ./gradlew :cli:runJvm --args="compat-diff a b"
tasks.register<JavaExec>("runJvm") {
    group = "application"
    val jvmJar = tasks.named("jvmJar")
    dependsOn(jvmJar)
    classpath(jvmJar, configurations.named("jvmRuntimeClasspath"))
    mainClass.set("co.uzzu.kondor.cli.MainKt")
    workingDir = rootDir
}
