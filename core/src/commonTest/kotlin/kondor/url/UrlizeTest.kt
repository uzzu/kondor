package kondor.url

import kotlin.test.Test
import kotlin.test.assertEquals

class UrlizeTest {
    @Test
    fun urlizesTerms() {
        assertEquals("android-kotlin", Urlize.urlize("android, kotlin"))
        assertEquals("hello-big-world", Urlize.urlize("Hello Big World"))
        assertEquals("c#", Urlize.urlize("C#"))
        assertEquals("日本語-タグ", Urlize.urlize("日本語 タグ"))
        assertEquals("a-b", Urlize.urlize("a  b"))
    }
}
