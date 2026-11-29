package co.uzzu.kondor.time

import co.uzzu.kondor.template.TemplateException
import kotlin.math.abs

/**
 * Date formats written with pattern letters, as in Kotlin and Java (`yyyy-MM-dd`), instead of Go's reference time.
 * Letters `A`-`Z` and `a`-`z` are reserved; text in single quotes is copied, and `''` is a quote.
 */
class DatePattern private constructor(private val parts: List<Part>) {
    private sealed interface Part

    private data class Literal(val text: String) : Part

    private data class Field(val letter: Char, val count: Int) : Part

    fun format(t: GoTime): String {
        val sb = StringBuilder()
        for (part in parts) {
            when (part) {
                is Literal -> {
                    sb.append(part.text)
                }
                is Field -> {
                    sb.append(field(t, part.letter, part.count))
                }
            }
        }
        return sb.toString()
    }

    @Suppress("CyclomaticComplexMethod")
    private fun field(t: GoTime, letter: Char, count: Int): String = when (letter) {
        'y' -> {
            if (count == 2) { pad(t.year % Century, 2) } else { year(t.year, count) }
        }
        'M' -> {
            text(count, GoTime.MonthNames[t.month - 1]) ?: pad(t.month, count)
        }
        'd' -> {
            pad(t.day, count)
        }
        'D' -> {
            pad(t.yearDay, count)
        }
        'E' -> {
            text(maxOf(count, ShortText), GoTime.DayNames[t.weekday]).orEmpty()
        }
        'H' -> {
            pad(t.hour, count)
        }
        'h' -> {
            pad(if (t.hour % HalfDay == 0) { HalfDay } else { t.hour % HalfDay }, count)
        }
        'm' -> {
            pad(t.minute, count)
        }
        's' -> {
            pad(t.second, count)
        }
        'S' -> {
            pad(t.nanos, NanoDigits).take(count).padEnd(count, '0')
        }
        'a' -> {
            if (t.hour < HalfDay) { "AM" } else { "PM" }
        }
        'z' -> {
            t.zoneName.ifEmpty { offset(t.offsetSeconds, colon = true, zulu = false, minutes = true) }
        }
        'X', 'x' -> {
            offset(t.offsetSeconds, colon = count >= OffsetWithColon, zulu = letter == 'X', minutes = count >= 2)
        }
        'Z' -> {
            offset(t.offsetSeconds, colon = count >= FullText + 1, zulu = false, minutes = true)
        }
        else -> {
            throw TemplateException("unknown pattern letter '$letter'")
        }
    }

    companion object {
        private const val Letters = "yMdDEHhmsSazXxZ"
        private const val ShortText = 3
        private const val FullText = 4
        private const val OffsetWithColon = 3
        private const val Century = 100
        private const val HalfDay = 12
        private const val NanoDigits = 9
        private const val SecondsPerMinute = 60
        private const val SecondsPerHour = 3600
        private const val CacheLimit = 256

        private val cache = HashMap<String, DatePattern>()

        /** Parses [pattern], reusing earlier results. */
        fun of(pattern: String): DatePattern {
            cache[pattern]?.let { return it }
            val parsed = parse(pattern)
            if (cache.size < CacheLimit) {
                cache[pattern] = parsed
            }
            return parsed
        }

        fun format(t: GoTime, pattern: String): String = of(pattern).format(t)

        private fun parse(pattern: String): DatePattern {
            val parts = mutableListOf<Part>()
            val text = StringBuilder()
            var i = 0
            while (i < pattern.length) {
                val c = pattern[i]
                when {
                    c == '\'' -> {
                        i = quoted(pattern, i, text)
                        continue
                    }
                    c.isAsciiLetter() -> {
                        if (c !in Letters) {
                            throw TemplateException("unknown pattern letter '$c' in \"$pattern\"")
                        }
                        var j = i
                        while (j < pattern.length && pattern[j] == c) {
                            j++
                        }
                        if (text.isNotEmpty()) {
                            parts += Literal(text.toString())
                            text.clear()
                        }
                        parts += Field(c, j - i)
                        i = j
                        continue
                    }
                    else -> {
                        text.append(c)
                    }
                }
                i++
            }
            if (text.isNotEmpty()) {
                parts += Literal(text.toString())
            }
            return DatePattern(parts)
        }

        /** Reads quoted text starting at the quote at [start]; returns the index after it. */
        private fun quoted(pattern: String, start: Int, out: StringBuilder): Int {
            if (pattern.startsWith("''", start)) {
                out.append('\'')
                return start + 2
            }
            var i = start + 1
            while (i < pattern.length) {
                if (pattern.startsWith("''", i)) {
                    out.append('\'')
                    i += 2
                    continue
                }
                if (pattern[i] == '\'') {
                    return i + 1
                }
                out.append(pattern[i])
                i++
            }
            throw TemplateException("unterminated quote in \"$pattern\"")
        }

        private fun Char.isAsciiLetter() = this in 'a'..'z' || this in 'A'..'Z'

        private fun pad(n: Int, width: Int): String = n.toString().padStart(width, '0')

        private fun year(y: Int, count: Int): String =
            if (y < 0) { "-" + pad(abs(y), count) } else { pad(y, count) }

        /** Month and day names: three letters for `MMM`, the full name for four or more. */
        private fun text(count: Int, name: String): String? = when {
            count >= FullText -> {
                name
            }
            count == ShortText -> {
                name.take(ShortText)
            }
            else -> {
                null
            }
        }

        private fun offset(seconds: Int, colon: Boolean, zulu: Boolean, minutes: Boolean): String {
            if (seconds == 0 && zulu) {
                return "Z"
            }
            val sign = if (seconds < 0) { "-" } else { "+" }
            val h = pad(abs(seconds) / SecondsPerHour, 2)
            val m = pad(abs(seconds) % SecondsPerHour / SecondsPerMinute, 2)
            val tail = when {
                !minutes -> {
                    ""
                }
                colon -> {
                    ":$m"
                }
                else -> {
                    m
                }
            }
            return sign + h + tail
        }
    }
}
