package co.uzzu.kondor.compat

import co.uzzu.kondor.config.SiteConfig
import co.uzzu.kondor.io.copy
import co.uzzu.kondor.io.listFilesRecursively
import co.uzzu.kondor.io.readText
import co.uzzu.kondor.io.writeText
import co.uzzu.kondor.template.TemplateException
import kotlinx.io.files.FileSystem
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem

/**
 * Copies a site written in the Kotlin-style syntax, with its layouts and content written for the reference
 * generator, so that the reference can build it and its output can be compared with kondor's.
 */
class GoExport(private val fs: FileSystem = SystemFileSystem) {
    fun export(source: Path, destination: Path) {
        val config = SiteConfig.FileNames.map { Path(source, it) }.firstOrNull { fs.exists(it) }
            ?: throw IllegalArgumentException("no ${SiteConfig.FileNames.joinToString(" or ")} in $source")
        val theme = SiteConfig.fromToml(fs.readText(config), config.name).theme
        val layoutDirs = listOfNotNull(Path(source, "layouts"), theme?.let { Path(source, "themes", it, "layouts") })
        val partials = buildSet {
            layoutDirs.forEach { dir -> fs.listFilesRecursively(dir).filter { it.startsWith("partials/") }.forEach { add(it) } }
        }
        val templates = GoTemplates(partials)
        val layoutRoots = layoutDirs.map { relative(source, it) + "/" }
        val errors = mutableListOf<String>()
        for (rel in fs.listFilesRecursively(source)) {
            if (rel.split('/').none { it.startsWith(".") }) {
                try {
                    file(source, destination, rel, layoutRoots.firstOrNull { rel.startsWith(it) }, templates)
                } catch (e: TemplateException) {
                    // Reported with the others, so that one export shows everything left to support.
                    errors += e.message.orEmpty()
                }
            }
        }
        if (errors.isNotEmpty()) {
            throw TemplateException(errors.joinToString("\n"))
        }
    }

    private fun file(source: Path, destination: Path, rel: String, layoutRoot: String?, templates: GoTemplates) {
        val from = Path(source, rel)
        val to = Path(destination, rel)
        when {
            layoutRoot != null && isText(rel) -> {
                fs.writeText(to, templates.write(rel.removePrefix(layoutRoot), fs.readText(from).removePrefix("\uFEFF")))
            }
            rel.startsWith("content/") && (rel.endsWith(".md") || rel.endsWith(".html")) -> {
                fs.writeText(to, GoContent(rel).write(fs.readText(from)))
            }
            else -> {
                fs.copy(from, to)
            }
        }
    }

    private fun relative(root: Path, path: Path): String =
        path.toString().removePrefix(root.toString()).trim('/', '\\').replace('\\', '/')

    private fun isText(rel: String): Boolean = TextExtensions.any { rel.endsWith(it) }

    private companion object {
        val TextExtensions = listOf(".html", ".xml", ".json", ".txt", ".js", ".css")
    }
}
