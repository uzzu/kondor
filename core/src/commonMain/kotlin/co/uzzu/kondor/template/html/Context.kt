package co.uzzu.kondor.template.html

import co.uzzu.kondor.template.parse.Node

/** Parser states of the HTML escaper, named after Go's html/template states. */
enum class EscState(val goName: String) {
    Text("stateText"),
    Tag("stateTag"),
    AttrName("stateAttrName"),
    AfterName("stateAfterName"),
    BeforeValue("stateBeforeValue"),
    HtmlCmt("stateHTMLCmt"),
    Rcdata("stateRCDATA"),
    Attr("stateAttr"),
    Url("stateURL"),
    Srcset("stateSrcset"),
    Js("stateJS"),
    JsDqStr("stateJSDqStr"),
    JsSqStr("stateJSSqStr"),
    JsTmplLit("stateJSTmplLit"),
    JsRegexp("stateJSRegexp"),
    JsBlockCmt("stateJSBlockCmt"),
    JsLineCmt("stateJSLineCmt"),
    JsHtmlOpenCmt("stateJSHTMLOpenCmt"),
    JsHtmlCloseCmt("stateJSHTMLCloseCmt"),
    Css("stateCSS"),
    CssDqStr("stateCSSDqStr"),
    CssSqStr("stateCSSSqStr"),
    CssDqUrl("stateCSSDqURL"),
    CssSqUrl("stateCSSSqURL"),
    CssUrl("stateCSSURL"),
    CssBlockCmt("stateCSSBlockCmt"),
    CssLineCmt("stateCSSLineCmt"),
    Error("stateError"),
    Dead("stateDead"),
    ;

    val isComment: Boolean
        get() = this == HtmlCmt || this == JsBlockCmt || this == JsLineCmt || this == JsHtmlOpenCmt ||
            this == JsHtmlCloseCmt || this == CssBlockCmt || this == CssLineCmt

    val isInTag: Boolean get() = this == Tag || this == AttrName || this == AfterName || this == BeforeValue || this == Attr

    val isInScriptLiteral: Boolean get() = this == JsDqStr || this == JsSqStr || this == JsTmplLit || this == JsRegexp
}

enum class Delim(val goName: String) {
    None("delimNone"),
    DoubleQuote("delimDoubleQuote"),
    SingleQuote("delimSingleQuote"),
    SpaceOrTagEnd("delimSpaceOrTagEnd"),
}

enum class UrlPart(val goName: String) {
    None("urlPartNone"),
    PreQuery("urlPartPreQuery"),
    QueryOrFrag("urlPartQueryOrFrag"),
    Unknown("urlPartUnknown"),
}

enum class JsCtx(val goName: String) {
    Regexp("jsCtxRegexp"),
    DivOp("jsCtxDivOp"),
    Unknown("jsCtxUnknown"),
}

enum class Element(val goName: String) {
    None("elementNone"),
    Script("elementScript"),
    Style("elementStyle"),
    Textarea("elementTextarea"),
    Title("elementTitle"),
}

enum class Attr(val goName: String) {
    None("attrNone"),
    Script("attrScript"),
    ScriptType("attrScriptType"),
    Style("attrStyle"),
    Url("attrURL"),
    Srcset("attrSrcset"),
}

@Suppress("UseDataClass") // Compared by identity, like the pointer it mirrors.
class EscapeError(val description: String, var name: String = "", var line: Int = 0) {
    override fun toString(): String = "html/template:$name:$line: $description"
}

/** The state of the HTML parser at a point in a template, like Go's html/template `context`. */
data class Context(
    val state: EscState = EscState.Text,
    val delim: Delim = Delim.None,
    val urlPart: UrlPart = UrlPart.None,
    val jsCtx: JsCtx = JsCtx.Regexp,
    val jsBraceDepth: List<Int> = emptyList(),
    val attr: Attr = Attr.None,
    val element: Element = Element.None,
    val node: Node? = null,
    val err: EscapeError? = null,
) {
    /** Equality as Go's `context.eq`: ignores the brace depth and the node. */
    fun eq(d: Context): Boolean = state == d.state && delim == d.delim && urlPart == d.urlPart && jsCtx == d.jsCtx &&
        attr == d.attr && element == d.element && err === d.err

    fun mangle(templateName: String): String {
        if (state == EscState.Text) {
            return templateName
        }
        val sb = StringBuilder(templateName).append("\$htmltemplate_").append(state.goName)
        if (delim != Delim.None) {
            sb.append('_').append(delim.goName)
        }
        if (urlPart != UrlPart.None) {
            sb.append('_').append(urlPart.goName)
        }
        if (jsCtx != JsCtx.Regexp) {
            sb.append('_').append(jsCtx.goName)
        }
        if (attr != Attr.None) {
            sb.append('_').append(attr.goName)
        }
        if (element != Element.None) {
            sb.append('_').append(element.goName)
        }
        return sb.toString()
    }

    override fun toString(): String =
        "{${state.goName} ${delim.goName} ${urlPart.goName} ${jsCtx.goName} ${attr.goName} ${element.goName} ${err ?: "<nil>"}}"

    companion object {
        fun error(description: String, node: Node? = null, line: Int = 0): Context =
            Context(state = EscState.Error, node = node, err = EscapeError(description, line = line))
    }
}
