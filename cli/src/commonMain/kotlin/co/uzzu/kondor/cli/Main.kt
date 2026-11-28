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
import co.uzzu.kondor.build.SiteBuilder
import co.uzzu.kondor.compat.TreeDiff
import okio.FileSystem
import okio.Path.Companion.toPath

class KondorCommand : CliktCommand(name = "kondor") {
    init {
        versionOption(Kondor.Version, names = setOf("--version", "-v"))
    }

    override fun run() = Unit
}

class BuildCommand : CliktCommand(name = "build") {
    private val source by option("-s", "--source", help = "Site directory").default(".")
    private val destination by option("-d", "--destination", help = "Output directory (default: <source>/public)")

    override fun run() {
        val src = source.toPath()
        val dest = destination?.toPath() ?: src / "public"
        val result = SiteBuilder(FileSystem.SYSTEM).build(src, dest)
        echo("${result.files.size} files written to $dest")
    }
}

/** Development command that compares Hugo's output with kondor's. */
class CompatDiffCommand : CliktCommand(name = "compat-diff") {
    private val expected by argument(help = "Hugo output directory")
    private val actual by argument(help = "kondor output directory")

    override fun run() {
        if (!FileSystem.SYSTEM.exists(expected.toPath())) {
            echo("expected directory not found: $expected", err = true)
            throw ProgramResult(2)
        }
        val diff = TreeDiff.compare(FileSystem.SYSTEM, expected.toPath(), actual.toPath())
        echo(diff.summary())
        if (!diff.isIdentical) {
            throw ProgramResult(1)
        }
    }
}

fun main(args: Array<String>) = KondorCommand()
    .subcommands(BuildCommand(), CompatDiffCommand())
    .main(args)
