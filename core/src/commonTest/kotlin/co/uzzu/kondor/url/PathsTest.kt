package co.uzzu.kondor.url

import co.uzzu.kondor.config.SiteConfig
import co.uzzu.kondor.testing.assertSoftly
import kotlin.test.Test

class PathsTest {
    @Test
    fun basePathComesFromBaseUrl() {
        assertSoftly {
            assertEquals("/blog", Paths(SiteConfig(baseUrl = "https://example.org/blog/")).basePath)
            assertEquals("/a/b", Paths(SiteConfig(baseUrl = "https://example.org/a/b")).basePath)
            assertEquals("", Paths(SiteConfig(baseUrl = "https://example.org/")).basePath)
            assertEquals("", Paths(SiteConfig(baseUrl = "")).basePath)
        }
    }
}
