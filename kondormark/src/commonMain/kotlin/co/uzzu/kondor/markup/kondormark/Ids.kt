package co.uzzu.kondor.markup.kondormark

/** Hugo's heading ID factory with the `github` ID type. */
internal class HugoIds : Ids {
    private val values = mutableSetOf<String>()

    override fun generate(value: String, isHeading: Boolean): String {
        val buf = StringBuilder(sanitizeAnchorName(value))
        if (buf.isEmpty()) {
            buf.append(if (isHeading) { "heading" } else { "id" })
        }
        if (buf.toString() in values) {
            buf.append('-')
            val pos = buf.length
            var i = 1
            while (true) {
                buf.append(i)
                if (buf.toString() !in values) {
                    break
                }
                buf.setLength(pos)
                i++
            }
        }
        val id = buf.toString()
        values.add(id)
        return id
    }

    override fun put(value: String) {
        values.add(value)
    }
}

private const val MinSupplementaryCodePoint = 0x10000

/** Hugo's sanitizeAnchorName for the `github` ID type. */
internal fun sanitizeAnchorName(value: String): String {
    val s = value.trim { it.isWhitespace() }
    val buf = StringBuilder(s.length)
    var i = 0
    while (i < s.length) {
        val cp = toRune(s, i)
        val size = if (cp >= MinSupplementaryCodePoint) { 2 } else { 1 }
        when {
            cp == '-'.code || cp == ' '.code -> { buf.append('-') }
            cp == '_'.code || isUnicodeLetter(cp) || isUnicodeDigit(cp) -> { buf.append(s[i].lowercaseChar()) }
        }
        i += size
    }
    return buf.toString()
}
