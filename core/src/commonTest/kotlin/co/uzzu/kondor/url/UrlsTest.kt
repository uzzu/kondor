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
            assertEquals("fish-chips", Urls.urlize("fish & chips"))
        }
    }

    @Test
    fun termKeysKeepEveryWhiteSpace() {
        // Checked against the reference's term paths.
        assertSoftly {
            assertEquals("android-kotlin", Urls.termKey("android, kotlin"))
            assertEquals("fish--chips", Urls.termKey("Fish & Chips"))
            assertEquals("a--b", Urls.termKey("a  b"))
            assertEquals("a---b", Urls.termKey("a - b"))
            assertEquals("x------y", Urls.termKey("x - & - y"))
            assertEquals("-lead", Urls.termKey(" lead"))
            assertEquals("日本語-タグ", Urls.termKey("日本語 タグ"))
        }
    }
}
