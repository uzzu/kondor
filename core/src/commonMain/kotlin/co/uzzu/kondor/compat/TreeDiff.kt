package co.uzzu.kondor.compat

import co.uzzu.kondor.io.listFilesRecursively
import co.uzzu.kondor.io.readBytes
import kotlinx.io.files.FileSystem
import kotlinx.io.files.Path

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
        fun compare(fs: FileSystem, expected: Path, actual: Path): TreeDiff {
            val expectedFiles = fs.listFilesRecursively(expected).toSet()
            val actualFiles = fs.listFilesRecursively(actual).toSet()
            val changed = expectedFiles.intersect(actualFiles)
                .filter { !fs.readBytes(Path(expected, it)).contentEquals(fs.readBytes(Path(actual, it))) }
                .sorted()
            return TreeDiff(
                missing = expectedFiles.filter { it !in actualFiles }.sorted(),
                extra = actualFiles.filter { it !in expectedFiles }.sorted(),
                changed = changed,
            )
        }
    }
}
