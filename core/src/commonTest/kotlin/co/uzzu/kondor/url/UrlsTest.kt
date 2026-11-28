package co.uzzu.kondor.url

import co.uzzu.kondor.testing.assertSoftly
import kotlin.test.Test

class UrlsTest {
    @Test
    fun urlizesTerms() {
        assertSoftly {
            assertEquals("android-kotlin", Urls.urlize("android, kotlin"))
            assertEquals("hello-big-world", Urls.urlize("Hello Big World"))
            assertEquals("c#", Urls.urlize("C#"))
            assertEquals("日本語-タグ", Urls.urlize("日本語 タグ"))
            assertEquals("a-b", Urls.urlize("a  b"))
        }
    }
}
