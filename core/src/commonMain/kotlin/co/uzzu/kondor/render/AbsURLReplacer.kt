package co.uzzu.kondor.render

/**
 * Makes root-relative URLs in `src`, `href`, `url`, `action` and `srcset` attributes absolute by prefixing [base].
 * Used on feeds, where links must be absolute. [xml] selects entity-encoded quotes, as found in escaped content.
 */
class AbsURLReplacer(private val base: String, xml: Boolean) {
    private val quotes = if (xml) { listOf("&#34;", "&#39;") } else { listOf("\"", "'") }

    private class Prefix(val text: String, val srcset: Boolean) {
        var disabled = false
        var nextPos = -1

        fun find(content: String, start: Int): Boolean {
            if (disabled) {
                return false
            }
            if (nextPos == -1) {
                val idx = content.indexOf(text, start)
                if (idx == -1) {
                    disabled = true
                    return false
                }
                nextPos = idx + text.length
            }
            return true
        }
    }

    private lateinit var content: String
    private val out = StringBuilder()
    private var pos = 0
    private var start = 0

    fun replace(input: String): String {
        content = input
        out.clear()
        pos = 0
        start = 0
        val prefixes = listOf(
            Prefix("src=", false),
            Prefix("href=", false),
            Prefix("url=", false),
            Prefix("action=", false),
            Prefix("srcset=", true),
        )
        while (pos < content.length) {
            // The prefix that occurs first wins.
            val match = prefixes.filter { it.find(content, pos) }.minByOrNull { it.nextPos }
            if (match == null) {
                pos = content.length
                break
            }
            pos = match.nextPos
            match.nextPos = -1
            if (match.srcset) { checkSrcset() } else { checkBase() }
        }
        if (pos > start) {
            emit()
        }
        return out.toString()
    }

    private fun emit() {
        out.append(content, start, pos)
        start = pos
    }

    private fun consumeQuote(): String? {
        for (q in quotes) {
            if (content.startsWith(q, pos)) {
                pos += q.length
                emit()
                return q
            }
        }
        return null
    }

    private fun isRootRelative(): Boolean =
        content.startsWith("/", pos) && pos + 1 < content.length && content[pos + 1] != '/'

    private fun checkBase() {
        consumeQuote()
        if (!isRootRelative()) {
            return
        }
        if (pos > start) {
            emit()
        }
        pos += 1
        out.append(base)
        start = pos
    }

    private fun checkSrcset() {
        val q = consumeQuote() ?: return
        if (!isRootRelative()) {
            return
        }
        val posEnd = content.indexOf(q, pos).let { if (it < 0) { -1 } else it - pos }
        if (posEnd < 0 || posEnd > MaxSrcsetLength) {
            return
        }
        if (pos > start) {
            emit()
        }
        val section = content.substring(pos, pos + posEnd + 1)
        val fields = section.split(Whitespace).filter { it.isNotEmpty() }
        fields.forEachIndexed { i, f ->
            if (f[0] == '/') {
                out.append(base).append(f, 1, f.length)
            } else {
                out.append(f)
            }
            if (i < fields.size - 1) {
                out.append(' ')
            }
        }
        pos += section.length
        start = pos
    }

    private companion object {
        const val MaxSrcsetLength = 2000
        val Whitespace = Regex("\\s+")
    }
}
