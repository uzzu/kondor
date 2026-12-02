@file:Suppress("MultilineRawStringIndentation", "StringShouldBeRawString", "TrimMultilineRawString", "MaxLineLength")

package co.uzzu.kondor.render

import co.uzzu.kondor.template.TemplateException
import co.uzzu.kondor.template.TemplateFunction
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class KotlinSyntaxTest {
    private fun render(source: String, data: Any? = Data, others: Map<String, String> = emptyMap()): String {
        val store = TemplateStore(
            buildMap {
                put("t.html", source)
                putAll(others)
            },
            builtins = emptyMap(),
        )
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
    fun localValues() {
        val source = """
            ${'$'}{ val xs = context.items.filter { it != "b" } }
            ${'$'}{ val n = xs.size }
            <p>${'$'}{n}</p>
            ${'$'}{ for (x in xs) {
              ${'$'}{ val upper = x.uppercase() }
              <li>${'$'}{upper}${'$'}{n}</li>
            } }
            ${'$'}{ val missing = context.nothing }
            [${'$'}{missing ?: "none"}]
        """.trimIndent()
        val expected = "<p>2</p>\n  <li>A2</li>\n  <li>C2</li>\n[none]"
        assertEquals(expected, render(source, mapOf("items" to listOf("a", "b", "c"))))
        val twice = assertFailsWith<TemplateException> { render("\${ val a = 1 }\n\${ val a = 2 }") }
        assertTrue(twice.message!!.startsWith("t.html:2:4: 'a' is already declared"), twice.message)
        val outside = assertFailsWith<TemplateException> { render("\${ if (true) {\${ val a = 1 }} }\${a}") }
        assertTrue(outside.message!!.contains("unknown name 'a'"), outside.message)
    }

    @Test
    fun partialsReturnValues() {
        val others = mapOf(
            "partials/pair.html" to "ignored\n\${ val n = context.n }\n\${ return listOf(n, n * 2) }\nnot reached",
        )
        assertEquals("[3, 6]", render("[\${partial(\"pair.html\", context).joinToString()}]", mapOf("n" to 3L), others))
        val outside = assertFailsWith<TemplateException> { render("\${ return 1 }") }
        assertTrue(outside.message!!.startsWith("t.html:1:4: return is only allowed in partials"), outside.message)
    }

    @Test
    fun oldFunctionNamesPointToTheNewOnes() {
        val old = assertFailsWith<TemplateException> { render("\${safeHTML(\"x\")}") }
        assertTrue(old.message!!.endsWith("safeHTML is now called safeHtml"), old.message)
    }

    @Test
    fun acronymsAreWrittenAsWords() {
        assertEquals("BaseURL", KotlinEvaluator.objectName("baseUrl"))
        assertEquals("RSS", KotlinEvaluator.objectName("rss"))
        assertEquals("RelPermalink", KotlinEvaluator.objectName("relPermalink"))
        assertEquals("Identifier", KotlinEvaluator.objectName("identifier"))
    }

    @Test
    fun typeChecks() {
        val data = mapOf("m" to mapOf("k" to "v"), "l" to listOf(1L), "s" to "x", "n" to 2L, "b" to true)
        val source = "\${ listOf(context.m, context.l, context.s, context.n, context.b, null).map { v ->" +
            " listOf(v is Map, v is List, v is String, v is Number, v is Boolean, v !is Map).joinToString(\"\") { if (it) \"1\" else \"0\" } }" +
            ".joinToString(\" \") }"
        assertEquals("100000 010001 001001 000101 000011 000001", render(source, data))
        val unknown = assertFailsWith<TemplateException> { render("\${ context.m is Page }", data) }
        assertTrue(unknown.message!!.contains("not 'Page'"), unknown.message)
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
            "partials/p.html" to "[\${context.name}]",
            "partials/q.html" to "(\${context.name})",
        )
        val data = mapOf("name" to "n")
        assertEquals("[n](n)", render("\${partial(\"p.html\", context)}\${partial(\"q.html\")}", data, others))
        assertEquals("a-b", render("\${\"A B\".lower().replace(\" \", \"-\")}", data))
        assertEquals("3", render("\${len(listOf(1, 2, 3))}", data))
    }

    @Test
    fun extendsBase() {
        val base = """<html>${'$'}{ block("main") {default} }|${'$'}{ block("side") {side} }</html>"""
        val source = """
            ${'$'}{ extends("baseof") }

            ${'$'}{ block("main") {
            <p>${'$'}{context.name}</p>
            } }
        """.trimIndent()
        assertEquals("<html><p>n</p>\n|side</html>", render(source, mapOf("name" to "n"), mapOf("baseof.html" to base)))
    }

    @Test
    fun partialFindsBuiltInTemplatesByShortName() {
        val builtins = mapOf("_internal/disqus.html" to "built-in", "_internal/alias.html" to "alias")
        fun store(sources: Map<String, String>) = TemplateStore(sources, builtins).also { store ->
            val partial = TemplateFunction { store.partial(it[0].toString(), it.getOrNull(1)) }
            store.initialize(mapOf("partial" to partial))
        }
        val page = "[\${partial(\"disqus.html\")}]"
        val builtIn = mapOf("t.html" to page)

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
    }
}
