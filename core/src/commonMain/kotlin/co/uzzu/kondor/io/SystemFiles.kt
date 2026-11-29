package co.uzzu.kondor.io

import okio.FileSystem
import okio.Path
import okio.Path.Companion.toPath

/** The files on disk. This is the only place where kondor uses okio. */
object SystemFiles : Files {
    private val fs = FileSystem.SYSTEM

    /** The system's directory for temporary files. */
    val temporaryDirectory: String get() = FileSystem.SYSTEM_TEMPORARY_DIRECTORY.toString()

    override fun exists(path: String): Boolean = fs.exists(path.toPath())

    override fun isDirectory(path: String): Boolean = fs.metadataOrNull(path.toPath())?.isDirectory == true

    override fun readText(path: String): String = fs.read(path.toPath()) { readUtf8() }

    override fun readBytes(path: String): ByteArray = fs.read(path.toPath()) { readByteArray() }

    override fun writeText(path: String, text: String) {
        val p = path.toPath()
        p.createParents()
        fs.write(p) { writeUtf8(text) }
    }

    override fun copy(from: String, to: String) {
        val target = to.toPath()
        target.createParents()
        fs.copy(from.toPath(), target)
    }

    override fun deleteRecursively(path: String) {
        fs.deleteRecursively(path.toPath())
    }

    override fun listFiles(dir: String): List<String> {
        val root = dir.toPath()
        if (fs.metadataOrNull(root)?.isDirectory != true) {
            return emptyList()
        }
        return fs.listRecursively(root)
            .filter { fs.metadataOrNull(it)?.isRegularFile == true }
            .map { it.relativeTo(root).segments.joinToString("/") }
            .sorted()
            .toList()
    }

    override fun stamp(path: String): FileStamp? {
        val metadata = fs.metadataOrNull(path.toPath()) ?: return null
        return FileStamp(metadata.lastModifiedAtMillis, metadata.size).takeIf { metadata.isRegularFile }
    }

    private fun Path.createParents() {
        parent?.let { fs.createDirectories(it) }
    }
}
