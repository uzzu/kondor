package co.uzzu.kondor.url

/** URL path helpers that follow Hugo's `urlize` / path sanitizing rules. */
object Urls {
    private val KeptPunctuation = setOf('.', '/', '\\', '_', '-', '#', '+', '~', ':')
    private val MarkCategories = setOf(
        CharCategory.NON_SPACING_MARK,
        CharCategory.COMBINING_SPACING_MARK,
        CharCategory.ENCLOSING_MARK,
    )
    private const val PercentEscapeLength = 3

    /**
     * Keeps letters, digits and a few punctuation characters, turns whitespace into `-`
     * and drops everything else. Percent-encoded bytes are kept as-is.
     */
    fun sanitize(s: String): String {
        val sb = StringBuilder()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            when {
                isKept(s, i) -> {
                    sb.append(c)
                }
                c.isHighSurrogate() && i + 1 < s.length -> {
                    sb.append(c).append(s[i + 1])
                    i++
                }
                c.isWhitespace() && sb.isNotEmpty() && sb.last() != '-' -> {
                    sb.append('-')
                }
            }
            i++
        }
        return sb.toString()
    }

    /** Hugo's `urlize`: sanitized and lowercased. Used for taxonomy terms and titles in URLs. */
    fun urlize(s: String): String = sanitize(s.trim()).lowercase()

    /**
     * The path segment of a taxonomy term, as the reference writes it: lowercased, every white space character becomes
     * `-` and nothing is collapsed or trimmed, so `fish & chips` is `fish--chips` where [urlize] gives `fish-chips`.
     */
    fun termKey(s: String): String {
        val sb = StringBuilder()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            when {
                isKept(s, i) -> {
                    sb.append(c)
                }
                c.isHighSurrogate() && i + 1 < s.length -> {
                    sb.append(c).append(s[i + 1])
                    i++
                }
                c.isWhitespace() -> {
                    sb.append('-')
                }
            }
            i++
        }
        return sb.toString().lowercase()
    }

    private fun isKept(s: String, i: Int): Boolean {
        val c = s[i]
        return c.isLetterOrDigit() || c in KeptPunctuation || c.category in MarkCategories || isPercentEscape(s, i)
    }

    private fun isPercentEscape(s: String, i: Int) =
        s[i] == '%' && i + PercentEscapeLength <= s.length && s[i + 1].isHex() && s[i + 2].isHex()

    private fun Char.isHex() = this in '0'..'9' || this in 'a'..'f' || this in 'A'..'F'
}
