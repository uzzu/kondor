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

/**
 * Hugo's attributes transformer: gives each heading without an `id` one made from its plain text, in document
 * order. A heading with no text gets none.
 */
internal object HugoAttributesTransformer : AstTransformer {
    override fun transform(node: Document, reader: Reader, pc: Context) {
        walk(node) { n, entering ->
            if (entering && n is Heading) {
                val id = n.attribute("id")
                if (id == null) {
                    val text = headingIdText(n, reader.source)
                    if (text.isNotEmpty()) {
                        n.setAttribute("id", pc.ids.generate(text, true))
                    }
                } else {
                    pc.ids.put(id as? String ?: "")
                }
            }
            WalkStatus.Continue
        }
    }

    /** Setext headings can have several lines; the last one makes the id. */
    private fun headingIdText(n: Heading, source: String): String = textPlain(n, source).substringAfterLast('\n')
}

/** Hugo's render.TextPlain: the text of a node's children, without markup. */
internal fun textPlain(n: Node, source: String): String {
    val buf = StringBuilder()
    for (c in n.children()) {
        textPlainTo(c, source, buf)
    }
    return resolveEntityNames(buf.toString())
}

private val HtmlTag = Regex("<[^>]*>")

private fun textPlainTo(c: Node, source: String, buf: StringBuilder) {
    when (c) {
        is RawHtml -> {
            val raw = buildString {
                for (i in 0 until c.segments.len) {
                    append(c.segments.at(i).value(source))
                }
            }
            buf.append(raw.replace(HtmlTag, "").trim())
        }
        is StringNode -> {
            buf.append(c.value)
        }
        is TextNode -> {
            buf.append(c.value(source))
            if (c.hardLineBreak || c.softLineBreak) {
                buf.append('\n')
            }
        }
        else -> {
            for (cc in c.children()) {
                textPlainTo(cc, source, buf)
            }
        }
    }
}
