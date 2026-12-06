package co.uzzu.kondor.url

import co.uzzu.kondor.config.SiteConfig
import co.uzzu.kondor.content.Page
import co.uzzu.kondor.content.PageKind

enum class OutputFormat { Html, Rss }

/** A file to write, relative to the publish directory. */
data class Output(val path: String, val format: OutputFormat)

/** Computes URLs and output paths the way Hugo does for the supported configuration. */
class Paths(private val config: SiteConfig) {
    private val baseUrl = config.baseUrl.trimEnd('/')

    /** The path of `baseUrl`, such as `/blog`, or empty when the site is at the root of its host. */
    val basePath: String = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://[^/]*").replace(baseUrl, "")

    fun permalink(page: Page): String = baseUrl + relPermalink(page)

    fun absUrl(relative: String): String = baseUrl + "/" + relative.trimStart('/')

    fun relPermalink(page: Page): String = when (page.kind) {
        PageKind.HOME -> {
            if (config.uglyUrls) { "/index.html" } else { "/" }
        }
        PageKind.SECTION -> {
            indexUrl(page.section)
        }
        PageKind.TAXONOMY -> {
            indexUrl(page.taxonomy!!)
        }
        PageKind.TERM -> {
            listUrl("${page.taxonomy}/${page.term}")
        }
        PageKind.PAGE -> {
            pageUrl(page)
        }
        PageKind.NOT_FOUND -> {
            "/404.html"
        }
    }

    fun outputs(page: Page): List<Output> {
        val html = Output(fileFor(relPermalink(page)), OutputFormat.Html)
        return when (page.kind) {
            PageKind.PAGE, PageKind.NOT_FOUND -> {
                listOf(html)
            }
            PageKind.HOME -> {
                listOf(html, Output("index.xml", OutputFormat.Rss))
            }
            PageKind.SECTION -> {
                listOf(html, Output("${page.section}/index.xml", OutputFormat.Rss))
            }
            PageKind.TAXONOMY -> {
                listOf(html, Output("${page.taxonomy}/index.xml", OutputFormat.Rss))
            }
            PageKind.TERM -> {
                listOf(html, Output("${page.taxonomy}/${page.term}/index.xml", OutputFormat.Rss))
            }
        }
    }

    /** Output file for an alias, e.g. `/blog/2019/a.html` becomes `blog/2019/a.html`. */
    fun aliasFile(alias: String): String {
        val a = "/" + alias.trim().trimStart('/')
        return when {
            a.endsWith("/") -> {
                fileFor(a)
            }
            a.substringAfterLast('/').contains('.') -> {
                a.removePrefix("/")
            }
            config.uglyUrls -> {
                a.removePrefix("/") + ".html"
            }
            else -> {
                a.removePrefix("/") + "/index.html"
            }
        }
    }

    private fun listUrl(dir: String) = if (config.uglyUrls) { "/$dir.html" } else { "/$dir/" }

    /** Sections and taxonomies are `index.html` in their directory even with ugly URLs, since Hugo v0.148. */
    private fun indexUrl(dir: String) = if (config.uglyUrls) { "/$dir/index.html" } else { "/$dir/" }

    private fun pageUrl(page: Page): String {
        val pattern = config.permalinks[page.section]
        val raw = if (pattern != null) {
            expand(pattern, page)
        } else {
            val dir = page.sourcePath!!.substringBeforeLast('/', "")
            val name = page.slug?.let(Urls::sanitize) ?: page.baseName!!
            listOf(dir, name).filter { it.isNotEmpty() }.joinToString("/")
        }
        val path = "/" + raw.trim('/')
        return when {
            path.substringAfterLast('/').contains('.') -> {
                path
            }
            config.uglyUrls -> {
                "$path.html"
            }
            else -> {
                "$path/"
            }
        }
    }

    private fun expand(pattern: String, page: Page): String {
        val date = page.date.orEmpty()
        // date is ISO 8601: yyyy-MM-dd...
        val year = date.substringBefore('-')
        val month = date.substringAfter('-', "").substringBefore('-')
        val day = date.substringAfter('-', "").substringAfter('-', "").take(DayDigits)
        return Token.replace(pattern) { m ->
            when (m.value) {
                ":year" -> {
                    year
                }
                ":month" -> {
                    month
                }
                ":day" -> {
                    day
                }
                ":section" -> {
                    page.section
                }
                ":sections" -> {
                    page.sourcePath!!.substringBeforeLast('/', "")
                }
                ":title" -> {
                    Urls.urlize(page.title)
                }
                ":slug" -> {
                    page.slug?.let(Urls::sanitize) ?: Urls.urlize(page.title)
                }
                ":filename", ":contentbasename" -> {
                    page.baseName!!
                }
                else -> {
                    m.value
                }
            }
        }
    }

    private fun fileFor(url: String): String = when {
        url == "/" -> {
            "index.html"
        }
        url.endsWith("/") -> {
            url.trim('/') + "/index.html"
        }
        else -> {
            url.removePrefix("/")
        }
    }

    private companion object {
        const val DayDigits = 2
        val Token = Regex(":(year|month|day|sections|section|title|slug|filename|contentbasename)")
    }
}
