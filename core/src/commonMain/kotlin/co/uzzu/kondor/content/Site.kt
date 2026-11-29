package co.uzzu.kondor.content

import co.uzzu.kondor.config.SiteConfig
import co.uzzu.kondor.render.Text
import co.uzzu.kondor.url.Urls
import okio.FileSystem
import okio.Path

/** All pages of a site, with list pages (home, sections, taxonomies) already populated. */
data class Site(val config: SiteConfig, val pages: List<Page>) {
    val home: Page get() = pages.first { it.kind == PageKind.HOME }
    val regularPages: List<Page> get() = pages.filter { it.kind == PageKind.PAGE }
    val sections: List<Page> get() = pages.filter { it.kind == PageKind.SECTION }

    companion object {
        private val ContentExtensions = setOf("md", "markdown", "html", "htm")

        /** Reads every content file under [contentDir] and builds the page tree. */
        fun load(fs: FileSystem, contentDir: Path, config: SiteConfig): Site {
            val listFrontMatter = mutableMapOf<String, ContentFile>()
            val regular = mutableListOf<Page>()
            for (segments in contentFiles(fs, contentDir)) {
                val rel = segments.joinToString("/")
                val file = FrontMatter.split(fs.read(contentDir / rel) { readUtf8() })
                if (segments.last().substringBeforeLast('.') == "_index") {
                    listFrontMatter[segments.dropLast(1).joinToString("/")] = file
                    continue
                }
                val section = if (segments.size > 1) { segments.first() } else { "" }
                val page = Page(PageKind.PAGE, rel, section, file.frontMatter, file.body, bodyLine = file.bodyLine)
                if (!page.draft || config.buildDrafts) {
                    regular += page
                }
            }
            return SiteAssembler(config, regular, listFrontMatter).assemble()
        }

        private fun contentFiles(fs: FileSystem, contentDir: Path): List<List<String>> {
            if (!fs.exists(contentDir)) {
                return emptyList()
            }
            return fs.listRecursively(contentDir)
                .filter { fs.metadata(it).isRegularFile }
                .map { it.relativeTo(contentDir).segments }
                .filter { segments -> segments.none { it.startsWith(".") } }
                .filter { it.last().substringAfterLast('.', "").lowercase() in ContentExtensions }
                .sortedBy { it.joinToString("/") }
                .toList()
        }
    }
}

/** Builds the list pages (home, sections, taxonomies, terms) around the regular pages. */
private class SiteAssembler(
    private val config: SiteConfig,
    private val regular: List<Page>,
    private val lists: Map<String, ContentFile>,
) {
    fun assemble(): Site {
        val home = listPage(PageKind.HOME, key = "", section = "", defaultTitle = config.title)
        val sections = sections()
        // The home page lists top-level pages and sections, like any other section.
        home.pages += regular.filter { it.section.isEmpty() } + sections
        val taxonomyPages = config.taxonomies.values.flatMap(::taxonomy)
        return Site(config, listOf(home) + sections + regular + taxonomyPages)
    }

    private fun sections(): List<Page> =
        regular.map { it.section }.filter { it.isNotEmpty() }.distinct().map { name ->
            val title = Text.title(Text.pluralize(name))
            listPage(PageKind.SECTION, key = name, section = name, defaultTitle = title).also { section ->
                section.pages += regular.filter { it.section == name }
            }
        }

    /** The taxonomy page followed by its term pages. */
    private fun taxonomy(plural: String): List<Page> {
        val taxonomy = listPage(PageKind.TAXONOMY, plural, plural, Text.title(plural), taxonomy = plural)
        val terms = LinkedHashMap<String, Page>()
        for (page in regular) {
            for (name in page.terms(plural)) {
                val key = Urls.urlize(name)
                if (key.isNotEmpty()) {
                    terms.getOrPut(key) { termPage(plural, key, name) }.pages += page
                }
            }
        }
        taxonomy.pages += terms.values
        return listOf(taxonomy) + terms.values.sortedBy { it.term }
    }

    private fun termPage(plural: String, key: String, name: String) =
        listPage(PageKind.TERM, "$plural/$key", plural, Text.title(name), taxonomy = plural, term = key)

    @Suppress("LongParameterList")
    private fun listPage(
        kind: PageKind,
        key: String,
        section: String,
        defaultTitle: String,
        taxonomy: String? = null,
        term: String? = null,
    ): Page {
        val file = lists[key]
        val params = LinkedHashMap<String, Any?>()
        params["title"] = defaultTitle
        file?.frontMatter?.let { params.putAll(it) }
        val sourcePath = file?.let { "$key/_index.md".removePrefix("/") }
        return Page(kind, sourcePath, section, params, file?.body.orEmpty(), taxonomy, term, file?.bodyLine ?: 1)
    }

}
