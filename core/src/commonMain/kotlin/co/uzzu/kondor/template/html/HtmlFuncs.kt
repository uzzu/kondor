package co.uzzu.kondor.template.html

import co.uzzu.kondor.template.Builtins
import co.uzzu.kondor.template.TemplateFunction

/** The escaping functions that the HTML escaper inserts into pipelines. */
internal object HtmlFuncs {
    val functions: Map<String, TemplateFunction> = mapOf(
        "_html_template_attrescaper" to TemplateFunction { attrEscaper(it) },
        "_html_template_commentescaper" to TemplateFunction { "" },
        "_html_template_cssescaper" to TemplateFunction { Css.cssEscaper(it) },
        "_html_template_cssvaluefilter" to TemplateFunction { Css.cssValueFilter(it) },
        "_html_template_htmlnamefilter" to TemplateFunction { htmlNameFilter(it) },
        "_html_template_htmlescaper" to TemplateFunction { htmlEscaper(it) },
        "_html_template_jsregexpescaper" to TemplateFunction { Js.jsRegexpEscaper(it) },
        "_html_template_jsstrescaper" to TemplateFunction { Js.jsStrEscaper(it) },
        "_html_template_jstmpllitescaper" to TemplateFunction { Js.jsTmplLitEscaper(it) },
        "_html_template_jsvalescaper" to TemplateFunction { Js.jsValEscaper(it) },
        "_html_template_nospaceescaper" to TemplateFunction { htmlNospaceEscaper(it) },
        "_html_template_rcdataescaper" to TemplateFunction { rcdataEscaper(it) },
        "_html_template_srcsetescaper" to TemplateFunction { Urls.srcsetFilterAndEscaper(it) },
        "_html_template_urlescaper" to TemplateFunction { Urls.urlProcessor(false, it) },
        "_html_template_urlfilter" to TemplateFunction { Urls.urlFilter(it) },
        "_html_template_urlnormalizer" to TemplateFunction { Urls.urlProcessor(true, it) },
        "_eval_args_" to TemplateFunction { Builtins.evalArgs(it) },
    )

    private val HtmlTable = mapOf(
        '\u0000' to "�",
        '"' to "&#34;",
        '&' to "&amp;",
        '\'' to "&#39;",
        '+' to "&#43;",
        '<' to "&lt;",
        '>' to "&gt;",
    )

    private val HtmlNormTable = HtmlTable - '&'

    private val HtmlNospaceTable = mapOf(
        '\u0000' to "&#xfffd;",
        '\t' to "&#9;",
        '\n' to "&#10;",
        '\u000b' to "&#11;",
        '\u000c' to "&#12;",
        '\r' to "&#13;",
        ' ' to "&#32;",
        '"' to "&#34;",
        '&' to "&amp;",
        '\'' to "&#39;",
        '+' to "&#43;",
        '<' to "&lt;",
        '=' to "&#61;",
        '>' to "&gt;",
        '`' to "&#96;",
    )

    private val HtmlNospaceNormTable = HtmlNospaceTable - '&'

    private const val NonCharLow = 0xfdd0
    private const val NonCharHigh = 0xfdef
    private const val SpecialsLow = 0xfff0
    private const val SpecialsHigh = 0xffff
    private const val HexRadix = 16

    @Suppress("ReturnCount")
    fun htmlNospaceEscaper(args: List<Any?>): String {
        val (s, t) = Content.stringify(args)
        if (s.isEmpty()) {
            return FilterFailsafe
        }
        if (t == ContentType.Html) {
            return htmlReplacer(stripTags(s), HtmlNospaceNormTable, false)
        }
        return htmlReplacer(s, HtmlNospaceTable, false)
    }

    fun attrEscaper(args: List<Any?>): String {
        val (s, t) = Content.stringify(args)
        if (t == ContentType.Html) {
            return htmlReplacer(stripTags(s), HtmlNormTable, true)
        }
        return htmlReplacer(s, HtmlTable, true)
    }

    fun rcdataEscaper(args: List<Any?>): String {
        val (s, t) = Content.stringify(args)
        return htmlReplacer(s, if (t == ContentType.Html) { HtmlNormTable } else { HtmlTable }, true)
    }

    fun htmlEscaper(args: List<Any?>): String {
        val (s, t) = Content.stringify(args)
        if (t == ContentType.Html) {
            return s
        }
        return htmlReplacer(s, HtmlTable, true)
    }

    @Suppress("ComplexCondition")
    private fun htmlReplacer(s: String, table: Map<Char, String>, badRunes: Boolean): String {
        val b = StringBuilder()
        var written = 0
        for (i in s.indices) {
            val r = s[i]
            val repl = table[r]
            if (repl != null) {
                b.append(s, written, i).append(repl)
                written = i + 1
            } else if (!badRunes && (r.code in NonCharLow..NonCharHigh || r.code in SpecialsLow..SpecialsHigh)) {
                b.append(s, written, i).append("&#x").append(r.code.toString(HexRadix)).append(';')
                written = i + 1
            }
        }
        if (written == 0) {
            return s
        }
        return b.append(s, written, s.length).toString()
    }

    /** Removes HTML tags from [html], keeping text content, like Go's `stripTags`. */
    @Suppress("NestedBlockDepth", "CyclomaticComplexMethod")
    fun stripTags(html: String): String {
        val b = StringBuilder()
        val s = html
        var c = Context()
        var i = 0
        var allText = true
        while (i != s.length) {
            if (c.delim == Delim.None) {
                var st = c.state
                if (c.element != Element.None && !st.isInTag) {
                    st = EscState.Rcdata
                }
                val (d, nread) = Transition.transition(st, c, s.substring(i))
                val i1 = i + nread
                if (c.state == EscState.Text || c.state == EscState.Rcdata) {
                    var j = i1
                    if (d.state != c.state) {
                        for (j1 in j - 1 downTo i) {
                            if (s[j1] == '<') {
                                j = j1
                                break
                            }
                        }
                    }
                    b.append(s, i, j)
                } else {
                    allText = false
                }
                c = d
                i = i1
                continue
            }
            val ends = delimEnds(c.delim)
            var i1 = s.indexOfAny(ends.toCharArray(), i)
            if (i1 < i) {
                break
            }
            if (c.delim != Delim.SpaceOrTagEnd) {
                i1++
            }
            c = Context(state = EscState.Tag, element = c.element)
            i = i1
        }
        if (allText) {
            return html
        } else if (c.state == EscState.Text || c.state == EscState.Rcdata) {
            b.append(s, i, s.length)
        }
        return b.toString()
    }

    fun delimEnds(d: Delim): String = when (d) {
        Delim.DoubleQuote -> {
            "\""
        }
        Delim.SingleQuote -> {
            "'"
        }
        Delim.SpaceOrTagEnd -> {
            " \t\n\u000c\r>"
        }
        Delim.None -> {
            ""
        }
    }

    @Suppress("ReturnCount")
    fun htmlNameFilter(args: List<Any?>): String {
        val (raw, t) = Content.stringify(args)
        if (t == ContentType.HtmlAttr) {
            return raw
        }
        if (raw.isEmpty()) {
            return FilterFailsafe
        }
        val s = raw.lowercase()
        if (attrType(s) != ContentType.Plain) {
            return FilterFailsafe
        }
        if (s.any { it !in '0'..'9' && it !in 'a'..'z' }) {
            return FilterFailsafe
        }
        return s
    }
}

internal object Urls {
    private const val ByteMask = 0xff
    private const val HexRadix = 16

    @Suppress("ReturnCount")
    fun urlFilter(args: List<Any?>): String {
        val (s, t) = Content.stringify(args)
        if (t == ContentType.Url) {
            return s
        }
        if (!isSafeUrl(s)) {
            return "#$FilterFailsafe"
        }
        return s
    }

    @Suppress("ComplexCondition")
    fun isSafeUrl(s: String): Boolean {
        if (s.contains(':')) {
            val protocol = s.substringBefore(':')
            if (!protocol.contains('/')) {
                val p = protocol.lowercase()
                if (p != "http" && p != "https" && p != "mailto") {
                    return false
                }
            }
        }
        return true
    }

    fun urlProcessor(normalize: Boolean, args: List<Any?>): String {
        val (s, t) = Content.stringify(args)
        val norm = normalize || t == ContentType.Url
        val b = StringBuilder()
        return if (processUrlOnto(s, norm, b)) { b.toString() } else { s }
    }

    /** Percent-encodes [s] onto [b]; returns false when nothing needed encoding. */
    @Suppress("CyclomaticComplexMethod")
    fun processUrlOnto(s: String, norm: Boolean, b: StringBuilder): Boolean {
        val bytes = s.encodeToByteArray()
        val out = StringBuilder()
        var written = 0
        var i = 0
        while (i < bytes.size) {
            val c = (bytes[i].toInt() and ByteMask).toChar()
            val keep = when (c) {
                '!', '#', '$', '&', '*', '+', ',', '/', ':', ';', '=', '?', '@', '[', ']' -> {
                    norm
                }
                '-', '.', '_', '~' -> {
                    true
                }
                '%' -> {
                    norm && i + 2 < bytes.size && isHexByte(bytes[i + 1]) && isHexByte(bytes[i + 2])
                }
                else -> {
                    c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9'
                }
            }
            if (!keep) {
                out.append(bytes.copyOfRange(written, i).decodeToString())
                out.append('%').append(c.code.toString(HexRadix).padStart(2, '0'))
                written = i + 1
            }
            i++
        }
        out.append(bytes.copyOfRange(written, bytes.size).decodeToString())
        b.append(out)
        return written != 0
    }

    private fun isHexByte(b: Byte): Boolean = Css.isHex((b.toInt() and ByteMask).toChar())

    @Suppress("ReturnCount")
    fun srcsetFilterAndEscaper(args: List<Any?>): String {
        val (s, t) = Content.stringify(args)
        when (t) {
            ContentType.Srcset -> {
                return s
            }
            ContentType.Url -> {
                val b = StringBuilder()
                val out = if (processUrlOnto(s, true, b)) { b.toString() } else { s }
                return out.replace(",", "%2c")
            }
            else -> {}
        }
        val b = StringBuilder()
        var written = 0
        for (i in s.indices) {
            if (s[i] == ',') {
                filterSrcsetElement(s, written, i, b)
                b.append(',')
                written = i + 1
            }
        }
        filterSrcsetElement(s, written, s.length, b)
        return b.toString()
    }

    private fun isHtmlSpace(c: Char): Boolean = c in "\t\n\u000c\r "

    private fun isHtmlSpaceOrAsciiAlnum(c: Char): Boolean =
        isHtmlSpace(c) || c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9'

    private fun filterSrcsetElement(s: String, left: Int, right: Int, b: StringBuilder) {
        var start = left
        while (start < right && isHtmlSpace(s[start])) {
            start++
        }
        var end = right
        for (i in start until right) {
            if (isHtmlSpace(s[i])) {
                end = i
                break
            }
        }
        val url = s.substring(start, end)
        if (isSafeUrl(url) && (end until right).all { isHtmlSpaceOrAsciiAlnum(s[it]) }) {
            b.append(s, left, start)
            processUrlOnto(url, true, b)
            b.append(s, end, right)
            return
        }
        b.append('#').append(FilterFailsafe)
    }
}
