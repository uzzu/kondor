package co.uzzu.kondor.template

/** Escaping functions of Go's text/template and net/url. */
object Escapes {
    private const val HtmlSpecial = "\"'&<>\u0000"
    private const val PathKept = "$&+,:=@"
    private const val Extra = 16
    private const val RuneSelf = 0x80
    private const val HexRadix = 16
    private const val ByteMask = 0xff

    fun htmlEscapeString(s: String): String {
        if (s.none { it in HtmlSpecial }) {
            return s
        }
        val sb = StringBuilder(s.length + Extra)
        for (c in s) {
            when (c) {
                '"' -> {
                    sb.append("&#34;")
                }
                '\'' -> {
                    sb.append("&#39;")
                }
                '&' -> {
                    sb.append("&amp;")
                }
                '<' -> {
                    sb.append("&lt;")
                }
                '>' -> {
                    sb.append("&gt;")
                }
                '\u0000' -> {
                    sb.append('�')
                }
                else -> {
                    sb.append(c)
                }
            }
        }
        return sb.toString()
    }

    @Suppress("CyclomaticComplexMethod")
    fun jsEscapeString(s: String): String {
        val sb = StringBuilder(s.length + Extra)
        for (c in s) {
            when {
                c == '\\' -> {
                    sb.append("\\\\")
                }
                c == '\'' -> {
                    sb.append("\\'")
                }
                c == '"' -> {
                    sb.append("\\\"")
                }
                c == '<' -> {
                    sb.append("\\u003C")
                }
                c == '>' -> {
                    sb.append("\\u003E")
                }
                c == '&' -> {
                    sb.append("\\u0026")
                }
                c == '=' -> {
                    sb.append("\\u003D")
                }
                c < ' ' -> {
                    sb.append("\\u").append(hex4(c.code))
                }
                c.code < RuneSelf -> {
                    sb.append(c)
                }
                c.isSurrogate() || isPrintable(c) -> {
                    sb.append(c)
                }
                else -> {
                    sb.append("\\u").append(hex4(c.code))
                }
            }
        }
        return sb.toString()
    }

    private fun isPrintable(c: Char): Boolean = !c.isISOControl() && c.category != CharCategory.UNASSIGNED &&
        c.category != CharCategory.FORMAT && c.category != CharCategory.LINE_SEPARATOR &&
        c.category != CharCategory.PARAGRAPH_SEPARATOR && (c == ' ' || !c.isWhitespace())

    @Suppress("MagicNumber")
    private fun hex4(code: Int): String = code.toString(HexRadix).uppercase().padStart(4, '0')

    /** Like Go's `url.QueryEscape`. */
    fun queryEscape(s: String): String = urlEscape(s, spaceAsPlus = true)

    /** Like Go's `url.PathEscape`. */
    fun pathEscape(s: String): String = urlEscape(s, spaceAsPlus = false)

    private fun urlEscape(s: String, spaceAsPlus: Boolean): String {
        val sb = StringBuilder()
        for (b in s.encodeToByteArray()) {
            val v = b.toInt() and ByteMask
            val c = v.toChar()
            when {
                v < RuneSelf && (c.isLetterOrDigit() || c in "-_.~") -> {
                    sb.append(c)
                }
                c == ' ' && spaceAsPlus -> {
                    sb.append('+')
                }
                !spaceAsPlus && c in PathKept -> {
                    sb.append(c)
                }
                else -> {
                    sb.append('%').append(v.toString(HexRadix).uppercase().padStart(2, '0'))
                }
            }
        }
        return sb.toString()
    }
}
