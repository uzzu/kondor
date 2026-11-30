plugins {
    alias(libs.plugins.kotlin.multiplatform)
}

// Syntax highlighting: a Kotlin port of Chroma with Hugo's default settings. It depends only on the standard library.
kotlin {
    jvmToolchain(21)
    jvm()
    macosArm64()
    linuxX64()
    mingwX64()

    sourceSets {
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
    }
}
