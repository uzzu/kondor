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
            assertEquals("{{ (absURL (index site.Params.images 0)) }}", write("\${absURL(site.params.images[0])}"))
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
                write("<aside><h4>\${args[\"title\"]}</h4>\${inner?.markdownify()}</aside>", "shortcodes/note.html"),
            )
            assertEquals("{{ (len \$.Params) }}", write("\${args.size}", "shortcodes/n.html"))
        }
    }

    @Test
    fun constructsWithoutAnExactEquivalentFail() {
        fun failure(source: String): String = assertFailsWith<TemplateException> { write(source) }.message!!
        assertSoftly {
            assertTrue(failure("\${ page.title.takeIf { it.isNotEmpty() } }").startsWith("t.html:1:"), "takeIf")
            assertTrue(failure("\${ page.params[\"x\"] ?: \"y\" }").contains("?: has no Go equivalent"))
            assertTrue(failure("\${ page.pages.filter { it.title.startsWith(\"a\") } }").contains("filter conditions"))
            assertTrue(failure("\${ page.date.format(\"H\") }").contains("'H' has no Go layout"))
            assertTrue(failure("\${ page.parent?.title }").contains("?. on a page or site member"))
            assertTrue(failure("\${ inner }").contains("only available in shortcode templates"))
            assertTrue(failure("\${ listOf(1, 2).reversed() }").contains("reversed() is only written for lists of pages"))
        }
    }
}
