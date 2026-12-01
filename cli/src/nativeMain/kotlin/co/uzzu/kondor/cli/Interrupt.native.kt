package co.uzzu.kondor.cli

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.staticCFunction
import platform.posix.SIGINT
import platform.posix._exit
import platform.posix.signal

/** Exit status of a process ended by SIGINT, as shells report it. */
private const val InterruptedStatus = 130

@OptIn(ExperimentalForeignApi::class)
internal actual fun exitOnInterrupt() {
    signal(SIGINT, staticCFunction { _: Int -> _exit(InterruptedStatus) })
}
