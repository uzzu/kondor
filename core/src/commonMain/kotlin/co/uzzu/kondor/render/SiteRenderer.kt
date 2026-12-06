package co.uzzu.kondor.render

import co.uzzu.kondor.content.Page
import co.uzzu.kondor.content.PageKind
import co.uzzu.kondor.content.Site
import co.uzzu.kondor.markup.MarkdownRenderer
import co.uzzu.kondor.template.TemplateFunction
import co.uzzu.kondor.template.TemplateObject
import co.uzzu.kondor.time.GoTime
import co.uzzu.kondor.url.Paths

/** Renders pages of a site through its layout templates. */
class SiteRenderer(
    site: Site,
    paths: Paths,
    markdown: MarkdownRenderer,
    now: GoTime,
    layouts: Map<String, String>,
) {
    private val templates = TemplateStore(layouts)
    val renderSite = RenderSite(site, paths, markdown, now, templates)

    init {
        templates.initialize(Functions(renderSite).all()) { renderSite.siteObject }
    }

    /** Renders [page] in [format], or returns null when no layout matches. */
    fun render(page: Page, format: OutputFormatSpec): String? {
        val obj = renderSite.pageObject(page)
        val d = descriptor(obj, format)
        val baseDescriptor = d.copy(baseof = true)
        val template = templates.lookup(Layouts.resolve(d), Layouts.resolve(baseDescriptor)) ?: return null
        return template.execute(obj)
    }

    fun renderNotFound(): String? = render(renderSite.notFound, OutputFormatSpec.Html)

    fun renderSitemap(): String? {
        val d = LayoutDescriptor("sitemap", "", "", outputFormatName = "sitemap", suffix = "xml")
        val template = templates.lookup(Layouts.resolve(d), emptyList()) ?: return null
        return template.execute(SitemapObject(renderSite))
    }

    fun renderAlias(page: Page): String? {
        val template = templates.lookup(listOf("alias.html", "_internal/alias.html"), emptyList()) ?: return null
        val permalink = renderSite.permalink(page)
        val pageObject = renderSite.pageObject(page)
        val data = SimpleObject.of(
            "hugolib.aliasPage",
            mapOf(
                "Permalink" to permalink,
                "Page" to pageObject,
                "OutputFormats" to pageObject.member("OutputFormats")?.call(emptyList()),
            ),
        )
        return template.execute(data)
    }

    private fun descriptor(obj: PageObject, format: OutputFormatSpec): LayoutDescriptor {
        val page = obj.page
        val section = when (page.kind) {
            PageKind.SECTION -> {
                page.section
            }
            PageKind.TAXONOMY, PageKind.TERM -> {
                renderSite.singular(page.taxonomy) ?: page.section
            }
            else -> {
                ""
            }
        }
        return LayoutDescriptor(
            kind = obj.kind,
            type = renderSite.typeOf(page),
            section = section,
            layout = page.params["layout"]?.toString().orEmpty(),
            outputFormatName = format.name,
            suffix = format.suffix,
        )
    }

    companion object {
        private val GeneratorCheck = Regex("""(?i)<meta\s+name=['|"]?generator['|"]?""")

        /** Adds a generator meta tag before `</head>` unless the page already has one. */
        fun injectGenerator(html: String, generator: String): String {
            if (GeneratorCheck.containsMatchIn(html)) {
                return html
            }
            val tag = """<meta name="generator" content="$generator">"""
            for (head in listOf("</head>", "</HEAD>")) {
                val i = html.indexOf(head)
                if (i >= 0) {
                    return html.substring(0, i) + "\t" + tag + "\n" + html.substring(i)
                }
            }
            return html
        }
    }
}

/** The `.` of the sitemap template. */
private class SitemapObject(private val rs: RenderSite) : TemplateObject {
    override val typeName: String get() = "*hugolib.pageState"

    override fun member(name: String): TemplateFunction? = when (name) {
        "Pages", "Data.Pages" -> {
            TemplateFunction { rs.allPages }
        }
        "Data" -> {
            TemplateFunction { SimpleObject.of("page.Data", mapOf("Pages" to rs.allPages)) }
        }
        "Site" -> {
            TemplateFunction { rs.siteObject }
        }
        "Kind" -> {
            TemplateFunction { "sitemap" }
        }
        else -> {
            null
        }
    }
}
