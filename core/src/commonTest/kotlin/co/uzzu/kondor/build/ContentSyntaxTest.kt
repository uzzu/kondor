@file:Suppress("MultilineRawStringIndentation", "StringShouldBeRawString", "TrimMultilineRawString", "MaxLineLength")

package co.uzzu.kondor.build

import co.uzzu.kondor.template.TemplateException
import co.uzzu.kondor.testing.assertSoftly
import co.uzzu.kondor.io.deleteRecursively
import co.uzzu.kondor.io.readText
import co.uzzu.kondor.io.writeText
import co.uzzu.kondor.testing.createTempDir
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** Content and shortcode templates written in the Kotlin-style syntax, chosen by the `syntax` setting. */
class ContentSyntaxTest {
    private val fs = SystemFileSystem
    private val tmp = createTempDir()

    @AfterTest
    fun tearDown() {
        fs.deleteRecursively(tmp)
    }

    private fun write(path: Path, text: String) {
        fs.writeText(path, text.trimIndent())
    }

    private fun site(root: Path, syntax: String?, files: Map<String, String>) {
        write(
            Path(root, "config.toml"),
            """
            baseUrl = "https://example.com/"
            title = "Example"
            ${syntax?.let { "syntax = \"$it\"" }.orEmpty()}

            # Shortcode output passed through markdownify is raw HTML, which Hugo drops unless this is on.
            [markup.goldmark.renderer]
            unsafe = true
            """,
        )
        files.forEach { (name, text) -> write(Path(root, name), text) }
    }

    private fun build(root: Path): Pair<Map<String, String>, List<String>> {
        val out = Path(root, "public")
        val result = SiteBuilder(fs).build(root, out)
        val pages = result.files.filter { it.endsWith(".html") }.associateWith { fs.readText(Path(out, it)) }
        return pages to result.warnings
    }

    private fun page(root: Path, rel: String = "post/a/index.html"): String = build(root).first.getValue(rel)

    @Test
    fun shortcodeCallsAreRendered() {
        site(Path(tmp, "kotlin"), "kotlin", KotlinSite)

        val (pages, warnings) = build(Path(tmp, "kotlin"))

        assertSoftly {
            assertEquals(Expected, pages.getValue("post/a/index.html"))
            assertEquals(emptyList(), warnings)
        }
    }

    @Test
    fun theSyntaxSettingCanBeLeftOut() {
        site(Path(tmp, "default"), null, KotlinSite)
        assertEquals(Expected, page(Path(tmp, "default")))
    }

    @Test
    fun codeIsLeftAsWritten() {
        site(
            Path(tmp, "code"),
            "kotlin",
            KotlinLayouts + mapOf(
                "content/post/a.md" to """
                    ---
                    title: A
                    ---
                    Inline `println("${'$'}{x}")` and ``a `${'$'}{y}` b``.

                    ```kotlin
                    val s = "${'$'}{z}"
                    ```

                        val t = "${'$'}{t}"

                    Costs ${'$'}{"$"}{5}.
                """,
            ),
        )
        val html = page(Path(tmp, "code"))
        assertSoftly {
            assertTrue(html.contains("""<code>println(&quot;${'$'}{x}&quot;)</code>""") || html.contains("""<code>println("${'$'}{x}")</code>"""), html)
            assertTrue(html.contains("""${'$'}{y}"""), html)
            assertTrue(html.contains("""${'$'}{z}"""), html)
            assertTrue(html.contains("""${'$'}{t}"""), html)
            assertTrue(html.contains("""Costs ${'$'}{5}."""), html)
        }
    }

    @Test
    fun compatibilityCallsAreReported() {
        site(
            Path(tmp, "warn"),
            "kotlin",
            KotlinLayouts + mapOf(
                "content/post/a.md" to """
                    ---
                    title: A
                    ---
                    {{< gist uzzu abc >}}

                    `{{< in code >}}`
                """,
            ),
        )
        val (pages, warnings) = build(Path(tmp, "warn"))
        assertSoftly {
            assertEquals(1, warnings.size, warnings.toString())
            assertTrue(warnings.first().startsWith("content/post/a.md:4:1: {{< … is plain text"), warnings.toString())
            assertTrue(pages.getValue("post/a/index.html").contains("{{&lt; gist uzzu abc &gt;}}"), pages.toString())
        }
    }

    @Test
    fun onlyShortcodeCallsAreAllowed() {
        fun failure(body: String): String {
            val root = Path(tmp, "err${body.hashCode()}")
            site(root, "kotlin", KotlinLayouts + mapOf("content/post/a.md" to "---\ntitle: A\n---\n$body"))
            return assertFailsWith<TemplateException> { build(root) }.message!!
        }
        assertSoftly {
            val expression = failure("Hello\n  \${page.title}")
            assertTrue(expression.startsWith("content/post/a.md:5:9: only shortcode calls"), expression)
            val mixed = failure("\${ tag(\"a\", b = \"c\") }")
            assertTrue(mixed.contains("all positional or all named"), mixed)
            val unclosed = failure("\${ note() {\ntext\n")
            assertTrue(unclosed.startsWith("content/post/a.md:4:11: the body of this call is never closed"), unclosed)
            val unknown = failure("\${ nope() }")
            assertTrue(unknown.contains("shortcode \"nope\" not found"), unknown)
        }
    }

    @Test
    fun theBuiltInGistIsRemoved() {
        val root = Path(tmp, "gist")
        site(root, "kotlin", mapOf(
            "layouts/_default/single.html" to "<main>${'$'}{page.content}</main>",
            "content/post/a.md" to "---\ntitle: A\n---\n${'$'}{ gist(\"uzzu\", \"abc\") }\n",
        ))
        val e = assertFailsWith<TemplateException> { build(root) }
        assertTrue(
            e.message!!.contains("The \"gist\" shortcode was deprecated in v0.143.0 and removed in v0.156.0."),
            e.message,
        )
    }

    @Test
    fun theGoSyntaxIsAnError() {
        site(Path(tmp, "go"), "go", KotlinLayouts)
        val own = assertFailsWith<IllegalArgumentException> { build(Path(tmp, "go")) }
        assertTrue(own.message!!.startsWith("config.toml: syntax = \"go\" is no longer supported"), own.message)

        val root = Path(tmp, "theme")
        site(root, null, KotlinSite)
        write(Path(root, "config.toml"), "baseUrl = \"https://example.com/\"\ntitle = \"Example\"\ntheme = \"t\"\n")
        write(Path(root, "themes/t/theme.toml"), "name = \"T\"\nsyntax = \"go\"\n")
        val theme = assertFailsWith<IllegalArgumentException> { build(root) }
        assertTrue(theme.message!!.startsWith("t/theme.toml: syntax = \"go\" is no longer supported"), theme.message)
    }

    @Test
    fun anUnknownSyntaxIsAnError() {
        site(Path(tmp, "bad"), "groovy", KotlinLayouts)
        val e = assertFailsWith<IllegalArgumentException> { build(Path(tmp, "bad")) }
        assertEquals("config.toml: syntax must be \"kotlin\", not \"groovy\"", e.message)
    }

    private companion object {
        /** The page that the same site, written in the reference syntax, built. */
        val Expected = """
            <main><p>Intro <span class="tag">x</span> text.</p>
            <script src="https://gist.github.com/uzzu/abc.js?file=file.kt"></script>
            <aside><h4>T</h4>Some <strong>bold</strong> <span class="tag">y</span>.</aside>
            </main>
        """.trimIndent()

        val KotlinLayouts = mapOf(
            "layouts/_default/single.html" to "<main>${'$'}{page.content}</main>",
            "layouts/shortcodes/tag.html" to """<span class="tag">${'$'}{args[0]}</span>""",
            "layouts/shortcodes/note.html" to """<aside><h4>${'$'}{args["title"]}</h4>${'$'}{inner?.markdownify()}</aside>""",
            // The built-in gist shortcode is gone since the reference's v0.156.0; a site keeps it as its own.
            "layouts/shortcodes/gist.html" to
                """<script src="https://gist.github.com/${'$'}{args[0]}/${'$'}{args[1]}.js${'$'}{ if (args.size == 3) {?file=${'$'}{args[2]}} }"></script>""",
        )

        val KotlinSite = KotlinLayouts + mapOf(
            "content/post/a.md" to """
                ---
                title: A
                ---
                Intro ${'$'}{ tag("x") } text.

                ${'$'}{ gist("uzzu", "abc", "file.kt") }

                ${'$'}{ note(title = "T") {
                Some **bold** ${'$'}{ tag("y") }.
                } }
            """,
        )
    }
}
