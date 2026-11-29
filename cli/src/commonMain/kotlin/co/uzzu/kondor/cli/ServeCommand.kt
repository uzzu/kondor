package co.uzzu.kondor.cli

import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.parameters.options.default
import com.github.ajalt.clikt.parameters.options.option
import com.github.ajalt.clikt.parameters.types.int
import co.uzzu.kondor.io.SystemFiles
import kotlinx.coroutines.runBlocking

/** Builds the site, serves it locally and rebuilds it when its sources change. */
class ServeCommand : CliktCommand(name = "serve") {
    private val source by option("-s", "--source", help = "Site directory").default(".")
    private val port by option("-p", "--port", help = "Port to listen on").int().default(DefaultPort)
    private val bind by option("--bind", help = "Interface to listen on").default("127.0.0.1")

    override fun run() {
        val work = "${SystemFiles.temporaryDirectory}/kondor-serve-$port"
        val server = DevServer(SystemFiles, source, work, bind, port) { message, error -> echo(message, err = error) }
        server.start()
        echo("Serving $source at ${server.baseURL} (press Ctrl+C to stop)")
        runBlocking { server.watch() }
    }

    private companion object {
        const val DefaultPort = 1313
    }
}
