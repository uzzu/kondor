package co.uzzu.kondor

object Kondor {
    /** Set at build time from the Gradle `version` property (`-Pversion=0.1.0` on release). */
    const val Version = BuildInfo.Version

    /** The Hugo version kondor is compatible with. */
    const val HugoCompatVersion = "0.139.3"
}
