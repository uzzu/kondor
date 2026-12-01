@file:Suppress("MultilineRawStringIndentation", "StringShouldBeRawString", "TrimMultilineRawString", "MaxLineLength")

package co.uzzu.kondor.render

import co.uzzu.kondor.config.Syntax
import co.uzzu.kondor.template.TemplateException
import co.uzzu.kondor.template.TemplateFunction
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class KotlinSyntaxTest {
    private fun render(source: String, data: Any? = Data, others: Map<String, String> = emptyMap()): String {
        val store = TemplateStore(layouts(mapOf("t.kt.html" to source) + others), embedded = false)
        val partial = TemplateFunction { store.partial(it[0].toString(), it.getOrNull(1)) }
        store.initialize(Functions + ("partial" to partial)) { mapOf("Title" to "Site") }
        return store.lookup(listOf("t.html"), listOf("baseof.html"))!!.execute(data)
    }

    @Test
    fun valuesAreEscaped() {
        assertEquals("<p>a &amp; b</p>", render("<p>\${context.name}</p>", mapOf("name" to "a & b")))
        assertEquals("<a href=\"/x?q=a%20b\">x</a>", render("<a href=\"/x?q=\${context.q}\">x</a>", mapOf("q" to "a b")))
    }

    @Test
    fun ifElse() {
        val source = """
            <div>
            ${'$'}{ if (context.n > 1) {
              <p>many</p>
            } else if (context.n == 1) {
              <p>one</p>
            } else {
              <p>none</p>
            } }
            </div>
        """.trimIndent()
        assertEquals("<div>\n  <p>many</p>\n</div>", render(source, mapOf("n" to 3)))
        assertEquals("<div>\n  <p>one</p>\n</div>", render(source, mapOf("n" to 1)))
        assertEquals("<div>\n  <p>none</p>\n</div>", render(source, mapOf("n" to 0)))
        assertEquals("[yes]", render("[\${ if (context.n == 1) \"yes\" else \"no\" }]", mapOf("n" to 1)))
        assertEquals("[ yes ]", render("[\${ if (context.n == 1) { yes } }]", mapOf("n" to 1)))
    }

    @Test
    fun forLoops() {
        val source = """
            <ul>
            ${'$'}{ for (x in context.items.filter { it != "b" }) {
              <li>${'$'}{x}</li>
            } }
            </ul>
            ${'$'}{ context.items.forEach { item ->
            [${'$'}{item.uppercase()}]
            } }
            ${'$'}{ (1..3).forEach {
            ${'$'}{it * 2}
            } }
        """.trimIndent()
        val expected = "<ul>\n  <li>a</li>\n  <li>c</li>\n</ul>\n[A]\n[B]\n[C]\n2\n4\n6\n"
        assertEquals(expected, render(source, mapOf("items" to listOf("a", "b", "c"))))
    }

    @Test
    fun nestedStatementsLeaveNoBlankLines() {
        val source = """
            ${'$'}{ for (x in context.items) {
              ${'$'}{ if (x == "b") {
                <b>${'$'}{x}</b>
              } else {
                <i>${'$'}{x}</i>
              } }
            } }
        """.trimIndent()
        assertEquals("    <i>a</i>\n    <b>b</b>\n", render(source, mapOf("items" to listOf("a", "b"))))
    }

    @Test
    fun let() {
        val source = "\${ context.summary?.let {\n<p>\${it}</p>\n} }"
        assertEquals("<p>s</p>\n", render(source, mapOf("summary" to "s")))
        assertEquals("", render(source, mapOf("other" to "s")))
        assertEquals(" <b>s</b> ", render("\${ context.v.let { v -> <b>\${v}</b> } }", mapOf("v" to "s")))
    }

    @Test
    fun whenStatement() {
        val source = """
            ${'$'}{ when (context.kind) {
              "home", "index" -> {
                home
              }
              in listOf("a", "b") -> "ab"
              else -> {
                other
              }
            } }
        """.trimIndent()
        assertEquals("    home\n", render(source, mapOf("kind" to "index")))
        assertEquals("ab", render(source, mapOf("kind" to "b")))
        assertEquals("    other\n", render(source, mapOf("kind" to "z")))
    }

    @Test
    fun expressions() {
        val data = mapOf("xs" to listOf(3L, 1L, 2L), "s" to "Hello", "m" to mapOf("k" to "v"))
        assertEquals("1,2,3", render("\${context.xs.sorted().joinToString(\",\")}", data))
        assertEquals("3", render("\${context.xs.sortedByDescending { it }.first()}", data))
        assertEquals("6", render("\${context.xs.sumOf { it }}", data))
        assertEquals("HELLO 5", render("\${context.s.uppercase()} \${context.s.length}", data))
        assertEquals("v-", render("\${context.m[\"k\"]}-\${context.m[\"x\"] ?: \"\"}", data))
        assertEquals("true false", render("\${2L in context.xs} \${\"x\" in context.m}", data))
        assertEquals("Hello, Site!", render("\${\"\${context.s}, \${site.Title}!\"}", data))
        assertEquals("7 1 2.5", render("\${1 + 2 * 3} \${7 % 3} \${5.0 / 2}", data))
        assertEquals("", render("\${ /* a comment */ }", data))
        assertEquals("{x}", render("{x}", data))
        assertEquals("{{ not an action }}", render("{{ not an action }}", data))
    }

    @Test
    fun templateFunctionsAndPartials() {
        val others = mapOf(
            "partials/p.html" to "[{{ .name }}]",
            "partials/q.kt.html" to "(\${context.name})",
        )
        val data = mapOf("name" to "n")
        assertEquals("[n](n)", render("\${partial(\"p.html\", context)}\${partial(\"q.html\")}", data, others))
        assertEquals("a-b", render("\${\"A B\".lower().replace(\" \", \"-\")}", data))
        assertEquals("3", render("\${len(listOf(1, 2, 3))}", data))
    }

    @Test
    fun extendsABase() {
        val base = """<html>{{ block "main" . }}default{{ end }}|{{ block "side" . }}side{{ end }}</html>"""
        val source = """
            ${'$'}{ extends("baseof") }

            ${'$'}{ block("main") {
            <p>${'$'}{context.name}</p>
            } }
        """.trimIndent()
        assertEquals("<html><p>n</p>\n|side</html>", render(source, mapOf("name" to "n"), mapOf("baseof.html" to base)))
    }

    @Test
    fun kotlinBaseTemplate() {
        val base = "<html>\${ block(\"main\") { default } }</html>"
        val overlay = "{{ define \"main\" }}<p>{{ .name }}</p>{{ end }}"
        val store = TemplateStore(layouts(mapOf("baseof.kt.html" to base, "t.html" to overlay)), embedded = false)
        store.initialize(Functions)
        assertEquals("<html><p>n</p></html>", store.lookup(listOf("t.html"), listOf("baseof.html"))!!.execute(mapOf("name" to "n")))
    }

    @Test
    fun partialFindsBuiltInTemplatesByShortName() {
        fun store(sources: Map<String, String>) = TemplateStore(layouts(sources), embedded = false).also { store ->
            val partial = TemplateFunction { store.partial(it[0].toString(), it.getOrNull(1)) }
            store.initialize(mapOf("partial" to partial))
        }
        val page = "[\${partial(\"disqus.html\")}]"
        val builtIn = buildMap {
            put("t.kt.html", page)
            put("_internal/disqus.html", "built-in")
            put("_internal/alias.html", "alias")
        }

        assertEquals("[built-in]", store(builtIn).lookup(listOf("t.html"), emptyList())!!.execute(Data))

        val own = buildMap {
            putAll(builtIn)
            put("partials/disqus.html", "own")
        }
        assertEquals("[own]", store(own).lookup(listOf("t.html"), emptyList())!!.execute(Data))

        val missing = assertFailsWith<TemplateException> { store(builtIn).partial("alias.html", Data) }
        assertTrue(missing.message!!.contains("partial \"alias.html\" not found"), missing.message)
    }

    @Test
    fun errorsPointAtTheSource() {
        val unknown = assertFailsWith<TemplateException> { render("a\n  \${nope}") }
        assertTrue(unknown.message!!.startsWith("t.html:2:5: unknown name 'nope'"), unknown.message)
        val unclosed = assertFailsWith<TemplateException> { render("\${ if (true) {\n<p>") }
        assertTrue(unclosed.message!!.contains("never closed"), unclosed.message)
        val runtime = assertFailsWith<TemplateException> { render("\${context.missing.name}", mapOf("x" to 1)) }
        assertTrue(runtime.message!!.startsWith("t.html:1:18:"), runtime.message)
    }

    private companion object {
        val Data = mapOf("name" to "n")
        val Functions = mapOf("lower" to TemplateFunction { it[0].toString().lowercase() })

        /** Layouts for the tests: a name with `.kt` before its extension is in the Kotlin-style syntax. */
        fun layouts(sources: Map<String, String>): Map<String, LayoutSource> = sources.entries.associate { (name, text) ->
            if (".kt." in name) {
                name.replace(".kt.", ".") to LayoutSource(text, Syntax.Kotlin)
            } else {
                name to LayoutSource(text)
            }
        }
    }
}
