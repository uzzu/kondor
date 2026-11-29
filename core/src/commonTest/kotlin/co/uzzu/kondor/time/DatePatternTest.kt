package co.uzzu.kondor.time

import co.uzzu.kondor.template.TemplateException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class DatePatternTest {
    // Sunday, 2026-03-01 09:05:07.123456789 +09:00
    private val t = GoTime.of(2026, 3, 1, 9, 5, 7, 123_456_789, 9 * 3600, "JST")

    // Thursday, 2026-12-31 23:00:00 UTC
    private val utc = GoTime.of(2026, 12, 31, 23, 0, 0, 0, 0, "UTC")

    private fun check(expected: String, pattern: String, time: GoTime = t) =
        assertEquals(expected, DatePattern.format(time, pattern), pattern)

    @Test
    fun dates() {
        check("2026-03-01", "yyyy-MM-dd")
        check("26/3/1", "yy/M/d")
        check("01 Mar 2026", "dd MMM yyyy")
        check("March 1, 2026", "MMMM d, yyyy")
        check("Sun Sunday", "EEE EEEE")
        check("060", "DDD")
        check("365", "D", utc)
    }

    @Test
    fun times() {
        check("09:05:07", "HH:mm:ss")
        check("9:5:7", "H:m:s")
        check("09:05 AM", "hh:mm a")
        check("11 PM", "h a", utc)
        check("12", "h", GoTime.of(2026, 1, 1, 0, 0, 0, 0, 0, "UTC"))
        check("1", "S")
        check("123", "SSS")
        check("123456789", "SSSSSSSSS")
    }

    @Test
    fun zones() {
        check("+09:00 +0900 +09", "XXX xx X")
        check("Z Z +00:00", "XXX X xxx", utc)
        check("+0900 +09:00", "Z ZZZZZ")
        check("JST", "z")
        check("+09:00", "z", GoTime.of(2026, 3, 1, 0, 0, 0, 0, 9 * 3600, ""))
    }

    @Test
    fun literals() {
        check("2026-03-01T09:05:07+09:00", "yyyy-MM-dd'T'HH:mm:ssXXX")
        check("at 9 o'clock", "'at' H 'o''clock'")
        check("'", "''")
        check("[2026] #1", "[yyyy] #d")
    }

    @Test
    fun rejectsUnknownLettersAndOpenQuotes() {
        assertFailsWith<TemplateException> { DatePattern.format(t, "yyyy-qq") }
        assertFailsWith<TemplateException> { DatePattern.format(t, "'open") }
    }

    @Test
    fun isAvailableOnTimes() {
        val format = t.member("FormatPattern")!!
        assertEquals("2026/03/01", format.call(listOf("yyyy/MM/dd")))
    }
}
