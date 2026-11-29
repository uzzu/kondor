package co.uzzu.kondor.serve

import okio.Path.Companion.toPath
import okio.fakefilesystem.FakeFileSystem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LiveReloadTest {
    private val fs = FakeFileSystem()
    private val root = "/out".toPath()

    private fun write(rel: String, text: String) {
        val path = root / rel
        path.parent?.let { fs.createDirectories(it) }
        fs.write(path) { writeUtf8(text) }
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

        assertEquals(root / "index.html", LiveReload.resolve(fs, root, "/"))
        assertEquals(root / "post/a/index.html", LiveReload.resolve(fs, root, "/post/a/?x=1"))
        assertEquals(root / "post/a/index.html", LiveReload.resolve(fs, root, "/post/a"))
        assertEquals(root / "css/s.css", LiveReload.resolve(fs, root, "/css/s.css"))
        assertEquals(root / "tags/café/index.html", LiveReload.resolve(fs, root, "/tags/caf%C3%A9/"))
        assertNull(LiveReload.resolve(fs, root, "/missing.html"))
        assertNull(LiveReload.resolve(fs, root, "/../out/index.html"))
        assertEquals("text/css; charset=utf-8", LiveReload.contentType("s.css"))
        assertEquals("application/octet-stream", LiveReload.contentType("file"))
    }

    @Test
    fun watcherNoticesChanges() {
        write("content/a.md", "a")
        val watcher = SourceWatcher(fs, listOf(root / "content", root / "config.toml"))

        assertFalse(watcher.changed())
        write("content/a.md", "changed")
        assertTrue(watcher.changed())
        assertFalse(watcher.changed())
        write("config.toml", "x = 1")
        assertTrue(watcher.changed())
        fs.delete(root / "content/a.md")
        assertTrue(watcher.changed())
    }
}
