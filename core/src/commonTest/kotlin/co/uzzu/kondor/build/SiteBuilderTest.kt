package co.uzzu.kondor.build

import okio.Path
import okio.Path.Companion.toPath
import okio.fakefilesystem.FakeFileSystem
import co.uzzu.kondor.testing.assertSoftly
import kotlin.test.Test

class SiteBuilderTest {
    private val fs = FakeFileSystem()
    private val src = "/site".toPath()
    private val out = "/out".toPath()

    private fun write(path: Path, text: String) {
        path.parent?.let { fs.createDirectories(it) }
        fs.write(path) { writeUtf8(text) }
    }

    private fun site(uglyURLs: Boolean) {
        write(
            src / "config.toml",
            """
            baseURL = "https://example.com/"
            languageCode = "en-us"
            title = "Example"
            theme = "t"
            uglyURLs = $uglyURLs
            [permalinks]
              post = "post/:slug"
            """.trimIndent(),
        )
        write(
            src / "content/post/2020-a.md",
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
            src / "content/post/2021-b.md",
            """
            ---
            title: B
            tags: [kotlin]
            ---
            B
            """.trimIndent(),
        )
        write(
            src / "content/post/draft.md",
            """
            ---
            title: D
            draft: true
            ---
            D
            """.trimIndent(),
        )
        write(
            src / "content/about.md",
            """
            +++
            title = "About"
            +++
            me
            """.trimIndent(),
        )
        write(src / "static/images/x.png", "png")
        write(src / "themes/t/static/css/s.css", "css")
        write(
            src / "themes/t/layouts/_default/baseof.html",
            """
            <!DOCTYPE html>
            <html><head><title>{{ block "title" . }}{{ .Site.Title }}{{ end }}</title></head>
            <body>{{ block "main" . }}{{ end }}</body></html>
            """.trimIndent(),
        )
        write(
            src / "themes/t/layouts/_default/single.html",
            """{{ define "title" }}{{ .Title }} | {{ .Site.Title }}{{ end }}""" +
                """{{ define "main" }}<article>{{ .Content }}</article>{{ end }}""",
        )
        write(
            src / "themes/t/layouts/_default/list.html",
            """
            {{ define "main" }}<h1>{{ .Title }}</h1>
            {{ range .Pages }}<a href="{{ .RelPermalink }}">{{ .Title }}</a>{{ end }}{{ end }}
            """.trimIndent(),
        )
        write(src / "themes/t/layouts/404.html", """{{ define "main" }}not found{{ end }}""")
        // The site's own layouts win over the theme's.
        write(src / "layouts/404.html", """{{ define "main" }}{{ partial "nf.html" . }}{{ end }}""")
        write(src / "layouts/partials/nf.html", """gone: {{ .Title }}""")
    }

    private fun read(rel: String) = fs.read(out / rel) { readUtf8() }

    @Test
    fun writesHugoPathsWithUglyURLs() {
        site(uglyURLs = true)

        val files = SiteBuilder(fs).build(src, out).files.toSet()

        assertSoftly {
            assertEquals(
                setOf(
                    "index.html", "index.xml", "404.html", "sitemap.xml",
                    "about.html",
                    "post.html", "post/index.xml", "post/a.html", "post/b.html",
                    "blog/2020/a.html",
                    "tags.html", "tags/index.xml",
                    "tags/android-kotlin.html", "tags/android-kotlin/index.xml",
                    "tags/kotlin.html", "tags/kotlin/index.xml",
                    "categories.html", "categories/index.xml",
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
        site(uglyURLs = true)

        SiteBuilder(fs).build(src, out)

        assertSoftly {
            val single = read("post/a.html")
            assertTrue(single.contains("<title>A | Example</title>"), single)
            assertTrue(single.contains("<article><p>Hello</p>"), single)
            val home = read("index.html")
            assertTrue(home.contains("<head>\n\t" + """<meta name="generator" content="kondor """), home)
            assertTrue(home.contains("""<a href="/about.html">About</a><a href="/post.html">Posts</a>"""), home)
            assertTrue(read("tags.html").contains("<h1>Tags</h1>"))
            assertTrue(read("tags/android-kotlin.html").contains("<h1>Android, Kotlin</h1>"))
            assertTrue(read("post.html").contains("<h1>Posts</h1>"))
            assertTrue(read("404.html").contains("<body>gone: 404 Page not found</body>"), read("404.html"))
            assertTrue(read("index.xml").contains("<link>https://example.com/post/a.html</link>"), read("index.xml"))
        }
    }

    @Test
    fun writesDirectoryPathsWithoutUglyURLs() {
        site(uglyURLs = false)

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
