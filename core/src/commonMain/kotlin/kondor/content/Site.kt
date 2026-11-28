package kondor.content

import kondor.config.SiteConfig
import kondor.url.Urlize
import okio.FileSystem
import okio.Path

/** All pages of a site, with list pages (home, sections, taxonomies) already populated. */
class Site(val config: SiteConfig, val pages: List<Page>) {
    val home: Page get() = pages.first { it.kind == PageKind.HOME }
    val regularPages: List<Page> get() = pages.filter { it.kind == PageKind.PAGE }
    val sections: List<Page> get() = pages.filter { it.kind == PageKind.SECTION }

    companion object {
        private val CONTENT_EXTENSIONS = setOf("md", "markdown", "html", "htm")

        /** Reads every content file under [contentDir] and builds the page tree. */
        fun load(fs: FileSystem, contentDir: Path, config: SiteConfig): Site {
            val files = if (fs.exists(contentDir)) {
                fs.listRecursively(contentDir)
                    .filter { fs.metadata(it).isRegularFile }
                    .map { it.relativeTo(contentDir).segments }
                    .filter { segments -> segments.none { it.startsWith(".") } }
                    .filter { it.last().substringAfterLast('.', "").lowercase() in CONTENT_EXTENSIONS }
                    .sortedBy { it.joinToString("/") }
                    .toList()
            } else {
                emptyList()
            }

            val listFrontMatter = mutableMapOf<String, ContentFile>()
            val regular = mutableListOf<Page>()
            for (segments in files) {
                val rel = segments.joinToString("/")
                val file = FrontMatter.split(fs.read(contentDir / rel) { readUtf8() })
                val name = segments.last().substringBeforeLast('.')
                if (name == "_index") {
                    listFrontMatter[segments.dropLast(1).joinToString("/")] = file
                    continue
                }
                val section = if (segments.size > 1) segments.first() else ""
                val page = Page(PageKind.PAGE, rel, section, file.frontMatter, file.body)
                if (page.draft && !config.buildDrafts) continue
                regular += page
            }
            return assemble(config, regular, listFrontMatter)
        }

        private fun assemble(config: SiteConfig, regular: List<Page>, lists: Map<String, ContentFile>): Site {
            fun listPage(kind: PageKind, key: String, section: String, defaultTitle: String, taxonomy: String? = null, term: String? = null): Page {
                val file = lists[key]
                val params = LinkedHashMap<String, Any?>()
                params["title"] = defaultTitle
                file?.frontMatter?.let { params.putAll(it) }
                return Page(kind, file?.let { "$key/_index.md".removePrefix("/") }, section, params, file?.body ?: "", taxonomy, term)
            }

            val home = listPage(PageKind.HOME, "", "", config.title)
            home.pages += regular

            val sections = regular.map { it.section }.filter { it.isNotEmpty() }.distinct().map { name ->
                listPage(PageKind.SECTION, name, name, name.replaceFirstChar { it.uppercase() }).also { section ->
                    section.pages += regular.filter { it.section == name }
                }
            }

            val taxonomyPages = mutableListOf<Page>()
            for (plural in config.taxonomies.values) {
                val taxonomy = listPage(PageKind.TAXONOMY, plural, plural, plural.replaceFirstChar { it.uppercase() }, plural)
                val terms = LinkedHashMap<String, Page>()
                for (page in regular) {
                    for (name in page.terms(plural)) {
                        val key = Urlize.urlize(name)
                        if (key.isEmpty()) continue
                        val termPage = terms.getOrPut(key) {
                            listPage(PageKind.TERM, "$plural/$key", plural, name, plural, key)
                        }
                        termPage.pages += page
                    }
                }
                taxonomy.pages += terms.values
                taxonomyPages += taxonomy
                taxonomyPages += terms.values.sortedBy { it.term }
            }

            return Site(config, listOf(home) + sections + regular + taxonomyPages)
        }
    }
}
