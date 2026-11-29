package co.uzzu.kondor.render

import co.uzzu.kondor.config.Syntax
import co.uzzu.kondor.markup.MarkdownRenderer
import co.uzzu.kondor.template.SafeHTML
import co.uzzu.kondor.template.TemplateException
import co.uzzu.kondor.template.TemplateFunction
import co.uzzu.kondor.template.TemplateObject

/**
 * Turns a page body into HTML: shortcodes become placeholders, the summary divider becomes a marker,
 * Markdown is rendered, placeholders are replaced with shortcode output and the summary is extracted.
 */
class ContentPipeline(private val rs: RenderSite, private val markdown: MarkdownRenderer) {
    fun render(page: PageObject): PageContent {
        val source = page.page.body
        val replaced = extract(page, source, 0)
        val (body, hasDivider) = replaceDivider(replaced.text)
        val html = markdown.render(body)
        val expanded = expandTokens(html) { token ->
            val call = replaced.calls[token] ?: throw TemplateException("unknown shortcode token $token")
            renderShortcode(call, page, null)
        }
        return if (hasDivider) {
            val s = Summaries.withDivider(expanded, DividerBase)
            PageContent(s.content(), s.summary(), s.truncated())
        } else {
            val s = Summaries.auto(expanded, SummaryLength)
            PageContent(expanded, s.summary(), s.truncated())
        }
    }

    private fun renderShortcode(call: ShortcodeCall, page: PageObject, parent: ShortcodeObject?): String {
        val inner = call.inner?.let { innerText ->
            val nested = extract(page, innerText, call.innerOffset)
            expandTokens(nested.text) { token ->
                renderShortcode(nested.calls.getValue(token), page, null)
            }
        }
        val obj = ShortcodeObject(call, page, rs, inner, parent)
        return rs.templates.shortcode(call.name, obj)
    }

    /** Replaces the shortcode calls in [text], which starts at [offset] in the page body, with tokens. */
    private fun extract(page: PageObject, text: String, offset: Int): ExtractedContent = when (rs.config.syntax) {
        Syntax.Go -> {
            Shortcodes.extract(text)
        }
        Syntax.Kotlin -> {
            val p = page.page
            val file = "content/" + (p.sourcePath ?: "")
            KotlinContent(file, p.body, p.bodyLine) { rs.warnings += it }.extract(text, offset)
        }
    }

    private fun replaceDivider(text: String): Pair<String, Boolean> {
        val i = text.indexOf(Divider)
        if (i < 0) {
            return text to false
        }
        var end = i + Divider.length
        while (end < text.length && text[end].isWhitespace()) {
            end++
        }
        return text.substring(0, i) + "\n\n" + DividerBase + "\n\n" + text.substring(end) to true
    }

    companion object {
        const val Divider = "<!--more-->"
        const val DividerBase = "KONDORMORE42"
        const val SummaryLength = 70
        private const val ParagraphOpen = "<p>"
        private const val ParagraphClose = "</p>"

        /** Replaces placeholder tokens, dropping a `<p>` that wraps nothing but the token. */
        fun expandTokens(source: String, handler: (String) -> String): String {
            var s = source
            var start = 0
            var k = s.indexOf(Shortcodes.Prefix, start)
            while (k != -1) {
                var j = k
                val postIdx = s.indexOf(Shortcodes.Suffix, j)
                if (postIdx < 0) {
                    throw TemplateException("illegal state in content; shortcode token missing end delim")
                }
                var end = postIdx + Shortcodes.Suffix.length
                val value = handler(s.substring(j, end))
                // A token alone in a paragraph replaces the whole paragraph.
                if (s.startsWith(ParagraphOpen, j - ParagraphOpen.length) && s.startsWith(ParagraphClose, end)) {
                    j -= ParagraphOpen.length
                    end += ParagraphClose.length
                }
                s = s.substring(0, j) + value + s.substring(end)
                start = j
                k = s.indexOf(Shortcodes.Prefix, start)
            }
            return s
        }
    }
}

/** A shortcode found in content. */
data class ShortcodeCall(
    val name: String,
    val positional: List<Any?>,
    val named: Map<String, Any?>,
    val inner: String?,
    val ordinal: Int,
    /** Offset of [inner] in the page body, for positions in messages about it. */
    val innerOffset: Int = 0,
) {
    val isNamed: Boolean get() = named.isNotEmpty()
}

/** Content with its shortcodes replaced by placeholder tokens. */
data class ExtractedContent(val text: String, val calls: Map<String, ShortcodeCall>)

/** Finds `{{< name args >}}` and `{{% name args %}}` calls, with optional closing tags. */
object Shortcodes {
    const val Prefix = "KONDORSHORTCODE"
    const val Suffix = "HBHB"
    private const val OpenClosing = 2
    private const val OpenName = 3
    private const val OpenArgs = 4
    private const val OpenSelfClose = 5

    private val Open = Regex("""\{\{([<%])\s*(/?)\s*([A-Za-z0-9_./-]+)([\s\S]*?)\s*(/?)\s*([>%])}}""")

    fun extract(text: String): ExtractedContent {
        val calls = LinkedHashMap<String, ShortcodeCall>()
        val sb = StringBuilder()
        var pos = 0
        var ordinal = 0
        while (true) {
            val m = Open.find(text, pos) ?: break
            val closing = m.groupValues[OpenClosing]
            val name = m.groupValues[OpenName]
            if (closing.isNotEmpty()) {
                // A stray closing tag: keep it as text.
                sb.append(text, pos, m.range.last + 1)
                pos = m.range.last + 1
                continue
            }
            sb.append(text, pos, m.range.first)
            var end = m.range.last + 1
            var inner: String? = null
            if (m.groupValues[OpenSelfClose].isEmpty()) {
                val close = Regex("""\{\{[<%]\s*/\s*${Regex.escape(name)}\s*[>%]}}""").find(text, end)
                if (close != null && !hasOpenBefore(text, end, close.range.first, name)) {
                    inner = text.substring(end, close.range.first)
                    end = close.range.last + 1
                }
            }
            val (positional, named) = parseArgs(m.groupValues[OpenArgs])
            val token = "$Prefix-s$ordinal-$Suffix"
            calls[token] = ShortcodeCall(name, positional, named, inner, ordinal)
            sb.append(token)
            ordinal++
            pos = end
        }
        sb.append(text, pos, text.length)
        return ExtractedContent(sb.toString(), calls)
    }

    private fun hasOpenBefore(text: String, from: Int, to: Int, name: String): Boolean =
        Regex("""\{\{[<%]\s*${Regex.escape(name)}[\s>%/]""").containsMatchIn(text.substring(from, to))

    private fun parseArgs(args: String): Pair<List<Any?>, Map<String, Any?>> {
        val positional = mutableListOf<Any?>()
        val named = LinkedHashMap<String, Any?>()
        var i = 0
        val s = args.trim()
        while (i < s.length) {
            while (i < s.length && s[i].isWhitespace()) {
                i++
            }
            if (i >= s.length) {
                break
            }
            val keyMatch = Regex("^([A-Za-z0-9_-]+)=").find(s.substring(i))
            var key: String? = null
            if (keyMatch != null) {
                key = keyMatch.groupValues[1]
                i += keyMatch.value.length
            }
            val (value, next) = readValue(s, i)
            i = next
            if (key != null) {
                named[key] = value
            } else {
                positional += value
            }
        }
        return positional to named
    }

    private fun readValue(s: String, start: Int): Pair<Any?, Int> {
        if (start >= s.length) {
            return "" to start
        }
        if (s[start] == '"' || s[start] == '`') {
            return readQuoted(s, start)
        }
        var i = start
        while (i < s.length && !s[i].isWhitespace()) {
            i++
        }
        return literal(s.substring(start, i)) to i
    }

    private fun readQuoted(s: String, start: Int): Pair<String, Int> {
        val q = s[start]
        val sb = StringBuilder()
        var i = start + 1
        while (i < s.length && s[i] != q) {
            val escaped = q == '"' && s[i] == '\\'
            if (escaped && i + 1 < s.length) {
                i++
            }
            sb.append(s[i])
            i++
        }
        return sb.toString() to i + 1
    }

    private fun literal(raw: String): Any = when {
        raw == "true" -> {
            true
        }
        raw == "false" -> {
            false
        }
        raw.toLongOrNull() != null -> {
            raw.toLong()
        }
        raw.toDoubleOrNull() != null && '.' in raw -> {
            raw.toDouble()
        }
        else -> {
            raw
        }
    }
}

/** The `.` of a shortcode template. */
class ShortcodeObject(
    private val call: ShortcodeCall,
    private val page: PageObject,
    private val rs: RenderSite,
    private val inner: String?,
    private val parent: ShortcodeObject?,
) : TemplateObject {
    override val typeName: String get() = "*hugolib.ShortcodeWithPage"

    /** The arguments, as `args` in shortcode templates in the Kotlin-style syntax. */
    val args: ShortcodeArgs get() = ShortcodeArgs(call.positional, call.named)

    /** The body, already rendered as far as nested calls go, or null without one. */
    val innerHTML: SafeHTML? get() = inner?.let { SafeHTML(it) }

    val parentShortcode: ShortcodeObject? get() = parent
    val ordinal: Int get() = call.ordinal
    val name: String get() = call.name

    override fun member(name: String): TemplateFunction? = when (name) {
        "Get" -> {
            TemplateFunction { args -> get(args[0]) }
        }
        "Params" -> {
            TemplateFunction { if (call.isNamed) { call.named } else { call.positional } }
        }
        "IsNamedParams" -> {
            TemplateFunction { call.isNamed }
        }
        "Inner" -> {
            TemplateFunction { SafeHTML(inner.orEmpty()) }
        }
        "Page" -> {
            TemplateFunction { page }
        }
        "Site" -> {
            TemplateFunction { rs.siteObject }
        }
        "Ordinal" -> {
            TemplateFunction { call.ordinal.toLong() }
        }
        "Name" -> {
            TemplateFunction { call.name }
        }
        "Parent" -> {
            TemplateFunction { parent }
        }
        else -> {
            null
        }
    }

    private fun get(key: Any?): Any? = when (key) {
        is Number -> {
            call.positional.getOrNull(key.toInt())
        }
        else -> {
            call.named[key.toString()]
        }
    }
}

/** The arguments of a shortcode call: `args[0]`, `args["file"]`, `args.size`, `args.isNamed`. */
class ShortcodeArgs(private val positional: List<Any?>, private val named: Map<String, Any?>) {
    val isNamed: Boolean get() = named.isNotEmpty()

    /** The argument at a position or with a name; null when there is none, as with `.Get`. */
    operator fun get(key: Any?): Any? = when (key) {
        is Number -> {
            positional.getOrNull(key.toInt())
        }
        else -> {
            named[key.toString()]
        }
    }

    internal fun member(name: String, args: List<Any?>): Any? = when (name) {
        "size" -> {
            (if (isNamed) { named.size } else { positional.size }).toLong()
        }
        "isNamed" -> {
            isNamed
        }
        "isEmpty" -> {
            positional.isEmpty() && named.isEmpty()
        }
        "isNotEmpty" -> {
            positional.isNotEmpty() || named.isNotEmpty()
        }
        "get", "getOrNull" -> {
            get(args.firstOrNull())
        }
        "keys" -> {
            named.keys.toList()
        }
        else -> {
            KotlinMembers.Unknown
        }
    }
}

/** Splits rendered HTML into summary and content, as the reference implementation does. */
object Summaries {
    private const val ParagraphEnd = "</p>"
    private val HtmlTag = Regex("^</?[A-Za-z]+>?$")
    private val HtmlAttribute = Regex("""^[A-Za-z]+=["']""")
    private val ParagraphStart = Regex("<p[^>]*?>$")
    private val POrDiv = Regex("<p[^>]?>|<div[^>]?>$")

    /** Cuts after the first paragraph that brings the word count to [numWords]. */
    fun auto(input: String, numWords: Int): Result {
        var count = 0
        var j = 0
        while (j < input.length) {
            val closingIndex = input.indexOf(ParagraphEnd, j)
            if (closingIndex == -1) {
                break
            }
            count += countWords(input.substring(j, closingIndex))
            if (count >= numWords) {
                return Result(input, 0, closingIndex + ParagraphEnd.length)
            }
            j = closingIndex + ParagraphEnd.length - 1
        }
        return Result(input, 0, input.length)
    }

    /**
     * Words are split at white space; like the reference implementation, the last character of the
     * paragraph is not part of its last word.
     */
    private fun countWords(paragraph: String): Int {
        val lastLength = if (paragraph.length >= 2 && paragraph.last().isLowSurrogate()) { 2 } else { 1 }
        val text = paragraph.dropLast(lastLength)
        var n = 0
        var start = 0
        for (k in 0..text.length) {
            if (k == text.length || text[k].isWhitespace()) {
                n += countWord(text.substring(start, k))
                start = k
            }
        }
        return n
    }

    private fun countWord(word: String): Int {
        val w = word.trim()
        val probablyHtml = w == ">" || HtmlTag.containsMatchIn(w) || HtmlAttribute.containsMatchIn(w)
        return if (w.isEmpty() || probablyHtml) { 0 } else { 1 }
    }

    /** Cuts at [divider], widened to the enclosing paragraph when the divider stands alone in one. */
    fun withDivider(input: String, divider: String): Result {
        val low = input.indexOf(divider)
        if (low == -1) {
            return Result(input, 0, 0)
        }
        val (lo, preserveEndMarkup) = paragraphStart(input, low)
        val hi = paragraphEnd(input, low + divider.length)
        var dividerHigh = low + divider.length
        var endLow = 0
        var endHigh = 0
        if (preserveEndMarkup) {
            endLow = dividerHigh
            endHigh = hi
        } else {
            dividerHigh = hi
        }
        if (dividerHigh < input.length && input[dividerHigh] == '\n') {
            dividerHigh++
        }
        return Result(input, 0, lo, Range(lo, dividerHigh), Range(endLow, endHigh))
    }

    /** Walks back from [low] to the start of the paragraph; the flag tells whether text precedes the divider. */
    private fun paragraphStart(input: String, low: Int): Pair<Int, Boolean> {
        var i = low - 1
        var result = low to false
        while (i >= 0) {
            val prefix = if (input[i] == '>') { input.substring(0, i + 1) } else { "" }
            val start = ParagraphStart.find(prefix)
            val pOrDiv = POrDiv.find(prefix)
            when {
                start != null -> {
                    result = i - start.value.length + 1 to false
                    break
                }
                pOrDiv != null -> {
                    i -= pOrDiv.value.length
                }
                !input[i].isWhitespace() -> {
                    result = low to true
                    break
                }
                else -> {
                    i--
                }
            }
        }
        return result
    }

    private fun paragraphEnd(input: String, from: Int): Int {
        var hi = from
        while (hi < input.length) {
            if (input[hi] == '>' && input.startsWith(ParagraphEnd, hi - ParagraphEnd.length + 1)) {
                return hi + 1
            }
            hi++
        }
        return hi
    }

    data class Range(val low: Int, val high: Int) {
        val isEmpty: Boolean get() = high <= low
    }

    class Result(
        private val source: String,
        private val summaryLow: Int,
        private val summaryHigh: Int,
        private val divider: Range? = null,
        private val endTag: Range = Range(0, 0),
    ) {
        fun content(): String {
            if (divider == null) {
                return source
            }
            return (source.substring(0, divider.low) + source.substring(divider.high)).trim()
        }

        fun summary(): String {
            if (divider == null) {
                return source.substring(summaryLow, summaryHigh).trim()
            }
            var ss = source.substring(summaryLow, divider.low)
            if (summaryHigh > divider.high) {
                ss += source.substring(divider.high, summaryHigh)
            }
            if (!endTag.isEmpty) {
                ss += source.substring(endTag.low, endTag.high)
            }
            return ss.trim()
        }

        fun truncated(): Boolean = summaryHigh < source.length
    }
}
