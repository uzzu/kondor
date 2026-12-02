@file:Suppress("MultilineRawStringIndentation", "StringShouldBeRawString", "TrimMultilineRawString", "MaxLineLength")

package co.uzzu.kondor.build

import co.uzzu.kondor.Kondor
import co.uzzu.kondor.io.deleteRecursively
import co.uzzu.kondor.io.readText
import co.uzzu.kondor.io.writeText
import co.uzzu.kondor.testing.assertSoftly
import co.uzzu.kondor.testing.createTempDir
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** A theme written in the Kotlin-style syntax builds the pages that the same theme in the reference syntax built. */
class KotlinThemeTest {
    private val fs = SystemFileSystem
    private val tmp = createTempDir()

    @AfterTest
    fun tearDown() {
        fs.deleteRecursively(tmp)
    }

    private fun write(path: Path, text: String) {
        fs.writeText(path, text.trimIndent())
    }

    private fun site(root: Path, theme: String, layouts: Map<String, String>) {
        write(
            Path(root, "config.toml"),
            """
            baseUrl = "https://example.com/"
            languageCode = "en-us"
            title = "Example"
            theme = "$theme"
            """,
        )
        write(
            Path(root, "content/post/a.md"),
            """
            ---
            title: First
            date: 2020-01-02T10:00:00+09:00
            tags: [kotlin, native]
            ---
            Hello <b>world</b>.
            """,
        )
        write(
            Path(root, "content/post/b.md"),
            """
            ---
            title: Second
            date: 2021-03-04T05:06:07Z
            ---
            Another post.
            """,
        )
        write(
            Path(root, "content/about.md"),
            """
            +++
            title = "About"
            +++
            Me.
            """,
        )
        layouts.forEach { (name, text) -> write(Path(root, "themes", theme, "layouts", name), text) }
        write(Path(root, "themes", theme, "theme.toml"), "name = \"Kotlin\"\nsyntax = \"kotlin\"\n")
    }

    private fun build(root: Path): Map<String, String> {
        val out = Path(root, "public")
        val files = SiteBuilder(fs).build(root, out).files
        return files.filter { it.endsWith(".html") || it.endsWith(".xml") }.associateWith { rel ->
            fs.readText(Path(out, rel))
        }
    }

    /** Markup without the white space between tags, which the syntaxes lay out differently. */
    private fun normalize(html: String): String =
        html.replace(Regex("""\s+"""), " ").replace(Regex(""">\s+<"""), "><").replace(Regex("""\s+<"""), "<").trim()

    @Test
    fun buildsTheExpectedPages() {
        site(Path(tmp, "kotlin"), "kotlin", Kotlin)

        val pages = build(Path(tmp, "kotlin")).filterKeys { it.endsWith(".html") }

        assertSoftly {
            assertEquals(Expected.keys, pages.keys)
            for ((rel, html) in Expected) {
                assertEquals(html, pages[rel]?.let(::normalize), rel)
            }
        }
    }

    private companion object {
        /** The pages that the same theme, written in the reference syntax, built; without white space between tags. */
        val Expected = mapOf(
            "404.html" to "<!DOCTYPE html><html lang=\"en-us\"><head><title>Example</title></head><body><header><a href=\"/\">Example</a></header><p>not found</p></body></html>",
            "about/index.html" to "<!DOCTYPE html><html lang=\"en-us\"><head><title>About | Example</title></head><body><header><a href=\"/\">Example</a></header><article><h1>About</h1><time datetime=\"0001-01-01T00:00:00Z\">Jan 1, 0001</time><p>Me.</p></article></body></html>",
            "categories/index.html" to "<!DOCTYPE html><html lang=\"en-us\"><head><title>Example</title></head><body><header><a href=\"/\">Example</a></header><h1>Categories</h1><ul></ul><p>few</p></body></html>",
            "index.html" to "<!DOCTYPE html><html lang=\"en-us\"><head><meta name=\"generator\" content=\"kondor ${Kondor.Version}\"><title>Example</title></head><body><header><a href=\"/\">Example</a> (home)</header><ul><li>2021-03-04 Second: Another post.</li><li>2020-01-02 First: Hello world.</li></ul></body></html>",
            "post/a/index.html" to "<!DOCTYPE html><html lang=\"en-us\"><head><title>First | Example</title></head><body><header><a href=\"/\">Example</a></header><article><h1>First</h1><time datetime=\"2020-01-02T10:00:00&#43;09:00\">Jan 2, 2020</time><ul><li><a href=\"/tags/kotlin/\">kotlin</a></li><li><a href=\"/tags/native/\">native</a></li></ul><p>Hello<!-- raw HTML omitted -->world<!-- raw HTML omitted -->.</p></article></body></html>",
            "post/b/index.html" to "<!DOCTYPE html><html lang=\"en-us\"><head><title>Second | Example</title></head><body><header><a href=\"/\">Example</a></header><article><h1>Second</h1><time datetime=\"2021-03-04T05:06:07Z\">Mar 4, 2021</time><p>Another post.</p></article></body></html>",
            "post/index.html" to "<!DOCTYPE html><html lang=\"en-us\"><head><title>Example</title></head><body><header><a href=\"/\">Example</a></header><h1>Posts</h1><ul><li><a href=\"/post/a/\">First</a></li><li><a href=\"/post/b/\">Second</a></li></ul><p>2 pages</p></body></html>",
            "tags/index.html" to "<!DOCTYPE html><html lang=\"en-us\"><head><title>Example</title></head><body><header><a href=\"/\">Example</a></header><h1>Tags</h1><ul><li><a href=\"/tags/kotlin/\">Kotlin</a></li><li><a href=\"/tags/native/\">Native</a></li></ul><p>2 pages</p></body></html>",
            "tags/kotlin/index.html" to "<!DOCTYPE html><html lang=\"en-us\"><head><title>Example</title></head><body><header><a href=\"/\">Example</a></header><h1>Kotlin</h1><ul><li><a href=\"/post/a/\">First</a></li></ul><p>few</p></body></html>",
            "tags/native/index.html" to "<!DOCTYPE html><html lang=\"en-us\"><head><title>Example</title></head><body><header><a href=\"/\">Example</a></header><h1>Native</h1><ul><li><a href=\"/post/a/\">First</a></li></ul><p>few</p></body></html>",
        )

        val Kotlin = mapOf(
            "_default/baseof.html" to """
                <!DOCTYPE html>
                <html lang="${'$'}{site.languageCode}">
                <head><title>${'$'}{ block("title") {${'$'}{site.title}} }</title></head>
                <body>
                ${'$'}{ partial("header.html") }
                ${'$'}{ block("main") }
                </body>
                </html>
            """,
            "partials/header.html" to """
                <header><a href="${'$'}{relUrl("/")}">${'$'}{site.title}</a>${'$'}{ if (page.isHome) { (home)} }</header>
            """,
            "_default/single.html" to """
                ${'$'}{ extends("baseof") }
                ${'$'}{ block("title") {${'$'}{page.title} | ${'$'}{site.title}} }
                ${'$'}{ block("main") {
                <article>
                  <h1>${'$'}{page.title}</h1>
                  <time datetime="${'$'}{page.date.format("yyyy-MM-dd'T'HH:mm:ssXXX")}">${'$'}{page.date.format("MMM d, yyyy")}</time>
                  ${'$'}{ page.params["tags"]?.takeIf { it.isNotEmpty() }?.let { tags ->
                    <ul>${'$'}{ for (t in tags) {<li><a href="${'$'}{relUrl("tags/")}${'$'}{t.urlize()}/">${'$'}{t}</a></li>} }</ul>
                  } }
                  ${'$'}{page.content}
                </article>
                } }
            """,
            "_default/list.html" to """
                ${'$'}{ extends("baseof") }
                ${'$'}{ block("main") {
                <h1>${'$'}{page.title}</h1>
                <ul>
                ${'$'}{ for (p in page.pages.byTitle) {
                  <li><a href="${'$'}{p.relPermalink}">${'$'}{p.title}</a>${'$'}{ if (p.draft) { draft} }</li>
                } }
                </ul>
                ${'$'}{ if (page.pages.size > 1) {<p>${'$'}{page.pages.size} pages</p>} else {<p>few</p>} }
                } }
            """,
            "index.html" to """
                ${'$'}{ extends("baseof") }
                ${'$'}{ block("main") {
                <ul>
                ${'$'}{ for (post in site.regularPages.filter { it.section == "post" }.take(5)) {
                <li>${'$'}{post.date.format("yyyy-MM-dd")} ${'$'}{post.title}${'$'}{ post.summary.takeIf { it.isNotEmpty() }?.let {: ${'$'}{it.plainify()}} }</li>
                } }
                </ul>
                } }
            """,
            "404.html" to """
                ${'$'}{ extends("baseof") }
                ${'$'}{ block("main") {<p>not found</p>} }
            """,
        )
    }
}
