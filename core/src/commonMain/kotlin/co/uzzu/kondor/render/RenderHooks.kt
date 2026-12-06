package co.uzzu.kondor.render

import co.uzzu.kondor.content.Page
import co.uzzu.kondor.content.PageKind
import co.uzzu.kondor.markup.kondormark.LinkContext
import co.uzzu.kondor.markup.kondormark.RenderHooks
import co.uzzu.kondor.template.SafeHtml
import co.uzzu.kondor.template.TemplateFunction
import co.uzzu.kondor.template.TemplateObject

/** What a link or image render hook gets as its context: the reference's hooks.LinkContext. */
class LinkHookContext(private val link: LinkContext, private val page: PageObject) : TemplateObject {
    override val typeName: String get() = "hooks.LinkContext"

    override fun member(name: String): TemplateFunction? {
        val value: Any? = when (name) {
            "Destination" -> { link.destination }
            "Title" -> { link.title }
            "Text" -> { SafeHtml(link.text) }
            "PlainText" -> { link.plainText }
            "Attributes" -> { attributes() }
            "Page", "PageInner" -> { page }
            "Ordinal" -> { 0L }
            "IsBlock" -> { false }
            else -> { return null }
        }
        return TemplateFunction { value }
    }

    /** The reference drops attributes whose name starts with `on`, and lowercases the rest. */
    private fun attributes(): Map<String, Any?> = buildMap {
        for (attribute in link.attributes) {
            val name = attribute.name.lowercase()
            if (!name.startsWith("on")) {
                put(name, attribute.value)
            }
        }
    }
}

/**
 * Renders the links and images of a page with the render hooks of the site and its themes, or the built-in
 * ones, as the reference does by default (`markup.goldmark.renderHooks.*.useEmbedded = "fallback"`).
 */
internal class PageRenderHooks(private val rs: RenderSite) {
    fun forPage(page: PageObject): RenderHooks = RenderHooks(
        link = hook("link", page),
        image = hook("image", page),
    )

    private fun hook(kind: String, page: PageObject): ((LinkContext) -> String)? {
        val name = rs.templates.renderHook(kind, rs.config.useEmbeddedRenderHook(kind)) ?: return null
        return { link -> rs.templates.execute(name, LinkHookContext(link, page)) }
    }
}

/**
 * The reference's path of a page in its content tree, as `GetPage` looks it up: the content file without its
 * extension and without `index` or `_index`, lowercased, with spaces as `-`; `/` for the home page.
 */
internal fun contentTreePath(page: Page): String {
    val source = page.sourcePath
    return when {
        source != null && page.kind == PageKind.PAGE -> {
            normalizeContentPath("/$source")
        }
        page.kind == PageKind.TAXONOMY -> {
            "/" + page.taxonomy.orEmpty()
        }
        page.kind == PageKind.TERM -> {
            "/" + page.taxonomy.orEmpty() + "/" + page.term.orEmpty()
        }
        page.kind == PageKind.HOME -> {
            "/"
        }
        else -> {
            "/" + page.section
        }
    }
}

/** A content path as the reference's path parser normalizes it: see [contentTreePath]. */
internal fun normalizeContentPath(path: String): String {
    var p = path.lowercase().replace(' ', '-')
    if (!p.startsWith("/")) {
        p = "/$p"
    }
    val name = p.substringAfterLast('/')
    if (name.contains('.')) {
        p = p.substring(0, p.length - name.length) + name.substringBeforeLast('.')
    }
    for (index in listOf("/index", "/_index")) {
        if (p.endsWith(index)) {
            p = p.substring(0, p.length - index.length)
        }
    }
    return p.ifEmpty { "/" }
}

/** Go's path.Join: the parts joined with `/` and cleaned of `.` and `..`. */
internal fun joinPath(base: String, ref: String): String {
    val rooted = base.startsWith("/") || base.isEmpty() && ref.startsWith("/")
    val parts = ArrayList<String>()
    for (segment in "$base/$ref".split('/')) {
        when (segment) {
            "", "." -> {}
            ".." -> {
                if (parts.isNotEmpty() && parts.last() != "..") {
                    parts.removeAt(parts.lastIndex)
                } else if (!rooted) {
                    parts.add(segment)
                }
            }
            else -> {
                parts.add(segment)
            }
        }
    }
    val joined = parts.joinToString("/")
    return if (rooted) { "/$joined" } else { joined.ifEmpty { "." } }
}
