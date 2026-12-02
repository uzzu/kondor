plugins {
    alias(libs.plugins.kotlin.multiplatform)
}

// Writes Kotlin-style sites in the reference syntax and compares output trees, to check kondor against the reference.
kotlin {
    jvmToolchain(21)
    jvm()
    macosArm64()
    linuxX64()
    mingwX64()

    sourceSets {
        commonMain.dependencies {
            implementation(project(":core"))
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(project(":testing"))
        }
    }
}
