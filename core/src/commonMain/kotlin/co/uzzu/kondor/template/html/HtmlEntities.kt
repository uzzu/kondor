package co.uzzu.kondor.template.html

import co.uzzu.kondor.template.parse.Strings

/** HTML character reference decoding, like Go's `html.UnescapeString`, for the most common named references. */
object HtmlEntities {
    private val NamedCodes = listOf(
        "amp" to 38, "lt" to 60, "gt" to 62, "quot" to 34, "apos" to 39, "nbsp" to 160, "iexcl" to 161,
        "cent" to 162, "pound" to 163, "curren" to 164, "yen" to 165, "brvbar" to 166, "sect" to 167, "uml" to 168,
        "copy" to 169, "ordf" to 170, "laquo" to 171, "not" to 172, "shy" to 173, "reg" to 174, "macr" to 175,
        "deg" to 176, "plusmn" to 177, "sup2" to 178, "sup3" to 179, "acute" to 180, "micro" to 181, "para" to 182,
        "middot" to 183, "cedil" to 184, "sup1" to 185, "ordm" to 186, "raquo" to 187, "frac14" to 188,
        "frac12" to 189, "frac34" to 190, "iquest" to 191, "times" to 215, "divide" to 247, "ndash" to 8211,
        "mdash" to 8212, "lsquo" to 8216, "rsquo" to 8217, "sbquo" to 8218, "ldquo" to 8220, "rdquo" to 8221,
        "bdquo" to 8222, "dagger" to 8224, "Dagger" to 8225, "bull" to 8226, "hellip" to 8230, "permil" to 8240,
        "prime" to 8242, "Prime" to 8243, "lsaquo" to 8249, "rsaquo" to 8250, "euro" to 8364, "trade" to 8482,
        "larr" to 8592, "uarr" to 8593, "rarr" to 8594, "darr" to 8595, "harr" to 8596, "ensp" to 8194,
        "emsp" to 8195, "thinsp" to 8201, "zwnj" to 8204, "zwj" to 8205, "lrm" to 8206, "rlm" to 8207,
    )

    private val Named: Map<String, String> = NamedCodes.associate { (k, v) -> k to v.toChar().toString() }

    private val Windows1252 = intArrayOf(
        0x20AC, 0x0081, 0x201A, 0x0192, 0x201E, 0x2026, 0x2020, 0x2021,
        0x02C6, 0x2030, 0x0160, 0x2039, 0x0152, 0x008D, 0x017D, 0x008F,
        0x0090, 0x2018, 0x2019, 0x201C, 0x201D, 0x2022, 0x2013, 0x2014,
        0x02DC, 0x2122, 0x0161, 0x203A, 0x0153, 0x009D, 0x017E, 0x0178,
    )

    private const val HexRadix = 16
    private const val DecRadix = 10
    private const val Windows1252Start = 0x80L
    private const val SurrogateLow = 0xD800L
    private const val SurrogateHigh = 0xDFFFL
    private const val MaxRune = 0x10FFFFL
    private const val Replacement = 0xFFFDL

    fun unescape(s: String): String {
        if (!s.contains('&')) {
            return s
        }
        val b = StringBuilder()
        var i = 0
        while (i < s.length) {
            if (s[i] != '&') {
                b.append(s[i++])
                continue
            }
            val consumed = decodeAt(s, i, b)
            if (consumed == 0) {
                b.append('&')
                i++
            } else {
                i += consumed
            }
        }
        return b.toString()
    }

    @Suppress("ReturnCount")
    private fun decodeAt(s: String, at: Int, b: StringBuilder): Int {
        var i = at + 1
        if (i < s.length && s[i] == '#') {
            return decodeNumeric(s, at, b)
        }
        while (i < s.length && s[i].isLetterOrDigit()) {
            i++
        }
        val name = s.substring(at + 1, i)
        val value = Named[name] ?: return 0
        b.append(value)
        if (i < s.length && s[i] == ';') {
            i++
        }
        return i - at
    }

    @Suppress("ComplexCondition", "CyclomaticComplexMethod")
    private fun decodeNumeric(s: String, at: Int, b: StringBuilder): Int {
        var i = at + 2
        val hex = i < s.length && (s[i] == 'x' || s[i] == 'X')
        if (hex) {
            i++
        }
        val start = i
        while (i < s.length && if (hex) { Css.isHex(s[i]) } else { s[i].isDigit() }) {
            i++
        }
        if (i == start) {
            return 0
        }
        val digits = s.substring(start, i)
        var x = digits.toLongOrNull(if (hex) { HexRadix } else { DecRadix }) ?: Long.MAX_VALUE
        if (i < s.length && s[i] == ';') {
            i++
        }
        if (x in Windows1252Start until Windows1252Start + Windows1252.size) {
            x = Windows1252[(x - Windows1252Start).toInt()].toLong()
        } else if (x == 0L || x in SurrogateLow..SurrogateHigh || x > MaxRune) {
            x = Replacement
        }
        Strings.appendCodePoint(b, x.toInt())
        return i - at
    }
}
