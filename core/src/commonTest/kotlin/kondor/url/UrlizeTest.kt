package kondor.url

import kondor.testing.assertSoftly
import kotlin.test.Test

class UrlizeTest {
    @Test
    fun urlizesTerms() {
        assertSoftly {
            assertEquals("android-kotlin", Urlize.urlize("android, kotlin"))
            assertEquals("hello-big-world", Urlize.urlize("Hello Big World"))
            assertEquals("c#", Urlize.urlize("C#"))
            assertEquals("日本語-タグ", Urlize.urlize("日本語 タグ"))
            assertEquals("a-b", Urlize.urlize("a  b"))
        }
    }
}
