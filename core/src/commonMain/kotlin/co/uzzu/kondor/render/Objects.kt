package co.uzzu.kondor.render

import co.uzzu.kondor.content.Page
import co.uzzu.kondor.content.PageKind
import co.uzzu.kondor.template.Params
import co.uzzu.kondor.template.SafeHtml
import co.uzzu.kondor.template.TemplateFunction
import co.uzzu.kondor.template.TemplateObject
import co.uzzu.kondor.time.GoTime

/** A template object backed by a map of member names to functions, for small helper objects. */
open class SimpleObject(
    override val typeName: String,
    private val members: Map<String, TemplateFunction>,
    private val text: String = typeName,
) : TemplateObject {
    override fun member(name: String): TemplateFunction? = members[name]

    override fun toString(): String = text

    companion object {
        /** An object whose members are constant values. */
        fun of(typeName: String, values: Map<String, Any?>, text: String = typeName): SimpleObject =
            SimpleObject(typeName, values.mapValues { (_, v) -> TemplateFunction { v } }, text)
    }
}

/** An output format such as HTML or RSS, as returned by `.OutputFormats.Get`. */
class OutputFormatObject(val format: OutputFormatSpec, private val permalink: String, private val relPermalink: String) :
    TemplateObject {
    override val typeName: String get() = "page.OutputFormat"

    override fun member(name: String): TemplateFunction? = when (name) {
        "Name" -> {
            TemplateFunction { format.name }
        }
        "Rel" -> {
            TemplateFunction { format.rel }
        }
        "MediaType" -> {
            TemplateFunction { MediaTypeObject(format.mediaType, format.suffix) }
        }
        "Permalink" -> {
            TemplateFunction { permalink }
        }
        "RelPermalink" -> {
            TemplateFunction { relPermalink }
        }
        else -> {
            null
        }
    }

    override fun toString(): String = format.name
}

class MediaTypeObject(private val type: String, private val suffix: String) : TemplateObject {
    override val typeName: String get() = "media.Type"

    override fun member(name: String): TemplateFunction? = when (name) {
        "Type" -> {
            TemplateFunction { type }
        }
        "MainType" -> {
            TemplateFunction { type.substringBefore('/') }
        }
        "SubType" -> {
            TemplateFunction { type.substringAfter('/') }
        }
        "Suffixes" -> {
            TemplateFunction { listOf(suffix) }
        }
        "FirstSuffix" -> {
            TemplateFunction { SimpleObject.of("media.SuffixInfo", mapOf("Suffix" to suffix)) }
        }
        "String" -> {
            TemplateFunction { type }
        }
        else -> {
            null
        }
    }

    override fun toString(): String = type
}

/** Output formats known to the renderer. */
data class OutputFormatSpec(
    val name: String,
    val mediaType: String,
    val suffix: String,
    val rel: String,
    val isHtml: Boolean,
) {
    companion object {
        val Html = OutputFormatSpec("html", "text/html", "html", "canonical", isHtml = true)
        val Rss = OutputFormatSpec("rss", "application/rss+xml", "xml", "alternate", isHtml = false)
        val Sitemap = OutputFormatSpec("sitemap", "application/xml", "xml", "sitemap", isHtml = false)
    }
}

/** A list of pages with the sorting methods templates use. */
class PageList(private val items: List<PageObject>) : AbstractList<PageObject>(), TemplateObject {
    override val size: Int get() = items.size

    override val typeName: String get() = "page.Pages"

    override fun get(index: Int): PageObject = items[index]

    @Suppress("CyclomaticComplexMethod")
    override fun member(name: String): TemplateFunction? = when (name) {
        "ByDate" -> {
            TemplateFunction { sortedStable { a, b -> a.date.epochSeconds.compareTo(b.date.epochSeconds) } }
        }
        "ByPublishDate" -> {
            TemplateFunction {
                sortedStable { a, b -> a.publishDate.epochSeconds.compareTo(b.publishDate.epochSeconds) }
            }
        }
        "ByLastmod" -> {
            TemplateFunction { sortedStable { a, b -> a.lastmod.epochSeconds.compareTo(b.lastmod.epochSeconds) } }
        }
        "ByTitle" -> {
            TemplateFunction { sortedStable { a, b -> PageSort.collate(a.title, b.title) } }
        }
        "ByLinkTitle" -> {
            TemplateFunction { sortedStable { a, b -> PageSort.collate(a.linkTitle, b.linkTitle) } }
        }
        "ByWeight" -> {
            TemplateFunction { PageList(items.sortedWith(PageSort.Default)) }
        }
        "Reverse" -> {
            TemplateFunction { PageList(items.reversed()) }
        }
        "Len" -> {
            TemplateFunction { items.size.toLong() }
        }
        else -> {
            null
        }
    }

    private fun sortedStable(comparator: Comparator<PageObject>): PageList = PageList(items.sortedWith(comparator))

    override fun toString(): String = "Pages(${items.size})"
}

/** Page ordering as in the reference implementation: weight, date (newest first), link title, file path. */
object PageSort {
    val Default: Comparator<PageObject> = Comparator { p1, p2 ->
        when {
            p1.weight != p2.weight -> {
                when {
                    p2.weight == 0L -> {
                        -1
                    }
                    p1.weight == 0L -> {
                        1
                    }
                    else -> {
                        p1.weight.compareTo(p2.weight)
                    }
                }
            }
            p1.date.epochSeconds != p2.date.epochSeconds -> {
                p2.date.epochSeconds.compareTo(p1.date.epochSeconds)
            }
            else -> {
                val c = collate(p1.linkTitle, p2.linkTitle)
                if (c != 0) { c } else { comparePaths(p1, p2) }
            }
        }
    }

    /** Compares the pages' normalized paths, as the reference does since v0.146 when all else is equal. */
    private fun comparePaths(p1: PageObject, p2: PageObject): Int = sortPath(p1.page).compareTo(sortPath(p2.page))

    /** The reference's normalized page path: the content file with its extension, or the page's place in the tree. */
    private fun sortPath(page: Page): String {
        val source = page.sourcePath
        if (source != null) {
            return "/" + source.lowercase().replace(' ', '-')
        }
        return when (page.kind) {
            PageKind.TAXONOMY -> {
                "/" + page.taxonomy.orEmpty()
            }
            PageKind.TERM -> {
                "/" + page.taxonomy.orEmpty() + "/" + page.term.orEmpty()
            }
            PageKind.HOME -> {
                "/"
            }
            PageKind.NOT_FOUND -> {
                "/404"
            }
            else -> {
                "/" + page.section
            }
        }
    }

    /** Locale-aware comparison of titles. */
    fun collate(a: String, b: String): Int = Collation.compare(a, b)
}

/** Content of a page, rendered once. */
class PageContent(val content: String, val summary: String, val truncated: Boolean) {
    val plain: String by lazy { Text.stripHtml(content) }
}

internal fun safe(s: String) = SafeHtml(s)

internal fun params(map: Map<String, Any?>) = Params(map)

internal val ZeroTime: GoTime = GoTime.Zero
