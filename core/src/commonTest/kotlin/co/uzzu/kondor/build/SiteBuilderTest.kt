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
    }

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
            val alias = fs.read(out / "blog/2020/a.html") { readUtf8() }
            assertTrue(alias.contains("""<meta http-equiv="refresh" content="0; url=https://example.com/post/a.html">"""))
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
