package co.uzzu.kondor.io

import kotlinx.io.buffered
import kotlinx.io.files.FileSystem
import kotlinx.io.files.Path
import kotlinx.io.readByteArray
import kotlinx.io.readString
import kotlinx.io.writeString

// Small helpers for what kotlinx-io's FileSystem does not offer directly.

fun FileSystem.isDirectory(path: Path): Boolean = metadataOrNull(path)?.isDirectory == true

fun FileSystem.isRegularFile(path: Path): Boolean = metadataOrNull(path)?.isRegularFile == true

fun FileSystem.readText(path: Path): String = source(path).buffered().use { it.readString() }

fun FileSystem.readBytes(path: Path): ByteArray = source(path).buffered().use { it.readByteArray() }

/** Writes [text] as UTF-8 to [path], creating missing parent directories. */
fun FileSystem.writeText(path: Path, text: String) {
    path.parent?.let { createDirectories(it) }
    sink(path).buffered().use { it.writeString(text) }
}

/** Copies the file [from] to [to], creating missing parent directories. */
fun FileSystem.copy(from: Path, to: Path) {
    to.parent?.let { createDirectories(it) }
    source(from).buffered().use { input ->
        sink(to).buffered().use { output -> input.transferTo(output) }
    }
}

/** Deletes [path] and everything under it; does nothing when it does not exist. */
fun FileSystem.deleteRecursively(path: Path) {
    if (isDirectory(path)) {
        list(path).forEach { deleteRecursively(it) }
    }
    delete(path, mustExist = false)
}

/**
 * Every regular file under [dir], as `/`-separated paths relative to [dir], sorted.
 * Empty when [dir] is not a directory.
 */
fun FileSystem.listFilesRecursively(dir: Path): List<String> {
    val found = mutableListOf<String>()
    fun walk(current: Path, prefix: String) {
        for (child in list(current)) {
            val rel = prefix + child.name
            when {
                isDirectory(child) -> {
                    walk(child, "$rel/")
                }
                isRegularFile(child) -> {
                    found.add(rel)
                }
            }
        }
    }
    if (isDirectory(dir)) {
        walk(dir, "")
    }
    return found.sorted()
}
