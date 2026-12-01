@file:Suppress("StringShouldBeRawString")

package co.uzzu.kondor.cli

import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.request.get
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import io.ktor.utils.io.readLine
import kotlinx.coroutines.runBlocking
import co.uzzu.kondor.io.deleteRecursively
import co.uzzu.kondor.io.writeText
import kotlinx.coroutines.withTimeout
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.files.SystemTemporaryDirectory
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Runs the development server on a free port against a small site on disk. */
class DevServerTest {
    private val fs = SystemFileSystem
    private val root = Path(SystemTemporaryDirectory, "kondor-devserver-test-${Random.nextLong().toULong()}")
    private val source = Path(root, "site")
    private lateinit var server: DevServer
    private val client = HttpClient(CIO)

    private fun write(rel: String, text: String) {
        fs.writeText(Path(source, rel), text)
    }

    @BeforeTest
    fun setUp() {
        write("config.toml", "baseURL = \"https://example.com/\"\ntitle = \"Example\"\nsyntax = \"kotlin\"\n")
        write("content/post/a.md", "---\ntitle: First\n---\nHello\n")
        write("layouts/_default/single.html", "<html><body><h1>\${page.title}</h1>\${page.content}</body></html>")
        write("layouts/_default/list.html", "<html><body>\${page.title}</body></html>")
        write("layouts/404.html", "<html><body>gone</body></html>")
        write("static/s.css", "body {}")
        server = DevServer(fs, source, Path(root, "work"))
        assertTrue(server.start())
    }

    @AfterTest
    fun tearDown() {
        client.close()
        server.stop()
        fs.deleteRecursively(root)
    }

    private fun url(path: String) = server.baseURL + path.removePrefix("/")

    @Test
    fun aSiteThatDoesNotBuildIsNotServed() {
        val broken = DevServer(fs, Path(root, "missing"), Path(root, "work-broken"))
        assertFalse(broken.start())
        assertFalse(fs.exists(Path(root, "work-broken")))
    }

    @Test
    fun servesPagesWithTheReloadScript() = runBlocking {
        val page = client.get(url("/post/a/"))
        assertEquals(HttpStatusCode.OK, page.status)
        val html = page.bodyAsText()
        assertTrue(html.contains("<h1>First</h1>"), html)
        assertTrue(html.contains("EventSource(\"/__kondor/reload\")"), html)

        val css = client.get(url("/s.css"))
        assertEquals("body {}", css.bodyAsText())
        assertTrue(css.headers["Content-Type"].orEmpty().startsWith("text/css"))

        val missing = client.get(url("/nope/"))
        assertEquals(HttpStatusCode.NotFound, missing.status)
        assertTrue(missing.bodyAsText().contains("gone"))
    }

    @Test
    fun notifiesOpenPagesAfterARebuild() = runBlocking {
        withTimeout(TimeoutMillis) {
            client.prepareGet(url("/__kondor/reload")).execute { response ->
                val events = response.bodyAsChannel()
                assertEquals(": connected", events.readLine())
                write("content/post/a.md", "---\ntitle: Changed\n---\nHello again\n")
                assertTrue(server.rebuildIfChanged())
                var event = events.readLine()
                while (event == "") {
                    event = events.readLine()
                }
                assertEquals("data: 2", event)
            }
        }
        assertTrue(client.get(url("/post/a/")).bodyAsText().contains("<h1>Changed</h1>"))
    }

    @Test
    fun keepsServingTheLastGoodBuild() = runBlocking {
        write("layouts/_default/single.html", "<html><body>\${nope}</body></html>")
        assertTrue(server.rebuildIfChanged())

        assertEquals(1, server.build.value)
        assertTrue(client.get(url("/post/a/")).bodyAsText().contains("<h1>First</h1>"))
    }

    private companion object {
        const val TimeoutMillis = 10_000L
    }
}
