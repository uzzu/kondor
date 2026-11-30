plugins {
    alias(libs.plugins.kotlin.multiplatform)
}

// kondormark: a Kotlin port of goldmark, configured the way Hugo configures it. It depends only on the standard library.
kotlin {
    jvmToolchain(21)
    jvm()
    macosArm64()
    linuxX64()
    mingwX64()

    sourceSets {
        commonTest.dependencies {
            implementation(kotlin("test"))
            // Hugo highlights code blocks, so the cases compared with Hugo need the highlighter.
            implementation(project(":highlight"))
        }
    }
}
