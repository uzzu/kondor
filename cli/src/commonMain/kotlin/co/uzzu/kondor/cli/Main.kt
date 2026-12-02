package co.uzzu.kondor.cli

import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.core.findOrSetObject
import com.github.ajalt.clikt.core.ProgramResult
import com.github.ajalt.clikt.core.main
import com.github.ajalt.clikt.core.subcommands
import com.github.ajalt.clikt.parameters.arguments.argument
import com.github.ajalt.clikt.parameters.options.option
import com.github.ajalt.clikt.parameters.options.required
import com.github.ajalt.clikt.parameters.options.versionOption
import co.uzzu.kondor.Kondor
import co.uzzu.kondor.build.BuildOptions
import co.uzzu.kondor.build.SiteBuilder
import co.uzzu.kondor.time.GoTime
import co.uzzu.kondor.compat.GoExport
import co.uzzu.kondor.compat.TreeDiff
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlin.time.Clock

/** Options given before the command name, such as `-s` in `kondor -s site serve`. */
class GlobalOptions {
    var source: String? = null
}

class KondorCommand : CliktCommand(name = "kondor") {
    private val source by option("-s", "--source", help = "Site directory, for every command")
    private val global by findOrSetObject { GlobalOptions() }

    init {
        versionOption(Kondor.Version, names = setOf("--version", "-v"))
    }

    override fun run() {
        global.source = source
    }
}

/** The site directory: the command's own `-s`, else the one given before the command, else the current directory. */
internal fun siteSource(own: String?, global: GlobalOptions): Path = Path(own ?: global.source ?: ".")

class BuildCommand : CliktCommand(name = "build") {
    private val source by option("-s", "--source", help = "Site directory")
    private val global by findOrSetObject { GlobalOptions() }
    private val destination by option("-d", "--destination", help = "Output directory (default: <source>/public)")
    private val generator by option("--generator", help = "Content of the generator meta tag on the home page")

    override fun run() {
        val src = siteSource(source, global)
        val dest = destination?.let { Path(it) } ?: Path(src, "public")
        val now = Clock.System.now()
        val options = BuildOptions(GoTime(now.epochSeconds, now.nanosecondsOfSecond))
        val result = SiteBuilder(SystemFileSystem).build(src, dest, generator?.let { options.copy(generator = it) } ?: options)
        result.warnings.forEach { echo("warning: $it", err = true) }
        echo("${result.files.size} files written to $dest")
    }
}

/** Development command that writes a site for the reference generator, to compare its output with kondor's. */
class CompatExportCommand : CliktCommand(name = "compat-export") {
    private val source by option("-s", "--source", help = "Site directory")
    private val global by findOrSetObject { GlobalOptions() }
    private val destination by option("-d", "--destination", help = "Directory for the site in the reference syntax").required()

    override fun run() {
        GoExport(SystemFileSystem).export(siteSource(source, global), Path(destination))
        echo("written to $destination")
    }
}

/** Development command that compares the reference generator's output with kondor's. */
class CompatDiffCommand : CliktCommand(name = "compat-diff") {
    private val expected by argument(help = "Output directory of the reference generator")
    private val actual by argument(help = "kondor output directory")

    override fun run() {
        if (!SystemFileSystem.exists(Path(expected))) {
            echo("expected directory not found: $expected", err = true)
            throw ProgramResult(2)
        }
        val diff = TreeDiff.compare(SystemFileSystem, Path(expected), Path(actual))
        echo(diff.summary())
        if (!diff.isIdentical) {
            throw ProgramResult(1)
        }
    }
}

fun main(args: Array<String>) = KondorCommand()
    .subcommands(BuildCommand(), ServeCommand(), CompatExportCommand(), CompatDiffCommand())
    .main(args)
