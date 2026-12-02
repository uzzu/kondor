rootProject.name = "kondor"

pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
    }
}

dependencyResolutionManagement {
    repositories {
        mavenCentral()
    }
}

include(":testing", ":kondormark", ":highlight", ":core", ":compat", ":cli")
