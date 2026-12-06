// Ported from goldmark; detekt's size and style rules are relaxed so that the code can follow the original line by line.
@file:Suppress(
    "ReturnCount",
    "CyclomaticComplexMethod",
    "NestedBlockDepth",
    "ComplexCondition",
    "MagicNumber",
    "UnnecessaryParentheses",
    "LoopWithTooManyJumpStatements",
    "UnconditionalJumpStatementInLoop",
)

package co.uzzu.kondor.markup.kondormark

// Character helpers from goldmark's util package. Tables indexed by byte become checks on chars:
// a char of U+0080 or above behaves like a non-ASCII byte, a code point like a rune.

internal const val TabSize = 4

private const val Punctuation = "!\"#$%&'()*+,-./:;<=>?@[\\]^_`{|}~"
private const val UrlSafe = "!#$&'()*+,-./0123456789:;=?@ABCDEFGHIJKLMNOPQRSTUVWXYZ_abcdefghijklmnopqrstuvwxyz~"
private const val EmailLocal = "!#$%&'*+-./0123456789=?ABCDEFGHIJKLMNOPQRSTUVWXYZ^_`abcdefghijklmnopqrstuvwxyz{|}~"
private const val Spaces = " \t\n\u000b\u000c\r"

internal fun isSpace(c: Char): Boolean = c == ' ' || c == '\t' || c == '\n' || c == '\r'

internal fun isPunct(c: Char): Boolean = c < '\u0080' && Punctuation.indexOf(c) >= 0

internal fun isNumeric(c: Char): Boolean = c in '0'..'9'

internal fun isHexDecimal(c: Char): Boolean = c in '0'..'9' || c in 'a'..'f' || c in 'A'..'F'

internal fun isAlphaNumeric(c: Char): Boolean = c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9'

internal fun isBlank(s: CharSequence): Boolean = s.all { isSpace(it) }

internal fun tabWidth(currentPos: Int): Int = TabSize - currentPos % TabSize

/** The code point at [pos], stepping back from the second half of a surrogate pair. */
internal fun toRune(s: CharSequence, pos: Int): Int {
    val c = s[pos]
    if (c.isHighSurrogate() && pos + 1 < s.length && s[pos + 1].isLowSurrogate()) {
        return toCodePoint(c, s[pos + 1])
    }
    if (c.isLowSurrogate() && pos > 0 && s[pos - 1].isHighSurrogate()) {
        return toCodePoint(s[pos - 1], c)
    }
    return c.code
}

internal fun toCodePoint(high: Char, low: Char): Int = ((high.code - 0xD800) shl 10) + (low.code - 0xDC00) + 0x10000

internal fun StringBuilder.appendCodePoint(cp: Int): StringBuilder {
    if (cp < 0x10000) {
        append(cp.toChar())
    } else {
        val v = cp - 0x10000
        append((0xD800 + (v shr 10)).toChar())
        append((0xDC00 + (v and 0x3FF)).toChar())
    }
    return this
}

internal fun codePointToString(cp: Int): String = StringBuilder().appendCodePoint(cp).toString()

/** Length of [s] in UTF-8, for the limits goldmark counts in bytes. */
internal fun utf8Length(s: CharSequence): Int {
    var n = 0
    var i = 0
    while (i < s.length) {
        val c = s[i]
        n += when {
            c.code < 0x80 -> { 1 }
            c.code < 0x800 -> { 2 }
            c.isHighSurrogate() && i + 1 < s.length && s[i + 1].isLowSurrogate() -> {
                i++
                4
            }
            else -> { 3 }
        }
        i++
    }
    return n
}

private fun category(cp: Int): CharCategory? = if (cp < 0x10000) { cp.toChar().category } else { null }

/** Go's unicode.IsPunct. */
internal fun isUnicodePunct(cp: Int): Boolean = when (category(cp)) {
    CharCategory.CONNECTOR_PUNCTUATION, CharCategory.DASH_PUNCTUATION, CharCategory.START_PUNCTUATION,
    CharCategory.END_PUNCTUATION, CharCategory.INITIAL_QUOTE_PUNCTUATION, CharCategory.FINAL_QUOTE_PUNCTUATION,
    CharCategory.OTHER_PUNCTUATION,
    -> { true }
    else -> { false }
}

/** Go's unicode.IsSymbol. Outside the BMP, only the emoji and pictograph blocks are known. */
internal fun isUnicodeSymbol(cp: Int): Boolean = when (category(cp)) {
    CharCategory.MATH_SYMBOL, CharCategory.CURRENCY_SYMBOL, CharCategory.MODIFIER_SYMBOL, CharCategory.OTHER_SYMBOL -> { true }
    null -> { cp in 0x1F000..0x1FBFF }
    else -> { false }
}

/** Go's unicode.IsSpace. */
internal fun isUnicodeSpace(cp: Int): Boolean = when (cp) {
    '\t'.code, '\n'.code, 0x0B, 0x0C, '\r'.code, ' '.code, 0x85, 0xA0 -> { true }
    else -> {
        when (category(cp)) {
            CharCategory.SPACE_SEPARATOR, CharCategory.LINE_SEPARATOR, CharCategory.PARAGRAPH_SEPARATOR -> { true }
            else -> { false }
        }
    }
}

internal fun isUnicodeLetter(cp: Int): Boolean = cp < 0x10000 && cp.toChar().isLetter()

internal fun isUnicodeDigit(cp: Int): Boolean = cp < 0x10000 && cp.toChar().isDigit()

internal fun isPunctRune(cp: Int): Boolean = isUnicodeSymbol(cp) || isUnicodePunct(cp)

internal fun isSpaceRune(cp: Int): Boolean = (cp <= 256 && isSpace(cp.toChar())) || isUnicodeSpace(cp)

internal fun trimLeftSpaceLength(s: CharSequence, from: Int = 0, to: Int = s.length): Int {
    var i = from
    while (i < to && isSpace(s[i])) {
        i++
    }
    return i - from
}

internal fun trimRightSpaceLength(s: CharSequence, from: Int = 0, to: Int = s.length): Int {
    var i = to - 1
    while (i >= from && isSpace(s[i])) {
        i--
    }
    return to - 1 - i
}

internal fun trimLeftLength(s: CharSequence, chars: String): Int {
    var i = 0
    while (i < s.length && chars.indexOf(s[i]) >= 0) {
        i++
    }
    return i
}

internal fun trimRightChars(s: String, chars: String): String {
    var i = s.length - 1
    while (i >= 0 && chars.indexOf(s[i]) >= 0) {
        i--
    }
    return s.substring(0, i + 1)
}

/** Trims spaces as goldmark's util.TrimLeftSpace / TrimRightSpace do, including `\v` and `\f`. */
internal fun trimSpaces(s: String): String = trimRightChars(s.substring(trimLeftLength(s, Spaces)), Spaces)

internal data class IndentPosition(val pos: Int, val padding: Int)

internal fun indentPosition(bs: String, currentPos: Int, width: Int): IndentPosition =
    indentPositionPadding(bs, currentPos, 0, width)

internal fun indentPositionPadding(bs: String, currentPos: Int, paddingv: Int, width: Int): IndentPosition {
    if (width == 0) {
        return IndentPosition(0, paddingv)
    }
    var w = 0
    var i = 0
    var p = paddingv
    while (i < bs.length) {
        if (p > 0) {
            p--
            w++
        } else if (bs[i] == '\t' && w < width) {
            w += tabWidth(currentPos + w)
        } else if (bs[i] == ' ' && w < width) {
            w++
        } else {
            break
        }
        i++
    }
    if (w >= width) {
        return IndentPosition(i - paddingv, w - width)
    }
    return IndentPosition(-1, -1)
}

internal data class IndentWidth(val width: Int, val pos: Int)

internal fun indentWidth(bs: CharSequence, currentPos: Int, from: Int = 0): IndentWidth {
    var width = 0
    var pos = 0
    var i = from
    while (i < bs.length) {
        val b = bs[i]
        if (b == ' ') {
            width++
            pos++
        } else if (b == '\t') {
            width += tabWidth(currentPos + width)
            pos++
        } else {
            break
        }
        i++
    }
    return IndentWidth(width, pos)
}

internal fun firstNonSpacePosition(bs: String): Int {
    for (i in bs.indices) {
        val c = bs[i]
        if (c == ' ' || c == '\t') {
            continue
        }
        if (c == '\n') {
            return -1
        }
        return i
    }
    return -1
}

/** goldmark's util.FindClosure on [bs] from [from]; the result is relative to [from]. */
internal fun findClosure(bs: String, from: Int, opener: Char, closure: Char): Int {
    var i = from
    var opened = 1
    while (i < bs.length) {
        val c = bs[i]
        if (c == '\\' && i < bs.length - 1 && isPunct(bs[i + 1])) {
            i += 2
            continue
        }
        if (c == closure) {
            opened--
            if (opened == 0) {
                return i - from
            }
        } else if (c == opener) {
            return -1
        }
        i++
    }
    return -1
}

internal fun isEscapedPunctuation(s: CharSequence, i: Int): Boolean = s[i] == '\\' && i < s.length - 1 && isPunct(s[i + 1])

private inline fun readWhile(s: String, start: Int, pred: (Char) -> Boolean): Int {
    var j = start
    while (j < s.length && pred(s[j])) {
        j++
    }
    return j
}

/** Applies Unicode full case folding, as goldmark does for link labels. */
internal fun caseFold(v: String): String {
    val sb = StringBuilder(v.length)
    var i = 0
    while (i < v.length) {
        val c = v[i]
        if (c.code < 0xb5) {
            sb.append(if (c in 'A'..'Z') { c + 32 } else { c })
            i++
            continue
        }
        val cp = toRune(v, i)
        val n = if (cp >= 0x10000) { 2 } else { 1 }
        val folded = CaseFoldings[cp]
        if (folded == null) {
            sb.appendRange(v, i, i + n)
        } else {
            sb.append(folded)
        }
        i += n
    }
    return sb.toString()
}

private fun replaceSpaces(source: String, repl: Char): String {
    val sb = StringBuilder(source.length)
    var inSpace = false
    for (c in source) {
        if (isSpace(c)) {
            inSpace = true
            continue
        }
        if (inSpace) {
            sb.append(repl)
            inSpace = false
        }
        sb.append(c)
    }
    if (inSpace) {
        sb.append(repl)
    }
    return sb.toString()
}

internal fun toLinkReference(v: String): String = replaceSpaces(caseFold(trimSpaces(v)), ' ')

internal fun escapeHtmlChar(c: Char): String? = when (c) {
    '"' -> { "&quot;" }
    '&' -> { "&amp;" }
    '<' -> { "&lt;" }
    '>' -> { "&gt;" }
    else -> { null }
}

internal fun escapeHtml(v: String): String {
    if (v.all { escapeHtmlChar(it) == null }) {
        return v
    }
    val sb = StringBuilder(v.length + 16)
    for (c in v) {
        sb.append(escapeHtmlChar(c) ?: c)
    }
    return sb.toString()
}

internal fun unescapePunctuations(source: String): String {
    val sb = StringBuilder(source.length)
    var i = 0
    while (i < source.length) {
        val c = source[i]
        if (i < source.length - 1 && c == '\\' && isPunct(source[i + 1])) {
            sb.append(source[i + 1])
            i += 2
            continue
        }
        sb.append(c)
        i++
    }
    return sb.toString()
}

/** Go's utf8.ValidRune, with U+0000 replaced as goldmark's util.ToValidRune does. */
internal fun toValidRune(v: Long): Int =
    if (v == 0L || v > 0x10FFFF || v in 0xD800L..0xDFFFL || v < 0) { 0xFFFD } else { v.toInt() }

/** Go's strconv.ParseUint for a 32-bit value; a value out of range is the maximum, an invalid one is 0. */
internal fun parseUint32(s: String, base: Int): Long {
    var b = base
    var digits = s
    if (b == 0) {
        b = 10
        if (s.length > 1 && s[0] == '0') {
            b = 8
            digits = s.substring(1)
        }
    }
    var v = 0L
    for (c in digits) {
        val d = c.digitToIntOrNull(b) ?: return 0
        v = v * b + d
        if (v > 0xFFFFFFFFL) {
            return 0xFFFFFFFFL
        }
    }
    return v
}

private fun resolveNumericReferences(source: String): String {
    val sb = StringBuilder(source.length)
    var n = 0
    var i = 0
    while (i < source.length) {
        if (source[i] == '&') {
            val pos = i
            val next = i + 1
            if (next < source.length && source[next] == '#') {
                val nnext = next + 1
                if (nnext < source.length) {
                    val nc = source[nnext]
                    if (nc == 'x' || nc == 'X') {
                        val start = nnext + 1
                        val end = readWhile(source, start, ::isHexDecimal)
                        if (end > start && end < source.length && source[end] == ';') {
                            sb.appendRange(source, n, pos)
                            sb.appendCodePoint(toValidRune(parseUint32(source.substring(start, end), 16)))
                            n = end + 1
                            i = end + 1
                            continue
                        }
                    } else if (nc in '0'..'9') {
                        val start = nnext
                        val end = readWhile(source, start, ::isNumeric)
                        if (end > start && end < source.length && end - start < 8 && source[end] == ';') {
                            sb.appendRange(source, n, pos)
                            // goldmark parses with base 0, so a leading zero means octal.
                            sb.appendCodePoint(toValidRune(parseUint32(source.substring(start, end), 0)))
                            n = end + 1
                            i = end + 1
                            continue
                        }
                    }
                }
            }
            i = next
            continue
        }
        i++
    }
    sb.appendRange(source, n, source.length)
    return sb.toString()
}

internal fun resolveEntityNames(source: String): String {
    val sb = StringBuilder(source.length)
    var n = 0
    var i = 0
    while (i < source.length) {
        if (source[i] == '&') {
            val pos = i
            val next = i + 1
            if (!(next < source.length && source[next] == '#')) {
                val end = readWhile(source, next, ::isAlphaNumeric)
                if (end > next && end < source.length && source[end] == ';') {
                    val entity = Html5Entities[source.substring(next, end)]
                    if (entity != null) {
                        sb.appendRange(source, n, pos)
                        sb.append(entity)
                        n = end + 1
                        i = end + 1
                        continue
                    }
                }
            }
            i = next
            continue
        }
        i++
    }
    sb.appendRange(source, n, source.length)
    return sb.toString()
}

private const val Hex = "0123456789ABCDEF"

private fun StringBuilder.appendPercentEncoded(cp: Int) {
    val bytes = codePointToString(cp).encodeToByteArray()
    for (b in bytes) {
        val v = b.toInt() and 0xFF
        append('%').append(Hex[v shr 4]).append(Hex[v and 0xF])
    }
}

/** goldmark's util.URLEscape. */
internal fun urlEscape(value: String, resolveReference: Boolean): String {
    var v = value
    if (resolveReference) {
        v = resolveEntityNames(resolveNumericReferences(unescapePunctuations(v)))
    }
    val sb = StringBuilder(v.length + 16)
    var i = 0
    while (i < v.length) {
        val c = v[i]
        when {
            c < '\u0080' && UrlSafe.indexOf(c) >= 0 -> {
                sb.append(c)
                i++
            }
            // goldmark checks the first digit twice, so `%A` followed by anything is kept.
            c == '%' && i + 2 < v.length && isHexDecimal(v[i + 1]) -> {
                sb.appendRange(v, i, i + 3)
                i += 3
            }
            c == ' ' -> {
                sb.append("%20")
                i++
            }
            c.isLowSurrogate() -> { i++ }
            c < '\u0080' -> {
                // url.QueryEscape keeps letters, digits and `-_.~`; the rest of ASCII is in UrlSafe or escaped.
                if (c == '-' || c == '_' || c == '.' || c == '~') { sb.append(c) } else { sb.appendPercentEncoded(c.code) }
                i++
            }
            else -> {
                val cp = toRune(v, i)
                sb.appendPercentEncoded(cp)
                i += if (cp >= 0x10000) { 2 } else { 1 }
            }
        }
    }
    return sb.toString()
}

/** goldmark's util.FindURLIndex: the end of an absolute URI at the start of [b], or -1. */
internal fun findUrlIndex(b: String, from: Int): Int {
    fun isScheme(c: Char) = c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c == '+' || c == '-' || c == '.'
    fun isUrlChar(c: Char) = c >= '\u0080' || (c > ' ' && c != '<' && c != '>' && c.code != 0x7F)
    var i = from
    if (!(i < b.length && (b[i] in 'a'..'z' || b[i] in 'A'..'Z'))) {
        return -1
    }
    i++
    while (i < b.length && isScheme(b[i])) {
        i++
    }
    val n = i - from
    if (n == 1 || n > 33 || i >= b.length) {
        return -1
    }
    if (b[i] != ':') {
        return -1
    }
    i++
    while (i < b.length && isUrlChar(b[i])) {
        i++
    }
    return i - from
}

private val EmailDomain = Regex(
    "^[a-zA-Z0-9](?:[a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?(?:\\.[a-zA-Z0-9](?:[a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?)*",
)

/** goldmark's util.FindEmailIndex: the end of an email address at the start of [b], or -1. */
internal fun findEmailIndex(b: String, from: Int): Int {
    var i = from
    while (i < b.length && b[i] < '\u0080' && EmailLocal.indexOf(b[i]) >= 0) {
        i++
    }
    if (i == from) {
        return -1
    }
    if (i >= b.length || b[i] != '@') {
        return -1
    }
    i++
    if (i >= b.length) {
        return -1
    }
    val m = EmailDomain.find(b.substring(i)) ?: return -1
    return i + m.range.last + 1 - from
}

/** Decodes the generated tables: `key=hex,hex` entries separated by spaces. */
internal fun decodeTable(encoded: String): Map<String, String> = buildMap {
    for (entry in encoded.split(' ')) {
        if (entry.isEmpty()) {
            continue
        }
        val eq = entry.indexOf('=')
        val sb = StringBuilder()
        entry.substring(eq + 1).split(',').forEach { sb.appendCodePoint(it.toInt(16)) }
        put(entry.substring(0, eq), sb.toString())
    }
}
