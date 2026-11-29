package co.uzzu.kondor.cli

import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.core.ProgramResult
import com.github.ajalt.clikt.core.main
import com.github.ajalt.clikt.core.subcommands
import com.github.ajalt.clikt.parameters.arguments.argument
import com.github.ajalt.clikt.parameters.options.default
import com.github.ajalt.clikt.parameters.options.option
import com.github.ajalt.clikt.parameters.options.versionOption
import co.uzzu.kondor.Kondor
import co.uzzu.kondor.build.BuildOptions
import co.uzzu.kondor.build.SiteBuilder
import co.uzzu.kondor.time.GoTime
import co.uzzu.kondor.compat.TreeDiff
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlin.time.Clock

class KondorCommand : CliktCommand(name = "kondor") {
    init {
        versionOption(Kondor.Version, names = setOf("--version", "-v"))
    }

    override fun run() = Unit
}

class BuildCommand : CliktCommand(name = "build") {
    private val source by option("-s", "--source", help = "Site directory").default(".")
    private val destination by option("-d", "--destination", help = "Output directory (default: <source>/public)")
    private val generator by option("--generator", help = "Content of the generator meta tag on the home page")

    override fun run() {
        val src = Path(source)
        val dest = destination?.let { Path(it) } ?: Path(src, "public")
        val now = Clock.System.now()
        val options = BuildOptions(GoTime(now.epochSeconds, now.nanosecondsOfSecond))
        val result = SiteBuilder(SystemFileSystem).build(src, dest, generator?.let { options.copy(generator = it) } ?: options)
        result.warnings.forEach { echo("warning: $it", err = true) }
        echo("${result.files.size} files written to $dest")
    }
}

/** Development command that compares Hugo's output with kondor's. */
class CompatDiffCommand : CliktCommand(name = "compat-diff") {
    private val expected by argument(help = "Hugo output directory")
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
    .subcommands(BuildCommand(), ServeCommand(), CompatDiffCommand())
    .main(args)
