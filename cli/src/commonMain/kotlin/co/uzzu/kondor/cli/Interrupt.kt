package co.uzzu.kondor.cli

/**
 * Makes Ctrl+C end the process at once, even when a library installed its own handler for the signal.
 * `kondor serve` calls it once the server is running.
 */
internal expect fun exitOnInterrupt()
