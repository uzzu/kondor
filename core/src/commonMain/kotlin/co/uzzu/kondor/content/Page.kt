package co.uzzu.kondor.content

enum class PageKind { HOME, SECTION, PAGE, TAXONOMY, TERM, NOT_FOUND }

/** A page of the site, either backed by a content file or generated (lists, taxonomies). */
class Page(
    val kind: PageKind,
    /** Path of the content file relative to the content directory, `/`-separated. Null for generated pages. */
    val sourcePath: String?,
    /** First directory of [sourcePath], or the section name for list pages. Empty for top-level pages. */
    val section: String,
    val params: Map<String, Any?>,
    val body: String,
    /** Plural taxonomy name for TAXONOMY/TERM pages, e.g. `tags`. */
    val taxonomy: String? = null,
    /** Term key for TERM pages, already urlized. */
    val term: String? = null,
    /** Line of the content file where [body] starts. */
    val bodyLine: Int = 1,
) {
    /** Members of a list page. */
    val pages: MutableList<Page> = mutableListOf()

    val title: String get() = params["title"]?.toString() ?: ""
    val slug: String? get() = params["slug"]?.toString()?.takeIf { it.isNotBlank() }
    val date: String? get() = params["date"]?.toString()
    val draft: Boolean get() = params["draft"] == true || params["draft"] == "true"
    val type: String get() = params["type"]?.toString() ?: section

    val aliases: List<String>
        get() = when (val a = params["aliases"]) {
            is List<*> -> {
                a.mapNotNull { it?.toString() }
            }
            is String -> {
                listOf(a)
            }
            else -> {
                emptyList()
            }
        }

    /** File name without extension, e.g. `hello` for `post/hello.md`. */
    val baseName: String?
        get() = sourcePath?.substringAfterLast('/')?.substringBeforeLast('.')

    /** Values of a taxonomy field. A plain string counts as a single term, as in Hugo. */
    fun terms(taxonomy: String): List<String> = when (val v = params[taxonomy]) {
        is List<*> -> {
            v.mapNotNull { it?.toString() }
        }
        null -> {
            emptyList()
        }
        else -> {
            listOf(v.toString())
        }
    }

    override fun toString() = "Page($kind, ${sourcePath ?: "$section/$taxonomy/$term"})"
}
