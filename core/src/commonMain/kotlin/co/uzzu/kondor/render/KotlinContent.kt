package co.uzzu.kondor.render

import co.uzzu.kondor.template.TemplateException

/**
 * Finds the shortcode calls in content written in the Kotlin-style syntax:
 * `${ name(args) }`, `${ name(args) { body } }` and `${ "text" }`.
 *
 * Nothing inside code spans, fenced code blocks or indented code blocks is interpreted.
 * [source] is the whole body of the content file, used to report positions as `file:line:column`;
 * [firstLine] is the line of the file where the body starts.
 */
class KotlinContent(
    private val file: String,
    private val source: String,
    private val firstLine: Int,
    private val warn: (String) -> Unit,
) {
    /** Replaces the calls in [text], which starts at [offset] in [source], with placeholder tokens. */
    fun extract(text: String, offset: Int = 0): ExtractedContent {
        val calls = LinkedHashMap<String, ShortcodeCall>()
        val sb = StringBuilder()
        val code = CodeRanges.of(text)
        var pos = 0
        var i = 0
        while (i < text.length) {
            val inCode = code.at(i)
            if (inCode != null) {
                i = inCode.last + 1
                continue
            }
            if (text.startsWith("{{<", i) || text.startsWith("{{%", i)) {
                warn(
                    "${location(offset + i)}: ${text.substring(i, i + LegacyOpen)} … is plain text with " +
                        "syntax = \"kotlin\"; write the call as \${ name(...) }",
                )
            }
            if (!text.startsWith("\${", i)) {
                i++
                continue
            }
            val parsed = Parser(text, offset, i).parse()
            sb.append(text, pos, i)
            when (parsed) {
                is Parsed.Literal -> {
                    sb.append(parsed.text)
                }
                is Parsed.Shortcode -> {
                    val ordinal = calls.size
                    val token = "${Shortcodes.Prefix}-s$ordinal-${Shortcodes.Suffix}"
                    calls[token] = parsed.call.copy(ordinal = ordinal)
                    sb.append(token)
                }
            }
            i = parsed.end
            pos = i
        }
        sb.append(text, pos, text.length)
        return ExtractedContent(sb.toString(), calls)
    }

    private fun location(at: Int): String {
        var line = firstLine
        var column = 1
        for (k in 0 until minOf(at, source.length)) {
            if (source[k] == '\n') {
                line++
                column = 1
            } else {
                column++
            }
        }
        return "$file:$line:$column"
    }

    private sealed interface Parsed {
        val end: Int

        data class Literal(val text: String, override val end: Int) : Parsed

        data class Shortcode(val call: ShortcodeCall, override val end: Int) : Parsed
    }

    /** Parses the statement that starts with `${` at [start] in [text]. */
    @Suppress("TooManyFunctions")
    private inner class Parser(private val text: String, private val offset: Int, private val start: Int) {
        private var i = start + 2

        fun parse(): Parsed {
            skipSpace()
            if (peek() == '"') {
                val value = string()
                skipSpace()
                expect('}', "expected '}' after the string")
                return Parsed.Literal(value, i)
            }
            val name = name()
            skipSpace()
            expect('(', OnlyCalls)
            val (positional, named) = arguments()
            skipSpace()
            var inner: String? = null
            var innerOffset = 0
            if (peek() == '{') {
                i++
                val (body, bodyStart) = body()
                inner = body
                innerOffset = offset + bodyStart
                skipSpace()
            }
            expect('}', "expected '}' to close the shortcode call")
            return Parsed.Shortcode(ShortcodeCall(name, positional, named, inner, 0, innerOffset), i)
        }

        private fun name(): String {
            if (peek() == '`') {
                val close = text.indexOf('`', i + 1)
                if (close < 0 || '\n' in text.substring(i, close)) {
                    fail("a name in backticks is not closed")
                }
                return text.substring(i + 1, close).also { i = close + 1 }
            }
            val begin = i
            while (isNameChar(peek())) {
                i++
            }
            if (i == begin || text[begin].isDigit()) {
                i = begin
                fail(OnlyCalls)
            }
            return text.substring(begin, i)
        }

        private fun arguments(): Pair<List<Any?>, Map<String, Any?>> {
            val positional = mutableListOf<Any?>()
            val named = LinkedHashMap<String, Any?>()
            skipSpace()
            if (peek() == ')') {
                i++
                return positional to named
            }
            while (true) {
                skipSpace()
                val key = argumentName()
                val value = value()
                if (key != null) {
                    named[key] = value
                } else {
                    positional += value
                }
                if (positional.isNotEmpty() && named.isNotEmpty()) {
                    fail("arguments must be all positional or all named")
                }
                skipSpace()
                when (peek()) {
                    ',' -> {
                        i++
                    }
                    ')' -> {
                        i++
                        return positional to named
                    }
                    else -> {
                        fail("expected ',' or ')' in the arguments")
                    }
                }
            }
        }

        /** Reads `name =` and returns the name, or returns null and reads nothing when there is none. */
        private fun argumentName(): String? {
            val begin = i
            while (isNameChar(peek())) {
                i++
            }
            val key = text.substring(begin, i).takeIf { it.isNotEmpty() && !it[0].isDigit() }
            skipSpace()
            val assigned = key != null && peek() == '=' && text.getOrNull(i + 1) != '='
            if (assigned) {
                i++
                skipSpace()
            } else {
                i = begin
            }
            return key.takeIf { assigned }
        }

        private fun value(): Any? {
            if (peek() == '"') {
                return string()
            }
            val begin = i
            while (peek()?.let { it.isLetterOrDigit() || it in "+-._" } == true) {
                i++
            }
            val raw = text.substring(begin, i)
            return when {
                raw == "true" -> {
                    true
                }
                raw == "false" -> {
                    false
                }
                raw.toLongOrNull() != null -> {
                    raw.toLong()
                }
                raw.toDoubleOrNull() != null -> {
                    raw.toDouble()
                }
                else -> {
                    i = begin
                    fail("an argument must be a string, number or boolean literal")
                }
            }
        }

        /** Reads a string literal with Kotlin's escapes. */
        private fun string(): String {
            val open = i
            i++
            val sb = StringBuilder()
            while (i < text.length && text[i] != '"') {
                val c = text[i]
                if (c == '\n') {
                    break
                }
                if (c == '\\' && i + 1 < text.length) {
                    i++
                    sb.append(escape())
                } else {
                    sb.append(c)
                }
                i++
            }
            if (peek() != '"') {
                i = open
                fail("a string is not closed")
            }
            i++
            return sb.toString()
        }

        private fun escape(): String = when (val e = text[i]) {
            'n' -> {
                "\n"
            }
            't' -> {
                "\t"
            }
            'r' -> {
                "\r"
            }
            'b' -> {
                "\b"
            }
            'u' -> {
                val hex = text.substring(i + 1, minOf(i + UnicodeEscapeEnd, text.length))
                val code = hex.takeIf { it.length == UnicodeEscapeEnd - 1 }?.toIntOrNull(HexRadix)
                    ?: fail("a \\u escape needs four hexadecimal digits")
                i += UnicodeEscapeEnd - 1
                code.toChar().toString()
            }
            '"', '\\', '$', '\'' -> {
                e.toString()
            }
            else -> {
                fail("unknown escape '\\$e'")
            }
        }

        /**
         * Reads a body up to its closing brace. Braces inside it must balance; statements and code inside it are
         * skipped as a whole. A line break right after `{` and before `}` is not part of the body.
         */
        private fun body(): Pair<String, Int> {
            val open = i - 1
            var begin = i
            var depth = 0
            val code = CodeRanges.of(text)
            while (true) {
                if (i >= text.length) {
                    i = open
                    fail("the body of this call is never closed")
                }
                val inCode = code.at(i)
                when {
                    inCode != null -> {
                        i = inCode.last + 1
                    }
                    text.startsWith("\${", i) -> {
                        i = Parser(text, offset, i).parse().end
                    }
                    text[i] == '{' -> {
                        depth++
                        i++
                    }
                    text[i] == '}' && depth > 0 -> {
                        depth--
                        i++
                    }
                    text[i] == '}' -> {
                        break
                    }
                    else -> {
                        i++
                    }
                }
            }
            var end = i
            i++
            val afterOpen = Regex("^[ \\t]*\\n").find(text.substring(begin, end))
            if (afterOpen != null) {
                begin += afterOpen.value.length
            }
            val beforeClose = Regex("\\n[ \\t]*$").find(text.substring(begin, end))
            if (beforeClose != null) {
                end = begin + beforeClose.range.first
            }
            // Keep `i` after the closing brace so that the caller can read the `}` of the statement.
            return text.substring(begin, end) to begin
        }

        private fun peek(): Char? = text.getOrNull(i)

        private fun isNameChar(c: Char?): Boolean = c != null && (c.isLetterOrDigit() || c == '_')

        private fun skipSpace() {
            while (i < text.length && text[i].isWhitespace()) {
                i++
            }
        }

        private fun expect(c: Char, message: String) {
            if (peek() != c) {
                fail(message)
            }
            i++
        }

        private fun fail(message: String): Nothing = throw TemplateException("${location(offset + i)}: $message")
    }

    private companion object {
        const val OnlyCalls =
            """only shortcode calls such as ${'$'}{ gist("user", "id") } and string literals are allowed in content"""
        const val LegacyOpen = 3
        const val UnicodeEscapeEnd = 5
        const val HexRadix = 16
    }
}

/** Finds fenced and indented code blocks, line by line. */
private class BlockScanner(private val text: String) {
    private val ranges = mutableListOf<IntRange>()
    private var fence: String? = null
    private var fenceStart = 0
    private var previousBlank = true
    private var previousIndented = false

    fun scan(): List<IntRange> {
        for ((start, line) in CodeRanges.lines(text)) {
            val open = fence
            if (open != null) {
                if (CodeRanges.closesFence(line, open)) {
                    ranges += fenceStart until lineEnd(start, line)
                    fence = null
                }
            } else {
                proseLine(start, line)
            }
        }
        if (fence != null) {
            ranges += fenceStart until text.length
        }
        return ranges
    }

    private fun proseLine(start: Int, line: String) {
        val open = CodeRanges.fenceOpen(line)
        if (open != null) {
            fence = open
            fenceStart = start
            previousBlank = false
            previousIndented = false
            return
        }
        val blank = line.isBlank()
        val indented = !blank && CodeRanges.isIndented(line) && (previousBlank || previousIndented)
        if (indented) {
            ranges += start until lineEnd(start, line)
        }
        previousBlank = blank
        previousIndented = indented || previousIndented && blank
    }

    private fun lineEnd(start: Int, line: String): Int = minOf(start + line.length + 1, text.length)
}

/** The parts of Markdown text that are code, where nothing is interpreted. */
internal class CodeRanges private constructor(private val ranges: List<IntRange>) {
    /** The code range containing [index], or null. */
    fun at(index: Int): IntRange? = ranges.firstOrNull { index in it }

    companion object {
        private val FenceOpen = Regex("""^ {0,3}(`{3,}|~{3,})(.*)$""")
        private const val IndentWidth = 4

        fun of(text: String): CodeRanges {
            val blocks = BlockScanner(text).scan()
            return CodeRanges((blocks + codeSpans(text, blocks)).sortedBy { it.first })
        }

        /** The fence a line opens, or null. A backtick fence cannot have a backtick in its info string. */
        fun fenceOpen(line: String): String? {
            val open = FenceOpen.find(line) ?: return null
            val marks = open.groupValues[1]
            return marks.takeIf { it[0] != '`' || '`' !in open.groupValues[2] }
        }

        fun lines(text: String): List<Pair<Int, String>> {
            val result = mutableListOf<Pair<Int, String>>()
            var start = 0
            while (start <= text.length) {
                val nl = text.indexOf('\n', start)
                val end = if (nl < 0) { text.length } else { nl }
                result += start to text.substring(start, end)
                if (nl < 0) {
                    break
                }
                start = nl + 1
            }
            return result
        }

        fun closesFence(line: String, fence: String): Boolean {
            val trimmed = line.trimEnd()
            val indent = trimmed.length - trimmed.trimStart(' ').length
            val marks = trimmed.trimStart(' ')
            return indent < IndentWidth && marks.length >= fence.length && marks.all { it == fence[0] }
        }

        fun isIndented(line: String): Boolean = line.startsWith("\t") || line.startsWith(" ".repeat(IndentWidth))

        /** Code spans outside [blocks]: a run of backticks up to the next run of the same length in its paragraph. */
        private fun codeSpans(text: String, blocks: List<IntRange>): List<IntRange> {
            val spans = mutableListOf<IntRange>()
            var i = 0
            while (i < text.length) {
                val block = blocks.firstOrNull { i in it }
                if (block != null) {
                    i = block.last + 1
                    continue
                }
                if (text[i] != '`') {
                    i++
                    continue
                }
                var run = i
                while (run < text.length && text[run] == '`') {
                    run++
                }
                val length = run - i
                val close = closingRun(text, run, length, blocks)
                if (close == null) {
                    i = run
                } else {
                    spans += i until close + length
                    i = close + length
                }
            }
            return spans
        }

        private fun closingRun(text: String, from: Int, length: Int, blocks: List<IntRange>): Int? {
            var j = from
            var found: Int? = null
            fun inParagraph(at: Int) = at < text.length && !text.startsWith("\n\n", at) && blocks.none { at in it }
            while (found == null && inParagraph(j)) {
                if (text[j] == '`') {
                    var run = j
                    while (run < text.length && text[run] == '`') {
                        run++
                    }
                    found = j.takeIf { run - j == length }
                    j = run
                } else {
                    j++
                }
            }
            return found
        }
    }
}
