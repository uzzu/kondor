package co.uzzu.kondor.render

/**
 * An approximation of the Unicode Collation Algorithm with the default (root/English) ordering, enough to
 * order titles: white space and punctuation first, then digits, Latin letters (accents and case are minor
 * differences), other scripts by code point, with hiragana and katakana treated alike.
 */
object Collation {
    /** Variable characters (white space, punctuation, symbols) in collation order. */
    private const val VariableOrder =
        "\t" + """ _-–—〜・,、;:：!！?？.…。·'‘’"“”«»(（)）[]{}「」『』【】§¶@*/\&#%`^°©®+<=>|~$£¥€"""

    private const val Latin1Letters = "ÀÁÂÃÄÅàáâãäåÇçÈÉÊËèéêëÌÍÎÏìíîïÑñÒÓÔÕÖØòóôõöøÙÚÛÜùúûüÝýÿ"
    private const val Latin1Bases = "AAAAAAaaaaaaCcEEEEeeeeIIIIiiiiNnOOOOOOooooooUUUUuuuuYyy"

    private const val VariableBase = 1_000L
    private const val UnknownVariableBase = 10_000L
    private const val DigitBase = 1_000_000L
    private const val LatinBase = 2_000_000L
    private const val OtherBase = 3_000_000L

    private const val FullwidthStart = 0xFF01
    private const val FullwidthEnd = 0xFF5E
    private const val FullwidthOffset = 0xFEE0
    private const val KatakanaStart = 0x30A1
    private const val KatakanaEnd = 0x30F6
    private const val KanaOffset = 0x60

    private data class Key(val primary: Long, val secondary: Int, val tertiary: Int)

    private fun key(c: Char): Key {
        var ch = c
        var tertiary = 0
        if (ch.code in FullwidthStart..FullwidthEnd && VariableOrder.indexOf(ch) < 0) {
            ch = (ch.code - FullwidthOffset).toChar()
            tertiary += 2
        }
        if (ch.code in KatakanaStart..KatakanaEnd) {
            ch = (ch.code - KanaOffset).toChar()
            tertiary += 1
        }
        val variable = VariableOrder.indexOf(ch)
        return when {
            variable >= 0 -> {
                Key(VariableBase + variable, 0, tertiary)
            }
            ch.isWhitespace() || isPunctuationOrSymbol(ch) -> {
                Key(UnknownVariableBase + ch.code, 0, tertiary)
            }
            ch.isDigit() -> {
                Key(DigitBase + ch.digitToInt(), 0, tertiary)
            }
            else -> {
                letterKey(ch, tertiary)
            }
        }
    }

    private fun letterKey(c: Char, caseAndWidth: Int): Key {
        var ch = c
        var tertiary = caseAndWidth
        var secondary = 0
        val accented = Latin1Letters.indexOf(ch)
        if (accented >= 0) {
            ch = Latin1Bases[accented]
            secondary = accented + 1
        }
        if (ch.isUpperCase()) {
            tertiary += 1
        }
        val lower = ch.lowercaseChar()
        return if (lower in 'a'..'z') {
            Key(LatinBase + (lower - 'a'), secondary, tertiary)
        } else {
            Key(OtherBase + lower.code, secondary, tertiary)
        }
    }

    private fun isPunctuationOrSymbol(c: Char): Boolean = when (c.category) {
        CharCategory.CONNECTOR_PUNCTUATION, CharCategory.DASH_PUNCTUATION, CharCategory.START_PUNCTUATION,
        CharCategory.END_PUNCTUATION, CharCategory.INITIAL_QUOTE_PUNCTUATION, CharCategory.FINAL_QUOTE_PUNCTUATION,
        CharCategory.OTHER_PUNCTUATION, CharCategory.MATH_SYMBOL, CharCategory.CURRENCY_SYMBOL,
        CharCategory.MODIFIER_SYMBOL, CharCategory.OTHER_SYMBOL,
        -> {
            true
        }
        else -> {
            false
        }
    }

    fun compare(a: String, b: String): Int {
        val ka = a.map(::key)
        val kb = b.map(::key)
        return compareLevel(ka, kb) { it.primary }
            .takeIf { it != 0 } ?: compareLevel(ka, kb) { it.secondary.toLong() }
            .takeIf { it != 0 } ?: compareLevel(ka, kb) { it.tertiary.toLong() }
    }

    private inline fun compareLevel(a: List<Key>, b: List<Key>, weight: (Key) -> Long): Int {
        val n = minOf(a.size, b.size)
        for (i in 0 until n) {
            val c = weight(a[i]).compareTo(weight(b[i]))
            if (c != 0) {
                return c
            }
        }
        return a.size.compareTo(b.size)
    }
}
