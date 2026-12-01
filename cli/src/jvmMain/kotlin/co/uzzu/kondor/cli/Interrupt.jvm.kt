package co.uzzu.kondor.cli

/** The JVM already ends the process on Ctrl+C. */
internal actual fun exitOnInterrupt() = Unit
