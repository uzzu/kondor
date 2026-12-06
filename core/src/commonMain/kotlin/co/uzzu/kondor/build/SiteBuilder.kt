package co.uzzu.kondor.build

import co.uzzu.kondor.Kondor
import co.uzzu.kondor.config.SiteConfig
import co.uzzu.kondor.config.Syntax
import co.uzzu.kondor.config.Toml
import co.uzzu.kondor.content.Page
import co.uzzu.kondor.content.PageKind
import co.uzzu.kondor.content.Site
import co.uzzu.kondor.markup.HugoMarkdownRenderer
import co.uzzu.kondor.markup.MarkdownRenderer
import co.uzzu.kondor.render.AbsUrlReplacer
import co.uzzu.kondor.render.OutputFormatSpec
import co.uzzu.kondor.render.SiteRenderer
import co.uzzu.kondor.time.GoTime
import co.uzzu.kondor.url.OutputFormat
import co.uzzu.kondor.url.Paths
import co.uzzu.kondor.io.copy
import co.uzzu.kondor.io.listFilesRecursively
import co.uzzu.kondor.io.readText
import co.uzzu.kondor.io.writeText
import kotlinx.io.files.FileSystem
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem

/** The files written, and warnings about the sources that did not stop the build. */
data class BuildResult(val files: List<String>, val warnings: List<String> = emptyList())

/** Options that do not come from the site configuration. */
data class BuildOptions(
    /** The current time, as seen by templates through `now`. */
    val now: GoTime,
    /** Content of the generator meta tag added to the home page; null adds none. */
    val generator: String? = "kondor ${Kondor.Version}",
    /** Replaces the `baseUrl` of the configuration, as the development server does. */
    val baseUrl: String? = null,
)

class SiteBuilder(
    private val fs: FileSystem = SystemFileSystem,
    /** Null renders Markdown as Hugo does, with the site's `unsafe` setting. */
    private val markdown: MarkdownRenderer? = null,
) {
    fun build(source: Path, destination: Path, options: BuildOptions = BuildOptions(GoTime.Zero)): BuildResult {
        val config = loadConfig(source, options)
        val site = Site.load(fs, Path(source, "content"), config)
        val paths = Paths(config)
        val themeDir = config.theme?.let { Path(source, "themes", it) }
        // The site's layouts win over the theme's.
        val layouts = LinkedHashMap(layoutsIn(Path(source, "layouts")))
        themeDir?.let { dir ->
            checkThemeSyntax(dir)
            layoutsIn(Path(dir, "layouts")).forEach { (name, layout) -> layouts.getOrPut(name) { layout } }
        }
        val renderer = SiteRenderer(site, paths, markdown ?: HugoMarkdownRenderer(config.markdownUnsafe), options.now, layouts)
        val written = mutableListOf<String>()

        fun write(rel: String, text: String?) {
            if (text == null) {
                return
            }
            fs.writeText(Path(destination, rel), text)
            written.add(rel)
        }

        // Static files: the theme's first, then the site's, which win on conflict.
        themeDir?.let { written.addAll(copyTree(Path(it, "static"), destination)) }
        written.addAll(copyTree(Path(source, "static"), destination))

        for (page in site.pages) {
            for (output in paths.outputs(page)) {
                val format = if (output.format == OutputFormat.Rss) { OutputFormatSpec.Rss } else { OutputFormatSpec.Html }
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
        if (format == OutputFormatSpec.Rss) {
            // Feed readers need absolute links.
            return AbsUrlReplacer(config.baseUrl.trimEnd('/') + "/", xml = true).replace(text)
        }
        val generator = options.generator
        if (page.kind == PageKind.HOME && generator != null) {
            return SiteRenderer.injectGenerator(text, generator)
        }
        return text
    }

    private fun loadConfig(source: Path, options: BuildOptions): SiteConfig {
        val config = loadConfig(source)
        return options.baseUrl?.let { config.copy(baseUrl = it) } ?: config
    }

    private fun loadConfig(source: Path): SiteConfig {
        val file = SiteConfig.FileNames.map { Path(source, it) }.firstOrNull { fs.exists(it) }
            ?: throw IllegalArgumentException("no ${SiteConfig.FileNames.joinToString(" or ")} in $source")
        return SiteConfig.fromToml(fs.readText(file), file.name)
    }

    /** Checks the `syntax` a theme's `theme.toml` declares, if it has the file. */
    private fun checkThemeSyntax(themeDir: Path) {
        val file = Path(themeDir, ThemeFile)
        if (!fs.exists(file)) {
            return
        }
        val values = Toml.parse(fs.readText(file)).mapKeys { it.key.lowercase() }
        Syntax.check(values[Syntax.Key], "${themeDir.name}/$ThemeFile")
    }

    /** The layouts under [dir], keyed by their `/`-separated relative paths. */
    private fun layoutsIn(dir: Path): Map<String, String> {
        val layouts = fs.listFilesRecursively(dir)
            .filter { rel -> rel.split('/').none { it.startsWith(".") } }
            .associateWithTo(LinkedHashMap()) { rel -> fs.readText(Path(dir, rel)).removePrefix("\uFEFF") }
        // The reference reads `_default/` as the top level, so `_default/rss.xml` replaces a
        // `rss.xml` next to it.
        val defaults = layouts.filterKeys { it.startsWith("_default/") }
        for ((name, text) in defaults) {
            val top = name.removePrefix("_default/")
            if ('/' !in top && top in layouts) {
                layouts[top] = text
            }
        }
        return layouts
    }

    /** Copies every file under [from] to the same place under [to]; returns their relative paths. */
    private fun copyTree(from: Path, to: Path): List<String> =
        fs.listFilesRecursively(from).onEach { rel -> fs.copy(Path(from, rel), Path(to, rel)) }

    private companion object {
        const val ThemeFile = "theme.toml"
    }
}
