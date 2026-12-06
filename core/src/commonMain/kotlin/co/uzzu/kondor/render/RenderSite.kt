package co.uzzu.kondor.render

import co.uzzu.kondor.config.SiteConfig
import co.uzzu.kondor.content.Page
import co.uzzu.kondor.content.PageKind
import co.uzzu.kondor.content.Site
import co.uzzu.kondor.markup.MarkdownRenderer
import co.uzzu.kondor.markup.kondormark.RenderHooks
import co.uzzu.kondor.template.Params
import co.uzzu.kondor.template.TemplateFunction
import co.uzzu.kondor.template.TemplateObject
import co.uzzu.kondor.time.GoTime
import co.uzzu.kondor.url.Paths

/** Everything templates can reach while a site is rendered. */
class RenderSite(
    val site: Site,
    val paths: Paths,
    private val markdown: MarkdownRenderer,
    val now: GoTime,
    val templates: TemplateStore,
) {
    val config: SiteConfig get() = site.config

    val params: Params = Params(config.params)

    private val objects = HashMap<Page, PageObject>()

    /** Problems found while rendering that do not stop the build, such as leftover compatibility shortcodes. */
    val warnings: MutableList<String> = mutableListOf()

    val notFound: Page = Page(PageKind.NOT_FOUND, null, "", mapOf("title" to "404 Page not found"), "")

    /** All pages except the 404 page, in default order. */
    val allPages: PageList by lazy { PageList(site.pages.map { pageObject(it) }.sortedWith(PageSort.Default)) }

    val regularPages: PageList by lazy {
        PageList(site.regularPages.map { pageObject(it) }.sortedWith(PageSort.Default))
    }

    val sections: PageList by lazy { PageList(site.sections.map { pageObject(it) }.sortedWith(PageSort.Default)) }

    private val termsByTaxonomy: Map<String, Map<String, PageObject>> by lazy {
        site.pages.filter { it.kind == PageKind.TERM }
            .groupBy { it.taxonomy.orEmpty() }
            .mapValues { (_, pages) -> pages.associate { it.term.orEmpty() to pageObject(it) } }
    }

    val language: TemplateObject = SimpleObject.of(
        "langs.Language",
        mapOf(
            "LanguageCode" to config.effectiveLocale,
            "Locale" to config.effectiveLocale,
            "Lang" to "en",
            "LanguageName" to "",
            "LanguageDirection" to "",
            "Weight" to 0L,
        ),
        "en",
    )

    private val contents = HashMap<Page, PageContent>()

    private val hooks = PageRenderHooks(this)

    private val pagesByContentPath: Map<String, Page> by lazy {
        buildMap {
            for (page in site.pages) {
                getOrPut(contentTreePath(page)) { page }
            }
        }
    }

    val siteObject: TemplateObject by lazy { SiteObject(this) }

    fun pageObject(page: Page): PageObject = objects.getOrPut(page) { PageObject(page, this) }

    fun terms(taxonomy: String): Map<String, PageObject> = termsByTaxonomy[taxonomy].orEmpty()

    fun singular(plural: String?): String? = config.taxonomies.entries.firstOrNull { it.value == plural }?.key

    fun typeOf(page: Page): String {
        page.params["type"]?.toString()?.takeIf { it.isNotEmpty() }?.let { return it }
        return page.section.ifEmpty { "page" }
    }

    fun outputFormats(page: Page): List<OutputFormatSpec> = when (page.kind) {
        PageKind.PAGE, PageKind.NOT_FOUND -> {
            listOf(OutputFormatSpec.Html)
        }
        else -> {
            listOf(OutputFormatSpec.Html, OutputFormatSpec.Rss)
        }
    }

    fun permalink(page: Page, format: OutputFormatSpec = OutputFormatSpec.Html): String =
        paths.absUrl(sitePath(page, format))

    /** The path of [page] on the server: with the path of `baseUrl` in front, as in `/blog/post/a/`. */
    fun relPermalink(page: Page, format: OutputFormatSpec = OutputFormatSpec.Html): String =
        paths.basePath + sitePath(page, format)

    /** The path of [page] within the site, without the path of `baseUrl`. */
    private fun sitePath(page: Page, format: OutputFormatSpec): String {
        if (page.kind == PageKind.NOT_FOUND) {
            return "/404.html"
        }
        if (format == OutputFormatSpec.Rss) {
            val dir = paths.relPermalink(page)
                .removeSuffix("index.html").removeSuffix(".html").removeSuffix("/").removePrefix("/")
            return if (dir.isEmpty()) { "/index.xml" } else { "/$dir/index.xml" }
        }
        return paths.relPermalink(page)
    }

    /** The render hooks for the Markdown of [page]. */
    fun renderHooks(page: PageObject): RenderHooks = hooks.forPage(page)

    /**
     * The reference's `GetPage` on [from]: [ref] is a content path, with or without the file extension,
     * relative to the directory of [from] unless it starts with `/`.
     */
    fun getPage(ref: String, from: Page): PageObject? {
        val trimmed = ref.replace('\\', '/').removeSuffix("/")
        val r = trimmed.ifEmpty { "/" }
        val found = when {
            r.substringAfterLast('/').contains('.') -> {
                getPageForRef(from, true, r)
            }
            r == "/" -> {
                getPageForRef(from, false, "/_index.md")
            }
            r.endsWith("/index") -> {
                getPageForRef(from, false, "$r/index.md") ?: getPageForRef(from, false, "$r.md")
            }
            else -> {
                getPageForRef(from, false, "$r.md")
            }
        }
        return found?.let { pageObject(it) }
    }

    private fun getPageForRef(from: Page, hadExtension: Boolean, ref: String): Page? {
        val candidates = buildList {
            if (!ref.startsWith("/")) {
                add(joinPath(baseDir(from, hadExtension && ref.startsWith("../")), ref))
                val source = from.sourcePath
                if (hadExtension && source != null) {
                    // The file next to the page's own file.
                    add(joinPath("/" + source.substringBeforeLast('/', ""), ref))
                }
            }
            // A path starting with "." is relative to the page only.
            if (!ref.startsWith(".")) {
                add(ref)
            }
        }
        return candidates.firstNotNullOfOrNull { pagesByContentPath[normalizeContentPath(it)] }
    }

    /** The directory that a relative `GetPage` starts from: a list page's own, else the one holding the page. */
    private fun baseDir(page: Page, ownDir: Boolean): String {
        val source = page.sourcePath
        if (page.kind != PageKind.PAGE || source == null) {
            return contentTreePath(page)
        }
        val dir = "/" + source.substringBeforeLast('/', "")
        val bundle = source.substringAfterLast('/').substringBeforeLast('.') == "index"
        return if (bundle && !ownDir) { dir.substringBeforeLast('/').ifEmpty { "/" } } else { dir }
    }

    fun content(page: PageObject): PageContent = contents.getOrPut(page.page) {
        ContentPipeline(this, markdown).render(page)
    }

    /** Renders [text] as Markdown; a single paragraph comes back without its `<p>`, as the reference does. */
    fun markdownify(text: String): String {
        // As in the reference, links are resolved from the home page.
        val html = markdown.render(text, renderHooks(pageObject(site.home))).trim()
        val wrapped = html.startsWith("<p>") && html.endsWith("</p>")
        val inner = html.removePrefix("<p>").removeSuffix("</p>")
        return if (wrapped && "<p>" !in inner) { inner } else { html }
    }
}

/** The site as seen by templates (`.Site` and `site`). */
class SiteObject(private val rs: RenderSite) : TemplateObject {
    override val typeName: String get() = "*hugolib.Site"

    private val config = rs.config

    private val configObject: TemplateObject by lazy {
        val raw = Params(config.raw)
        val services = raw["services"] as? Map<*, *>
        val disqus = services?.get("disqus") as? Map<*, *>
        val rss = services?.get("rss") as? Map<*, *>
        val shortname = disqus?.get("shortname") ?: raw["disqusshortname"] ?: ""
        val rssLimit = rss?.get("limit") ?: raw["rsslimit"] ?: -1L
        val privacyDisqus = ((raw["privacy"] as? Map<*, *>)?.get("disqus") as? Map<*, *>)?.get("disable") == true
        SimpleObject.of(
            "config.AllProvider",
            mapOf(
                "Services" to SimpleObject.of(
                    "config.Services",
                    mapOf(
                        "Disqus" to SimpleObject.of("config.Disqus", mapOf("Shortname" to shortname)),
                        "RSS" to SimpleObject.of("config.RSS", mapOf("Limit" to rssLimit)),
                        "GoogleAnalytics" to SimpleObject.of("config.GoogleAnalytics", mapOf("ID" to "")),
                    ),
                ),
                "Privacy" to SimpleObject.of(
                    "config.Privacy",
                    mapOf(
                        "Disqus" to SimpleObject.of("config.DisqusPrivacy", mapOf("Disable" to privacyDisqus)),
                    ),
                ),
            ),
        )
    }

    @Suppress("CyclomaticComplexMethod")
    override fun member(name: String): TemplateFunction? = when (name) {
        "Title" -> {
            TemplateFunction { config.title }
        }
        "Params" -> {
            TemplateFunction { rs.params }
        }
        "LanguageCode" -> {
            TemplateFunction { config.effectiveLocale }
        }
        "Language" -> {
            TemplateFunction { rs.language }
        }
        "Copyright" -> {
            TemplateFunction { config.raw.entries.firstOrNull { it.key.lowercase() == "copyright" }?.value ?: "" }
        }
        "BaseURL" -> {
            TemplateFunction { config.baseUrl }
        }
        "Pages" -> {
            TemplateFunction { rs.allPages }
        }
        "AllPages" -> {
            TemplateFunction { rs.allPages }
        }
        "RegularPages" -> {
            TemplateFunction { rs.regularPages }
        }
        "Sections" -> {
            TemplateFunction { rs.sections }
        }
        "Home" -> {
            TemplateFunction { rs.pageObject(rs.site.home) }
        }
        "Taxonomies" -> {
            TemplateFunction { taxonomies() }
        }
        "Config" -> {
            TemplateFunction { configObject }
        }
        "Data" -> {
            TemplateFunction { emptyMap<String, Any?>() }
        }
        "Menus" -> {
            TemplateFunction { emptyMap<String, Any?>() }
        }
        "IsServer" -> {
            TemplateFunction { false }
        }
        "Lastmod" -> {
            TemplateFunction { rs.allPages.maxOfOrNull { it.lastmod } ?: ZeroTime }
        }
        else -> {
            null
        }
    }

    private fun taxonomies(): Map<String, Any?> =
        config.taxonomies.values.associateWith { plural -> rs.terms(plural).mapValues { it.value.pages } }

    override fun toString(): String = "Site(${config.title})"
}
