package kondor.url

import kondor.config.SiteConfig
import kondor.content.Page
import kondor.content.PageKind

enum class OutputFormat { HTML, RSS }

/** A file to write, relative to the publish directory. */
data class Output(val path: String, val format: OutputFormat)

/** Computes URLs and output paths the way Hugo does for the supported configuration. */
class Paths(private val config: SiteConfig) {
    private val baseURL = config.baseURL.trimEnd('/')

    fun permalink(page: Page): String = baseURL + relPermalink(page)

    fun absURL(relative: String): String = baseURL + "/" + relative.trimStart('/')

    fun relPermalink(page: Page): String = when (page.kind) {
        PageKind.HOME -> "/"
        PageKind.SECTION -> listURL(page.section)
        PageKind.TAXONOMY -> listURL(page.taxonomy!!)
        PageKind.TERM -> listURL("${page.taxonomy}/${page.term}")
        PageKind.PAGE -> pageURL(page)
    }

    fun outputs(page: Page): List<Output> {
        val html = Output(fileFor(relPermalink(page)), OutputFormat.HTML)
        return when (page.kind) {
            PageKind.PAGE -> listOf(html)
            PageKind.HOME -> listOf(html, Output("index.xml", OutputFormat.RSS))
            PageKind.SECTION -> listOf(html, Output("${page.section}/index.xml", OutputFormat.RSS))
            PageKind.TAXONOMY -> listOf(html, Output("${page.taxonomy}/index.xml", OutputFormat.RSS))
            PageKind.TERM -> listOf(html, Output("${page.taxonomy}/${page.term}/index.xml", OutputFormat.RSS))
        }
    }

    /** Output file for an alias, e.g. `/blog/2019/a.html` -> `blog/2019/a.html`. */
    fun aliasFile(alias: String): String {
        val a = "/" + alias.trim().trimStart('/')
        return when {
            a.endsWith("/") -> fileFor(a)
            a.substringAfterLast('/').contains('.') -> a.removePrefix("/")
            config.uglyURLs -> a.removePrefix("/") + ".html"
            else -> a.removePrefix("/") + "/index.html"
        }
    }

    private fun listURL(dir: String) = if (config.uglyURLs) "/$dir.html" else "/$dir/"

    private fun pageURL(page: Page): String {
        val pattern = config.permalinks[page.section]
        val raw = if (pattern != null) {
            expand(pattern, page)
        } else {
            val dir = page.sourcePath!!.substringBeforeLast('/', "")
            val name = page.slug?.let(Urlize::sanitize) ?: page.baseName!!
            listOf(dir, name).filter { it.isNotEmpty() }.joinToString("/")
        }
        val path = "/" + raw.trim('/')
        return when {
            path.substringAfterLast('/').contains('.') -> path
            config.uglyURLs -> "$path.html"
            else -> "$path/"
        }
    }

    private fun expand(pattern: String, page: Page): String {
        val date = page.date.orEmpty()
        val year = date.take(4)
        val month = date.drop(5).take(2)
        val day = date.drop(8).take(2)
        return TOKEN.replace(pattern) { m ->
            when (m.value) {
                ":year" -> year
                ":month" -> month
                ":day" -> day
                ":section" -> page.section
                ":sections" -> page.sourcePath!!.substringBeforeLast('/', "")
                ":title" -> Urlize.urlize(page.title)
                ":slug" -> page.slug?.let(Urlize::sanitize) ?: Urlize.urlize(page.title)
                ":filename", ":contentbasename" -> page.baseName!!
                else -> m.value
            }
        }
    }

    private fun fileFor(url: String): String = when {
        url == "/" -> "index.html"
        url.endsWith("/") -> url.trim('/') + "/index.html"
        else -> url.removePrefix("/")
    }

    private companion object {
        val TOKEN = Regex(":(year|month|day|sections|section|title|slug|filename|contentbasename)")
    }
}
