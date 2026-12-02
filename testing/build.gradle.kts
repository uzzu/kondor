plugins {
    alias(libs.plugins.kotlin.multiplatform)
}

// Helpers for the tests of the other modules.
kotlin {
    jvmToolchain(21)
    jvm()
    macosArm64()
    linuxX64()
    mingwX64()

    sourceSets {
        commonMain.dependencies {
            api(kotlin("test"))
            api(libs.kotlinx.io)
        }
    }
}
