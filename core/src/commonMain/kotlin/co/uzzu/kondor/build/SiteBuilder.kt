package co.uzzu.kondor.build

import co.uzzu.kondor.Kondor
import co.uzzu.kondor.config.SiteConfig
import co.uzzu.kondor.config.Syntax
import co.uzzu.kondor.config.Toml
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
import okio.FileSystem
import okio.Path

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
    private val fs: FileSystem,
    private val markdown: MarkdownRenderer = GfmMarkdownRenderer(),
) {
    fun build(source: Path, destination: Path, options: BuildOptions = BuildOptions(GoTime.Zero)): BuildResult {
        val config = loadConfig(source, options)
        val site = Site.load(fs, source / "content", config)
        val paths = Paths(config)
        val layouts = LinkedHashMap<String, LayoutSource>()
        // The site's layouts win over the theme's. Each is read in its own syntax.
        addLayouts(source / "layouts", config.syntax, layouts)
        config.theme?.let { theme ->
            val dir = source / "themes" / theme
            addLayouts(dir / "layouts", themeSyntax(dir), layouts)
        }
        val renderer = SiteRenderer(site, paths, markdown, options.now, layouts)
        val written = mutableListOf<String>()

        fun write(rel: String, text: String?) {
            if (text == null) {
                return
            }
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
        val file = SiteConfig.FileNames.map { source / it }.firstOrNull { fs.exists(it) }
            ?: throw IllegalArgumentException("no ${SiteConfig.FileNames.joinToString(" or ")} in $source")
        return SiteConfig.fromToml(fs.read(file) { readUtf8() }, file.name)
    }

    /** The syntax a theme's `theme.toml` declares; `go` without the file or the key. */
    private fun themeSyntax(themeDir: Path): Syntax {
        val file = themeDir / ThemeFile
        if (!fs.exists(file)) {
            return Syntax.Go
        }
        val values = Toml.parse(fs.read(file) { readUtf8() }).mapKeys { it.key.lowercase() }
        return Syntax.of(values[Syntax.Key], "${themeDir.name}/$ThemeFile")
    }

    /** Adds the layouts under [dir], written in [syntax], whose names are not taken yet. */
    private fun addLayouts(dir: Path, syntax: Syntax, into: MutableMap<String, LayoutSource>) {
        val layer = LinkedHashMap<String, String>()
        readTree(dir, layer)
        layer.forEach { (name, text) -> into.getOrPut(name) { LayoutSource(text, syntax) } }
    }

    /** Reads every file under [dir] into [into], keyed by its `/`-separated relative path, keeping existing keys. */
    private fun readTree(dir: Path, into: MutableMap<String, String>) {
        if (!fs.exists(dir)) {
            return
        }
        for (file in fs.listRecursively(dir).toList().sorted()) {
            if (!fs.metadata(file).isRegularFile) {
                continue
            }
            val rel = file.relativeTo(dir).segments
            if (rel.any { it.startsWith(".") }) {
                continue
            }
            into.getOrPut(rel.joinToString("/")) { fs.read(file) { readUtf8() }.removePrefix("﻿") }
        }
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

    private companion object {
        const val ThemeFile = "theme.toml"
    }
}
