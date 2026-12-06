package co.uzzu.kondor.render

import co.uzzu.kondor.content.Page
import co.uzzu.kondor.content.PageKind
import co.uzzu.kondor.template.Params
import co.uzzu.kondor.template.TemplateFunction
import co.uzzu.kondor.template.TemplateObject
import co.uzzu.kondor.time.Dates
import co.uzzu.kondor.time.GoTime

/** A page as seen by templates. */
@Suppress("TooManyFunctions")
class PageObject(val page: Page, private val site: RenderSite) : TemplateObject {
    override val typeName: String get() = "*hugolib.pageState"

    val kind: String
        get() = when (page.kind) {
            PageKind.HOME -> {
                "home"
            }
            PageKind.SECTION -> {
                "section"
            }
            PageKind.PAGE -> {
                "page"
            }
            PageKind.TAXONOMY -> {
                "taxonomy"
            }
            PageKind.TERM -> {
                "term"
            }
            PageKind.NOT_FOUND -> {
                "404"
            }
        }

    val title: String get() = page.title

    val linkTitle: String get() = page.params["linktitle"]?.toString() ?: page.params["linkTitle"]?.toString() ?: title

    val weight: Long get() = (page.params["weight"] as? Number)?.toLong() ?: 0L

    val params: Params by lazy { Params(page.params) }

    /** Member pages of a list page, in default order. */
    val pages: PageList by lazy {
        PageList(page.pages.map { site.pageObject(it) }.sortedWith(PageSort.Default))
    }

    val regularPages: PageList by lazy {
        val regular = page.pages.filter { it.kind == PageKind.PAGE }
        PageList(regular.map { site.pageObject(it) }.sortedWith(PageSort.Default))
    }

    val date: GoTime by lazy { ownDate("date") ?: aggregate { it.date } }

    val lastmod: GoTime by lazy {
        ownDate("lastmod") ?: ownDate("modified") ?: ownDate("date") ?: ownDate("publishdate") ?: aggregate { it.lastmod }
    }

    val publishDate: GoTime by lazy {
        ownDate("publishdate") ?: ownDate("pubdate") ?: ownDate("published") ?: ownDate("date") ?: aggregate { it.publishDate }
    }

    val permalink: String get() = site.permalink(page)

    val relPermalink: String get() = site.relPermalink(page)

    val content: PageContent get() = site.content(this)

    val outputFormats: List<OutputFormatObject> by lazy {
        site.outputFormats(page).map { OutputFormatObject(it, site.permalink(page, it), site.relPermalink(page, it)) }
    }

    private fun ownDate(key: String): GoTime? =
        page.params.entries.firstOrNull { it.key.lowercase() == key }?.value?.let { Dates.parse(it) }

    private fun aggregate(f: (PageObject) -> GoTime): GoTime {
        if (page.kind == PageKind.PAGE || page.kind == PageKind.NOT_FOUND) {
            return ZeroTime
        }
        val members = if (page.kind == PageKind.HOME) { site.site.regularPages.map { site.pageObject(it) } } else { pages }
        return members.map(f).filter { !it.isZero }.maxOrNull() ?: ZeroTime
    }

    @Suppress("CyclomaticComplexMethod", "LongMethod")
    override fun member(name: String): TemplateFunction? = when (name) {
        "Title" -> {
            TemplateFunction { title }
        }
        "LinkTitle" -> {
            TemplateFunction { linkTitle }
        }
        "Kind" -> {
            TemplateFunction { kind }
        }
        "Type" -> {
            TemplateFunction { site.typeOf(page) }
        }
        "Section" -> {
            TemplateFunction { page.section }
        }
        "Date" -> {
            TemplateFunction { date }
        }
        "Lastmod" -> {
            TemplateFunction { lastmod }
        }
        "PublishDate" -> {
            TemplateFunction { publishDate }
        }
        "ExpiryDate" -> {
            TemplateFunction { ownDate("expirydate") ?: ZeroTime }
        }
        "Permalink" -> {
            TemplateFunction { permalink }
        }
        "RelPermalink" -> {
            TemplateFunction { relPermalink }
        }
        "Content" -> {
            TemplateFunction { safe(content.content) }
        }
        "Summary" -> {
            TemplateFunction { safe(content.summary) }
        }
        "Truncated" -> {
            TemplateFunction { content.truncated }
        }
        "Plain" -> {
            TemplateFunction { content.plain }
        }
        "PlainWords" -> {
            TemplateFunction { content.plain.split(Whitespace).filter { it.isNotEmpty() } }
        }
        "WordCount" -> {
            TemplateFunction { content.plain.split(Whitespace).count { it.isNotEmpty() }.toLong() }
        }
        "Description" -> {
            TemplateFunction { page.params["description"]?.toString().orEmpty() }
        }
        "Draft" -> {
            TemplateFunction { page.draft }
        }
        "Weight" -> {
            TemplateFunction { weight }
        }
        "Params" -> {
            TemplateFunction { params }
        }
        "Param" -> {
            TemplateFunction { args -> param(args[0].toString()) }
        }
        "Pages", "Data.Pages" -> {
            TemplateFunction { pages }
        }
        "RegularPages" -> {
            TemplateFunction { regularPages }
        }
        "Data" -> {
            TemplateFunction { data() }
        }
        "Site" -> {
            TemplateFunction { site.siteObject }
        }
        "Page" -> {
            TemplateFunction { this }
        }
        "IsHome" -> {
            TemplateFunction { page.kind == PageKind.HOME }
        }
        "IsSection" -> {
            TemplateFunction { page.kind == PageKind.SECTION }
        }
        "IsPage" -> {
            TemplateFunction { page.kind == PageKind.PAGE }
        }
        "IsNode" -> {
            TemplateFunction { page.kind != PageKind.PAGE && page.kind != PageKind.NOT_FOUND }
        }
        "IsTranslated" -> {
            TemplateFunction { false }
        }
        "Translations", "AllTranslations" -> {
            TemplateFunction { PageList(emptyList()) }
        }
        "Language" -> {
            TemplateFunction { site.language }
        }
        "Lang" -> {
            TemplateFunction { site.config.languageCode.substringBefore('-').ifEmpty { "en" } }
        }
        "OutputFormats" -> {
            TemplateFunction { OutputFormats(outputFormats) }
        }
        "AlternativeOutputFormats" -> {
            TemplateFunction { OutputFormats(outputFormats.filter { !it.format.isHtml }) }
        }
        "GetTerms" -> {
            TemplateFunction { args -> terms(args[0].toString()) }
        }
        "Resources" -> {
            TemplateFunction { EmptyResources }
        }
        "GetPage" -> {
            TemplateFunction { args -> site.getPage(Functions.str(args[0]), page) }
        }
        "Sitemap" -> {
            TemplateFunction { SitemapConfig }
        }
        "Aliases" -> {
            TemplateFunction { page.aliases }
        }
        "Slug" -> {
            TemplateFunction { page.slug.orEmpty() }
        }
        "File" -> {
            TemplateFunction { file() }
        }
        "Name" -> {
            TemplateFunction { title }
        }
        "Keywords" -> {
            TemplateFunction { page.params["keywords"] as? List<*> ?: emptyList<Any?>() }
        }
        else -> {
            null
        }
    }

    private fun param(key: String): Any? = params[key] ?: site.params[key]

    private fun terms(taxonomy: String): PageList {
        val byKey = site.terms(taxonomy)
        val keys = page.terms(taxonomy).map { co.uzzu.kondor.url.Urls.termKey(it) }.distinct()
        return PageList(keys.mapNotNull { byKey[it] })
    }

    private fun data(): TemplateObject {
        val values = LinkedHashMap<String, Any?>()
        values["Pages"] = pages
        if (page.kind == PageKind.TERM) {
            values["Term"] = page.term
            values["Plural"] = page.taxonomy
            values["Singular"] = site.singular(page.taxonomy)
        }
        if (page.kind == PageKind.TAXONOMY) {
            values["Plural"] = page.taxonomy
            values["Singular"] = site.singular(page.taxonomy)
            values["Terms"] = site.terms(page.taxonomy.orEmpty())
        }
        return SimpleObject.of("page.Data", values)
    }

    private fun file(): Any? {
        val path = page.sourcePath ?: return null
        return SimpleObject.of(
            "source.File",
            mapOf(
                "Path" to path,
                "Filename" to path,
                "LogicalName" to path.substringAfterLast('/'),
                "BaseFileName" to path.substringAfterLast('/').substringBeforeLast('.'),
                "ContentBaseName" to path.substringAfterLast('/').substringBeforeLast('.'),
                "Ext" to path.substringAfterLast('.', ""),
                "Dir" to path.substringBeforeLast('/', "").let { if (it.isEmpty()) { "" } else { "$it/" } },
                "Section" to page.section,
            ),
            path,
        )
    }

    override fun toString(): String = "Page(${page.sourcePath?.let { "/$it" } ?: relPermalink})"

    private class OutputFormats(private val formats: List<OutputFormatObject>) :
        AbstractList<OutputFormatObject>(),
        TemplateObject {
        override val size: Int get() = formats.size

        override fun get(index: Int): OutputFormatObject = formats[index]

        override fun member(name: String): TemplateFunction? = when (name) {
            "Get" -> {
                TemplateFunction { args ->
                    val wanted = args[0].toString().lowercase()
                    formats.firstOrNull { it.format.name == wanted } ?: ZeroOutputFormat
                }
            }
            "Canonical" -> {
                TemplateFunction { formats.firstOrNull { it.format.rel == "canonical" } ?: ZeroOutputFormat }
            }
            else -> {
                null
            }
        }
    }

    private companion object {
        val Whitespace = Regex("\\s+")

        /** What `Get` and `Canonical` give when there is no such format: an empty one, not nil, as in v0.171.1. */
        val ZeroOutputFormat = SimpleObject.of(
            "page.OutputFormat",
            mapOf(
                "Name" to "",
                "Rel" to "",
                "MediaType" to MediaTypeObject("", ""),
                "Permalink" to "",
                "RelPermalink" to "",
            ),
            "",
        )

        val EmptyResources = SimpleObject(
            "resource.Resources",
            mapOf(
                "ByType" to TemplateFunction { EmptyResourceList },
                "GetMatch" to TemplateFunction { null },
                "Match" to TemplateFunction { emptyList<Any?>() },
                "Get" to TemplateFunction { null },
            ),
        )

        val EmptyResourceList = SimpleObject(
            "resource.Resources",
            mapOf(
                "GetMatch" to TemplateFunction { null },
                "Match" to TemplateFunction { emptyList<Any?>() },
                "Get" to TemplateFunction { null },
            ),
        )

        val SitemapConfig = SimpleObject.of(
            "config.SitemapConfig",
            mapOf("ChangeFreq" to "", "Priority" to -1.0, "Filename" to "sitemap.xml", "Disable" to false),
        )
    }
}
