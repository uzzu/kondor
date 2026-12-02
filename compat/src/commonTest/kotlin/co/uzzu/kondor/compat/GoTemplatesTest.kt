@file:Suppress("StringShouldBeRawString", "MaxLineLength")

package co.uzzu.kondor.compat

import co.uzzu.kondor.template.TemplateException
import co.uzzu.kondor.testing.assertSoftly
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class GoTemplatesTest {
    private fun write(source: String, name: String = "t.html", partials: Set<String> = emptySet()): String =
        GoTemplates(partials).write(name, source)

    @Test
    fun valuesAndMembers() {
        assertSoftly {
            assertEquals("<h1>{{ \$.Page.Title }}</h1>", write("<h1>\${page.title}</h1>"))
            assertEquals("{{ site.Params.author.email }}", write("\${site.params.author?.email}"))
            assertEquals("{{ (\$.Page.Date.Format \"02 Jan 2006\") }}", write("\${page.date.format(\"dd MMM yyyy\")}"))
            assertEquals("{{ (now.Format \"2006\") }}", write("\${now().format(\"yyyy\")}"))
            assertEquals("{{ (absURL (index site.Params.images 0)) }}", write("\${absUrl(site.params.images[0])}"))
            assertEquals("{{ (urlize \$.Page.Title) }}", write("\${page.title.urlize()}"))
            assertEquals("{{ site.BaseURL }}", write("\${site.baseUrl}"))
            assertEquals("{{ (default \"Basics\" site.Title) }}", write("\${site.title.ifEmpty { \"Basics\" }}"))
            assertEquals("{{ (printf \"a%v 100%%\" \$.Page.Title) }}", write("\${\"a\${page.title} 100%\"}"))
            assertEquals("{{ if (eq \$.Page.RelPermalink \"/\") }}{{ \"active\" }}{{ else }}{{ \"\" }}{{ end }}", write("\${ if (page.relPermalink == \"/\") \"active\" else \"\" }"))
            assertEquals("{{ \"{{\" }} x }}", write("{{ x }}"))
        }
    }

    @Test
    fun statements() {
        assertSoftly {
            assertEquals(
                "{{ range \$post := (first 15 (where (where site.Pages.ByDate.Reverse \"Section\" \"post\") \"Kind\" \"page\")) }}{{ \$post.Title }}{{ end }}",
                write("\${ for (post in site.pages.byDate.reversed().filter { it.section == \"post\" && it.kind == \"page\" }.take(15)) {\${post.title}} }"),
            )
            assertEquals(
                "{{ if ne site.Params.github nil }}{{ \$it := site.Params.github }}<a>{{ \$it }}</a>{{ end }}",
                write("\${ site.params.github?.let {<a>\${it}</a>} }"),
            )
            assertEquals(
                "{{ if (not \$.Page.Date.IsZero) }}a{{ else if (gt (len site.Copyright) 0) }}b{{ else }}c{{ end }}",
                write("\${ if (!page.date.isZero) {a} else if (site.copyright.isNotEmpty()) {b} else {c} }"),
            )
            assertEquals("{{ partial \"header\" \$ }}".replace("partial", "(partial").replace(" \$ }}", " \$) }}"), write("\${ partial(\"header\") }"))
        }
    }

    @Test
    fun layoutsAndBlocks() {
        assertSoftly {
            assertEquals("{{ define \"main\" }}<p>{{ \$.Page.Title }}</p>{{ end }}", write("\${ extends(\"baseof\") }\n\${ block(\"main\") {<p>\${page.title}</p>} }"))
            assertEquals("<b>{{ block \"main\" \$ }}x{{ end }}</b>", write("<b>\${ block(\"main\") {x} }</b>"))
        }
    }

    @Test
    fun builtInPartialsUseTemplate() {
        assertSoftly {
            assertEquals("{{ template \"_internal/disqus.html\" \$ }}", write("\${ partial(\"disqus.html\") }"))
            assertEquals("{{ (partial \"disqus.html\" \$) }}", write("\${ partial(\"disqus.html\") }", partials = setOf("partials/disqus.html")))
        }
    }

    @Test
    fun shortcodeTemplates() {
        assertSoftly {
            assertEquals(
                "<aside><h4>{{ (\$.Get \"title\") }}</h4>{{ (markdownify \$.Inner) }}</aside>",
                write("<aside><h4>\${args[\"title\"]}</h4>\${inner.markdownify()}</aside>", "shortcodes/note.html"),
            )
            assertEquals("{{ (len \$.Params) }}", write("\${args.size}", "shortcodes/n.html"))
        }
    }

    @Test
    fun valuesComputedByStatements() {
        assertSoftly {
            // An if without else is null when its condition is false; an if with else computes only one branch.
            assertEquals(
                "{{ \$_k1 := index dict \"nil\" }}{{ if \$.Page.Draft }}{{ \$_k1 = \"d\" }}{{ end }}{{ (upper \$_k1) }}",
                write("\${ upper(if (page.draft) \"d\") }"),
            )
            assertEquals(
                "{{ \$_k1 := index dict \"nil\" }}{{ if \$.Page.Draft }}{{ \$_k1 = \"d\" }}{{ else }}{{ \$_k1 = \$.Page.Title }}{{ end }}{{ (upper \$_k1) }}",
                write("\${ upper(if (page.draft) \"d\" else page.title) }"),
            )
            // ?. on a page reads the member only when the page is not nil; on a map Go already gives nil.
            assertEquals(
                "{{ \$_k1 := \$.Page.Parent }}{{ \$_k2 := index dict \"nil\" }}{{ if ne \$_k1 nil }}{{ \$_k2 = \$_k1.Title }}{{ end }}{{ \$_k2 }}",
                write("\${ page.parent?.title }"),
            )
            assertEquals("{{ site.Params.author.email }}", write("\${site.params.author?.email}"))
            assertEquals(
                "{{ \$_k1 := index dict \"nil\" }}{{ \$_k1 = (index \$.Page.Params \"x\") }}{{ if eq \$_k1 nil }}{{ \$_k1 = \"y\" }}{{ end }}{{ \$_k1 }}",
                write("\${ page.params[\"x\"] ?: \"y\" }"),
            )
            // Statements for the right side of && run only when and would read it.
            assertEquals(
                "{{ \$_k3 := index dict \"nil\" }}{{ \$_k3 = \$.Page.IsPage }}{{ if \$_k3 }}{{ \$_k1 := \$.Page.Parent }}{{ \$_k2 := index dict \"nil\" }}{{ if ne \$_k1 nil }}{{ \$_k2 = \$_k1.IsHome }}{{ end }}{{ \$_k3 = \$_k2 }}{{ end }}{{ if \$_k3 }}h{{ end }}",
                write("\${ if (page.isPage && page.parent?.isHome) {h} }"),
            )
            // ifEmpty computes its lambda only for an empty value.
            assertEquals(
                "{{ \$_k3 := index dict \"nil\" }}{{ \$_k3 = \$.Page.Title }}{{ if eq (len \$_k3) 0 }}{{ \$_k1 := \$.Page.Parent }}{{ \$_k2 := index dict \"nil\" }}{{ if ne \$_k1 nil }}{{ \$_k2 = \$_k1.Title }}{{ end }}{{ \$_k3 = \$_k2 }}{{ end }}{{ \$_k3 }}",
                write("\${ page.title.ifEmpty { page.parent?.title } }"),
            )
            // A condition after the first one that needs statements is written in an else.
            assertEquals(
                "{{ if \$.Page.IsHome }}a{{ else }}{{ \$_k1 := index dict \"nil\" }}{{ \$_k1 = (index \$.Page.Params \"b\") }}{{ if eq \$_k1 nil }}{{ \$_k1 = false }}{{ end }}{{ if \$_k1 }}b{{ else }}c{{ end }}{{ end }}",
                write("\${ if (page.isHome) {a} else if (page.params[\"b\"] ?: false) {b} else {c} }"),
            )
        }
    }

    @Test
    fun valAndReturn() {
        assertSoftly {
            assertEquals("{{ \$t := \$.Page.Title }}{{ \$t }}", write("\${ val t = page.title }\${t}"))
            assertEquals("{{ \$ps := \$.Page.Pages }}{{ \$ps.Reverse }}", write("\${ val ps = page.pages }\${ps.reversed()}"))
            assertEquals("a{{ \$t := 1 }}\n{{ return \$t }}", write("a\${ val t = 1 }\n\${ return t }\n", "partials/p.html"))
        }
    }

    @Test
    fun everyConstructWithoutAnEquivalentIsReported() {
        val message = assertFailsWith<TemplateException> {
            write("\${ val a = page.title.takeIf { true } }\${a}\n\${ page.date.format(\"H\") }")
        }.message!!
        assertEquals(2, message.lines().size, message)
    }

    @Test
    fun constructsWithoutAnExactEquivalentFail() {
        fun failure(source: String, name: String = "t.html"): String =
            assertFailsWith<TemplateException> { write(source, name) }.message!!
        assertSoftly {
            assertTrue(failure("\${ page.title.takeIf { it.isNotEmpty() } }").startsWith("t.html:1:"), "takeIf")
            assertTrue(failure("\${ page.pages.filter { it.title.startsWith(\"a\") } }").contains("filter conditions"))
            assertTrue(failure("\${ page.date.format(\"H\") }").contains("'H' has no Go layout"))
            assertTrue(failure("\${ if (true) { \${ return 1 } } }", "partials/p.html").contains("only as the last statement of a partial"))
            assertTrue(failure("\${ return 1 }").contains("only as the last statement of a partial"), "return in a layout")
            assertTrue(failure("\${ inner }").contains("only available in shortcode templates"))
            assertTrue(failure("\${ listOf(1, 2).reversed() }").contains("reversed() is only written for lists of pages"))
        }
    }
}
