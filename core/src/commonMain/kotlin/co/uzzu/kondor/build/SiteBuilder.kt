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
import co.uzzu.kondor.render.AbsURLReplacer
import co.uzzu.kondor.render.LayoutSource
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
    /** Replaces the `baseURL` of the configuration, as the development server does. */
    val baseURL: String? = null,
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
        // The site's layouts win over the theme's. Each is read in its own syntax.
        val layouts = LinkedHashMap(layoutsIn(Path(source, "layouts"), config.syntax))
        themeDir?.let { dir ->
            layoutsIn(Path(dir, "layouts"), themeSyntax(dir)).forEach { (name, layout) -> layouts.getOrPut(name) { layout } }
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

    private fun loadConfig(source: Path, options: BuildOptions): SiteConfig {
        val config = loadConfig(source)
        return options.baseURL?.let { config.copy(baseURL = it) } ?: config
    }

    private fun loadConfig(source: Path): SiteConfig {
        val file = SiteConfig.FileNames.map { Path(source, it) }.firstOrNull { fs.exists(it) }
            ?: throw IllegalArgumentException("no ${SiteConfig.FileNames.joinToString(" or ")} in $source")
        return SiteConfig.fromToml(fs.readText(file), file.name)
    }

    /** The syntax a theme's `theme.toml` declares; `go` without the file or the key. */
    private fun themeSyntax(themeDir: Path): Syntax {
        val file = Path(themeDir, ThemeFile)
        if (!fs.exists(file)) {
            return Syntax.Go
        }
        val values = Toml.parse(fs.readText(file)).mapKeys { it.key.lowercase() }
        return Syntax.of(values[Syntax.Key], "${themeDir.name}/$ThemeFile")
    }

    /** The layouts under [dir], written in [syntax], keyed by their `/`-separated relative paths. */
    private fun layoutsIn(dir: Path, syntax: Syntax): Map<String, LayoutSource> =
        fs.listFilesRecursively(dir)
            .filter { rel -> rel.split('/').none { it.startsWith(".") } }
            .associateWith { rel -> LayoutSource(fs.readText(Path(dir, rel)).removePrefix("\uFEFF"), syntax) }

    /** Copies every file under [from] to the same place under [to]; returns their relative paths. */
    private fun copyTree(from: Path, to: Path): List<String> =
        fs.listFilesRecursively(from).onEach { rel -> fs.copy(Path(from, rel), Path(to, rel)) }

    private companion object {
        const val ThemeFile = "theme.toml"
    }
}
