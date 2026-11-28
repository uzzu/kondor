package kondor.config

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
    fun parse(text: String): Map<String, Any?> = Parser(text).parseDocument()

    class ParseException(message: String, line: Int) : RuntimeException("TOML line $line: $message")

    private class Parser(private val s: String) {
        private var i = 0
        private var line = 1

        fun parseDocument(): Map<String, Any?> {
            val root = LinkedHashMap<String, Any?>()
            var current: MutableMap<String, Any?> = root
            while (true) {
                skipWhitespaceCommentsAndNewlines()
                if (eof()) break
                if (peek() == '[') {
                    val arrayOfTables = s.startsWith("[[", i)
                    i += if (arrayOfTables) 2 else 1
                    skipSpaces()
                    val keys = parseKeyPath()
                    skipSpaces()
                    expect(if (arrayOfTables) "]]" else "]")
                    current = if (arrayOfTables) appendTable(root, keys) else openTable(root, keys)
                } else {
                    val keys = parseKeyPath()
                    skipSpaces()
                    expect("=")
                    skipSpaces()
                    val value = parseValue()
                    put(current, keys, value)
                }
                skipSpaces()
                skipComment()
                if (!eof() && peek() != '\n' && peek() != '\r') fail("expected end of line")
            }
            return root
        }

        // --- tables

        @Suppress("UNCHECKED_CAST")
        private fun openTable(root: MutableMap<String, Any?>, keys: List<String>): MutableMap<String, Any?> {
            var t = root
            for (k in keys) {
                t = when (val v = t[k]) {
                    null -> LinkedHashMap<String, Any?>().also { t[k] = it }
                    is MutableMap<*, *> -> v as MutableMap<String, Any?>
                    is MutableList<*> -> (v.lastOrNull() as? MutableMap<String, Any?>) ?: fail("'$k' is not a table")
                    else -> fail("'$k' is not a table")
                }
            }
            return t
        }

        @Suppress("UNCHECKED_CAST")
        private fun appendTable(root: MutableMap<String, Any?>, keys: List<String>): MutableMap<String, Any?> {
            val parent = openTable(root, keys.dropLast(1))
            val list = when (val v = parent[keys.last()]) {
                null -> ArrayList<Any?>().also { parent[keys.last()] = it }
                is MutableList<*> -> v as MutableList<Any?>
                else -> fail("'${keys.last()}' is not an array of tables")
            }
            return LinkedHashMap<String, Any?>().also { list.add(it) }
        }

        private fun put(table: MutableMap<String, Any?>, keys: List<String>, value: Any?) {
            val parent = openTable(table, keys.dropLast(1))
            if (keys.last() in parent) fail("duplicate key '${keys.last()}'")
            parent[keys.last()] = value
        }

        // --- keys

        private fun parseKeyPath(): List<String> {
            val keys = mutableListOf(parseKey())
            while (true) {
                skipSpaces()
                if (eof() || peek() != '.') break
                i++
                skipSpaces()
                keys += parseKey()
            }
            return keys
        }

        private fun parseKey(): String = when (peek()) {
            '"' -> parseBasicString()
            '\'' -> parseLiteralString()
            else -> {
                val start = i
                while (!eof() && (peek().isLetterOrDigit() || peek() == '_' || peek() == '-')) i++
                if (start == i) fail("expected a key")
                s.substring(start, i)
            }
        }

        // --- values

        private fun parseValue(): Any? {
            if (eof()) fail("expected a value")
            return when (peek()) {
                '"' -> if (s.startsWith("\"\"\"", i)) parseMultilineBasicString() else parseBasicString()
                '\'' -> if (s.startsWith("'''", i)) parseMultilineLiteralString() else parseLiteralString()
                '[' -> parseArray()
                '{' -> parseInlineTable()
                else -> parseBareValue()
            }
        }

        private fun parseArray(): List<Any?> {
            expect("[")
            val items = ArrayList<Any?>()
            while (true) {
                skipWhitespaceCommentsAndNewlines()
                if (peek() == ']') { i++; return items }
                items += parseValue()
                skipWhitespaceCommentsAndNewlines()
                when (peek()) {
                    ',' -> i++
                    ']' -> { i++; return items }
                    else -> fail("expected ',' or ']' in array")
                }
            }
        }

        private fun parseInlineTable(): Map<String, Any?> {
            expect("{")
            val table = LinkedHashMap<String, Any?>()
            skipSpaces()
            if (peek() == '}') { i++; return table }
            while (true) {
                skipSpaces()
                val keys = parseKeyPath()
                skipSpaces()
                expect("=")
                skipSpaces()
                put(table, keys, parseValue())
                skipSpaces()
                when (peek()) {
                    ',' -> i++
                    '}' -> { i++; return table }
                    else -> fail("expected ',' or '}' in inline table")
                }
            }
        }

        private fun parseBareValue(): Any? {
            val start = i
            while (!eof() && peek() !in ",]}#\r\n") i++
            val raw = s.substring(start, i).trim()
            i = start + s.substring(start, i).trimEnd().length
            return when {
                raw == "true" -> true
                raw == "false" -> false
                raw in setOf("inf", "+inf") -> Double.POSITIVE_INFINITY
                raw == "-inf" -> Double.NEGATIVE_INFINITY
                raw in setOf("nan", "+nan", "-nan") -> Double.NaN
                INTEGER.matches(raw) -> raw.replace("_", "").toLong()
                HEX.matches(raw) -> raw.substring(2).replace("_", "").toLong(16)
                OCT.matches(raw) -> raw.substring(2).replace("_", "").toLong(8)
                BIN.matches(raw) -> raw.substring(2).replace("_", "").toLong(2)
                FLOAT.matches(raw) -> raw.replace("_", "").toDouble()
                DATE.matches(raw) -> raw
                else -> fail("invalid value '$raw'")
            }
        }

        // --- strings

        private fun parseBasicString(): String {
            expect("\"")
            val sb = StringBuilder()
            while (true) {
                if (eof() || peek() == '\n') fail("unterminated string")
                val c = s[i++]
                when (c) {
                    '"' -> return sb.toString()
                    '\\' -> sb.append(parseEscape())
                    else -> sb.append(c)
                }
            }
        }

        private fun parseMultilineBasicString(): String {
            expect("\"\"\"")
            skipNewlineOnce()
            val sb = StringBuilder()
            while (true) {
                if (eof()) fail("unterminated string")
                if (s.startsWith("\"\"\"", i) && !s.startsWith("\"\"\"\"", i)) { i += 3; return sb.toString() }
                val c = s[i++]
                when {
                    c == '\\' && (peek() == '\n' || peek() == '\r' || peek() == ' ' || peek() == '\t') -> {
                        while (!eof() && peek().isWhitespace()) { if (peek() == '\n') line++; i++ }
                    }
                    c == '\\' -> sb.append(parseEscape())
                    else -> { if (c == '\n') line++; sb.append(c) }
                }
            }
        }

        private fun parseLiteralString(): String {
            expect("'")
            val end = s.indexOf('\'', i)
            if (end < 0 || s.substring(i, end).contains('\n')) fail("unterminated string")
            return s.substring(i, end).also { i = end + 1 }
        }

        private fun parseMultilineLiteralString(): String {
            expect("'''")
            skipNewlineOnce()
            val end = s.indexOf("'''", i)
            if (end < 0) fail("unterminated string")
            val text = s.substring(i, end)
            line += text.count { it == '\n' }
            i = end + 3
            return text
        }

        private fun parseEscape(): String {
            if (eof()) fail("unterminated escape")
            return when (val c = s[i++]) {
                'b' -> "\b"; 't' -> "\t"; 'n' -> "\n"; 'f' -> "\u000c"; 'r' -> "\r"
                '"' -> "\""; '\\' -> "\\"
                'u' -> codePoint(4)
                'U' -> codePoint(8)
                else -> fail("invalid escape '\\$c'")
            }
        }

        private fun codePoint(digits: Int): String {
            if (i + digits > s.length) fail("invalid unicode escape")
            val cp = s.substring(i, i + digits).toInt(16)
            i += digits
            return if (cp < 0x10000) cp.toChar().toString()
            else {
                val v = cp - 0x10000
                charArrayOf((0xD800 + (v shr 10)).toChar(), (0xDC00 + (v and 0x3FF)).toChar()).concatToString()
            }
        }

        // --- whitespace

        private fun skipSpaces() { while (!eof() && (peek() == ' ' || peek() == '\t')) i++ }

        private fun skipComment() { if (!eof() && peek() == '#') while (!eof() && peek() != '\n') i++ }

        private fun skipWhitespaceCommentsAndNewlines() {
            while (!eof()) {
                when (peek()) {
                    ' ', '\t', '\r' -> i++
                    '\n' -> { i++; line++ }
                    '#' -> skipComment()
                    else -> return
                }
            }
        }

        private fun skipNewlineOnce() {
            if (s.startsWith("\r\n", i)) { i += 2; line++ } else if (s.startsWith("\n", i)) { i++; line++ }
        }

        private fun expect(token: String) {
            if (!s.startsWith(token, i)) fail("expected '$token'")
            i += token.length
        }

        private fun eof() = i >= s.length
        private fun peek() = s[i]
        private fun fail(message: String): Nothing = throw ParseException(message, line)
    }

    private val INTEGER = Regex("[+-]?(0|[1-9](_?[0-9])*)")
    private val HEX = Regex("0x[0-9A-Fa-f](_?[0-9A-Fa-f])*")
    private val OCT = Regex("0o[0-7](_?[0-7])*")
    private val BIN = Regex("0b[01](_?[01])*")
    private val FLOAT = Regex("[+-]?(0|[1-9](_?[0-9])*)(\\.[0-9](_?[0-9])*)?([eE][+-]?[0-9](_?[0-9])*)?")
    private val DATE = Regex("\\d{4}-\\d{2}-\\d{2}([Tt ]\\d{2}:\\d{2}:\\d{2}(\\.\\d+)?([Zz]|[+-]\\d{2}:\\d{2})?)?|\\d{2}:\\d{2}:\\d{2}(\\.\\d+)?")
}
