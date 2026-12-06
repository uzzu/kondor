package co.uzzu.kondor.highlight

/** Hugo's highlighter with its default settings: Chroma's HTML formatter, inline styles, the monokai style. */
object Highlighter {
    private val registry = Registry(Lexers)
    private val lexerCache = mutableMapOf<String, RegexLexer?>()

    /** Whether a lexer is known for [lang]. */
    fun supports(lang: String): Boolean = lang.isNotEmpty() && lexerCache.getOrPut(lang) { registry.get(lang) } != null

    /** The highlighted HTML for [code], or null when no lexer is known for [lang]. */
    fun highlight(code: String, lang: String): String? {
        if (lang.isEmpty()) {
            return null
        }
        val lexer = lexerCache.getOrPut(lang) { registry.get(lang) } ?: return null
        val tokens = coalesce(lexer.tokenise(code, registry = registry))
        return buildString {
            append("""<div class="highlight">""")
            append("""<pre tabindex="0" style="""").append(MonokaiPreStyle).append("\">")
            val escapedLang = escapeGoHtml(lang)
            append("""<code class="language-""").append(escapedLang)
            append("""" data-lang="""").append(escapedLang).append("\">")
            for (line in splitIntoLines(tokens)) {
                append("""<span style="""").append(MonokaiStyles.getValue(TokenType.Line)).append("\"><span>")
                for (token in line) {
                    val style = MonokaiStyles[token.type]
                    if (style != null) {
                        append("""<span style="""").append(style).append("\">")
                    }
                    append(escapeGoHtml(token.value))
                    if (style != null) {
                        append("</span>")
                    }
                }
                append("</span></span>")
            }
            append("</code></pre></div>")
        }
    }

    /** Chroma's SplitTokensIntoLines. */
    @Suppress("ComplexCondition")
    private fun splitIntoLines(tokens: List<Token>): List<List<Token>> {
        val out = mutableListOf<List<Token>>()
        var line = mutableListOf<Token>()
        for (token in tokens) {
            var value = token.value
            var split = false
            while ('\n' in value) {
                val i = value.indexOf('\n') + 1
                line.add(Token(token.type, value.substring(0, i)))
                value = value.substring(i)
                out.add(line)
                line = mutableListOf()
                split = true
            }
            // An empty tail left after a line break is not kept.
            if (!split || value.isNotEmpty()) {
                line.add(Token(token.type, value))
            }
        }
        if (line.isNotEmpty()) {
            out.add(line)
        }
        val last = out.lastOrNull()
        if (last != null && last.size == 1 && last[0].value.isEmpty()) {
            out.removeAt(out.size - 1)
        }
        return out
    }
}

/** Go's html.EscapeString. */
private fun escapeGoHtml(s: String): String = buildString(s.length) {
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
