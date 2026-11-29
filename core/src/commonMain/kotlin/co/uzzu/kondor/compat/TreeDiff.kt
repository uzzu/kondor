package co.uzzu.kondor.compat

import co.uzzu.kondor.io.Files

/**
 * Result of comparing two directory trees file by file.
 * Used to check kondor's output (actual) against Hugo's (expected).
 */
data class TreeDiff(
    val missing: List<String>,
    val extra: List<String>,
    val changed: List<String>,
) {
    val isIdentical: Boolean get() = missing.isEmpty() && extra.isEmpty() && changed.isEmpty()

    fun summary(): String = buildString {
        if (isIdentical) {
            append("identical")
            return@buildString
        }
        appendLine("missing: ${missing.size}, extra: ${extra.size}, changed: ${changed.size}")
        missing.forEach { appendLine("- $it") }
        extra.forEach { appendLine("+ $it") }
        changed.forEach { appendLine("~ $it") }
    }

    companion object {
        fun compare(files: Files, expected: String, actual: String): TreeDiff {
            val expectedFiles = files.listFiles(expected).toSet()
            val actualFiles = files.listFiles(actual).toSet()
            val changed = expectedFiles.intersect(actualFiles)
                .filter { !files.readBytes("$expected/$it").contentEquals(files.readBytes("$actual/$it")) }
                .sorted()
            return TreeDiff(
                missing = (expectedFiles - actualFiles).sorted(),
                extra = (actualFiles - expectedFiles).sorted(),
                changed = changed,
            )
        }
    }
}
