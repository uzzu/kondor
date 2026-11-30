import io.gitlab.arturbosch.detekt.Detekt
import io.gitlab.arturbosch.detekt.report.ReportMergeTask
import org.gradle.api.tasks.testing.logging.TestExceptionFormat
import org.gradle.api.tasks.testing.logging.TestLogEvent

plugins {
    alias(libs.plugins.kotlin.multiplatform) apply false
    alias(libs.plugins.detekt)
}

val reportMerge by tasks.registering(ReportMergeTask::class) {
    output.set(rootProject.layout.buildDirectory.file("reports/detekt/detekt-merged-report.sarif"))
}

// The root project checks the build scripts; each subproject checks its own sources.
detektConfigurationShared(
    reportMergeTask = reportMerge,
    source = fileTree(rootDir) {
        include("*.kts", "*/*.kts")
        exclude("build/**", ".gradle/**")
    },
)

subprojects {
    apply(plugin = "io.gitlab.arturbosch.detekt")
    detektConfigurationShared(reportMergeTask = reportMerge, source = files("src"))

    // Native test reports are not kept by CI, so a failure's message goes to the log.
    tasks.withType<AbstractTestTask>().configureEach {
        testLogging {
            events(TestLogEvent.FAILED)
            exceptionFormat = TestExceptionFormat.FULL
        }
    }
}

fun Project.detektConfigurationShared(
    reportMergeTask: TaskProvider<ReportMergeTask>,
    source: Any,
    detektConfig: File = rootProject.file("gradle/detekt.yml"),
) {
    detekt {
        buildUponDefaultConfig = true
        config.setFrom(detektConfig)
        this.source.setFrom(source)
        ignoreFailures = false
        parallel = true
    }

    // detekt runs on the Kotlin compiler it was built with, not the one this project uses.
    configurations.matching { it.name == "detekt" }.configureEach {
        resolutionStrategy.eachDependency {
            if (requested.group == "org.jetbrains.kotlin") {
                useVersion(libs.versions.detektKotlin.get())
            }
        }
    }

    tasks.withType<Detekt>().configureEach {
        finalizedBy(reportMergeTask)
        reports.sarif.required = true
    }

    reportMergeTask {
        input.from(tasks.withType<Detekt>().map { it.sarifReportFile })
    }
}
