package co.uzzu.kondor.testing

import co.uzzu.kondor.io.FileStamp
import co.uzzu.kondor.io.Files

/** Files kept in memory, for tests. Paths are absolute, such as `/site/config.toml`. */
class MemoryFiles : Files {
    private val files = HashMap<String, ByteArray>()
    private val revisions = HashMap<String, Long>()
    private var revision = 0L

    private fun put(path: String, bytes: ByteArray) {
        val p = normalize(path)
        files[p] = bytes
        revisions[p] = ++revision
    }

    private fun normalize(path: String): String = "/" + path.split('/').filter { it.isNotEmpty() }.joinToString("/")

    private fun prefix(dir: String): String = normalize(dir).trimEnd('/') + "/"

    override fun exists(path: String): Boolean = normalize(path) in files || isDirectory(path)

    override fun isDirectory(path: String): Boolean = prefix(path).let { p -> files.keys.any { it.startsWith(p) } }

    override fun readText(path: String): String = readBytes(path).decodeToString()

    override fun readBytes(path: String): ByteArray =
        files[normalize(path)] ?: throw NoSuchElementException("no such file: $path")

    override fun writeText(path: String, text: String) {
        put(path, text.encodeToByteArray())
    }

    override fun copy(from: String, to: String) {
        put(to, readBytes(from))
    }

    override fun deleteRecursively(path: String) {
        val p = prefix(path)
        files.keys.removeAll { it == normalize(path) || it.startsWith(p) }
    }

    /** Deletes the single file [path]. */
    fun delete(path: String) {
        files.remove(normalize(path))
    }

    override fun listFiles(dir: String): List<String> {
        val p = prefix(dir)
        return files.keys.filter { it.startsWith(p) }.map { it.removePrefix(p) }.sorted()
    }

    override fun stamp(path: String): FileStamp? {
        val p = normalize(path)
        val bytes = files[p] ?: return null
        return FileStamp(revisions[p], bytes.size.toLong())
    }
}
