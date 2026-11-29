package co.uzzu.kondor.content

import co.uzzu.kondor.testing.assertSoftly
import kotlin.test.Test
import kotlin.test.assertEquals

class FrontMatterTest {
    @Test
    fun yaml() {
        val file = FrontMatter.split(
            """
            ---
            title: タイトル
            slug: "12345"
            date: 2024-12-02T00:00:00+09:00
            tags: android, kotlin
            draft: false
            aliases:
                - "/blog/a.html"
            ---
            body
            """.trimIndent()
        )

        assertSoftly {
            assertEquals("タイトル", file.frontMatter["title"])
            assertEquals("12345", file.frontMatter["slug"].toString())
            assertEquals("2024-12-02T00:00:00+09:00", file.frontMatter["date"])
            assertEquals("android, kotlin", file.frontMatter["tags"])
            assertEquals(false, file.frontMatter["draft"])
            assertEquals(listOf("/blog/a.html"), file.frontMatter["aliases"])
            assertEquals("body", file.body)
        }
    }

    @Test
    fun toml() {
        val file = FrontMatter.split(
            """
            +++
            title = 'About'
            type = 'single'
            +++

            text
            """.trimIndent() + "\n",
        )

        assertSoftly {
            assertEquals(mapOf("title" to "About", "type" to "single"), file.frontMatter)
            assertEquals("\ntext\n", file.body)
        }
    }

    @Test
    fun ignoresWhitespaceBeforeFrontMatter() {
        val file = FrontMatter.split(
            """
             ---
            slug: x
            ---
            body
            """.trimIndent(),
        )

        assertEquals("x", file.frontMatter["slug"])
    }

    @Test
    fun noFrontMatter() {
        assertEquals(ContentFile(emptyMap(), "just text"), FrontMatter.split("just text"))
    }

    @Test
    fun bodyLine() {
        assertSoftly {
            assertEquals(4, FrontMatter.split(listOf("---", "title: A", "---", "Hello").joinToString("\n")).bodyLine)
            assertEquals(5, FrontMatter.split(listOf("", "", "+++", "+++", "Hello").joinToString("\n")).bodyLine)
            assertEquals(1, FrontMatter.split("Hello\n").bodyLine)
        }
    }
}
