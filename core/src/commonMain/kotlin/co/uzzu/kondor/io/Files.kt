package co.uzzu.kondor.io

/**
 * The file operations kondor needs.
 * Paths are plain strings with `/` between names, such as `"$source/layouts"`.
 */
interface Files {
    fun exists(path: String): Boolean

    fun isDirectory(path: String): Boolean

    fun readText(path: String): String

    fun readBytes(path: String): ByteArray

    /** Writes [text] as UTF-8, creating missing parent directories. */
    fun writeText(path: String, text: String)

    /** Copies the file [from] to [to], creating missing parent directories. */
    fun copy(from: String, to: String)

    /** Deletes [path] and everything under it; does nothing when it does not exist. */
    fun deleteRecursively(path: String)

    /**
     * Every regular file under [dir], as `/`-separated paths relative to [dir], sorted.
     * Empty when [dir] is not a directory.
     */
    fun listFiles(dir: String): List<String>

    /** When the file [path] was last modified and its size, or null when there is no file. */
    fun stamp(path: String): FileStamp?
}

/** What changes when a file changes. */
data class FileStamp(val modifiedAtMillis: Long?, val size: Long?)
