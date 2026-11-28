package co.uzzu.kondor.compat

import okio.Path.Companion.toPath
import okio.fakefilesystem.FakeFileSystem
import co.uzzu.kondor.testing.assertSoftly
import kotlin.test.Test
import kotlin.test.assertEquals

class TreeDiffTest {
    private val fs = FakeFileSystem()
    private val expected = "/expected".toPath()
    private val actual = "/actual".toPath()

    private fun write(root: okio.Path, rel: String, text: String) {
        val path = root / rel
        path.parent?.let { fs.createDirectories(it) }
        fs.write(path) { writeUtf8(text) }
    }

    @Test
    fun identicalTrees() {
        write(expected, "index.html", "<p>hi</p>")
        write(expected, "post/a.html", "a")
        write(actual, "index.html", "<p>hi</p>")
        write(actual, "post/a.html", "a")

        val diff = TreeDiff.compare(fs, expected, actual)

        assertSoftly {
            assertTrue(diff.isIdentical)
            assertEquals("identical", diff.summary())
        }
    }

    @Test
    fun reportsMissingExtraAndChanged() {
        write(expected, "index.html", "<p>hi</p>")
        write(expected, "post/a.html", "a")
        write(expected, "index.xml", "rss")
        write(actual, "index.html", "<p>hello</p>")
        write(actual, "post/a.html", "a")
        write(actual, "post/b.html", "b")

        val diff = TreeDiff.compare(fs, expected, actual)

        assertSoftly {
            assertEquals(listOf("index.xml"), diff.missing)
            assertEquals(listOf("post/b.html"), diff.extra)
            assertEquals(listOf("index.html"), diff.changed)
        }
    }

    @Test
    fun missingActualDirectoryMeansEverythingIsMissing() {
        write(expected, "index.html", "x")

        val diff = TreeDiff.compare(fs, expected, actual)

        assertEquals(listOf("index.html"), diff.missing)
    }
}
