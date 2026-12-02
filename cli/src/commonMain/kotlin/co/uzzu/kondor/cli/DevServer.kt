package co.uzzu.kondor.cli

import co.uzzu.kondor.build.BuildOptions
import co.uzzu.kondor.build.SiteBuilder
import co.uzzu.kondor.io.deleteRecursively
import co.uzzu.kondor.io.readBytes
import co.uzzu.kondor.serve.LiveReload
import co.uzzu.kondor.serve.SourceWatcher
import co.uzzu.kondor.time.GoTime
import io.ktor.http.CacheControl
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.cio.CIO
import io.ktor.server.cio.CIOApplicationEngine
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.response.cacheControl
import io.ktor.server.response.respondBytes
import io.ktor.server.response.respondBytesWriter
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import io.ktor.utils.io.writeStringUtf8
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.io.files.FileSystem
import kotlinx.io.files.Path
import kotlin.time.Clock

/**
 * Serves a site built into [work] and rebuilds it when its sources change.
 * With [port] 0 the system picks a free port; [port] then reports it after [start].
 */
class DevServer(
    private val fs: FileSystem,
    private val source: Path,
    private val work: Path,
    private val host: String = "127.0.0.1",
    port: Int = 0,
    private val log: (message: String, error: Boolean) -> Unit = { _, _ -> },
) {
    private val requestedPort = port
    private val builds = MutableStateFlow(0)
    private var current: Path? = null
    private var server: EmbeddedServer<CIOApplicationEngine, CIOApplicationEngine.Configuration>? = null
    private val watcher = SourceWatcher(fs, LiveReload.watchedRoots(source))

    /** The number of the build being served; it goes up by one with each successful build. */
    val build: StateFlow<Int> get() = builds

    var port: Int = port
        private set

    val baseUrl: String get() = "http://${if (host == "0.0.0.0") { "localhost" } else { host }}:$port/"

    /**
     * Starts listening, then builds the site once. When that build fails the server is stopped again and
     * false is returned.
     */
    fun start(): Boolean {
        fs.deleteRecursively(work)
        val s = embeddedServer(CIO, port = requestedPort, host = host) {
            routing {
                get(LiveReload.EventsPath) {
                    events(call)
                }
                get("{path...}") {
                    respondFile(call)
                }
            }
        }
        s.start(wait = false)
        server = s
        port = runBlocking { s.engine.resolvedConnectors().first().port }
        if (!rebuild()) {
            stop()
            return false
        }
        return true
    }

    fun stop() {
        server?.stop(StopGraceMillis, StopTimeoutMillis)
        server = null
        fs.deleteRecursively(work)
    }

    /** Rebuilds when a source changed since the last check; returns true when it did. */
    fun rebuildIfChanged(): Boolean {
        if (!watcher.changed()) {
            return false
        }
        rebuild()
        return true
    }

    /** Checks the sources twice a second until the coroutine is cancelled. */
    suspend fun watch() {
        while (true) {
            delay(PollMillis)
            rebuildIfChanged()
        }
    }

    /** Builds into a new directory, so that pages being served never mix two builds; returns true on success. */
    private fun rebuild(): Boolean {
        val number = builds.value + 1
        val destination = Path(work, "build-$number")
        try {
            val now = Clock.System.now()
            val options = BuildOptions(GoTime(now.epochSeconds, now.nanosecondsOfSecond), baseUrl = baseUrl)
            val result = SiteBuilder(fs).build(source, destination, options)
            val previous = current
            current = destination
            builds.value = number
            previous?.let { fs.deleteRecursively(it) }
            result.warnings.forEach { log("warning: $it", true) }
            log("Built ${result.files.size} files", false)
            return true
        } catch (e: RuntimeException) {
            fs.deleteRecursively(destination)
            log("Build failed: ${e.message}", true)
            return false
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
            fs.exists(Path(root, "404.html")) -> {
                Path(root, "404.html") to HttpStatusCode.NotFound
            }
            else -> {
                return call.respondBytes("404 page not found".encodeToByteArray(), status = HttpStatusCode.NotFound)
            }
        }
        val bytes = fs.readBytes(path)
        val name = path.name
        val body = if (LiveReload.isHtml(name)) { LiveReload.inject(bytes.decodeToString()).encodeToByteArray() } else { bytes }
        call.response.cacheControl(CacheControl.NoCache(null))
        call.respondBytes(body, ContentType.parse(LiveReload.contentType(name)), status)
    }

    private companion object {
        const val PollMillis = 500L
        const val StopGraceMillis = 100L
        const val StopTimeoutMillis = 1000L
    }
}
