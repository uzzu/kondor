package co.uzzu.kondor.template.html

import co.uzzu.kondor.template.parse.Strings

internal object Css {
    private val Replacements = mapOf(
        '\u0000' to "\\0",
        '\t' to "\\9",
        '\n' to "\\a",
        '\u000c' to "\\c",
        '\r' to "\\d",
        '"' to "\\22",
        '&' to "\\26",
        '\'' to "\\27",
        '(' to "\\28",
        ')' to "\\29",
        '+' to "\\2b",
        '/' to "\\2f",
        ':' to "\\3a",
        ';' to "\\3b",
        '<' to "\\3c",
        '>' to "\\3e",
        '\\' to "\\\\",
        '{' to "\\7b",
        '}' to "\\7d",
    )

    private const val NonAsciiLow = 0x80
    private const val NonAsciiHigh = 0xd7ff
    private const val PrivateLow = 0xe000
    private const val PrivateHigh = 0xfffd
    private const val SupplementaryLow = 0x10000
    private const val SupplementaryHigh = 0x10ffff
    private const val MaxHexEscape = 7
    private const val HexRadix = 16
    private const val MaxRune = 0x10ffff
    private const val RuneSelf = 0x80

    @Suppress("ReturnCount")
    fun endsWithCssKeyword(b: String, kw: String): Boolean {
        val i = b.length - kw.length
        if (i < 0) {
            return false
        }
        if (i != 0 && isCssNmchar(b[i - 1].code)) {
            return false
        }
        return b.substring(i).lowercase() == kw
    }

    fun isCssNmchar(r: Int): Boolean = r in 'a'.code..'z'.code || r in 'A'.code..'Z'.code || r in '0'.code..'9'.code ||
        r == '-'.code || r == '_'.code || r in NonAsciiLow..NonAsciiHigh || r in PrivateLow..PrivateHigh ||
        r in SupplementaryLow..SupplementaryHigh

    /** Decodes CSS escapes such as `\26` and `\"`. */
    @Suppress("ComplexCondition")
    fun decodeCss(input: String): String {
        if (!input.contains('\\')) {
            return input
        }
        val b = StringBuilder()
        var s = input
        while (s.isNotEmpty()) {
            var i = s.indexOf('\\')
            if (i == -1) {
                i = s.length
            }
            b.append(s, 0, i)
            s = s.substring(i)
            if (s.length < 2) {
                break
            }
            if (isHex(s[1])) {
                var j = 2
                while (j < s.length && j < MaxHexEscape && isHex(s[j])) {
                    j++
                }
                var r = s.substring(1, j).toInt(HexRadix)
                if (r > MaxRune) {
                    r /= HexRadix
                    j--
                }
                Strings.appendCodePoint(b, r)
                s = skipCssSpace(s.substring(j))
            } else {
                val n = if (s[1].isHighSurrogate() && s.length > 2) { 2 } else { 1 }
                b.append(s, 1, 1 + n)
                s = s.substring(1 + n)
            }
        }
        return b.toString()
    }

    fun isHex(c: Char): Boolean = c in '0'..'9' || c in 'a'..'f' || c in 'A'..'F'

    private fun skipCssSpace(c: String): String {
        if (c.isEmpty()) {
            return c
        }
        return when (c[0]) {
            '\t', '\n', '\u000c', ' ' -> {
                c.substring(1)
            }
            '\r' -> {
                if (c.length >= 2 && c[1] == '\n') { c.substring(2) } else c.substring(1)
            }
            else -> {
                c
            }
        }
    }

    fun isCssSpace(b: Char): Boolean = b in "\t\n\u000c\r "

    @Suppress("ComplexCondition")
    fun cssEscaper(args: List<Any?>): String {
        val s = Content.stringify(args).first
        val b = StringBuilder()
        var written = 0
        for (i in s.indices) {
            val repl = Replacements[s[i]] ?: continue
            b.append(s, written, i).append(repl)
            written = i + 1
            if (repl != "\\\\" && (written == s.length || isHex(s[written]) || isCssSpace(s[written]))) {
                b.append(' ')
            }
        }
        if (written == 0) {
            return s
        }
        return b.append(s, written, s.length).toString()
    }

    @Suppress("ReturnCount")
    fun cssValueFilter(args: List<Any?>): String {
        val (s, t) = Content.stringify(args)
        if (t == ContentType.Css) {
            return s
        }
        val b = decodeCss(s)
        val id = StringBuilder()
        for (i in b.indices) {
            val c = b[i]
            when {
                c in "\u0000\"'()/;@[\\]`{}<>" -> {
                    return FilterFailsafe
                }
                c == '-' -> {
                    if (i != 0 && b[i - 1] == '-') { return FilterFailsafe }
                }
                c.code < RuneSelf && isCssNmchar(c.code) -> {
                    id.append(c)
                }
            }
        }
        val lower = id.toString().lowercase()
        if (lower.contains("expression") || lower.contains("mozbinding")) {
            return FilterFailsafe
        }
        return b
    }
}

internal const val FilterFailsafe = "ZgotmplZ"
