package co.uzzu.kondor.build

import co.uzzu.kondor.io.deleteRecursively
import co.uzzu.kondor.io.readText
import co.uzzu.kondor.io.writeText
import co.uzzu.kondor.testing.createTempDir
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlin.test.AfterTest
import co.uzzu.kondor.testing.assertSoftly
import kotlin.test.Test

class SiteBuilderTest {
    private val fs = SystemFileSystem
    private val tmp = createTempDir()

    private val src = Path(tmp, "site")
    private val out = Path(tmp, "out")

    @AfterTest
    fun tearDown() {
        fs.deleteRecursively(tmp)
    }

    private fun write(path: Path, text: String) {
        fs.writeText(path, text)
    }

    private fun site(uglyUrls: Boolean) {
        write(
            Path(src, "config.toml"),
            """
            baseUrl = "https://example.com/"
            languageCode = "en-us"
            title = "Example"
            theme = "t"
            uglyUrls = $uglyUrls
            [permalinks]
              post = "post/:slug"
            """.trimIndent(),
        )
        write(
            Path(src, "content/post/2020-a.md"),
            """
            ---
            title: A
            slug: a
            tags: android, kotlin
            aliases:
              - /blog/2020/a.html
            ---
            Hello <!--more--> world
            """.trimIndent(),
        )
        write(
            Path(src, "content/post/2021-b.md"),
            """
            ---
            title: B
            tags: [kotlin]
            ---
            B
            """.trimIndent(),
        )
        write(
            Path(src, "content/post/draft.md"),
            """
            ---
            title: D
            draft: true
            ---
            D
            """.trimIndent(),
        )
        write(
            Path(src, "content/about.md"),
            """
            +++
            title = "About"
            +++
            me
            """.trimIndent(),
        )
        write(Path(src, "static/images/x.png"), "png")
        write(Path(src, "themes/t/static/css/s.css"), "css")
        write(
            Path(src, "themes/t/layouts/_default/baseof.html"),
            """
            <!DOCTYPE html>
            <html><head><title>${'$'}{ block("title") {${'$'}{site.title}} }</title></head>
            <body>${'$'}{ block("main") }</body></html>
            """.trimIndent(),
        )
        write(
            Path(src, "themes/t/layouts/_default/single.html"),
            """
            ${'$'}{ extends("baseof") }
            ${'$'}{ block("title") {${'$'}{page.title} | ${'$'}{site.title}} }
            ${'$'}{ block("main") {<article>${'$'}{page.content}</article>} }
            """.trimIndent(),
        )
        write(
            Path(src, "themes/t/layouts/_default/list.html"),
            """
            ${'$'}{ extends("baseof") }
            ${'$'}{ block("main") {<h1>${'$'}{page.title}</h1>
            ${'$'}{ for (p in page.pages) {<a href="${'$'}{p.relPermalink}">${'$'}{p.title}</a>} }} }
            """.trimIndent(),
        )
        write(
            Path(src, "themes/t/layouts/404.html"),
            """
            ${'$'}{ extends("baseof") }
            ${'$'}{ block("main") {not found} }
            """.trimIndent(),
        )
        // The site's own layouts win over the theme's.
        write(
            Path(src, "layouts/404.html"),
            """
            ${'$'}{ extends("baseof") }
            ${'$'}{ block("main") {${'$'}{ partial("nf.html") }} }
            """.trimIndent(),
        )
        write(Path(src, "layouts/partials/nf.html"), "gone: \${context.title}")
    }

    private fun read(rel: String) = fs.readText(Path(out, rel))

    @Test
    fun writesHugoPathsWithUglyUrls() {
        site(uglyUrls = true)

        val files = SiteBuilder(fs).build(src, out).files.toSet()

        assertSoftly {
            assertEquals(
                setOf(
                    "index.html", "index.xml", "404.html", "sitemap.xml",
                    "about.html",
                    "post/index.html", "post/index.xml", "post/a.html", "post/b.html",
                    "blog/2020/a.html",
                    "tags/index.html", "tags/index.xml",
                    "tags/android-kotlin.html", "tags/android-kotlin/index.xml",
                    "tags/kotlin.html", "tags/kotlin/index.xml",
                    "categories/index.html", "categories/index.xml",
                    "images/x.png", "css/s.css",
                ),
                files,
            )
            val alias = read("blog/2020/a.html")
            assertTrue(alias.contains("""<meta http-equiv="refresh" content="0; url=https://example.com/post/a.html">"""))
        }
    }

    @Test
    fun rendersPagesThroughLayouts() {
        site(uglyUrls = true)

        SiteBuilder(fs).build(src, out)

        assertSoftly {
            val single = read("post/a.html")
            assertTrue(single.contains("<title>A | Example</title>"), single)
            assertTrue(single.contains("<article><p>Hello</p>"), single)
            val home = read("index.html")
            assertTrue(home.contains(Regex("""\t<meta name="generator" content="kondor [^"]*">\n</head>""")), home)
            assertTrue(home.contains("""<a href="/about.html">About</a><a href="/post/index.html">Posts</a>"""), home)
            assertTrue(read("tags/index.html").contains("<h1>Tags</h1>"))
            assertTrue(read("tags/android-kotlin.html").contains("<h1>Android, Kotlin</h1>"))
            assertTrue(read("post/index.html").contains("<h1>Posts</h1>"))
            assertTrue(read("404.html").contains("<body>gone: 404 Page not found</body>"), read("404.html"))
            assertTrue(read("index.xml").contains("<link>https://example.com/post/a.html</link>"), read("index.xml"))
        }
    }

    @Test
    fun writesDirectoryPathsWithoutUglyUrls() {
        site(uglyUrls = false)

        val files = SiteBuilder(fs).build(src, out).files.toSet()

        assertSoftly {
            assertContains(files, "about/index.html")
            assertContains(files, "post/index.html")
            assertContains(files, "post/a/index.html")
            assertContains(files, "tags/kotlin/index.html")
            assertContains(files, "blog/2020/a.html")
        }
    }
}
