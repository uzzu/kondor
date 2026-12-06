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

/** Renders a fenced code block; Hugo's default is its highlighter. */
fun interface CodeBlockRenderer {
    /** [code] ends with a newline unless it is empty; [lang] is empty without an info string. */
    fun render(code: String, lang: String, attributes: List<Attribute>): String
}

/** Hugo's output for a code block it does not highlight. */
val PlainCodeBlockRenderer = CodeBlockRenderer { code, lang, _ ->
    buildString {
        append("<pre tabindex=\"0\"><code")
        if (lang.isNotEmpty()) {
            val escaped = escapeGoHtml(lang)
            append(" class=\"language-").append(escaped).append('"')
            append(" data-lang=\"").append(escaped).append('"')
        }
        append('>')
        append(escapeGoHtml(code))
        append("</code></pre>")
    }
}

/** Go's html.EscapeString. */
internal fun escapeGoHtml(s: String): String = buildString(s.length) {
    for (c in s) {
        when (c) {
            '&' -> { append("&amp;") }
            '\'' -> { append("&#39;") }
            '<' -> { append("&lt;") }
            '>' -> { append("&gt;") }
            '"' -> { append("&#34;") }
            else -> { append(c) }
        }
    }
}

private val GlobalAttributes = setOf(
    "accesskey", "autocapitalize", "autofocus", "class", "contenteditable", "dir", "draggable", "enterkeyhint",
    "hidden", "id", "inert", "inputmode", "is", "itemid", "itemprop", "itemref", "itemscope", "itemtype", "lang",
    "part", "role", "slot", "spellcheck", "style", "tabindex", "title", "translate",
)
private val ImageAttributes = setOf(
    "align", "border", "crossorigin", "decoding", "height", "importance", "intrinsicsize", "ismap", "loading",
    "referrerpolicy", "sizes", "srcset", "usemap", "width",
)
private val ListItemAttributes = setOf("value")

/**
 * goldmark's HTML renderer, with the node renderers Hugo replaces (headings, links, images, code blocks,
 * blockquotes, tables) rendered the way Hugo renders them without render hooks.
 */
internal class HtmlRenderer(
    private val source: String,
    private val unsafe: Boolean,
    private val codeBlocks: CodeBlockRenderer,
    private val linkifyProtocol: String = "https",
    private val hooks: RenderHooks = RenderHooks(),
) {
    private val w = StringBuilder(source.length * 2)
    private val tables = ArrayDeque<TableData>()
    private val marks = ArrayDeque<Int>()

    private class TableData {
        val head = mutableListOf<MutableList<Pair<String, Alignment>>>()
        val body = mutableListOf<MutableList<Pair<String, Alignment>>>()
    }

    fun render(root: Node): String {
        walk(root) { n, entering -> renderNode(n, entering) }
        return w.toString()
    }

    private fun renderNode(n: Node, entering: Boolean): WalkStatus = when (n) {
        is Document -> { WalkStatus.Continue }
        is Heading -> { heading(n, entering) }
        is Blockquote -> {
            w.append(if (entering) { "<blockquote>\n" } else { "</blockquote>\n" })
            WalkStatus.Continue
        }
        is CodeBlock -> {
            if (entering) {
                w.append("<pre><code>")
                writeLines(n)
            } else {
                w.append("</code></pre>\n")
            }
            WalkStatus.Continue
        }
        is FencedCodeBlock -> { fencedCodeBlock(n, entering) }
        is HtmlBlock -> { htmlBlock(n, entering) }
        is ListNode -> { list(n, entering) }
        is ListItem -> {
            if (entering) {
                w.append("<li>")
                val fc = n.firstChild
                if (fc != null && fc !is TextBlock) {
                    w.append('\n')
                }
            } else {
                w.append("</li>\n")
            }
            WalkStatus.Continue
        }
        is Paragraph -> {
            w.append(if (entering) { "<p>" } else { "</p>\n" })
            WalkStatus.Continue
        }
        is TextBlock -> {
            if (!entering && n.nextSibling != null && n.firstChild != null) {
                w.append('\n')
            }
            WalkStatus.Continue
        }
        is ThematicBreak -> {
            if (entering) {
                w.append("<hr>\n")
            }
            WalkStatus.Continue
        }
        is AutoLink -> { autoLink(n, entering) }
        is CodeSpan -> { codeSpan(n, entering) }
        is Emphasis -> {
            val tag = if (n.level == 2) { "strong" } else { "em" }
            w.append(if (entering) { "<$tag>" } else { "</$tag>" })
            WalkStatus.Continue
        }
        is Image -> { image(n, entering) }
        is Link -> { link(n, entering) }
        is RawHtml -> {
            if (entering) {
                if (unsafe) {
                    for (i in 0 until n.segments.len) {
                        w.append(n.segments.at(i).value(source))
                    }
                } else if (!isHtmlComment(n.segments.at(0).value(source))) {
                    w.append("<!-- raw HTML omitted -->")
                }
            }
            WalkStatus.SkipChildren
        }
        is TextNode -> {
            if (entering) {
                text(n)
            }
            WalkStatus.Continue
        }
        is StringNode -> {
            if (entering) {
                string(n)
            }
            WalkStatus.Continue
        }
        is Strikethrough -> {
            w.append(if (entering) { "<del>" } else { "</del>" })
            WalkStatus.Continue
        }
        is TaskCheckBox -> {
            if (entering) {
                w.append("<input ")
                if (n.isChecked) {
                    w.append("""checked="" """)
                }
                w.append("""disabled="" type="checkbox"> """)
            }
            WalkStatus.Continue
        }
        is Table -> { table(entering) }
        is TableHeader, is TableRow -> {
            if (entering) {
                val t = tables.last()
                (if (n is TableHeader) { t.head } else { t.body }).add(mutableListOf())
            }
            WalkStatus.Continue
        }
        is TableCell -> { tableCell(n, entering) }
        is DefinitionList -> {
            w.append(if (entering) { "<dl>\n" } else { "</dl>\n" })
            WalkStatus.Continue
        }
        is DefinitionTerm -> {
            w.append(if (entering) { "<dt>" } else { "</dt>\n" })
            WalkStatus.Continue
        }
        is DefinitionDescription -> {
            if (entering) {
                w.append(if (n.isTight) { "<dd>" } else { "<dd>\n" })
            } else {
                w.append("</dd>\n")
            }
            WalkStatus.Continue
        }
        is FootnoteLink -> { footnoteLink(n, entering) }
        is FootnoteBacklink -> { footnoteBacklink(n, entering) }
        is Footnote -> {
            if (entering) {
                w.append("<li id=\"fn:").append(n.index).append('"')
                renderAttributes(n, ListItemAttributes)
                w.append(">\n")
            } else {
                w.append("</li>\n")
            }
            WalkStatus.Continue
        }
        is FootnoteList -> {
            if (entering) {
                w.append("""<div class="footnotes" role="doc-endnotes"""")
                renderAttributes(n, emptySet())
                w.append(">\n").append("<hr>\n").append("<ol>\n")
            } else {
                w.append("</ol>\n</div>\n")
            }
            WalkStatus.Continue
        }
        else -> { WalkStatus.Continue }
    }

    private fun writeLines(n: BlockNode) {
        for (i in 0 until n.lines.len) {
            rawWrite(n.lines.at(i).value(source))
        }
    }

    private fun heading(n: Heading, entering: Boolean): WalkStatus {
        if (entering) {
            w.append("<h").append(n.level)
            n.attributes?.forEach { attr ->
                if (!attr.name.lowercase().startsWith("on")) {
                    w.append(' ').append(attr.name).append("=\"")
                    when (val v = attr.value) {
                        is String -> { w.append(escapeHtml(v)) }
                        else -> { w.append(castToString(v)) }
                    }
                    w.append('"')
                }
            }
            w.append('>')
        } else {
            w.append("</h").append(n.level).append(">\n")
        }
        return WalkStatus.Continue
    }

    private fun fencedCodeBlock(n: FencedCodeBlock, entering: Boolean): WalkStatus {
        if (entering) {
            return WalkStatus.Continue
        }
        val lang = n.language(source)?.substringBefore('{').orEmpty()
        val code = buildString {
            for (i in 0 until n.lines.len) {
                append(n.lines.at(i).value(source))
            }
        }.trimEnd('\n', '\r')
        val info = n.info?.segment?.value(source)
        w.append(codeBlocks.render(if (code.isEmpty()) { code } else { code + "\n" }, lang, codeBlockAttributes(info)))
        return WalkStatus.Continue
    }

    private fun codeBlockAttributes(info: String?): List<Attribute> {
        if (info == null) {
            return emptyList()
        }
        val open = info.indexOf('{')
        val close = if (open < 0) { -1 } else info.indexOf('}', open)
        if (open < 0 || close < 0) {
            return emptyList()
        }
        return parseAttributes(SourceReader(info.substring(open, close + 1))) ?: throw IllegalArgumentException(
            "failed to parse Markdown attributes; you may need to quote the values",
        )
    }

    private fun htmlBlock(n: HtmlBlock, entering: Boolean): WalkStatus {
        if (entering) {
            if (unsafe) {
                for (i in 0 until n.lines.len) {
                    secureWrite(n.lines.at(i).value(source))
                }
            } else if (!isHtmlComment(n.lines.at(0).value(source))) {
                w.append("<!-- raw HTML omitted -->\n")
            }
        } else if (n.hasClosure) {
            if (unsafe) {
                secureWrite(n.closureLine.value(source))
            } else if (!isHtmlComment(n.lines.at(0).value(source))) {
                w.append("<!-- raw HTML omitted -->\n")
            }
        }
        return WalkStatus.Continue
    }

    /** Hugo leaves out HTML comments without a trace when raw HTML is not allowed. */
    private fun isHtmlComment(text: CharSequence): Boolean = text.length > 4 && text.startsWith("<!--")

    private fun list(n: ListNode, entering: Boolean): WalkStatus {
        val tag = if (n.isOrdered) { "ol" } else { "ul" }
        if (entering) {
            w.append('<').append(tag)
            if (n.isOrdered && n.start != 1) {
                w.append(" start=\"").append(n.start).append('"')
            }
            w.append(">\n")
        } else {
            w.append("</").append(tag).append(">\n")
        }
        return WalkStatus.Continue
    }

    private fun autoLink(n: AutoLink, entering: Boolean): WalkStatus {
        if (!entering) {
            return WalkStatus.Continue
        }
        var url = n.url(source)
        val protocol = n.protocol
        if (!protocol.isNullOrEmpty() && protocol != linkifyProtocol) {
            url = linkifyProtocol + url.substring(protocol.length)
        }
        val label = n.label(source)
        val mailto = n.autoLinkType == AutoLinkType.Email && !url.lowercase().startsWith("mailto:")
        val hook = hooks.link
        if (hook != null) {
            w.append(hook(LinkContext(if (mailto) { "mailto:$url" } else { url }, "", label, label)))
            return WalkStatus.Continue
        }
        w.append("<a href=\"")
        if (mailto) {
            w.append("mailto:")
        }
        w.append(escapeHtml(urlEscape(url, false)))
        w.append("\">")
        w.append(escapeHtml(label))
        w.append("</a>")
        return WalkStatus.Continue
    }

    private fun codeSpan(n: CodeSpan, entering: Boolean): WalkStatus {
        if (!entering) {
            w.append("</code>")
            return WalkStatus.Continue
        }
        w.append("<code>")
        for (c in n.children()) {
            val value = (c as TextNode).value(source)
            if (value.endsWith("\n")) {
                rawWrite(value.substring(0, value.length - 1))
                rawWrite(" ")
            } else {
                rawWrite(value)
            }
        }
        return WalkStatus.SkipChildren
    }

    private fun destination(d: String?): String {
        val v = d.orEmpty()
        return if (unsafe || !isDangerousUrl(v)) { escapeHtml(urlEscape(v, true)) } else { "" }
    }

    private fun image(n: Image, entering: Boolean): WalkStatus {
        val hook = hooks.image
        if (hook != null) {
            return hooked(entering) { text ->
                val plain = textPlain(n, source)
                hook(LinkContext(n.destination.orEmpty(), n.title.orEmpty(), text, plain, n.attributes.orEmpty()))
            }
        }
        if (!entering) {
            return WalkStatus.Continue
        }
        w.append("<img src=\"").append(destination(n.destination)).append("\" alt=\"")
        renderTexts(n)
        w.append('"')
        val title = n.title
        if (title != null) {
            w.append(" title=\"")
            write(title)
            w.append('"')
        }
        renderAttributes(n, ImageAttributes)
        w.append('>')
        return WalkStatus.SkipChildren
    }

    private fun link(n: Link, entering: Boolean): WalkStatus {
        val hook = hooks.link
        if (hook != null) {
            return hooked(entering) { text ->
                hook(LinkContext(n.destination.orEmpty(), n.title.orEmpty(), text, textPlain(n, source)))
            }
        }
        if (entering) {
            w.append("<a href=\"").append(destination(n.destination)).append('"')
            val title = n.title
            if (title != null) {
                w.append(" title=\"")
                write(title)
                w.append('"')
            }
            w.append('>')
        } else {
            w.append("</a>")
        }
        return WalkStatus.Continue
    }

    /** Renders the children of a node as usual, then replaces them with what [render] makes of their HTML. */
    private fun hooked(entering: Boolean, render: (String) -> String): WalkStatus {
        if (entering) {
            marks.addLast(w.length)
            return WalkStatus.Continue
        }
        val start = marks.removeLast()
        val text = w.substring(start)
        w.setLength(start)
        w.append(render(text))
        return WalkStatus.Continue
    }

    private fun text(n: TextNode) {
        val value = n.value(source)
        if (n.isRaw) {
            rawWrite(value)
            return
        }
        write(value)
        if (n.hardLineBreak) {
            w.append("<br>\n")
        } else if (n.softLineBreak) {
            w.append('\n')
        }
    }

    private fun string(n: StringNode) {
        when {
            n.isCode -> { w.append(n.value) }
            n.isRaw -> { rawWrite(n.value) }
            else -> { write(n.value) }
        }
    }

    private fun renderTexts(n: Node) {
        for (c in n.children()) {
            when (c) {
                is StringNode -> { string(c) }
                is TextNode -> { text(c) }
                else -> { renderTexts(c) }
            }
        }
    }

    private fun renderAttributes(n: Node, allowed: Set<String>) {
        n.attributes?.forEach { attr ->
            if (attr.name !in GlobalAttributes && attr.name !in allowed && !attr.name.startsWith("data-")) {
                return@forEach
            }
            w.append(' ').append(attr.name).append("=\"")
            w.append(escapeHtml(attr.value as? String ?: ""))
            w.append('"')
        }
    }

    private fun table(entering: Boolean): WalkStatus {
        if (entering) {
            tables.addLast(TableData())
            return WalkStatus.Continue
        }
        val t = tables.removeLast()
        w.append("<table>").append(indented(1)).append("<thead>")
        tableRows(t.head, "th")
        w.append(indented(1)).append("</thead>").append(indented(1)).append("<tbody>")
        tableRows(t.body, "td")
        w.append(indented(1)).append("</tbody>\n</table>\n")
        return WalkStatus.Continue
    }

    /** A line break and [tabs] tabs, as Hugo's table render hook indents its lines. */
    private fun indented(tabs: Int): String = "\n" + "\t".repeat(tabs)

    private fun tableRows(rows: List<List<Pair<String, Alignment>>>, tag: String) {
        for (row in rows) {
            w.append(indented(3)).append("<tr>")
            for ((text, alignment) in row) {
                w.append(indented(5)).append("<").append(tag)
                val align = when (alignment) {
                    Alignment.Left -> { "left" }
                    Alignment.Right -> { "right" }
                    Alignment.Center -> { "center" }
                    Alignment.None -> { null }
                }
                if (align != null) {
                    w.append(" style=\"text-align: ").append(align).append('"')
                }
                w.append('>').append(text).append("</").append(tag).append('>')
            }
            w.append(indented(3)).append("</tr>")
        }
    }

    private fun tableCell(n: TableCell, entering: Boolean): WalkStatus {
        if (entering) {
            marks.addLast(w.length)
            return WalkStatus.Continue
        }
        val start = marks.removeLast()
        val text = w.substring(start)
        w.setLength(start)
        val t = tables.last()
        val rows = if (n.parent is TableHeader) { t.head } else { t.body }
        rows.last().add(text to n.alignment)
        return WalkStatus.Continue
    }

    private fun footnoteLink(n: FootnoteLink, entering: Boolean): WalkStatus {
        if (entering) {
            w.append("<sup id=\"fnref")
            if (n.refIndex > 0) {
                w.append(n.refIndex)
            }
            w.append(':').append(n.index).append("\"><a href=\"#fn:").append(n.index)
            w.append("""" class="footnote-ref" role="doc-noteref">""").append(n.index).append("</a></sup>")
        }
        return WalkStatus.Continue
    }

    private fun footnoteBacklink(n: FootnoteBacklink, entering: Boolean): WalkStatus {
        if (entering) {
            w.append("&#160;<a href=\"#fnref")
            if (n.refIndex > 0) {
                w.append(n.refIndex)
            }
            w.append(':').append(n.index)
            w.append("""" class="footnote-backref" role="doc-backlink">&#x21a9;&#xfe0e;</a>""")
        }
        return WalkStatus.Continue
    }

    private fun secureWrite(s: String) {
        for (c in s) {
            if (c.code == 0) { w.append('�') } else { w.append(c) }
        }
    }

    private fun rawWrite(s: String) {
        for (c in s) {
            val e = escapeHtmlChar(c)
            if (e != null) { w.append(e) } else { w.append(c) }
        }
    }

    private fun escapeRune(cp: Int) {
        if (cp < 256) {
            val e = escapeHtmlChar(cp.toChar())
            if (e != null) {
                w.append(e)
                return
            }
        }
        w.appendCodePoint(toValidRune(cp.toLong()))
    }

    /** goldmark's Writer.Write: backslash escapes and character references are resolved. */
    private fun write(source: String) {
        var escaped = false
        val limit = source.length
        var n = 0
        var i = 0
        while (i < limit) {
            val c = source[i]
            if (escaped && isPunct(c)) {
                rawWrite(source.substring(n, i - 1))
                n = i
                escaped = false
                i++
                continue
            }
            if (c.code == 0) {
                rawWrite(source.substring(n, i))
                rawWrite("�")
                n = i + 1
                escaped = false
                i++
                continue
            }
            if (c == '&') {
                val end = characterReference(source, i)
                if (end > 0) {
                    rawWrite(source.substring(n, i))
                    writeReference(source.substring(i, end + 1))
                    n = end + 1
                    i = end + 1
                    continue
                }
            }
            if (c == '\\') {
                escaped = true
                i++
                continue
            }
            escaped = false
            i++
        }
        rawWrite(source.substring(n))
    }

    /** The index of the `;` closing a character reference at [i], or -1. */
    private fun characterReference(s: String, i: Int): Int {
        val next = i + 1
        if (next < s.length && s[next] == '#') {
            val nnext = next + 1
            if (nnext >= s.length) {
                return -1
            }
            val nc = s[nnext]
            if (nc == 'x' || nc == 'X') {
                val start = nnext + 1
                var j = start
                while (j < s.length && isHexDecimal(s[j])) {
                    j++
                }
                return if (j > start && j < s.length && s[j] == ';' && j - start < 7) { j } else { -1 }
            } else if (nc in '0'..'9') {
                var j = nnext
                while (j < s.length && isNumeric(s[j])) {
                    j++
                }
                return if (j < s.length && j - nnext < 8 && s[j] == ';') { j } else { -1 }
            }
            return -1
        }
        var j = next
        while (j < s.length && isAlphaNumeric(s[j])) {
            j++
        }
        return if (j > next && j < s.length && s[j] == ';' && Html5Entities.containsKey(s.substring(next, j))) { j } else { -1 }
    }

    private fun writeReference(ref: String) {
        if (ref[1] == '#') {
            val hex = ref[2] == 'x' || ref[2] == 'X'
            val digits = ref.substring(if (hex) { 3 } else { 2 }, ref.length - 1)
            escapeRune(parseUint32(digits, if (hex) { 16 } else { 10 }).toInt())
        } else {
            rawWrite(Html5Entities.getValue(ref.substring(1, ref.length - 1)))
        }
    }
}

/** Hugo's cast.ToString for attribute values. */
private fun castToString(v: Any?): String = when (v) {
    null -> { "" }
    is Boolean -> { v.toString() }
    is Double -> { formatGoFloat(v) }
    is String -> { v }
    else -> { "" }
}

private fun formatGoFloat(v: Double): String = if (v == kotlin.math.floor(v) && kotlin.math.abs(v) < 1e21) {
    v.toLong().toString()
} else {
    v.toString()
}

internal fun isDangerousUrl(url: String): Boolean {
    fun has(s: String, prefix: String) = s.length >= prefix.length && s.substring(0, prefix.length).lowercase() == prefix
    if (has(url, "data:image/") && url.length >= 11) {
        val v = url.substring(11)
        return !(has(v, "png;") || has(v, "gif;") || has(v, "jpeg;") || has(v, "webp;") || has(v, "svg+xml;"))
    }
    return has(url, "javascript:") || has(url, "vbscript:") || has(url, "file:") || has(url, "data:")
}
