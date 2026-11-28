package co.uzzu.kondor.build

import co.uzzu.kondor.config.SiteConfig
import co.uzzu.kondor.content.Page
import co.uzzu.kondor.content.Site
import co.uzzu.kondor.markup.GfmMarkdownRenderer
import co.uzzu.kondor.markup.MarkdownRenderer
import co.uzzu.kondor.markup.RenderedContent
import co.uzzu.kondor.markup.renderContent
import co.uzzu.kondor.url.Output
import co.uzzu.kondor.url.OutputFormat
import co.uzzu.kondor.url.Paths
import okio.FileSystem
import okio.Path

/** Writes a page. Step 3 replaces the placeholder implementation with the template engine. */
interface PageRenderer {
    fun render(page: Page, output: Output, context: RenderContext): String
}

data class RenderContext(val site: Site, val paths: Paths, val content: (Page) -> RenderedContent)

data class BuildResult(val files: List<String>)

class SiteBuilder(
    private val fs: FileSystem,
    private val renderer: PageRenderer = PlaceholderRenderer,
    private val markdown: MarkdownRenderer = GfmMarkdownRenderer(),
) {
    fun build(source: Path, destination: Path): BuildResult {
        val config = loadConfig(source)
        val site = Site.load(fs, source / "content", config)
        val paths = Paths(config)
        val contentCache = HashMap<Page, RenderedContent>()
        val context = RenderContext(site, paths) { page -> contentCache.getOrPut(page) { markdown.renderContent(page.body) } }
        val written = mutableListOf<String>()

        fun write(rel: String, text: String) {
            val path = destination / rel
            path.parent?.let { fs.createDirectories(it) }
            fs.write(path) { writeUtf8(text) }
            written += rel
        }

        // Static files: the theme's first, then the site's, which win on conflict.
        config.theme?.let { copyTree(source / "themes" / it / "static", destination, written) }
        copyTree(source / "static", destination, written)

        for (page in site.pages) {
            for (output in paths.outputs(page)) {
                write(output.path, renderer.render(page, output, context))
            }
            for (alias in page.aliases) {
                write(paths.aliasFile(alias), aliasHtml(config, paths.permalink(page)))
            }
        }
        write("sitemap.xml", sitemap(site, paths))
        write("404.html", renderer.render(site.home, Output("404.html", OutputFormat.HTML), context))
        return BuildResult(written.distinct())
    }

    private fun loadConfig(source: Path): SiteConfig {
        val file = SiteConfig.FileNames.map { source / it }.firstOrNull { fs.exists(it) }
            ?: throw IllegalArgumentException("no ${SiteConfig.FileNames.joinToString(" or ")} in $source")
        return SiteConfig.fromToml(fs.read(file) { readUtf8() })
    }

    private fun copyTree(from: Path, to: Path, written: MutableList<String>) {
        if (!fs.exists(from)) {
            return
        }
        for (file in fs.listRecursively(from)) {
            if (!fs.metadata(file).isRegularFile) {
                continue
            }
            val rel = file.relativeTo(from)
            val target = to / rel
            target.parent?.let { fs.createDirectories(it) }
            fs.copy(file, target)
            written += rel.segments.joinToString("/")
        }
    }

    /** Hugo's built-in alias template. */
    private fun aliasHtml(config: SiteConfig, permalink: String) =
        """
        <!DOCTYPE html>
        <html lang="${config.languageCode}">
          <head>
            <title>$permalink</title>
            <link rel="canonical" href="$permalink">
            <meta name="robots" content="noindex">
            <meta charset="utf-8">
            <meta http-equiv="refresh" content="0; url=$permalink">
          </head>
        </html>
        """.trimIndent() + "\n"

    private fun sitemap(site: Site, paths: Paths) = buildString {
        appendLine("""<?xml version="1.0" encoding="utf-8" standalone="yes"?>""")
        appendLine("""<urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">""")
        for (page in site.pages) {
            appendLine("  <url><loc>${paths.permalink(page)}</loc></url>")
        }
        appendLine("</urlset>")
    }
}

/** Minimal output so every file exists at the right path before the template engine lands. */
object PlaceholderRenderer : PageRenderer {
    override fun render(page: Page, output: Output, context: RenderContext): String = when (output.format) {
        OutputFormat.RSS -> {
            renderRss(page, context)
        }
        OutputFormat.HTML -> {
            renderHtml(page, context)
        }
    }

    private fun renderRss(page: Page, context: RenderContext) = buildString {
        appendLine("""<?xml version="1.0" encoding="utf-8" standalone="yes"?>""")
        appendLine("""<rss version="2.0"><channel><title>${page.title.escapeXml()}</title>""")
        for (member in page.pages) {
            val link = context.paths.permalink(member)
            appendLine("<item><title>${member.title.escapeXml()}</title><link>$link</link></item>")
        }
        appendLine("</channel></rss>")
    }

    private fun renderHtml(page: Page, context: RenderContext) = buildString {
        appendLine("<!DOCTYPE html>")
        appendLine("""<html><head><meta charset="utf-8"><title>${page.title.escapeXml()}</title></head><body>""")
        appendLine("<h1>${page.title.escapeXml()}</h1>")
        append(context.content(page).content)
        for (member in page.pages) {
            appendLine("""<p><a href="${context.paths.relPermalink(member)}">${member.title.escapeXml()}</a></p>""")
        }
        appendLine("</body></html>")
    }

    private fun String.escapeXml() =
        replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
}
