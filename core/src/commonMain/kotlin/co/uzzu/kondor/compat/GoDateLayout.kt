package co.uzzu.kondor.compat

import co.uzzu.kondor.time.Layout

/**
 * Turns a date pattern of the Kotlin-style syntax (`dd MMM yyyy`) into the Go layout that prints the same text
 * (`02 Jan 2006`), for the reference generator.
 *
 * The table here is written on its own, from the pattern letters' documented meaning, and does not reuse
 * kondor's own pattern formatter: a comparison would not find a mistake that both sides share.
 * A pattern that has no exact Go layout fails.
 */
internal object GoDateLayout {
    private data class Token(val go: String, val kind: Layout.Kind)

    private val Tokens: Map<String, Token> = mapOf(
        "yyyy" to Token("2006", Layout.Kind.LongYear),
        "yy" to Token("06", Layout.Kind.Year),
        "MMMM" to Token("January", Layout.Kind.LongMonth),
        "MMM" to Token("Jan", Layout.Kind.Month),
        "MM" to Token("01", Layout.Kind.ZeroMonth),
        "M" to Token("1", Layout.Kind.NumMonth),
        "dd" to Token("02", Layout.Kind.ZeroDay),
        "d" to Token("2", Layout.Kind.Day),
        "EEEE" to Token("Monday", Layout.Kind.LongWeekDay),
        "EEE" to Token("Mon", Layout.Kind.WeekDay),
        "EE" to Token("Mon", Layout.Kind.WeekDay),
        "E" to Token("Mon", Layout.Kind.WeekDay),
        "HH" to Token("15", Layout.Kind.Hour),
        "hh" to Token("03", Layout.Kind.ZeroHour12),
        "h" to Token("3", Layout.Kind.Hour12),
        "mm" to Token("04", Layout.Kind.ZeroMinute),
        "m" to Token("4", Layout.Kind.Minute),
        "ss" to Token("05", Layout.Kind.ZeroSecond),
        "s" to Token("5", Layout.Kind.Second),
        "a" to Token("PM", Layout.Kind.PM),
        "z" to Token("MST", Layout.Kind.TZ),
        "XXX" to Token("Z07:00", Layout.Kind.ISO8601ColonTZ),
        "XX" to Token("Z0700", Layout.Kind.ISO8601TZ),
        "X" to Token("Z07", Layout.Kind.ISO8601ShortTZ),
        "xxx" to Token("-07:00", Layout.Kind.NumColonTZ),
        "xx" to Token("-0700", Layout.Kind.NumTZ),
        "x" to Token("-07", Layout.Kind.NumShortTZ),
        "Z" to Token("-0700", Layout.Kind.NumTZ),
        "ZZ" to Token("-0700", Layout.Kind.NumTZ),
        "ZZZ" to Token("-0700", Layout.Kind.NumTZ),
    )

    /** One part of the result: literal text, or a chunk of the reference time. */
    private sealed interface Part {
        data class Text(val text: String) : Part

        data class Chunk(val kind: Layout.Kind, val digits: Int = 0) : Part
    }

    /** Returns the Go layout for [pattern], or throws [IllegalArgumentException] with the reason. */
    fun of(pattern: String): String {
        val out = StringBuilder()
        val parts = mutableListOf<Part>()
        var i = 0
        while (i < pattern.length) {
            val c = pattern[i]
            when {
                c == '\'' -> {
                    i = quoted(pattern, i, out, parts)
                }
                c == 'S' -> {
                    i = fraction(pattern, i, out, parts)
                }
                c.isLetter() -> {
                    var j = i
                    while (j < pattern.length && pattern[j] == c) {
                        j++
                    }
                    val run = pattern.substring(i, j)
                    val token = Tokens[run] ?: fail(pattern, "'$run' has no Go layout")
                    out.append(token.go)
                    parts += Part.Chunk(token.kind)
                    i = j
                }
                else -> {
                    out.append(c)
                    addText(parts, c.toString())
                    i++
                }
            }
        }
        val layout = out.toString()
        if (read(layout) != merge(parts)) {
            fail(pattern, "the Go layout \"$layout\" would not be read as intended")
        }
        return layout
    }

    private fun fraction(pattern: String, start: Int, out: StringBuilder, parts: MutableList<Part>): Int {
        var end = start
        while (end < pattern.length && pattern[end] == 'S') {
            end++
        }
        val separator = out.lastOrNull()
        if (separator != '.' && separator != ',') {
            fail(pattern, "fractions of a second (S) must follow '.' or ','")
        }
        out.append("0".repeat(end - start))
        // The separator belongs to Go's fraction chunk.
        removeLastChar(parts)
        parts += Part.Chunk(Layout.Kind.FracSecond0, end - start)
        return end
    }

    private fun quoted(pattern: String, start: Int, out: StringBuilder, parts: MutableList<Part>): Int {
        if (pattern.startsWith("''", start)) {
            out.append('\'')
            addText(parts, "'")
            return start + 2
        }
        val end = pattern.indexOf('\'', start + 1)
        if (end < 0) {
            fail(pattern, "a quote is not closed")
        }
        val text = pattern.substring(start + 1, end).replace("''", "'")
        out.append(text)
        addText(parts, text)
        return end + 1
    }

    private fun addText(parts: MutableList<Part>, text: String) {
        parts += Part.Text(text)
    }

    private fun removeLastChar(parts: MutableList<Part>) {
        val last = parts.removeLast() as Part.Text
        if (last.text.length > 1) {
            parts += Part.Text(last.text.dropLast(1))
        }
    }

    /** Joins neighbouring text parts. */
    private fun merge(parts: List<Part>): List<Part> {
        val merged = mutableListOf<Part>()
        for (p in parts) {
            val last = merged.lastOrNull()
            if (p is Part.Text && last is Part.Text) {
                merged[merged.lastIndex] = Part.Text(last.text + p.text)
            } else if (p !is Part.Text || p.text.isNotEmpty()) {
                merged += p
            }
        }
        return merged
    }

    /** Reads [layout] the way Go does. */
    private fun read(layout: String): List<Part> {
        val parts = mutableListOf<Part>()
        var rest = layout
        while (rest.isNotEmpty()) {
            val (prefix, chunk, after) = Layout.nextChunk(rest)
            addText(parts, prefix)
            if (chunk != null) {
                val digits = if (chunk.kind == Layout.Kind.FracSecond0) { chunk.digits } else { 0 }
                parts += Part.Chunk(chunk.kind, digits)
            }
            rest = after
        }
        return merge(parts)
    }

    private fun fail(pattern: String, reason: String): Nothing =
        throw IllegalArgumentException("date pattern \"$pattern\": $reason")
}
