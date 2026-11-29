package co.uzzu.kondor.build

import co.uzzu.kondor.Kondor
import co.uzzu.kondor.config.SiteConfig
import co.uzzu.kondor.config.Syntax
import co.uzzu.kondor.config.Toml
import co.uzzu.kondor.io.Files
import co.uzzu.kondor.content.Page
import co.uzzu.kondor.content.PageKind
import co.uzzu.kondor.content.Site
import co.uzzu.kondor.markup.GfmMarkdownRenderer
import co.uzzu.kondor.markup.MarkdownRenderer
import co.uzzu.kondor.render.AbsURLReplacer
import co.uzzu.kondor.render.LayoutSource
import co.uzzu.kondor.render.OutputFormatSpec
import co.uzzu.kondor.render.SiteRenderer
import co.uzzu.kondor.time.GoTime
import co.uzzu.kondor.url.OutputFormat
import co.uzzu.kondor.url.Paths

/** The files written, and warnings about the sources that did not stop the build. */
data class BuildResult(val files: List<String>, val warnings: List<String> = emptyList())

/** Options that do not come from the site configuration. */
data class BuildOptions(
    /** The current time, as seen by templates through `now`. */
    val now: GoTime,
    /** Content of the generator meta tag added to the home page; null adds none. */
    val generator: String? = "kondor ${Kondor.Version}",
    /** Replaces the `baseURL` of the configuration, as the development server does. */
    val baseURL: String? = null,
)

class SiteBuilder(
    private val files: Files,
    private val markdown: MarkdownRenderer = GfmMarkdownRenderer(),
) {
    /** Builds the site in the directory [source] into the directory [destination]. */
    fun build(source: String, destination: String, options: BuildOptions = BuildOptions(GoTime.Zero)): BuildResult {
        val config = loadConfig(source, options)
        val site = Site.load(files, "$source/content", config)
        val paths = Paths(config)
        val themeDir = config.theme?.let { "$source/themes/$it" }
        // The site's layouts win over the theme's. Each is read in its own syntax.
        val siteLayouts = layoutsIn("$source/layouts", config.syntax)
        val themeLayouts = themeDir?.let { layoutsIn("$it/layouts", themeSyntax(it)) }.orEmpty()
        val layouts = siteLayouts + themeLayouts.filterKeys { it !in siteLayouts }
        val renderer = SiteRenderer(site, paths, markdown, options.now, layouts)
        val written = mutableListOf<String>()

        fun write(rel: String, text: String?) {
            if (text == null) {
                return
            }
            files.writeText("$destination/$rel", text)
            written += rel
        }

        // Static files: the theme's first, then the site's, which win on conflict.
        themeDir?.let { written += copyTree("$it/static", destination) }
        written += copyTree("$source/static", destination)

        for (page in site.pages) {
            for (output in paths.outputs(page)) {
                val format = if (output.format == OutputFormat.RSS) { OutputFormatSpec.RSS } else { OutputFormatSpec.HTML }
                write(output.path, renderer.render(page, format)?.let { postProcess(it, page, format, config, options) })
            }
            for (alias in page.aliases) {
                write(paths.aliasFile(alias), renderer.renderAlias(page))
            }
        }
        write("sitemap.xml", renderer.renderSitemap())
        write("404.html", renderer.renderNotFound())
        return BuildResult(written.distinct(), renderer.renderSite.warnings.toList())
    }

    private fun postProcess(
        text: String,
        page: Page,
        format: OutputFormatSpec,
        config: SiteConfig,
        options: BuildOptions,
    ): String {
        if (format == OutputFormatSpec.RSS) {
            // Feed readers need absolute links.
            return AbsURLReplacer(config.baseURL.trimEnd('/') + "/", xml = true).replace(text)
        }
        val generator = options.generator
        if (page.kind == PageKind.HOME && generator != null) {
            return SiteRenderer.injectGenerator(text, generator)
        }
        return text
    }

    private fun loadConfig(source: String, options: BuildOptions): SiteConfig {
        val config = loadConfig(source)
        return options.baseURL?.let { config.copy(baseURL = it) } ?: config
    }

    private fun loadConfig(source: String): SiteConfig {
        val name = SiteConfig.FileNames.firstOrNull { files.exists("$source/$it") }
            ?: throw IllegalArgumentException("no ${SiteConfig.FileNames.joinToString(" or ")} in $source")
        return SiteConfig.fromToml(files.readText("$source/$name"), name)
    }

    /** The syntax a theme's `theme.toml` declares; `go` without the file or the key. */
    private fun themeSyntax(themeDir: String): Syntax {
        val file = "$themeDir/$ThemeFile"
        if (!files.exists(file)) {
            return Syntax.Go
        }
        val values = Toml.parse(files.readText(file)).mapKeys { it.key.lowercase() }
        return Syntax.of(values[Syntax.Key], "${themeDir.substringAfterLast('/')}/$ThemeFile")
    }

    /** The layouts under [dir], written in [syntax], keyed by their `/`-separated relative paths. */
    private fun layoutsIn(dir: String, syntax: Syntax): Map<String, LayoutSource> =
        files.listFiles(dir)
            .filter { rel -> rel.split('/').none { it.startsWith(".") } }
            .associateWith { rel -> LayoutSource(files.readText("$dir/$rel").removePrefix("\uFEFF"), syntax) }

    /** Copies every file under [from] to the same place under [to]; returns their relative paths. */
    private fun copyTree(from: String, to: String): List<String> =
        files.listFiles(from).onEach { rel -> files.copy("$from/$rel", "$to/$rel") }

    private companion object {
        const val ThemeFile = "theme.toml"
    }
}
