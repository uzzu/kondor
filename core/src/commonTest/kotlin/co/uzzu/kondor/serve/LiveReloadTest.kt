package co.uzzu.kondor.serve

import co.uzzu.kondor.io.deleteRecursively
import co.uzzu.kondor.io.writeText
import co.uzzu.kondor.testing.createTempDir
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LiveReloadTest {
    private val fs = SystemFileSystem
    private val tmp = createTempDir()

    private val root = Path(tmp, "out")

    @AfterTest
    fun tearDown() {
        fs.deleteRecursively(tmp)
    }

    private fun write(rel: String, text: String) {
        val path = Path(root, rel)
        fs.writeText(path, text)
    }

    @Test
    fun injectsTheScriptBeforeTheBodyEnds() {
        assertEquals("<body>x${LiveReload.Script}</body>", LiveReload.inject("<body>x</body>"))
        assertEquals("x${LiveReload.Script}", LiveReload.inject("x"))
    }

    @Test
    fun resolvesRequestPaths() {
        write("index.html", "home")
        write("post/a/index.html", "a")
        write("css/s.css", "css")
        write("tags/café/index.html", "tag")

        assertEquals(Path(root, "index.html"), LiveReload.resolve(fs, root, "/"))
        assertEquals(Path(root, "post", "a", "index.html"), LiveReload.resolve(fs, root, "/post/a/?x=1"))
        assertEquals(Path(root, "post", "a", "index.html"), LiveReload.resolve(fs, root, "/post/a"))
        assertEquals(Path(root, "css", "s.css"), LiveReload.resolve(fs, root, "/css/s.css"))
        assertEquals(Path(root, "tags", "café", "index.html"), LiveReload.resolve(fs, root, "/tags/caf%C3%A9/"))
        assertNull(LiveReload.resolve(fs, root, "/missing.html"))
        assertNull(LiveReload.resolve(fs, root, "/../out/index.html"))
        assertEquals("text/css; charset=utf-8", LiveReload.contentType("s.css"))
        assertEquals("application/octet-stream", LiveReload.contentType("file"))
    }

    @Test
    fun watcherNoticesChanges() {
        write("content/a.md", "a")
        val watcher = SourceWatcher(fs, listOf(Path(root, "content"), Path(root, "config.toml")))

        assertFalse(watcher.changed())
        write("content/a.md", "changed")
        assertTrue(watcher.changed())
        assertFalse(watcher.changed())
        write("config.toml", "x = 1")
        assertTrue(watcher.changed())
        fs.delete(Path(root, "content/a.md"))
        assertTrue(watcher.changed())
    }
}
