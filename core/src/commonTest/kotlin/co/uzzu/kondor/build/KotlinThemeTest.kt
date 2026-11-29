@file:Suppress("MultilineRawStringIndentation", "StringShouldBeRawString", "TrimMultilineRawString", "MaxLineLength")

package co.uzzu.kondor.build

import co.uzzu.kondor.io.deleteRecursively
import co.uzzu.kondor.io.readText
import co.uzzu.kondor.io.writeText
import co.uzzu.kondor.testing.createTempDir
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The same theme written in both template syntaxes builds the same pages. */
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
            baseURL = "https://example.com/"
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
        if (theme == "kotlin") {
            write(Path(root, "themes", theme, "theme.toml"), "name = \"Kotlin\"\nsyntax = \"kotlin\"\n")
        }
    }

    private fun build(root: Path): Map<String, String> {
        val out = Path(root, "public")
        val files = SiteBuilder(fs).build(root, out).files
        return files.filter { it.endsWith(".html") || it.endsWith(".xml") }.associateWith { rel ->
            fs.readText(Path(out, rel))
        }
    }

    /** Compares markup without the white space between tags, which the two syntaxes lay out differently. */
    private fun normalize(html: String): String =
        html.replace(Regex("""\s+"""), " ").replace(Regex(""">\s+<"""), "><").replace(Regex("""\s+<"""), "<").trim()

    @Test
    fun bothSyntaxesBuildTheSamePages() {
        site(Path(tmp, "compat"), "compat", Compat)
        site(Path(tmp, "kotlin"), "kotlin", Kotlin)

        val compat = build(Path(tmp, "compat"))
        val kotlin = build(Path(tmp, "kotlin"))

        assertEquals(compat.keys, kotlin.keys)
        for ((rel, html) in compat) {
            assertEquals(normalize(html), normalize(kotlin.getValue(rel)), rel)
        }
        val single = kotlin.getValue("post/a/index.html")
        assertTrue(single.contains("""<time datetime="2020-01-02T10:00:00&#43;09:00">Jan 2, 2020</time>"""), single)
        assertTrue(single.contains("""<li><a href="/tags/native/">native</a></li>"""), single)
    }

    private companion object {
        val Compat = mapOf(
            "_default/baseof.html" to """
                <!DOCTYPE html>
                <html lang="{{ .Site.LanguageCode }}">
                <head><title>{{ block "title" . }}{{ .Site.Title }}{{ end }}</title></head>
                <body>
                {{ partial "header.html" . }}
                {{ block "main" . }}{{ end }}
                </body>
                </html>
            """,
            "partials/header.html" to """
                <header><a href="{{ "/" | relURL }}">{{ .Site.Title }}</a>{{ if .IsHome }} (home){{ end }}</header>
            """,
            "_default/single.html" to """
                {{ define "title" }}{{ .Title }} | {{ .Site.Title }}{{ end }}
                {{ define "main" }}
                <article>
                  <h1>{{ .Title }}</h1>
                  <time datetime="{{ .Date.Format "2006-01-02T15:04:05Z07:00" }}">{{ .Date.Format "Jan 2, 2006" }}</time>
                  {{ with .Params.tags }}<ul>{{ range . }}<li><a href="{{ "tags/" | relURL }}{{ . | urlize }}/">{{ . }}</a></li>{{ end }}</ul>{{ end }}
                  {{ .Content }}
                </article>
                {{ end }}
            """,
            "_default/list.html" to """
                {{ define "main" }}
                <h1>{{ .Title }}</h1>
                <ul>
                {{ range .Pages.ByTitle }}
                  <li><a href="{{ .RelPermalink }}">{{ .Title }}</a>{{ if .Draft }} draft{{ end }}</li>
                {{ end }}
                </ul>
                {{ if gt (len .Pages) 1 }}<p>{{ len .Pages }} pages</p>{{ else }}<p>few</p>{{ end }}
                {{ end }}
            """,
            "index.html" to """
                {{ define "main" }}
                {{ ${'$'}posts := where .Site.RegularPages "Section" "post" }}
                <ul>
                {{ range first 5 ${'$'}posts }}
                <li>{{ .Date.Format "2006-01-02" }} {{ .Title }}{{ with .Summary }}: {{ . | plainify }}{{ end }}</li>
                {{ end }}
                </ul>
                {{ end }}
            """,
            "404.html" to """{{ define "main" }}<p>not found</p>{{ end }}""",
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
                <header><a href="${'$'}{relURL("/")}">${'$'}{site.title}</a>${'$'}{ if (page.isHome) { (home)} }</header>
            """,
            "_default/single.html" to """
                ${'$'}{ extends("baseof") }
                ${'$'}{ block("title") {${'$'}{page.title} | ${'$'}{site.title}} }
                ${'$'}{ block("main") {
                <article>
                  <h1>${'$'}{page.title}</h1>
                  <time datetime="${'$'}{page.date.format("yyyy-MM-dd'T'HH:mm:ssXXX")}">${'$'}{page.date.format("MMM d, yyyy")}</time>
                  ${'$'}{ page.params["tags"]?.takeIf { it.isNotEmpty() }?.let { tags ->
                    <ul>${'$'}{ for (t in tags) {<li><a href="${'$'}{relURL("tags/")}${'$'}{t.urlize()}/">${'$'}{t}</a></li>} }</ul>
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
