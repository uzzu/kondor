package kondor.config

import kondor.testing.assertSoftly
import kotlin.test.Test
import kotlin.test.assertFailsWith

class TomlTest {
    @Test
    fun parsesSiteConfig() {
        val toml = """
            baseURL = "https://example.com/"
            title = "Blog"  # trailing comment
            uglyURLs = true
            count = 1_000
            ratio = 0.5

            [params]
                github = "someone"
                images = ["images/a.png", 'images/b.png']

            [params.author]
                name = "Someone"

            [permalinks]
                post = "post/:slug"

            [markup.goldmark.renderer]
              unsafe = true
        """.trimIndent()

        val config = Toml.parse(toml)

        assertSoftly {
            assertEquals("https://example.com/", config["baseURL"])
            assertEquals(true, config["uglyURLs"])
            assertEquals(1000L, config["count"])
            assertEquals(0.5, config["ratio"])
            val params = config["params"] as Map<*, *>
            assertEquals(listOf("images/a.png", "images/b.png"), params["images"])
            assertEquals(mapOf("name" to "Someone"), params["author"])
            assertEquals(mapOf("post" to "post/:slug"), config["permalinks"])
            val renderer = ((config["markup"] as Map<*, *>)["goldmark"] as Map<*, *>)["renderer"] as Map<*, *>
            assertEquals(true, renderer["unsafe"])
        }
    }

    @Test
    fun parsesStringsAndDates() {
        val config = Toml.parse(
            """
            a = "tab\tquote\" \u00e9"
            b = 'C:\path'
            c = ""${'"'}
            line 1
            line 2""${'"'}
            date = "2024-12-02T00:00:00+09:00"
            bare = 1979-05-27T07:32:00Z
            """.trimIndent()
        )

        assertSoftly {
            assertEquals("tab\tquote\" \u00e9", config["a"])
            assertEquals("C:\\path", config["b"])
            assertEquals("line 1\nline 2", config["c"])
            assertEquals("2024-12-02T00:00:00+09:00", config["date"])
            assertEquals("1979-05-27T07:32:00Z", config["bare"])
        }
    }

    @Test
    fun parsesDottedKeysInlineTablesAndArraysOfTables() {
        val config = Toml.parse(
            """
            site.name = "x"
            point = { x = 1, y = 2 }
            nested = [
              [1, 2],  # comment
              ["a"],
            ]

            [[menu.main]]
            name = "Home"
            [[menu.main]]
            name = "About"
            """.trimIndent()
        )

        assertSoftly {
            assertEquals(mapOf("name" to "x"), config["site"])
            assertEquals(mapOf("x" to 1L, "y" to 2L), config["point"])
            assertEquals(listOf(listOf(1L, 2L), listOf("a")), config["nested"])
            val main = (config["menu"] as Map<*, *>)["main"] as List<*>
            assertEquals(listOf(mapOf("name" to "Home"), mapOf("name" to "About")), main)
        }
    }

    @Test
    fun rejectsDuplicateKeys() {
        assertFailsWith<Toml.ParseException> { Toml.parse("a = 1\na = 2") }
    }
}
