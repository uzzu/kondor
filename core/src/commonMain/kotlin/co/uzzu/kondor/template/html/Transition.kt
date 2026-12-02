package co.uzzu.kondor.template.html

/**
 * Context transitions over template text, ported from Go's html/template `transition.go`.
 * Each function returns the context after consuming a prefix of `s` and the length of that prefix.
 */
@Suppress("TooManyFunctions")
internal object Transition {
    private const val CommentStart = "<!--"
    private const val CommentEnd = "-->"

    private const val HtmlSpace = " \t\n\u000c\r"
    private const val CssSpace = "\t\n\u000c\r "
    private const val MaxQuoted = 32

    @Suppress("MemberNameEqualsClassName")
    fun transition(c: Context, s: String): Pair<Context, Int> = transition(c.state, c, s)

    /** Runs the transition function of [state] on [c], which may be in another state, as Go's `stripTags` does. */
    @Suppress("CyclomaticComplexMethod", "MemberNameEqualsClassName")
    fun transition(state: EscState, c: Context, s: String): Pair<Context, Int> = when (state) {
        EscState.Text -> {
            tText(c, s)
        }
        EscState.Tag -> {
            tTag(c, s)
        }
        EscState.AttrName -> {
            tAttrName(c, s)
        }
        EscState.AfterName -> {
            tAfterName(c, s)
        }
        EscState.BeforeValue -> {
            tBeforeValue(c, s)
        }
        EscState.HtmlCmt -> {
            tHtmlCmt(c, s)
        }
        EscState.Rcdata -> {
            tSpecialTagEnd(c, s)
        }
        EscState.Attr -> {
            c to s.length
        }
        EscState.Url, EscState.Srcset -> {
            tUrl(c, s)
        }
        EscState.Js -> {
            tJs(c, s)
        }
        EscState.JsDqStr, EscState.JsSqStr, EscState.JsRegexp -> {
            tJsDelimited(c, s)
        }
        EscState.JsTmplLit -> {
            tJsTmpl(c, s)
        }
        EscState.JsBlockCmt, EscState.CssBlockCmt -> {
            tBlockCmt(c, s)
        }
        EscState.JsLineCmt, EscState.JsHtmlOpenCmt, EscState.JsHtmlCloseCmt, EscState.CssLineCmt -> {
            tLineCmt(c, s)
        }
        EscState.Css -> {
            tCss(c, s)
        }
        EscState.CssDqStr, EscState.CssSqStr, EscState.CssDqUrl, EscState.CssSqUrl, EscState.CssUrl -> {
            tCssStr(c, s)
        }
        EscState.Error, EscState.Dead -> {
            c to s.length
        }
    }

    @Suppress("ReturnCount")
    private fun tText(c: Context, s: String): Pair<Context, Int> {
        var k = 0
        while (true) {
            val found = s.indexOf('<', k)
            if (found < 0 || found + 1 == s.length) {
                return c to s.length
            }
            if (s.startsWith(CommentStart, found)) {
                return Context(state = EscState.HtmlCmt) to found + CommentStart.length
            }
            var i = found + 1
            var end = false
            if (s[i] == '/') {
                if (i + 1 == s.length) {
                    return c to s.length
                }
                end = true
                i++
            }
            val (j, e) = eatTagName(s, i)
            if (j != i) {
                return Context(state = EscState.Tag, element = if (end) { Element.None } else { e }) to j
            }
            k = j
        }
    }

    private fun elementContentType(e: Element): EscState = when (e) {
        Element.None -> {
            EscState.Text
        }
        Element.Script -> {
            EscState.Js
        }
        Element.Style -> {
            EscState.Css
        }
        Element.Textarea, Element.Title -> {
            EscState.Rcdata
        }
    }

    @Suppress("ReturnCount")
    private fun tTag(c: Context, s: String): Pair<Context, Int> {
        val i = eatWhiteSpace(s, 0)
        if (i == s.length) {
            return c to s.length
        }
        if (s[i] == '>') {
            return Context(state = elementContentType(c.element), element = c.element) to i + 1
        }
        val j = eatAttrName(s, i) ?: return attrNameError(s, i)
        if (i == j) {
            return Context.error("expected space, attr name, or end of tag, but got ${goQuote(s.substring(i))}") to s.length
        }
        val attrName = s.substring(i, j).lowercase()
        val attr = if (c.element == Element.Script && attrName == "type") {
            Attr.ScriptType
        } else {
            when (attrType(attrName)) {
                ContentType.Url -> {
                    Attr.Url
                }
                ContentType.Css -> {
                    Attr.Style
                }
                ContentType.Js -> {
                    Attr.Script
                }
                ContentType.Srcset -> {
                    Attr.Srcset
                }
                else -> {
                    Attr.None
                }
            }
        }
        val state = if (j == s.length) { EscState.AttrName } else EscState.AfterName
        return Context(state = state, element = c.element, attr = attr) to j
    }

    private fun attrNameError(s: String, from: Int): Pair<Context, Int> {
        val j = (from until s.length).first { s[it] == '\'' || s[it] == '"' || s[it] == '<' }
        return Context.error("${goQuote(s.substring(j, j + 1))} in attribute name: ${goQuote(s.take(MaxQuoted))}") to s.length
    }

    private fun tAttrName(c: Context, s: String): Pair<Context, Int> {
        val i = eatAttrName(s, 0) ?: return attrNameError(s, 0)
        return (if (i != s.length) { c.copy(state = EscState.AfterName) } else { c }) to i
    }

    @Suppress("ReturnCount")
    private fun tAfterName(c: Context, s: String): Pair<Context, Int> {
        val i = eatWhiteSpace(s, 0)
        if (i == s.length) {
            return c to s.length
        }
        if (s[i] != '=') {
            return c.copy(state = EscState.Tag) to i
        }
        return c.copy(state = EscState.BeforeValue) to i + 1
    }

    fun attrStartState(a: Attr): EscState = when (a) {
        Attr.None, Attr.ScriptType -> {
            EscState.Attr
        }
        Attr.Script -> {
            EscState.Js
        }
        Attr.Style -> {
            EscState.Css
        }
        Attr.Url -> {
            EscState.Url
        }
        Attr.Srcset -> {
            EscState.Srcset
        }
    }

    private fun tBeforeValue(c: Context, s: String): Pair<Context, Int> {
        var i = eatWhiteSpace(s, 0)
        if (i == s.length) {
            return c to s.length
        }
        var delim = Delim.SpaceOrTagEnd
        when (s[i]) {
            '\'' -> {
                delim = Delim.SingleQuote
                i++
            }
            '"' -> {
                delim = Delim.DoubleQuote
                i++
            }
        }
        return c.copy(state = attrStartState(c.attr), delim = delim) to i
    }

    private fun tHtmlCmt(c: Context, s: String): Pair<Context, Int> {
        val i = s.indexOf(CommentEnd)
        if (i != -1) {
            return Context() to i + CommentEnd.length
        }
        return c to s.length
    }

    private fun endMarker(e: Element): String = when (e) {
        Element.Script -> {
            "script"
        }
        Element.Style -> {
            "style"
        }
        Element.Textarea -> {
            "textarea"
        }
        Element.Title -> {
            "title"
        }
        Element.None -> {
            ""
        }
    }

    @Suppress("ComplexCondition", "ReturnCount")
    fun tSpecialTagEnd(c: Context, s: String): Pair<Context, Int> {
        if (c.element != Element.None) {
            if (c.element == Element.Script && (c.state.isInScriptLiteral || c.state.isComment)) {
                return c to s.length
            }
            val i = indexTagEnd(s, endMarker(c.element))
            if (i != -1) {
                return Context() to i
            }
        }
        return c to s.length
    }

    @Suppress("ReturnCount")
    private fun indexTagEnd(input: String, tag: String): Int {
        var s = input
        var res = 0
        val prefix = "</"
        while (s.isNotEmpty()) {
            val i = s.indexOf(prefix)
            if (i == -1) {
                return i
            }
            s = s.substring(i + prefix.length)
            if (tag.length <= s.length && s.substring(0, tag.length).equals(tag, ignoreCase = true)) {
                s = s.substring(tag.length)
                if (s.isNotEmpty() && s[0] in "> \t\n\u000c/") {
                    return res + i
                }
                res += tag.length
            }
            res += i + prefix.length
        }
        return -1
    }

    fun tUrl(c: Context, s: String): Pair<Context, Int> {
        val next = when {
            s.any { it == '#' || it == '?' } -> {
                c.copy(urlPart = UrlPart.QueryOrFrag)
            }
            s.length != eatWhiteSpace(s, 0) && c.urlPart == UrlPart.None -> {
                c.copy(urlPart = UrlPart.PreQuery)
            }
            else -> {
                c
            }
        }
        return next to s.length
    }

    @Suppress("CyclomaticComplexMethod", "LongMethod", "ReturnCount", "MagicNumber")
    private fun tJs(context: Context, s: String): Pair<Context, Int> {
        var c = context
        var i = s.indexOfAny("\"`'/{}<-#".toCharArray())
        if (i == -1) {
            return c.copy(jsCtx = Js.nextJsCtx(s, c.jsCtx)) to s.length
        }
        c = c.copy(jsCtx = Js.nextJsCtx(s.substring(0, i), c.jsCtx))
        when (s[i]) {
            '"' -> {
                c = c.copy(state = EscState.JsDqStr, jsCtx = JsCtx.Regexp)
            }
            '\'' -> {
                c = c.copy(state = EscState.JsSqStr, jsCtx = JsCtx.Regexp)
            }
            '`' -> {
                c = c.copy(state = EscState.JsTmplLit, jsCtx = JsCtx.Regexp)
            }
            '/' -> {
                when {
                    i + 1 < s.length && s[i + 1] == '/' -> {
                        c = c.copy(state = EscState.JsLineCmt)
                        i++
                    }
                    i + 1 < s.length && s[i + 1] == '*' -> {
                        c = c.copy(state = EscState.JsBlockCmt)
                        i++
                    }
                    c.jsCtx == JsCtx.Regexp -> {
                        c = c.copy(state = EscState.JsRegexp)
                    }
                    c.jsCtx == JsCtx.DivOp -> {
                        c = c.copy(jsCtx = JsCtx.Regexp)
                    }
                    else -> {
                        val rest = s.substring(i).take(MaxQuoted)
                        return Context.error("'/' could start a division or regexp: ${goQuote(rest)}") to s.length
                    }
                }
            }
            '<' -> {
                if (i + 3 < s.length && s.startsWith(CommentStart, i)) {
                    c = c.copy(state = EscState.JsHtmlOpenCmt)
                    i += 3
                }
            }
            '-' -> {
                if (i + 2 < s.length && s.startsWith(CommentEnd, i)) {
                    c = c.copy(state = EscState.JsHtmlCloseCmt)
                    i += 2
                }
            }
            '#' -> {
                if (i + 1 < s.length && s[i + 1] == '!') {
                    c = c.copy(state = EscState.JsLineCmt)
                    i++
                }
            }
            '{' -> {
                if (c.jsBraceDepth.isEmpty()) {
                    return c to i + 1
                }
                c = c.copy(jsBraceDepth = c.jsBraceDepth.dropLast(1) + (c.jsBraceDepth.last() + 1))
            }
            '}' -> {
                if (c.jsBraceDepth.isEmpty()) {
                    return c to i + 1
                }
                val depth = c.jsBraceDepth.last() - 1
                if (depth >= 0) {
                    return c.copy(jsBraceDepth = c.jsBraceDepth.dropLast(1) + depth) to i + 1
                }
                c = c.copy(jsBraceDepth = c.jsBraceDepth.dropLast(1), state = EscState.JsTmplLit)
            }
        }
        return c to i + 1
    }

    @Suppress("ReturnCount")
    private fun tJsTmpl(context: Context, s: String): Pair<Context, Int> {
        var c = context
        var k = 0
        while (true) {
            var i = s.indexOfAny("`\\$".toCharArray(), k)
            if (i < 0) {
                break
            }
            when (s[i]) {
                '\\' -> {
                    i++
                    if (i == s.length) {
                        return Context.error("unfinished escape sequence in JS string: ${goQuote(s)}") to s.length
                    }
                }
                '$' -> {
                    if (s.length >= i + 2 && s[i + 1] == '{') {
                        c = c.copy(jsBraceDepth = c.jsBraceDepth + 0, state = EscState.Js)
                        return c to i + 2
                    }
                }
                '`' -> {
                    return c.copy(state = EscState.Js) to i + 1
                }
            }
            k = i + 1
        }
        return c to s.length
    }

    @Suppress("CyclomaticComplexMethod", "NestedBlockDepth", "ComplexCondition", "MagicNumber", "ReturnCount")
    private fun tJsDelimited(c: Context, s: String): Pair<Context, Int> {
        val specials = when (c.state) {
            EscState.JsSqStr -> {
                "\\'"
            }
            EscState.JsRegexp -> {
                "\\/[]"
            }
            else -> {
                "\\\""
            }
        }
        var k = 0
        var inCharset = false
        while (true) {
            var i = s.indexOfAny(specials.toCharArray(), k)
            if (i < 0) {
                break
            }
            when (s[i]) {
                '\\' -> {
                    i++
                    if (i == s.length) {
                        return Context.error("unfinished escape sequence in JS string: ${goQuote(s)}") to s.length
                    }
                }
                '[' -> {
                    inCharset = true
                }
                ']' -> {
                    inCharset = false
                }
                '/' -> {
                    if (i > 0 && i + 7 <= s.length && s.substring(i - 1, i + 7).lowercase() == "</script") {
                        i++
                    } else if (!inCharset) {
                        return c.copy(state = EscState.Js, jsCtx = JsCtx.DivOp) to i + 1
                    }
                }
                else -> {
                    if (!inCharset) {
                        return c.copy(state = EscState.Js, jsCtx = JsCtx.DivOp) to i + 1
                    }
                }
            }
            k = i + 1
        }
        if (inCharset) {
            return Context.error("unfinished JS regexp charset: ${goQuote(s)}") to s.length
        }
        return c to s.length
    }

    private fun tBlockCmt(c: Context, s: String): Pair<Context, Int> {
        val i = s.indexOf("*/")
        if (i == -1) {
            return c to s.length
        }
        val state = if (c.state == EscState.JsBlockCmt) { EscState.Js } else EscState.Css
        return c.copy(state = state) to i + 2
    }

    private fun tLineCmt(c: Context, s: String): Pair<Context, Int> {
        val (terminators, endState) = if (c.state == EscState.CssLineCmt) {
            "\n\u000c\r" to EscState.Css
        } else {
            "\n\r  " to EscState.Js
        }
        val i = s.indexOfAny(terminators.toCharArray())
        if (i == -1) {
            return c to s.length
        }
        return c.copy(state = endState) to i
    }

    @Suppress("CyclomaticComplexMethod", "NestedBlockDepth", "ReturnCount")
    private fun tCss(c: Context, s: String): Pair<Context, Int> {
        var k = 0
        while (true) {
            val i = s.indexOfAny("(\"'/".toCharArray(), k)
            if (i < 0) {
                return c to s.length
            }
            when (s[i]) {
                '(' -> {
                    val p = s.substring(0, i).trimEnd { it in CssSpace }
                    if (Css.endsWithCssKeyword(p, "url")) {
                        var j = s.length - s.substring(i + 1).trimStart { it in CssSpace }.length
                        val state = when {
                            j != s.length && s[j] == '"' -> {
                                j++
                                EscState.CssDqUrl
                            }
                            j != s.length && s[j] == '\'' -> {
                                j++
                                EscState.CssSqUrl
                            }
                            else -> {
                                EscState.CssUrl
                            }
                        }
                        return c.copy(state = state) to j
                    }
                }
                '/' -> {
                    if (i + 1 < s.length) {
                        when (s[i + 1]) {
                            '/' -> {
                                return c.copy(state = EscState.CssLineCmt) to i + 2
                            }
                            '*' -> {
                                return c.copy(state = EscState.CssBlockCmt) to i + 2
                            }
                        }
                    }
                }
                '"' -> {
                    return c.copy(state = EscState.CssDqStr) to i + 1
                }
                '\'' -> {
                    return c.copy(state = EscState.CssSqStr) to i + 1
                }
            }
            k = i + 1
        }
    }

    @Suppress("ReturnCount")
    private fun tCssStr(context: Context, s: String): Pair<Context, Int> {
        var c = context
        val endAndEsc = when (c.state) {
            EscState.CssDqStr, EscState.CssDqUrl -> {
                "\\\""
            }
            EscState.CssSqStr, EscState.CssSqUrl -> {
                "\\'"
            }
            else -> {
                """\""" + "\t\n" + "\u000c\r )"
            }
        }
        var k = 0
        while (true) {
            var i = s.indexOfAny(endAndEsc.toCharArray(), k)
            if (i < 0) {
                val (c2, nread) = tUrl(c, Css.decodeCss(s.substring(k)))
                return c2 to k + nread
            }
            if (s[i] == '\\') {
                i++
                if (i == s.length) {
                    return Context.error("unfinished escape sequence in CSS string: ${goQuote(s)}") to s.length
                }
            } else {
                return c.copy(state = EscState.Css) to i + 1
            }
            c = tUrl(c, Css.decodeCss(s.substring(0, i + 1))).first
            k = i + 1
        }
    }

    /** Returns the end of the attribute name starting at [i], or null when it contains a quote or `<`. */
    @Suppress("ReturnCount")
    fun eatAttrName(s: String, i: Int): Int? {
        for (j in i until s.length) {
            when (s[j]) {
                ' ', '\t', '\n', '\u000c', '\r', '=', '>' -> {
                    return j
                }
                '\'', '"', '<' -> {
                    return null
                }
            }
        }
        return s.length
    }

    private fun asciiAlpha(c: Char) = c in 'A'..'Z' || c in 'a'..'z'

    private fun asciiAlphaNum(c: Char) = asciiAlpha(c) || c in '0'..'9'

    @Suppress("ComplexCondition", "CyclomaticComplexMethod", "UnconditionalJumpStatementInLoop")
    fun eatTagName(s: String, i: Int): Pair<Int, Element> {
        if (i == s.length || !asciiAlpha(s[i])) {
            return i to Element.None
        }
        var j = i + 1
        while (j < s.length) {
            val x = s[j]
            if (asciiAlphaNum(x)) {
                j++
                continue
            }
            if ((x == ':' || x == '-') && j + 1 < s.length && asciiAlphaNum(s[j + 1])) {
                j += 2
                continue
            }
            break
        }
        val element = when (s.substring(i, j).lowercase()) {
            "script" -> {
                Element.Script
            }
            "style" -> {
                Element.Style
            }
            "textarea" -> {
                Element.Textarea
            }
            "title" -> {
                Element.Title
            }
            else -> {
                Element.None
            }
        }
        return j to element
    }

    fun eatWhiteSpace(s: String, i: Int): Int {
        for (j in i until s.length) {
            if (s[j] !in HtmlSpace) {
                return j
            }
        }
        return s.length
    }

    fun goQuote(s: String): String = co.uzzu.kondor.template.parse.Strings.quote(s)
}
