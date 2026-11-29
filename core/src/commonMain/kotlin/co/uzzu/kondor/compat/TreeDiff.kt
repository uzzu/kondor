package co.uzzu.kondor.compat

import okio.FileSystem
import okio.Path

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
            val expectedFiles = listFiles(fs, expected)
            val actualFiles = listFiles(fs, actual)
            val changed = expectedFiles.keys.intersect(actualFiles.keys)
                .filter { fs.readBytes(expectedFiles.getValue(it)) != fs.readBytes(actualFiles.getValue(it)) }
                .sorted()
            return TreeDiff(
                missing = (expectedFiles.keys - actualFiles.keys).sorted(),
                extra = (actualFiles.keys - expectedFiles.keys).sorted(),
                changed = changed,
            )
        }

        private fun FileSystem.readBytes(path: Path) = read(path) { readByteString() }

        /** Path relative to root (always `/`-separated) to the actual path. */
        private fun listFiles(fs: FileSystem, root: Path): Map<String, Path> {
            if (!fs.exists(root)) {
                return emptyMap()
            }
            return fs.listRecursively(root)
                .filter { fs.metadata(it).isRegularFile }
                .associateBy { it.relativeTo(root).segments.joinToString("/") }
        }
    }
}
