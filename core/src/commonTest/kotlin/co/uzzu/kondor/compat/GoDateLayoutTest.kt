package co.uzzu.kondor.compat

import co.uzzu.kondor.testing.assertSoftly
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class GoDateLayoutTest {
    @Test
    fun patternsBecomeGoLayouts() {
        assertSoftly {
            assertEquals("02 Jan 2006", GoDateLayout.of("dd MMM yyyy"))
            assertEquals("Mon, 02 Jan 2006 15:04:05 -0700", GoDateLayout.of("E, dd MMM yyyy HH:mm:ss Z"))
            assertEquals("2006-01-02T15:04:05Z07:00", GoDateLayout.of("yyyy-MM-dd'T'HH:mm:ssXXX"))
            assertEquals("Monday, January 2 06", GoDateLayout.of("EEEE, MMMM d yy"))
            assertEquals("3:04 PM MST", GoDateLayout.of("h:mm a z"))
            assertEquals("15:04:05.000", GoDateLayout.of("HH:mm:ss.SSS"))
            assertEquals("2006 'at", GoDateLayout.of("yyyy '''at'"))
        }
    }

    @Test
    fun patternsWithoutAnExactLayoutFail() {
        fun failure(pattern: String): String = assertFailsWith<IllegalArgumentException> { GoDateLayout.of(pattern) }.message!!
        assertSoftly {
            assertTrue(failure("H:mm").contains("'H' has no Go layout"))
            assertTrue(failure("yyyy QQ").contains("'QQ' has no Go layout"))
            assertTrue(failure("ssSSS").contains("must follow '.' or ','"))
            // The literal "1" would be read by Go as the month.
            assertTrue(failure("'1' yyyy").contains("would not be read as intended"))
            // "M" then "s" is "15", which Go reads as the hour.
            assertTrue(failure("Ms").contains("would not be read as intended"))
        }
    }
}
