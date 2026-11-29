package co.uzzu.kondor.serve

import co.uzzu.kondor.config.SiteConfig
import co.uzzu.kondor.io.isDirectory
import co.uzzu.kondor.io.isRegularFile
import co.uzzu.kondor.io.listFilesRecursively
import co.uzzu.kondor.io.readBytes
import kotlinx.io.files.FileSystem
import kotlinx.io.files.Path

/** What the development server adds to pages and how it maps requests to built files. */
object LiveReload {
    /** The server-sent events endpoint that tells open pages to reload. */
    const val EventsPath = "/__kondor/reload"

    private const val HexRadix = 16
    private const val EscapeLength = 3

    /** Reloads the page when the server reports a new build. */
    const val Script =
        "<script>new EventSource(\"$EventsPath\").onmessage = function () { location.reload(); };</script>"

    private val ContentTypes = mapOf(
        "html" to "text/html; charset=utf-8",
        "htm" to "text/html; charset=utf-8",
        "css" to "text/css; charset=utf-8",
        "js" to "text/javascript; charset=utf-8",
        "mjs" to "text/javascript; charset=utf-8",
        "json" to "application/json",
        "xml" to "application/xml",
        "txt" to "text/plain; charset=utf-8",
        "svg" to "image/svg+xml",
        "png" to "image/png",
        "jpg" to "image/jpeg",
        "jpeg" to "image/jpeg",
        "gif" to "image/gif",
        "webp" to "image/webp",
        "avif" to "image/avif",
        "ico" to "image/x-icon",
        "woff" to "font/woff",
        "woff2" to "font/woff2",
        "ttf" to "font/ttf",
        "pdf" to "application/pdf",
        "mp4" to "video/mp4",
        "webm" to "video/webm",
    )

    /** Adds [Script] before the last `</body>`, or at the end when there is none. */
    fun inject(html: String): String {
        val i = html.lastIndexOf("</body>", ignoreCase = true)
        return if (i < 0) { html + Script } else { html.substring(0, i) + Script + html.substring(i) }
    }

    fun contentType(name: String): String =
        ContentTypes[name.substringAfterLast('/').substringAfterLast('.', "").lowercase()] ?: "application/octet-stream"

    fun isHtml(name: String): Boolean = contentType(name).startsWith("text/html")

    /**
     * Finds the built file for the URL path [requestPath] under [root]: a directory serves its `index.html`.
     * Returns null for paths that leave [root] or do not exist.
     */
    fun resolve(fs: FileSystem, root: Path, requestPath: String): Path? {
        val segments = decode(requestPath.substringBefore('?').substringBefore('#'))
            .split('/')
            .filter { it.isNotEmpty() && it != "." }
        if (segments.any { it == ".." || it.contains('\\') }) {
            return null
        }
        val target = Path(root, *segments.toTypedArray())
        val file = if (fs.isDirectory(target)) { Path(target, "index.html") } else { target }
        return file.takeIf { fs.isRegularFile(it) }
    }

    /** Decodes `%xx` escapes as UTF-8. */
    private fun decode(s: String): String {
        if ('%' !in s) {
            return s
        }
        val bytes = mutableListOf<Byte>()
        var i = 0
        while (i < s.length) {
            val hex = if (s[i] == '%') { s.substring(i + 1, minOf(i + EscapeLength, s.length)) } else { "" }
            val code = hex.takeIf { it.length == 2 }?.toIntOrNull(HexRadix)
            if (code != null) {
                bytes += code.toByte()
                i += EscapeLength
            } else {
                s[i].toString().encodeToByteArray().forEach { bytes += it }
                i++
            }
        }
        return bytes.toByteArray().decodeToString()
    }

    /** The files and directories a site is built from, which the server watches for changes. */
    fun watchedRoots(source: Path): List<Path> =
        buildList {
            addAll(listOf("content", "layouts", "static", "themes", "data", "i18n", "assets"))
            addAll(SiteConfig.FileNames)
        }.map { Path(source, it) }
}

/**
 * Notices changes to the sources of a site by comparing the contents of their files.
 * kotlinx-io does not report modification times, so the contents are compared instead.
 */
class SourceWatcher(private val fs: FileSystem, private val roots: List<Path>) {
    private var last = snapshot()

    /** True when a file was added, removed or modified since the previous call. */
    fun changed(): Boolean {
        val now = snapshot()
        val result = now != last
        last = now
        return result
    }

    /** Each file's path and a hash of its contents. */
    private fun snapshot(): Map<String, Int> {
        val files = HashMap<String, Int>()
        for (root in roots) {
            if (fs.isRegularFile(root)) {
                files[root.toString()] = fs.readBytes(root).contentHashCode()
            }
            for (rel in fs.listFilesRecursively(root)) {
                files["$root/$rel"] = fs.readBytes(Path(root, rel)).contentHashCode()
            }
        }
        return files
    }
}
