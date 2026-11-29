package co.uzzu.kondor.compat

import co.uzzu.kondor.io.deleteRecursively
import co.uzzu.kondor.io.writeText
import co.uzzu.kondor.testing.createTempDir
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlin.test.AfterTest
import co.uzzu.kondor.testing.assertSoftly
import kotlin.test.Test
import kotlin.test.assertEquals

class TreeDiffTest {
    private val fs = SystemFileSystem
    private val tmp = createTempDir()

    private val expected = Path(tmp, "expected")
    private val actual = Path(tmp, "actual")

    @AfterTest
    fun tearDown() {
        fs.deleteRecursively(tmp)
    }

    private fun write(root: Path, rel: String, text: String) {
        val path = Path(root, rel)
        fs.writeText(path, text)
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
