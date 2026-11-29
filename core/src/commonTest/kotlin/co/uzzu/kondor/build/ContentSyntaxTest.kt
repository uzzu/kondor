@file:Suppress("MultilineRawStringIndentation", "StringShouldBeRawString", "TrimMultilineRawString", "MaxLineLength")

package co.uzzu.kondor.build

import co.uzzu.kondor.template.TemplateException
import co.uzzu.kondor.testing.assertSoftly
import co.uzzu.kondor.testing.MemoryFiles
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** Content and shortcode templates written in the Kotlin-style syntax, chosen by the `syntax` setting. */
class ContentSyntaxTest {
    private val fs = MemoryFiles()

    private fun write(path: String, text: String) {
        fs.writeText(path, text.trimIndent())
    }

    private fun site(root: String, syntax: String?, files: Map<String, String>) {
        write(
            "$root/config.toml",
            """
            baseURL = "https://example.com/"
            title = "Example"
            ${syntax?.let { "syntax = \"$it\"" }.orEmpty()}
            """,
        )
        files.forEach { (name, text) -> write("$root/$name", text) }
    }

    private fun build(root: String): Pair<Map<String, String>, List<String>> {
        val out = "$root/public"
        val result = SiteBuilder(fs).build(root, out)
        val pages = result.files.filter { it.endsWith(".html") }.associateWith { fs.readText("$out/$it") }
        return pages to result.warnings
    }

    private fun page(root: String, rel: String = "post/a/index.html"): String = build(root).first.getValue(rel)

    @Test
    fun bothSyntaxesBuildTheSameContent() {
        site("/go", null, GoSite)
        site("/kotlin", "kotlin", KotlinSite)

        val (go, _) = build("/go")
        val (kotlin, warnings) = build("/kotlin")

        val html = kotlin.getValue("post/a/index.html")
        assertSoftly {
            assertEquals(go.getValue("post/a/index.html"), html)
            assertEquals(emptyList(), warnings)
            assertTrue(html.contains("""Intro <span class="tag">x</span> text."""), html)
            assertTrue(html.contains("""<script src="https://gist.github.com/uzzu/abc.js?file=file.kt"></script>"""), html)
            assertTrue(html.contains("""<aside><h4>T</h4>Some <strong>bold</strong> <span class="tag">y</span>.</aside>"""), html)
        }
    }

    @Test
    fun codeIsLeftAsWritten() {
        site(
            "/code",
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
        val html = page("/code")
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
            "/warn",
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
        val (pages, warnings) = build("/warn")
        assertSoftly {
            assertEquals(1, warnings.size, warnings.toString())
            assertTrue(warnings.first().startsWith("content/post/a.md:4:1: {{< … is plain text"), warnings.toString())
            assertTrue(pages.getValue("post/a/index.html").contains("{{&lt; gist uzzu abc &gt;}}"), pages.toString())
        }
    }

    @Test
    fun onlyShortcodeCallsAreAllowed() {
        fun failure(body: String): String {
            val root = "/err${body.hashCode()}"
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
    fun aKotlinSiteCanUseAThemeInTheCompatibilitySyntax() {
        val root = "/mixed"
        site(
            root,
            "kotlin",
            mapOf(
                "content/post/a.md" to KotlinSite.getValue("content/post/a.md"),
                "themes/t/theme.toml" to "name = \"T\"",
            ) + GoSite.filterKeys { it.startsWith("layouts/") }.mapKeys { "themes/t/${it.key}" },
        )
        write("$root/config.toml", "baseURL = \"https://example.com/\"\ntitle = \"Example\"\ntheme = \"t\"\nsyntax = \"kotlin\"")
        site("/go", null, GoSite)
        assertEquals(page("/go"), page(root))
    }

    @Test
    fun anUnknownSyntaxIsAnError() {
        site("/bad", "groovy", KotlinLayouts)
        val e = assertFailsWith<IllegalArgumentException> { build("/bad") }
        assertEquals("config.toml: syntax must be \"go\" or \"kotlin\", not \"groovy\"", e.message)
    }

    private companion object {
        val GoSite = mapOf(
            "layouts/_default/single.html" to "<main>{{ .Content }}</main>",
            "layouts/shortcodes/tag.html" to """<span class="tag">{{ .Get 0 }}</span>""",
            "layouts/shortcodes/note.html" to """<aside><h4>{{ .Get "title" }}</h4>{{ .Inner | markdownify }}</aside>""",
            "content/post/a.md" to """
                ---
                title: A
                ---
                Intro {{< tag "x" >}} text.

                {{< gist uzzu abc file.kt >}}

                {{< note title="T" >}}
                Some **bold** {{< tag y >}}.
                {{< /note >}}
            """,
        )

        val KotlinLayouts = mapOf(
            "layouts/_default/single.html" to "<main>${'$'}{page.content}</main>",
            "layouts/shortcodes/tag.html" to """<span class="tag">${'$'}{args[0]}</span>""",
            "layouts/shortcodes/note.html" to """<aside><h4>${'$'}{args["title"]}</h4>${'$'}{inner?.markdownify()}</aside>""",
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
