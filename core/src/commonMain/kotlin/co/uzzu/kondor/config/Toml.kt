package co.uzzu.kondor.config

/**
 * A small TOML parser that covers what site configs and front matter use:
 * tables, dotted keys, arrays of tables, basic/literal/multi-line strings,
 * integers, floats, booleans, arrays and inline tables.
 * Dates and times are kept as strings.
 *
 * The result is a tree of [Map]s (insertion ordered), [List]s, [String]s,
 * [Long]s, [Double]s and [Boolean]s.
 */
object Toml {
    private const val HexRadix = 16
    private const val OctRadix = 8
    private const val BinRadix = 2
    private const val ShortUnicodeDigits = 4
    private const val LongUnicodeDigits = 8
    private const val PrefixedNumberPrefix = 2

    private val IntegerPattern = Regex("[+-]?(0|[1-9](_?[0-9])*)")
    private val HexPattern = Regex("0x[0-9A-Fa-f](_?[0-9A-Fa-f])*")
    private val OctPattern = Regex("0o[0-7](_?[0-7])*")
    private val BinPattern = Regex("0b[01](_?[01])*")
    private val FloatPattern = Regex("[+-]?(0|[1-9](_?[0-9])*)(\\.[0-9](_?[0-9])*)?([eE][+-]?[0-9](_?[0-9])*)?")
    private val DatePattern = Regex(
        """\d{4}-\d{2}-\d{2}([Tt ]\d{2}:\d{2}:\d{2}(\.\d+)?([Zz]|[+-]\d{2}:\d{2})?)?""" +
            """|\d{2}:\d{2}:\d{2}(\.\d+)?""",
    )
    private val SpecialFloats = mapOf(
        "inf" to Double.POSITIVE_INFINITY,
        "+inf" to Double.POSITIVE_INFINITY,
        "-inf" to Double.NEGATIVE_INFINITY,
        "nan" to Double.NaN,
        "+nan" to Double.NaN,
        "-nan" to Double.NaN,
    )
    private val Escapes = mapOf(
        'b' to "\b",
        't' to "\t",
        'n' to "\n",
        'f' to "\u000c",
        'r' to "\r",
        '"' to "\"",
        '\\' to "\\",
    )

    fun parse(text: String): Map<String, Any?> = Parser(text).parseDocument()

    class ParseException(message: String, line: Int) : RuntimeException("TOML line $line: $message")

    private fun parseBareValue(raw: String, fail: (String) -> Nothing): Any? {
        SpecialFloats[raw]?.let { return it }
        return when {
            raw == "true" -> {
                true
            }
            raw == "false" -> {
                false
            }
            IntegerPattern.matches(raw) -> {
                raw.replace("_", "").toLong()
            }
            HexPattern.matches(raw) -> {
                prefixedNumber(raw, HexRadix)
            }
            OctPattern.matches(raw) -> {
                prefixedNumber(raw, OctRadix)
            }
            BinPattern.matches(raw) -> {
                prefixedNumber(raw, BinRadix)
            }
            FloatPattern.matches(raw) -> {
                raw.replace("_", "").toDouble()
            }
            DatePattern.matches(raw) -> {
                raw
            }
            else -> {
                fail("invalid value '$raw'")
            }
        }
    }

    private fun prefixedNumber(raw: String, radix: Int): Long =
        raw.substring(PrefixedNumberPrefix).replace("_", "").toLong(radix)

    @Suppress("TooManyFunctions")
    private class Parser(private val s: String) {
        private var i = 0
        private var line = 1

        fun parseDocument(): Map<String, Any?> {
            val root = LinkedHashMap<String, Any?>()
            var current: MutableMap<String, Any?> = root
            while (true) {
                skipWhitespaceCommentsAndNewlines()
                if (eof()) {
                    break
                }
                if (peek() == '[') {
                    current = parseTableHeader(root)
                } else {
                    val keys = parseKeyPath()
                    skipSpaces()
                    expect("=")
                    skipSpaces()
                    put(current, keys, parseValue())
                }
                skipSpaces()
                skipComment()
                if (!eof() && !isLineEnd(peek())) {
                    fail("expected end of line")
                }
            }
            return root
        }

        private fun parseTableHeader(root: MutableMap<String, Any?>): MutableMap<String, Any?> {
            val arrayOfTables = s.startsWith("[[", i)
            i += if (arrayOfTables) { 2 } else { 1 }
            skipSpaces()
            val keys = parseKeyPath()
            skipSpaces()
            expect(if (arrayOfTables) { "]]" } else { "]" })
            return if (arrayOfTables) { appendTable(root, keys) } else { openTable(root, keys) }
        }

        // region tables

        @Suppress("UNCHECKED_CAST")
        private fun openTable(root: MutableMap<String, Any?>, keys: List<String>): MutableMap<String, Any?> {
            var t = root
            for (k in keys) {
                t = when (val v = t[k]) {
                    null -> {
                        LinkedHashMap<String, Any?>().also { t[k] = it }
                    }
                    is MutableMap<*, *> -> {
                        v as MutableMap<String, Any?>
                    }
                    is MutableList<*> -> {
                        v.lastOrNull() as? MutableMap<String, Any?> ?: fail("'$k' is not a table")
                    }
                    else -> {
                        fail("'$k' is not a table")
                    }
                }
            }
            return t
        }

        @Suppress("UNCHECKED_CAST")
        private fun appendTable(root: MutableMap<String, Any?>, keys: List<String>): MutableMap<String, Any?> {
            val parent = openTable(root, keys.dropLast(1))
            val list = when (val v = parent[keys.last()]) {
                null -> {
                    ArrayList<Any?>().also { parent[keys.last()] = it }
                }
                is MutableList<*> -> {
                    v as MutableList<Any?>
                }
                else -> {
                    fail("'${keys.last()}' is not an array of tables")
                }
            }
            return LinkedHashMap<String, Any?>().also { list.add(it) }
        }

        private fun put(table: MutableMap<String, Any?>, keys: List<String>, value: Any?) {
            val parent = openTable(table, keys.dropLast(1))
            if (keys.last() in parent) {
                fail("duplicate key '${keys.last()}'")
            }
            parent[keys.last()] = value
        }

        // endregion

        // region keys

        private fun parseKeyPath(): List<String> {
            val keys = mutableListOf(parseKey())
            while (true) {
                skipSpaces()
                if (eof() || peek() != '.') {
                    break
                }
                i++
                skipSpaces()
                keys += parseKey()
            }
            return keys
        }

        private fun parseKey(): String = when (peek()) {
            '"' -> {
                parseBasicString()
            }
            '\'' -> {
                parseLiteralString()
            }
            else -> {
                val start = i
                while (!eof() && isBareKeyChar(peek())) {
                    i++
                }
                if (start == i) {
                    fail("expected a key")
                }
                s.substring(start, i)
            }
        }

        private fun isBareKeyChar(c: Char) = c.isLetterOrDigit() || c == '_' || c == '-'

        // endregion

        // region values

        private fun parseValue(): Any? {
            if (eof()) {
                fail("expected a value")
            }
            return when (peek()) {
                '"' -> {
                    if (s.startsWith("\"\"\"", i)) { parseMultilineBasicString() } else { parseBasicString() }
                }
                '\'' -> {
                    if (s.startsWith("'''", i)) { parseMultilineLiteralString() } else { parseLiteralString() }
                }
                '[' -> {
                    parseArray()
                }
                '{' -> {
                    parseInlineTable()
                }
                else -> {
                    parseBareValue()
                }
            }
        }

        private fun parseArray(): List<Any?> {
            expect("[")
            val items = ArrayList<Any?>()
            while (true) {
                skipWhitespaceCommentsAndNewlines()
                if (peek() == ']') {
                    i++
                    return items
                }
                items += parseValue()
                skipWhitespaceCommentsAndNewlines()
                if (!consumeSeparator(']')) {
                    return items
                }
            }
        }

        private fun parseInlineTable(): Map<String, Any?> {
            expect("{")
            val table = LinkedHashMap<String, Any?>()
            skipSpaces()
            if (peek() == '}') {
                i++
                return table
            }
            while (true) {
                skipSpaces()
                val keys = parseKeyPath()
                skipSpaces()
                expect("=")
                skipSpaces()
                put(table, keys, parseValue())
                skipSpaces()
                if (!consumeSeparator('}')) {
                    return table
                }
            }
        }

        /** Consumes `,` (returns true) or [close] (returns false). */
        private fun consumeSeparator(close: Char): Boolean = when (peek()) {
            ',' -> {
                i++
                true
            }
            close -> {
                i++
                false
            }
            else -> {
                fail("expected ',' or '$close'")
            }
        }

        private fun parseBareValue(): Any? {
            val start = i
            while (!eof() && peek() !in ",]}#\r\n") {
                i++
            }
            val raw = s.substring(start, i).trimEnd()
            i = start + raw.length
            return parseBareValue(raw.trim()) { fail(it) }
        }

        // endregion

        // region strings

        private fun parseBasicString(): String {
            expect("\"")
            val sb = StringBuilder()
            while (true) {
                if (eof() || peek() == '\n') {
                    fail("unterminated string")
                }
                when (val c = s[i++]) {
                    '"' -> {
                        return sb.toString()
                    }
                    '\\' -> {
                        sb.append(parseEscape())
                    }
                    else -> {
                        sb.append(c)
                    }
                }
            }
        }

        private fun parseMultilineBasicString(): String {
            expect("\"\"\"")
            skipNewlineOnce()
            val sb = StringBuilder()
            while (!isMultilineBasicStringEnd()) {
                if (eof()) {
                    fail("unterminated string")
                }
                val c = s[i++]
                when {
                    c == '\\' && !eof() && peek().isWhitespace() -> {
                        skipLineEndingBackslash()
                    }
                    c == '\\' -> {
                        sb.append(parseEscape())
                    }
                    else -> {
                        if (c == '\n') {
                            line++
                        }
                        sb.append(c)
                    }
                }
            }
            i += "\"\"\"".length
            return sb.toString()
        }

        private fun isMultilineBasicStringEnd() = s.startsWith("\"\"\"", i) && !s.startsWith("\"\"\"\"", i)

        private fun skipLineEndingBackslash() {
            while (!eof() && peek().isWhitespace()) {
                if (peek() == '\n') {
                    line++
                }
                i++
            }
        }

        private fun parseLiteralString(): String {
            expect("'")
            val end = s.indexOf('\'', i)
            if (end < 0 || s.substring(i, end).contains('\n')) {
                fail("unterminated string")
            }
            return s.substring(i, end).also { i = end + 1 }
        }

        private fun parseMultilineLiteralString(): String {
            expect("'''")
            skipNewlineOnce()
            val end = s.indexOf("'''", i)
            if (end < 0) {
                fail("unterminated string")
            }
            val text = s.substring(i, end)
            line += text.count { it == '\n' }
            i = end + "'''".length
            return text
        }

        private fun parseEscape(): String {
            if (eof()) {
                fail("unterminated escape")
            }
            val c = s[i++]
            return Escapes[c] ?: when (c) {
                'u' -> {
                    codePoint(ShortUnicodeDigits)
                }
                'U' -> {
                    codePoint(LongUnicodeDigits)
                }
                else -> {
                    fail("invalid escape '\\$c'")
                }
            }
        }

        private fun codePoint(digits: Int): String {
            if (i + digits > s.length) {
                fail("invalid unicode escape")
            }
            val cp = s.substring(i, i + digits).toInt(HexRadix)
            i += digits
            return codePointToString(cp)
        }

        // endregion

        // region whitespace

        private fun skipSpaces() {
            while (!eof() && isSpace(peek())) {
                i++
            }
        }

        private fun skipComment() {
            if (!eof() && peek() == '#') {
                while (!eof() && peek() != '\n') {
                    i++
                }
            }
        }

        private fun skipWhitespaceCommentsAndNewlines() {
            while (!eof()) {
                when (peek()) {
                    ' ', '\t', '\r' -> {
                        i++
                    }
                    '\n' -> {
                        i++
                        line++
                    }
                    '#' -> {
                        skipComment()
                    }
                    else -> {
                        return
                    }
                }
            }
        }

        private fun skipNewlineOnce() {
            if (s.startsWith("\r\n", i)) {
                i += 2
                line++
            } else if (s.startsWith("\n", i)) {
                i++
                line++
            }
        }

        // endregion

        private fun isSpace(c: Char) = c == ' ' || c == '\t'

        private fun isLineEnd(c: Char) = c == '\n' || c == '\r'

        private fun expect(token: String) {
            if (!s.startsWith(token, i)) {
                fail("expected '$token'")
            }
            i += token.length
        }

        private fun eof() = i >= s.length

        private fun peek() = s[i]

        private fun fail(message: String): Nothing = throw ParseException(message, line)
    }
}

private const val BmpLimit = 0x10000
private const val HighSurrogateBase = 0xD800
private const val LowSurrogateBase = 0xDC00
private const val SurrogateBits = 10
private const val LowSurrogateMask = 0x3FF

private fun codePointToString(cp: Int): String = if (cp < BmpLimit) {
    cp.toChar().toString()
} else {
    val v = cp - BmpLimit
    charArrayOf(
        (HighSurrogateBase + (v shr SurrogateBits)).toChar(),
        (LowSurrogateBase + (v and LowSurrogateMask)).toChar(),
    ).concatToString()
}
