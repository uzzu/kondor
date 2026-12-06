package co.uzzu.kondor.markup

import co.uzzu.kondor.build.SiteBuilder
import co.uzzu.kondor.io.deleteRecursively
import co.uzzu.kondor.io.readText
import co.uzzu.kondor.io.writeText
import co.uzzu.kondor.testing.createTempDir
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * One Markdown input that Hugo's embedded link and image render hooks change, with Hugo's output for it.
 * [index] is the page it was on, `/c<index>/`. [html] is null when Hugo fails to build the page, and
 * [safeHtml] is set when the output differs with `markup.goldmark.renderer.unsafe = false`.
 */
internal data class HugoHookCase(
    val name: String,
    val index: Int,
    val markdown: String,
    val html: String?,
    val safeHtml: String? = null,
)

/** Compares the built-in render hooks with Hugo's on the inputs of the kondormark cases that they change. */
class HugoHookCasesTest {
    private val fs = SystemFileSystem
    private val tmp = createTempDir()

    @AfterTest
    fun tearDown() {
        fs.deleteRecursively(tmp)
    }

    @Test
    fun matchesHugo() {
        val failures = mutableListOf<String>()
        val (built, failing) = HugoHookCases.cases.partition { it.html != null }
        for (unsafe in listOf(true, false)) {
            val out = build("site-$unsafe", unsafe, built)
            built.mapNotNullTo(failures) { case -> difference(case, unsafe, out) }
        }
        for (case in failing) {
            if (runCatching { build("failing-${case.index}", true, listOf(case)) }.isSuccess) {
                failures.add("${case.name}: built, but the reference fails to build it\n${case.markdown}")
            }
        }
        val count = built.size * 2 + failing.size
        assertEquals(emptyList(), failures, "${failures.size} of $count cases differ")
    }

    private fun difference(case: HugoHookCase, unsafe: Boolean, out: Path): String? {
        val expected = if (unsafe) { case.html } else { case.safeHtml ?: case.html }
        val actual = fs.readText(Path(out, "c${case.index}", "index.html"))
        if (actual == expected) {
            return null
        }
        val name = if (unsafe) { case.name } else { "${case.name} (safe)" }
        return listOf(name, "--- markdown", case.markdown, "--- expected", expected, "--- actual", actual)
            .joinToString("\n")
    }

    private fun build(name: String, unsafe: Boolean, cases: List<HugoHookCase>): Path {
        val src = Path(tmp, name)
        fs.writeText(
            Path(src, "config.toml"),
            """
            baseUrl = "https://example.com/"
            [markup.goldmark.renderer]
            unsafe = $unsafe
            """.trimIndent(),
        )
        fs.writeText(Path(src, "layouts", "_default", "single.html"), "${'$'}{page.content}")
        fs.writeText(Path(src, "layouts", "_default", "list.html"), "")
        val frontMatter = listOf("---", "title: c", "---", "").joinToString("\n")
        for (case in cases) {
            fs.writeText(Path(src, "content", "c${case.index}.md"), frontMatter + case.markdown)
        }
        val out = Path(tmp, "$name-out")
        SiteBuilder(fs).build(src, out)
        return out
    }
}
