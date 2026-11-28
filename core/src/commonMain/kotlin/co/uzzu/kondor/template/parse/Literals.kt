package co.uzzu.kondor.template.parse

/** Go string literal handling (`strconv.Unquote` and `strconv.Quote`). */
object Strings {
    private const val HexRadix = 16
    private const val OctRadix = 8
    private const val OctDigits = 3
    private const val MaxOctal = 255
    private const val Space = 0x20
    private const val Delete = 0x7f
    private const val HighSurrogateBase = 0xD800
    private const val LowSurrogateBase = 0xDC00
    private const val SupplementaryBase = 0x10000
    private const val SurrogateShift = 10
    private const val SurrogateMask = 0x3FF

    private val SimpleEscapes = mapOf(
        'a' to '\u0007',
        'b' to '\b',
        'f' to '\u000c',
        'n' to '\n',
        'r' to '\r',
        't' to '\t',
        'v' to '\u000b',
        '\\' to '\\',
    )

    /** Unquotes a Go interpreted ("...") or raw (`...`) string literal, or returns null when it is invalid. */
    fun unquote(literal: String): String? {
        if (literal.length < 2) {
            return null
        }
        val quote = literal.first()
        if (literal.last() != quote) {
            return null
        }
        val body = literal.substring(1, literal.length - 1)
        return when (quote) {
            '`' -> {
                if (body.contains('`')) { null } else body.replace("\r", "")
            }
            '"' -> {
                unescape(body, '"')
            }
            '\'' -> {
                unescape(body, '\'')?.takeIf { it.codePointCountCompat() == 1 }
            }
            else -> {
                null
            }
        }
    }

    @Suppress("CyclomaticComplexMethod", "ReturnCount", "MagicNumber")
    private fun unescape(body: String, quote: Char): String? {
        val sb = StringBuilder()
        var i = 0
        while (i < body.length) {
            val c = body[i]
            if (c == quote || c == '\n') {
                return null
            }
            if (c != '\\') {
                sb.append(c)
                i++
                continue
            }
            if (i + 1 >= body.length) {
                return null
            }
            val e = body[i + 1]
            i += 2
            val simple = SimpleEscapes[e]
            when {
                simple != null -> {
                    sb.append(simple)
                }
                e == quote -> {
                    sb.append(e)
                }
                e == 'x' || e == 'u' || e == 'U' -> {
                    val n = when (e) {
                        'x' -> {
                            2
                        }
                        'u' -> {
                            4
                        }
                        else -> {
                            8
                        }
                    }
                    val hex = body.substring(i, minOf(i + n, body.length))
                    if (hex.length != n) {
                        return null
                    }
                    val v = hex.toIntOrNull(HexRadix) ?: return null
                    if (e == 'x') { sb.append(v.toChar()) } else { appendCodePoint(sb, v) }
                    i += n
                }
                e in '0'..'7' -> {
                    val oct = body.substring(i - 1, minOf(i + 2, body.length))
                    val v = oct.toIntOrNull(OctRadix) ?: return null
                    if (oct.length != OctDigits || v > MaxOctal) {
                        return null
                    }
                    sb.append(v.toChar())
                    i += OctDigits - 1
                }
                else -> {
                    return null
                }
            }
        }
        return sb.toString()
    }

    /** Quotes a string the way Go's `strconv.Quote` (and `%q`) does. */
    fun quote(s: String): String {
        val sb = StringBuilder("\"")
        var i = 0
        while (i < s.length) {
            val cp = codePointAt(s, i)
            i += if (cp > Char.MAX_VALUE.code) { 2 } else { 1 }
            when {
                cp == '"'.code -> {
                    sb.append("\\\"")
                }
                cp == '\\'.code -> {
                    sb.append("\\\\")
                }
                cp == '\n'.code -> {
                    sb.append("\\n")
                }
                cp == '\t'.code -> {
                    sb.append("\\t")
                }
                cp == '\r'.code -> {
                    sb.append("\\r")
                }
                cp < Space || cp == Delete -> {
                    sb.append("\\x").append(cp.toString(HexRadix).padStart(2, '0'))
                }
                else -> {
                    appendCodePoint(sb, cp)
                }
            }
        }
        return sb.append('"').toString()
    }

    @Suppress("ComplexCondition")
    fun codePointAt(s: String, i: Int): Int {
        val c = s[i]
        if (c.isHighSurrogate() && i + 1 < s.length && s[i + 1].isLowSurrogate()) {
            return (c.code - HighSurrogateBase shl SurrogateShift) + (s[i + 1].code - LowSurrogateBase) + SupplementaryBase
        }
        return c.code
    }

    fun appendCodePoint(sb: StringBuilder, cp: Int) {
        if (cp < SupplementaryBase) {
            sb.append(cp.toChar())
        } else {
            val v = cp - SupplementaryBase
            sb.append((HighSurrogateBase + (v shr SurrogateShift)).toChar())
            sb.append((LowSurrogateBase + (v and SurrogateMask)).toChar())
        }
    }

    private fun String.codePointCountCompat(): Int {
        var n = 0
        var i = 0
        while (i < length) {
            i += if (this[i].isHighSurrogate() && i + 1 < length) { 2 } else { 1 }
            n++
        }
        return n
    }
}

/** Go number literal handling for template constants. */
object Numbers {
    private const val HexRadix = 16
    private const val OctRadix = 8
    private const val BinRadix = 2
    private const val DecRadix = 10

    @Suppress("ReturnCount")
    fun parse(token: Item): NumberNode? {
        val text = token.value
        if (token.type == ItemType.CharConstant) {
            val s = Strings.unquote(text) ?: return null
            val cp = Strings.codePointAt(s, 0)
            return NumberNode(token.pos, text, isInt = true, isFloat = true, cp.toLong(), cp.toDouble())
        }
        if (token.type == ItemType.Complex) {
            return null
        }
        val asInt = parseInt(text)
        if (asInt != null) {
            return NumberNode(token.pos, text, isInt = true, isFloat = true, asInt, asInt.toDouble())
        }
        val f = text.replace("_", "").toDoubleOrNull() ?: return null
        if (text.none { it in ".eEpP" }) {
            return null
        }
        val integral = f == f.toLong().toDouble()
        return NumberNode(token.pos, text, isInt = integral, isFloat = true, f.toLong(), f)
    }

    @Suppress("CyclomaticComplexMethod")
    private fun parseInt(text: String): Long? {
        var s = text.replace("_", "")
        var negative = false
        if (s.startsWith("+") || s.startsWith("-")) {
            negative = s[0] == '-'
            s = s.substring(1)
        }
        val (radix, digits) = when {
            s.startsWith("0x") || s.startsWith("0X") -> {
                HexRadix to s.substring(2)
            }
            s.startsWith("0o") || s.startsWith("0O") -> {
                OctRadix to s.substring(2)
            }
            s.startsWith("0b") || s.startsWith("0B") -> {
                BinRadix to s.substring(2)
            }
            s.length > 1 && s.startsWith("0") -> {
                OctRadix to s.substring(1)
            }
            else -> {
                DecRadix to s
            }
        }
        val v = digits.toLongOrNull(radix) ?: return null
        return if (negative) { -v } else { v }
    }

    /** True when a constant should become a float when passed as an untyped value. */
    fun isFloatConstant(n: NumberNode): Boolean {
        val t = n.text
        val hex = t.startsWith("0x") || t.startsWith("0X") || t.startsWith("-0x") || t.startsWith("+0x")
        val rune = t.startsWith("'")
        return n.isFloat && !hex && !rune && t.any { it in ".eEpP" }
    }
}
