package co.uzzu.kondor.cli

import co.uzzu.kondor.build.BuildOptions
import co.uzzu.kondor.build.SiteBuilder
import co.uzzu.kondor.serve.LiveReload
import co.uzzu.kondor.serve.SourceWatcher
import co.uzzu.kondor.time.GoTime
import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.parameters.options.default
import com.github.ajalt.clikt.parameters.options.option
import com.github.ajalt.clikt.parameters.types.int
import io.ktor.http.CacheControl
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.cio.CIO
import io.ktor.server.engine.embeddedServer
import io.ktor.server.response.cacheControl
import io.ktor.server.response.respondBytes
import io.ktor.server.response.respondBytesWriter
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import io.ktor.utils.io.writeStringUtf8
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import okio.FileSystem
import okio.Path
import okio.Path.Companion.toPath
import kotlin.time.Clock

/** Builds the site, serves it locally and rebuilds it when its sources change. */
class ServeCommand : CliktCommand(name = "serve") {
    private val source by option("-s", "--source", help = "Site directory").default(".")
    private val port by option("-p", "--port", help = "Port to listen on").int().default(DefaultPort)
    private val bind by option("--bind", help = "Interface to listen on").default("127.0.0.1")

    private val fs = FileSystem.SYSTEM
    private val builds = MutableStateFlow(0)
    private var current: Path? = null

    override fun run() {
        val src = source.toPath()
        val work = FileSystem.SYSTEM_TEMPORARY_DIRECTORY / "kondor-serve-$port"
        fs.deleteRecursively(work)
        val baseURL = "http://${if (bind == "0.0.0.0") { "localhost" } else { bind }}:$port/"
        build(src, work, baseURL)
        val server = embeddedServer(CIO, port = port, host = bind) {
            routing {
                get(LiveReload.EventsPath) {
                    events(call)
                }
                get("{path...}") {
                    respondFile(call)
                }
            }
        }
        server.start(wait = false)
        echo("Serving $src at $baseURL (press Ctrl+C to stop)")
        val watcher = SourceWatcher(fs, LiveReload.watchedRoots(src))
        runBlocking {
            while (true) {
                delay(PollMillis)
                if (watcher.changed()) {
                    build(src, work, baseURL)
                }
            }
        }
    }

    /** Builds into a new directory, so that pages being served never mix two builds. */
    private fun build(src: Path, work: Path, baseURL: String) {
        val number = builds.value + 1
        val destination = work / "build-$number"
        try {
            val now = Clock.System.now()
            val options = BuildOptions(GoTime(now.epochSeconds, now.nanosecondsOfSecond), baseURL = baseURL)
            val result = SiteBuilder(fs).build(src, destination, options)
            val previous = current
            current = destination
            builds.value = number
            previous?.let { fs.deleteRecursively(it) }
            echo("Built ${result.files.size} files")
        } catch (e: RuntimeException) {
            fs.deleteRecursively(destination)
            echo("Build failed: ${e.message}", err = true)
        }
    }

    private suspend fun events(call: ApplicationCall) {
        call.response.cacheControl(CacheControl.NoCache(null))
        call.respondBytesWriter(ContentType.Text.EventStream) {
            var seen = builds.value
            writeStringUtf8(": connected\n\n")
            flush()
            builds.collect { build ->
                if (build != seen) {
                    seen = build
                    writeStringUtf8("data: $build\n\n")
                    flush()
                }
            }
        }
    }

    private suspend fun respondFile(call: ApplicationCall) {
        val root = current ?: return call.respondBytes(ByteArray(0), status = HttpStatusCode.ServiceUnavailable)
        val file = LiveReload.resolve(fs, root, call.request.local.uri)
        val (path, status) = when {
            file != null -> {
                file to HttpStatusCode.OK
            }
            fs.exists(root / "404.html") -> {
                root / "404.html" to HttpStatusCode.NotFound
            }
            else -> {
                return call.respondBytes("404 page not found".encodeToByteArray(), status = HttpStatusCode.NotFound)
            }
        }
        val bytes = fs.read(path) { readByteArray() }
        val name = path.name
        val body = if (LiveReload.isHtml(name)) { LiveReload.inject(bytes.decodeToString()).encodeToByteArray() } else { bytes }
        call.response.cacheControl(CacheControl.NoCache(null))
        call.respondBytes(body, ContentType.parse(LiveReload.contentType(name)), status)
    }

    private companion object {
        const val DefaultPort = 1313
        const val PollMillis = 500L
    }
}
