package co.uzzu.kondor.cli

import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.core.ProgramResult
import com.github.ajalt.clikt.core.findOrSetObject
import com.github.ajalt.clikt.parameters.options.default
import com.github.ajalt.clikt.parameters.options.option
import com.github.ajalt.clikt.parameters.types.int
import kotlinx.coroutines.runBlocking
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.files.SystemTemporaryDirectory

/** Builds the site, serves it locally and rebuilds it when its sources change. */
class ServeCommand : CliktCommand(name = "serve") {
    private val source by option("-s", "--source", help = "Site directory")
    private val global by findOrSetObject { GlobalOptions() }
    private val port by option("-p", "--port", help = "Port to listen on").int().default(DefaultPort)
    private val bind by option("--bind", help = "Interface to listen on").default("127.0.0.1")

    override fun run() {
        val src = siteSource(source, global)
        val work = Path(SystemTemporaryDirectory, "kondor-serve-$port")
        val server = DevServer(SystemFileSystem, src, work, bind, port) { message, error -> echo(message, err = error) }
        // A site that does not build at all is not served: the server stops and the command fails.
        // Later build failures keep the previous build online.
        if (!server.start()) {
            throw ProgramResult(1)
        }
        exitOnInterrupt()
        echo("Serving $src at ${server.baseURL} (press Ctrl+C to stop)")
        runBlocking { server.watch() }
    }

    private companion object {
        const val DefaultPort = 1313
    }
}
