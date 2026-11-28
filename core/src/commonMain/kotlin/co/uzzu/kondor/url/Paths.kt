package co.uzzu.kondor.url

import co.uzzu.kondor.config.SiteConfig
import co.uzzu.kondor.content.Page
import co.uzzu.kondor.content.PageKind

enum class OutputFormat { HTML, RSS }

/** A file to write, relative to the publish directory. */
data class Output(val path: String, val format: OutputFormat)

/** Computes URLs and output paths the way Hugo does for the supported configuration. */
class Paths(private val config: SiteConfig) {
    private val baseURL = config.baseURL.trimEnd('/')

    fun permalink(page: Page): String = baseURL + relPermalink(page)

    fun absURL(relative: String): String = baseURL + "/" + relative.trimStart('/')

    fun relPermalink(page: Page): String = when (page.kind) {
        PageKind.HOME -> {
            "/"
        }
        PageKind.SECTION -> {
            listURL(page.section)
        }
        PageKind.TAXONOMY -> {
            listURL(page.taxonomy!!)
        }
        PageKind.TERM -> {
            listURL("${page.taxonomy}/${page.term}")
        }
        PageKind.PAGE -> {
            pageURL(page)
        }
        PageKind.NOT_FOUND -> {
            "/404.html"
        }
    }

    fun outputs(page: Page): List<Output> {
        val html = Output(fileFor(relPermalink(page)), OutputFormat.HTML)
        return when (page.kind) {
            PageKind.PAGE, PageKind.NOT_FOUND -> {
                listOf(html)
            }
            PageKind.HOME -> {
                listOf(html, Output("index.xml", OutputFormat.RSS))
            }
            PageKind.SECTION -> {
                listOf(html, Output("${page.section}/index.xml", OutputFormat.RSS))
            }
            PageKind.TAXONOMY -> {
                listOf(html, Output("${page.taxonomy}/index.xml", OutputFormat.RSS))
            }
            PageKind.TERM -> {
                listOf(html, Output("${page.taxonomy}/${page.term}/index.xml", OutputFormat.RSS))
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
            config.uglyURLs -> {
                a.removePrefix("/") + ".html"
            }
            else -> {
                a.removePrefix("/") + "/index.html"
            }
        }
    }

    private fun listURL(dir: String) = if (config.uglyURLs) { "/$dir.html" } else { "/$dir/" }

    private fun pageURL(page: Page): String {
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
            config.uglyURLs -> {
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
