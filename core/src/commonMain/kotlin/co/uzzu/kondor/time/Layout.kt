package co.uzzu.kondor.time

/** Splits Go time layouts into literal text and reference-time chunks, like Go's `nextStdChunk`. */
internal object Layout {
    enum class Kind {
        LongMonth, Month, NumMonth, ZeroMonth, LongWeekDay, WeekDay, Day, UnderDay, ZeroDay, UnderYearDay,
        ZeroYearDay, Hour, Hour12, ZeroHour12, Minute, ZeroMinute, Second, ZeroSecond, LongYear, Year, PM, Pm, TZ,
        Iso8601Tz, Iso8601SecondsTz, Iso8601ShortTz, Iso8601ColonTz, Iso8601ColonSecondsTz, NumTz, NumSecondsTz,
        NumShortTz, NumColonTz, NumColonSecondsTz, FracSecond0, FracSecond9,
    }

    data class Chunk(val kind: Kind, val digits: Int = 0, val separator: Char = '.')

    private val Zero = listOf(Kind.ZeroMonth, Kind.ZeroDay, Kind.ZeroHour12, Kind.ZeroMinute, Kind.ZeroSecond, Kind.Year)

    private val ZoneChunks = listOf(
        "-070000" to Kind.NumSecondsTz,
        "-07:00:00" to Kind.NumColonSecondsTz,
        "-0700" to Kind.NumTz,
        "-07:00" to Kind.NumColonTz,
        "-07" to Kind.NumShortTz,
        "Z070000" to Kind.Iso8601SecondsTz,
        "Z07:00:00" to Kind.Iso8601ColonSecondsTz,
        "Z0700" to Kind.Iso8601Tz,
        "Z07:00" to Kind.Iso8601ColonTz,
        "Z07" to Kind.Iso8601ShortTz,
    )

    private fun startsWithLowerCase(s: String, at: Int): Boolean = at < s.length && s[at] in 'a'..'z'

    /** Returns the literal prefix, the next chunk (null at the end) and the rest of [layout]. */
    @Suppress("CyclomaticComplexMethod", "LongMethod", "NestedBlockDepth", "ReturnCount", "ComplexCondition", "MagicNumber")
    fun nextChunk(layout: String): Triple<String, Chunk?, String> {
        fun at(i: Int, kind: Kind, len: Int) = Triple(layout.substring(0, i), Chunk(kind), layout.substring(i + len))
        for (i in layout.indices) {
            when (layout[i]) {
                'J' -> {
                    if (layout.startsWith("Jan", i)) {
                        if (layout.startsWith("January", i)) {
                            return at(i, Kind.LongMonth, 7)
                        }
                        if (!startsWithLowerCase(layout, i + 3)) {
                            return at(i, Kind.Month, 3)
                        }
                    }
                }
                'M' -> {
                    if (layout.startsWith("Mon", i)) {
                        if (layout.startsWith("Monday", i)) {
                            return at(i, Kind.LongWeekDay, 6)
                        }
                        if (!startsWithLowerCase(layout, i + 3)) {
                            return at(i, Kind.WeekDay, 3)
                        }
                    }
                    if (layout.startsWith("MST", i)) {
                        return at(i, Kind.TZ, 3)
                    }
                }
                '0' -> {
                    if (i + 1 < layout.length && layout[i + 1] in '1'..'6') {
                        return at(i, Zero[layout[i + 1] - '1'], 2)
                    }
                    if (layout.startsWith("002", i)) {
                        return at(i, Kind.ZeroYearDay, 3)
                    }
                }
                '1' -> {
                    if (layout.startsWith("15", i)) {
                        return at(i, Kind.Hour, 2)
                    }
                    return at(i, Kind.NumMonth, 1)
                }
                '2' -> {
                    if (layout.startsWith("2006", i)) {
                        return at(i, Kind.LongYear, 4)
                    }
                    return at(i, Kind.Day, 1)
                }
                '_' -> {
                    if (i + 1 < layout.length && layout[i + 1] == '2') {
                        if (layout.startsWith("2006", i + 1)) {
                            return Triple(layout.substring(0, i + 1), Chunk(Kind.LongYear), layout.substring(i + 5))
                        }
                        return at(i, Kind.UnderDay, 2)
                    }
                    if (layout.startsWith("__2", i)) {
                        return at(i, Kind.UnderYearDay, 3)
                    }
                }
                '3' -> {
                    return at(i, Kind.Hour12, 1)
                }
                '4' -> {
                    return at(i, Kind.Minute, 1)
                }
                '5' -> {
                    return at(i, Kind.Second, 1)
                }
                'P' -> {
                    if (layout.startsWith("PM", i)) {
                        return at(i, Kind.PM, 2)
                    }
                }
                'p' -> {
                    if (layout.startsWith("pm", i)) {
                        return at(i, Kind.Pm, 2)
                    }
                }
                '-', 'Z' -> {
                    ZoneChunks.firstOrNull { layout.startsWith(it.first, i) }?.let { return at(i, it.second, it.first.length) }
                }
                '.', ',' -> {
                    if (i + 1 < layout.length && (layout[i + 1] == '0' || layout[i + 1] == '9')) {
                        val ch = layout[i + 1]
                        var j = i + 1
                        while (j < layout.length && layout[j] == ch) {
                            j++
                        }
                        if (j >= layout.length || layout[j] !in '0'..'9') {
                            val kind = if (ch == '9') { Kind.FracSecond9 } else Kind.FracSecond0
                            return Triple(layout.substring(0, i), Chunk(kind, j - (i + 1), layout[i]), layout.substring(j))
                        }
                    }
                }
            }
        }
        return Triple(layout, null, "")
    }
}
